import Foundation

/// The session state machine of the bridge: hook events in, sorted state out.
/// Pure and single-threaded: the server owns one and calls it from its queue. Time comes from `now`.
public struct BridgeStore {
    public struct Limits: Sendable {
        /// How long a permission request waits for the watch.
        public var permissionTimeout: TimeInterval = 60
        /// A long poll seen within this window counts as "a watch is listening".
        public var listeningWindow: TimeInterval = 90
        public var endedRetention: TimeInterval = 12 * 3600
        public var maxReturned = 20
        /// Sessions kept in memory; the least recently updated go first.
        public var maxStored = 100
        public init() {}
    }

    public enum HookOutcome: Equatable, Sendable {
        /// Answer `200` with an empty body now.
        case respond
        /// Keep the response open until the request `id` is answered, expires or is cancelled.
        case hold(id: String)
    }

    public struct HookResult: Equatable, Sendable {
        public var outcome: HookOutcome
        /// Requests this event made obsolete. Their held responses get the empty answer.
        public var released: [String] = []
    }

    public enum PromptDecision: Equatable, Sendable {
        case run(cwd: String)
        case notIdle, unknownSession, badRequest
    }

    public static let watchDenyMessage = "Denegado desde el reloj"
    static let allowBody =
        Data(#"{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"allow"}}}"#.utf8)

    private struct Pending {
        let id: String
        let tool: String
        let summary: String
        let createdAt: Date
        let expiresAt: Date
    }

    private struct Session {
        let id: String
        var cwd: String
        var title = ""
        var status = SessionStatus.idle
        var activity: String?
        var lastMessage = ""
        var updatedAt: Date
        /// Breaks ties between sessions updated in the same second.
        var order = 0
        var pending: Pending?
        /// A `claude -p --resume` started by the bridge is running for this session.
        var bridgeRun = false
    }

    private let now: @Sendable () -> Date
    private let limits: Limits
    private var sessions: [String: Session] = [:]
    private var lastAPIActivity: Date?
    private var nextPending = 1
    private var order = 0
    public private(set) var seq = 0

    public init(limits: Limits = Limits(), now: @escaping @Sendable () -> Date = { Date() }) {
        self.limits = limits
        self.now = now
    }

    // MARK: watch presence

    /// Call for every authenticated poll of `/api/events`: the watch app and its alert service
    /// keep one going. One-off reads of the state (tile, launcher) show nothing and do not count.
    public mutating func noteAPIActivity() { lastAPIActivity = now() }

    public var watchListening: Bool {
        lastAPIActivity.map { now().timeIntervalSince($0) <= limits.listeningWindow } ?? false
    }

    // MARK: hooks

    public mutating func handle(_ e: HookEvent) -> HookResult {
        switch e.name {
        case "SessionStart":
            // A known session is reset only when this really is a fresh start. The run the bridge
            // started and a compaction say SessionStart in the middle of a turn.
            let old = sessions[e.sessionID]
            let reopened = old?.bridgeRun == false && ["startup", "resume", "clear"].contains(e.source ?? "")
            guard old == nil || old?.status == .ended || reopened else {
                update(e) { _ in }
                return HookResult(outcome: .respond)
            }
            let released = release(e.sessionID)
            update(e) { $0.status = .idle; $0.activity = nil }
            return HookResult(outcome: .respond, released: released)
        case "UserPromptSubmit":
            let released = release(e.sessionID)
            update(e) { s in
                s.status = .working
                if s.title.isEmpty, let p = e.prompt { s.title = Self.title(from: p) }
            }
            return HookResult(outcome: .respond, released: released)
        case "PreToolUse":
            update(e) { s in
                // An open request is still the thing to look at; the tool that starts may be another one.
                if s.pending == nil { s.status = .working }
                s.activity = e.toolName.map(Self.activity(for:))
            }
            return HookResult(outcome: .respond)
        case "PostToolUse":
            // Fires after every tool. It only matters when it shows that a permission the watch
            // no longer holds was granted on the Mac: nothing is waiting any more.
            if let s = sessions[e.sessionID] {
                if s.status == .waiting, s.pending == nil { touch(e.sessionID) { $0.status = .working } }
            } else {
                update(e) { $0.status = .working }
            }
            return HookResult(outcome: .respond)
        case "PermissionRequest":
            guard watchListening else {
                if sessions[e.sessionID] == nil { update(e) { $0.status = .working } }
                return HookResult(outcome: .respond)
            }
            let released = release(e.sessionID)
            let id = "p\(nextPending)"
            nextPending += 1
            let t = now()
            let tool = e.toolName ?? "?"
            let expires = t.addingTimeInterval(limits.permissionTimeout)
            update(e) { s in
                s.status = .waiting
                s.pending = Pending(id: id, tool: Self.clip(tool, 60), summary: Self.summary(for: e),
                                    createdAt: t, expiresAt: expires)
            }
            return HookResult(outcome: .hold(id: id), released: released)
        case "Notification":
            switch e.notificationType {
            case "permission_prompt":
                update(e) { s in
                    s.status = .waiting
                    s.lastMessage = Self.clip(e.message ?? "", 2000)
                }
            case "idle_prompt":
                // The session sits at its prompt: the turn is over, even one that never said Stop
                // (interrupted on the Mac). It keeps its last answer and can take a prompt.
                if let s = sessions[e.sessionID], s.pending != nil || (s.status == .idle && s.activity == nil) { break }
                update(e) { $0.status = .idle; $0.activity = nil }
            default:
                if sessions[e.sessionID] == nil { update(e) { _ in } }
            }
            return HookResult(outcome: .respond)
        case "Stop":
            let released = release(e.sessionID)
            update(e) { s in
                s.status = .idle
                s.activity = nil
                s.lastMessage = Self.clip(e.lastAssistantMessage ?? "", 2000)
            }
            return HookResult(outcome: .respond, released: released)
        case "SessionEnd":
            let released = release(e.sessionID)
            update(e) { s in
                // The run the bridge started is over; the session it resumed can still be talked to.
                s.status = s.bridgeRun ? .idle : .ended
                s.activity = nil
            }
            return HookResult(outcome: .respond, released: released)
        default:
            return HookResult(outcome: .respond)
        }
    }

    // MARK: permissions

    /// The hook response body for the answer, or nil when the request is unknown or expired.
    public mutating func answerPermission(id: String, behavior: PermissionBehavior,
                                          denyMessage: String = BridgeStore.watchDenyMessage) -> Data? {
        guard let sid = session(ofPending: id), let p = sessions[sid]?.pending else { return nil }
        guard now() < p.expiresAt else {
            _ = expirePermissions()
            return nil
        }
        touch(sid) { $0.pending = nil; $0.status = .working }
        switch behavior {
        case .allow:
            return Self.allowBody
        case .deny:
            let message = (try? JSONEncoder().encode(denyMessage)).map { String(decoding: $0, as: UTF8.self) } ?? "\"\""
            return Data(#"{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"deny","message":\#(message)}}}"#.utf8)
        }
    }

    /// The hook connection of request `id` closed before an answer: forget the request. The
    /// dialog on the Mac was answered, so the turn goes on; if Claude Code quit, SessionEnd follows.
    public mutating func cancelPermission(id: String) {
        guard let sid = session(ofPending: id) else { return }
        touch(sid) { $0.pending = nil; $0.status = .working }
    }

    /// Clears the requests whose time is up and returns their ids. The bridge never allows on its own.
    public mutating func expirePermissions() -> [String] {
        let t = now()
        let due = sessions.values.filter { $0.pending.map { t >= $0.expiresAt } ?? false }
            .sorted { $0.pending!.createdAt < $1.pending!.createdAt }
        return due.map { s in
            touch(s.id) { $0.pending = nil }
            return s.pending!.id
        }
    }

    public var nextExpiry: Date? { sessions.values.compactMap { $0.pending?.expiresAt }.min() }

    // MARK: prompts

    /// Checks a prompt request and, when it may run, marks the session `working`.
    public mutating func beginPrompt(sessionID: String, text: String) -> PromptDecision {
        guard (1...2000).contains(text.count), text.contains(where: { !$0.isWhitespace }) else { return .badRequest }
        guard let s = sessions[sessionID] else { return .unknownSession }
        // The id becomes an argument of `claude`; one that looks like an option is never passed on.
        guard Self.isPlainID(sessionID) else { return .badRequest }
        guard s.status == .idle else { return .notIdle }
        touch(sessionID) { $0.status = .working; $0.bridgeRun = true }
        return .run(cwd: s.cwd)
    }

    /// The child process of a prompt is gone (or never started). Returns requests to release.
    public mutating func promptFinished(sessionID: String) -> [String] {
        guard let s = sessions[sessionID], s.bridgeRun else { return [] }
        let released = release(sessionID)
        if s.status == .working || s.status == .waiting {
            touch(sessionID) { $0.status = .idle; $0.activity = nil; $0.bridgeRun = false }
        } else {
            sessions[sessionID]?.bridgeRun = false
        }
        return released
    }

    // MARK: state

    public mutating func state() -> BridgeState {
        prune()
        let t = now()
        func rank(_ s: Session) -> Int { s.status == .waiting ? 0 : s.status == .working ? 1 : 2 }
        let sorted = sessions.values.sorted { a, b in
            if rank(a) != rank(b) { return rank(a) < rank(b) }
            let ta = Self.seconds(a.updatedAt), tb = Self.seconds(b.updatedAt)
            return ta != tb ? ta > tb : a.order > b.order
        }
        return BridgeState(seq: seq, serverTime: Self.seconds(t), sessions: sorted.prefix(limits.maxReturned).map { s in
            SessionState(
                id: s.id, title: s.title, project: Self.project(of: s.cwd), status: s.status,
                activity: s.activity, lastMessage: s.lastMessage, updatedAt: Self.seconds(s.updatedAt),
                pending: s.pending.map {
                    PendingPermission(id: $0.id, tool: $0.tool, summary: $0.summary,
                                      createdAt: Self.seconds($0.createdAt), expiresAt: Self.seconds($0.expiresAt))
                })
        })
    }

    // MARK: internals

    private func session(ofPending id: String) -> String? {
        sessions.values.first { $0.pending?.id == id }?.id
    }

    /// Drops the open request of a session without counting a change; the caller's update counts it.
    private mutating func release(_ sessionID: String) -> [String] {
        guard let id = sessions[sessionID]?.pending?.id else { return [] }
        sessions[sessionID]?.pending = nil
        return [id]
    }

    /// Applies an event to its session, creating the session on first sight. One state change.
    private mutating func update(_ e: HookEvent, _ change: (inout Session) -> Void) {
        if sessions[e.sessionID] == nil {
            sessions[e.sessionID] = Session(id: e.sessionID, cwd: e.cwd ?? "", updatedAt: now())
        } else if let cwd = e.cwd, !cwd.isEmpty, e.name == "SessionStart" || sessions[e.sessionID]?.cwd.isEmpty == true {
            sessions[e.sessionID]?.cwd = cwd
        }
        touch(e.sessionID, change)
    }

    private mutating func touch(_ id: String, _ change: (inout Session) -> Void) {
        guard var s = sessions[id] else { return }
        change(&s)
        order += 1
        s.order = order
        s.updatedAt = now()
        sessions[id] = s
        seq += 1
    }

    private mutating func prune() {
        let t = now()
        var dropped = false
        for s in sessions.values where s.status == .ended && t.timeIntervalSince(s.updatedAt) > limits.endedRetention {
            sessions[s.id] = nil
            dropped = true
        }
        if sessions.count > limits.maxStored {
            let keep = sessions.values.sorted { $0.order > $1.order }
            for s in keep.dropFirst(limits.maxStored) where s.pending == nil {
                sessions[s.id] = nil
                dropped = true
            }
        }
        if dropped { seq += 1 }
    }

    private static func seconds(_ d: Date) -> Int { Int(d.timeIntervalSince1970.rounded(.down)) }

    static func project(of cwd: String) -> String {
        cwd.split(separator: "/").last.map(String.init) ?? ""
    }

    /// At most `max` characters; a cut text ends in an ellipsis.
    static func clip(_ s: String, _ max: Int) -> String {
        s.count <= max ? s : String(s.prefix(max - 1)) + "…"
    }

    static func oneLine(_ s: String) -> String {
        s.split(whereSeparator: { $0.isWhitespace || $0.isNewline }).joined(separator: " ")
    }

    static func title(from prompt: String) -> String {
        let first = prompt.split(whereSeparator: \.isNewline)
            .map { oneLine(String($0)) }.first { !$0.isEmpty } ?? ""
        return clip(first, 60)
    }

    /// Short text for a tool: MCP tools lose their `mcp__server__` prefix.
    static func activity(for tool: String) -> String {
        let name = tool.hasPrefix("mcp__") ? (tool.components(separatedBy: "__").last ?? tool) : tool
        return clip(name.isEmpty ? tool : name, 40)
    }

    static func summary(for e: HookEvent) -> String {
        let tool = e.toolName ?? "?"
        var text = ""
        switch tool {
        case "Bash": text = oneLine(e.command ?? "")
        case "Write", "Edit", "MultiEdit", "NotebookEdit": text = e.filePath.map { project(of: $0) } ?? ""
        default: break
        }
        return clip(text.isEmpty ? oneLine(tool) : text, 120)
    }

    static func isPlainID(_ s: String) -> Bool {
        guard let first = s.unicodeScalars.first, first != "-", s.count <= 128 else { return false }
        return s.unicodeScalars.allSatisfy {
            ("a"..."z").contains($0) || ("A"..."Z").contains($0) || ("0"..."9").contains($0) || $0 == "-" || $0 == "_"
        }
    }
}
