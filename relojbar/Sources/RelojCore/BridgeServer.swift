import Foundation
import Network

/// What the menu shows: the protocol state plus whether a watch has polled for events recently.
public struct BridgeSnapshot: Equatable, Sendable {
    public let state: BridgeState
    public let watchListening: Bool
}

/// The bridge of docs/claude-bridge-protocol.md: Claude Code hooks in on `/hook` (this Mac only),
/// the watch on `/api/*` (signed requests, protocol v2). One request per connection.
///
/// Everything mutable lives on `queue`; the public methods hop onto it.
public final class BridgeServer: @unchecked Sendable {
    public struct Options: Sendable {
        /// 0 picks a free port (tests).
        public var port: UInt16
        /// 64 hex characters. It keys the request signatures and never travels.
        public var token: String
        public var limits = BridgeStore.Limits()
        /// A client that has not sent its whole request by then is dropped.
        public var requestTimeout: TimeInterval = 15
        public var maxConnections = 64
        public var now: @Sendable () -> Date = { Date() }

        /// Only transcripts under this folder are read.
        public var transcriptRoot: URL = TranscriptInfo.defaultRoot

        public init(port: UInt16 = UInt16(BridgeConfig.defaultPort), token: String) {
            self.port = port
            self.token = token
        }
    }

    public enum StartError: Error, Equatable, Sendable {
        case cannotListen(String)
        /// No network to listen on yet. Worth trying again later.
        case noNetwork
    }

    private final class Connection: @unchecked Sendable {
        enum Phase { case reading, handling, answered }
        let nw: NWConnection
        var parser = HTTPRequestParser()
        var phase = Phase.reading
        /// The permission request whose answer this hook connection is waiting for.
        var heldPermission: String?
        var id: ObjectIdentifier { ObjectIdentifier(self) }
        init(_ nw: NWConnection) { self.nw = nw }
    }

    private let queue = DispatchQueue(label: "dev.caio.reloj.bridge")
    private let options: Options
    private let runner: PromptRunner
    private var store: BridgeStore
    private let transcripts: TranscriptCache
    private var auth: BridgeAuthenticator
    private var listener: NWListener?
    private var starting: CheckedContinuation<UInt16, Error>?
    private var connections: [ObjectIdentifier: Connection] = [:]
    private var held: [String: Connection] = [:]
    /// Long polls: connection and the `since` it waits to see passed.
    private var waiters: [ObjectIdentifier: (connection: Connection, since: Int)] = [:]
    private var notifiedSeq = 0
    private var changeHandler: (@Sendable (BridgeSnapshot) -> Void)?
    private var failureHandler: (@Sendable () -> Void)?

    public init(options: Options, runner: PromptRunner = ClaudeProcessRunner()) {
        self.options = options
        self.runner = runner
        self.store = BridgeStore(limits: options.limits, now: options.now)
        self.auth = BridgeAuthenticator(token: options.token)
        self.transcripts = TranscriptCache(root: options.transcriptRoot, now: options.now)
    }

    // MARK: public

    /// Called on a private queue after every state change.
    public func onChange(_ handler: @escaping @Sendable (BridgeSnapshot) -> Void) {
        queue.async { self.changeHandler = handler }
    }

    /// Called each time the listener dies after a successful start. The sessions are kept:
    /// call `start()` again on this same server.
    public func onFailure(_ handler: @escaping @Sendable () -> Void) {
        queue.async { self.failureHandler = handler }
    }

    /// Starts listening on every interface. Returns the port in use. May be called again after
    /// `stop()` or a failure; the sessions seen so far are still there.
    public func start() async throws -> UInt16 {
        try await withCheckedThrowingContinuation { cont in
            queue.async { self.listen(cont) }
        }
    }

    private func listen(_ cont: CheckedContinuation<UInt16, Error>) {
        guard listener == nil else { return cont.resume(throwing: StartError.cannotListen("already started")) }
        let port = options.port == 0 ? NWEndpoint.Port.any : NWEndpoint.Port(rawValue: options.port)!
        let l: NWListener
        do { l = try NWListener(using: .tcp, on: port) } catch {
            return cont.resume(throwing: StartError.cannotListen("\(error)"))
        }
        listener = l
        starting = cont
        l.stateUpdateHandler = { [weak self] state in self?.listenerChanged(state) }
        l.newConnectionHandler = { [weak self] nw in self?.accept(nw) }
        l.start(queue: queue)
    }

    public func stop() {
        queue.async {
            self.failureHandler = nil
            self.listener?.cancel()
            self.listener = nil
            for c in Array(self.connections.values) { self.drop(c) }
        }
    }

    public func snapshot() async -> BridgeSnapshot {
        await withCheckedContinuation { cont in
            queue.async { cont.resume(returning: self.makeSnapshot()) }
        }
    }

    /// Answers a pending permission from this Mac. False when it is no longer pending.
    public func answerPermission(id: String, behavior: PermissionBehavior, denyMessage: String) async -> Bool {
        await withCheckedContinuation { cont in
            queue.async { cont.resume(returning: self.answer(id: id, behavior: behavior, denyMessage: denyMessage)) }
        }
    }

    // MARK: listener

    private func listenerChanged(_ state: NWListener.State) {
        switch state {
        case .ready:
            if let cont = starting, let port = listener?.port?.rawValue {
                starting = nil
                cont.resume(returning: port)
            }
        case .waiting:
            // No network. Once started the listener comes back by itself when there is one;
            // a start is given up so the caller can say why and try again.
            guard let cont = starting else { break }
            starting = nil
            listener?.cancel()
            listener = nil
            cont.resume(throwing: StartError.noNetwork)
        case .failed(let error):
            listener?.cancel()
            listener = nil
            if let cont = starting {
                starting = nil
                cont.resume(throwing: StartError.cannotListen("\(error)"))
            } else {
                for c in Array(connections.values) { drop(c) }
                failureHandler?()
            }
        default:
            break
        }
    }

    private func accept(_ nw: NWConnection) {
        guard connections.count < options.maxConnections else { return nw.cancel() }
        let c = Connection(nw)
        connections[c.id] = c
        nw.stateUpdateHandler = { [weak self, weak c] state in
            guard let self, let c else { return }
            switch state {
            case .failed, .cancelled: self.drop(c)
            default: break
            }
        }
        nw.start(queue: queue)
        receive(c)
        queue.asyncAfter(deadline: .now() + options.requestTimeout) { [weak self, weak c] in
            guard let self, let c, c.phase == .reading else { return }
            self.respond(c, HTTPResponse(status: 408))
        }
    }

    // MARK: connections

    private func receive(_ c: Connection) {
        c.nw.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self, weak c] data, _, isComplete, error in
            guard let self, let c else { return }
            if let data, !data.isEmpty, c.phase == .reading {
                switch c.parser.feed(data) {
                case .incomplete: break
                case .failed(let status): self.respond(c, HTTPResponse(status: status))
                case .complete(let request):
                    c.phase = .handling
                    self.route(request, c)
                    self.changed()
                }
            }
            // The peer closed (or the connection broke). For a held hook that means the local
            // dialog was answered or Claude Code gave up: the request is no longer pending.
            if isComplete || error != nil { return self.drop(c) }
            // Keep reading after the request too: it is how a closed peer is noticed, and it
            // drains what is left so the answer is not lost to a reset.
            self.receive(c)
        }
    }

    /// Sends the response and closes once the peer has it.
    private func respond(_ c: Connection, _ response: HTTPResponse) {
        guard c.phase != .answered, connections[c.id] != nil else { return }
        c.phase = .answered
        waiters[c.id] = nil
        if let id = c.heldPermission {
            held[id] = nil
            c.heldPermission = nil
        }
        c.nw.send(content: response.serialized(), contentContext: .finalMessage, isComplete: true,
                  completion: .contentProcessed { _ in })
        // The peer closes after reading; this is for one that never does.
        queue.asyncAfter(deadline: .now() + 5) { [weak self, weak c] in
            guard let self, let c else { return }
            self.drop(c)
        }
    }

    /// Forgets a connection. If it was holding a permission request, the request is cancelled.
    private func drop(_ c: Connection) {
        guard connections.removeValue(forKey: c.id) != nil else { return }
        c.phase = .answered
        waiters[c.id] = nil
        c.nw.stateUpdateHandler = nil
        c.nw.cancel()
        if let id = c.heldPermission {
            c.heldPermission = nil
            held[id] = nil
            store.cancelPermission(id: id)
            changed()
        }
    }

    // MARK: routing

    private func route(_ r: HTTPRequest, _ c: Connection) {
        if r.path == "/hook" {
            // Hooks come from Claude Code on this Mac. A browser page can reach 127.0.0.1 too,
            // but it always says where it comes from.
            guard BridgeAuth.isLoopback(c.nw.endpoint), r.headers["origin"] == nil else {
                return respond(c, HTTPResponse(status: 403))
            }
            guard r.method == "POST" else { return respond(c, HTTPResponse(status: 405)) }
            guard var event = HookEvent.parse(r.body) else { return respond(c, HTTPResponse(status: 400)) }
            event.transcript = transcripts.info(for: event)
            let result = store.handle(event)
            release(result.released)
            switch result.outcome {
            case .respond:
                respond(c, .ok)
            case .hold(let id):
                c.heldPermission = id
                held[id] = c
                scheduleExpiry()
            }
            return
        }
        guard r.path.hasPrefix("/api/") else { return respond(c, HTTPResponse(status: 404)) }
        let now = options.now()
        guard auth.accepts(r, now: now) else {
            return respond(c, .unauthorized(serverTime: BridgeAuth.seconds(now)))
        }
        switch (r.method, r.path) {
        case ("GET", "/api/state"):
            respond(c, HTTPResponse(status: 200, json: store.state().json()))
        case ("GET", "/api/events"):
            // Only the long poll says "a watch is listening": whoever keeps one going shows
            // permission requests. A lone read of the state (tile, launcher) shows nothing.
            store.noteAPIActivity()
            let state = store.state()
            let wait = min(50, max(0, r.query["wait"].flatMap { Int($0) } ?? 25))
            // No `since`, or one from before a restart of the bridge: the client is out of date now.
            guard let since = r.query["since"].flatMap({ Int($0) }), since == state.seq, wait > 0 else {
                return respond(c, HTTPResponse(status: 200, json: state.json()))
            }
            waiters[c.id] = (c, since)
            queue.asyncAfter(deadline: .now() + .seconds(wait)) { [weak self, weak c] in
                guard let self, let c, self.waiters[c.id] != nil else { return }
                self.store.noteAPIActivity()
                self.respond(c, HTTPResponse(status: 200, json: self.store.state().json()))
                self.changed()
            }
        case ("POST", "/api/permission"):
            guard let o = (try? JSONSerialization.jsonObject(with: r.body)) as? [String: Any],
                  let id = o["id"] as? String,
                  let behavior = (o["behavior"] as? String).flatMap(PermissionBehavior.init(rawValue:)) else {
                return respond(c, HTTPResponse(status: 400))
            }
            guard answer(id: id, behavior: behavior, denyMessage: BridgeStore.watchDenyMessage) else {
                return respond(c, HTTPResponse(status: 404))
            }
            respond(c, .ok(#"{"ok":true}"#))
        case ("POST", "/api/prompt"):
            guard let o = (try? JSONSerialization.jsonObject(with: r.body)) as? [String: Any],
                  let session = o["sessionId"] as? String, let text = o["text"] as? String else {
                return respond(c, HTTPResponse(status: 400))
            }
            switch store.beginPrompt(sessionID: session, text: text) {
            case .badRequest: respond(c, HTTPResponse(status: 400))
            case .unknownSession: respond(c, HTTPResponse(status: 404))
            case .notIdle: respond(c, HTTPResponse(status: 409))
            case .run(let cwd):
                let started = runner.run(sessionID: session, text: text, cwd: cwd) { [weak self] in
                    guard let self else { return }
                    self.queue.async {
                        self.release(self.store.promptFinished(sessionID: session))
                        self.changed()
                    }
                }
                if started {
                    respond(c, HTTPResponse(status: 202, json: Data(#"{"ok":true}"#.utf8)))
                } else {
                    release(store.promptFinished(sessionID: session))
                    respond(c, HTTPResponse(status: 503, json: Data(#"{"ok":false}"#.utf8)))
                }
            }
        case (_, "/api/state"), (_, "/api/events"), (_, "/api/permission"), (_, "/api/prompt"):
            respond(c, HTTPResponse(status: 405))
        default:
            respond(c, HTTPResponse(status: 404))
        }
    }

    // MARK: state

    private func makeSnapshot() -> BridgeSnapshot {
        BridgeSnapshot(state: store.state(), watchListening: store.watchListening)
    }

    private func answer(id: String, behavior: PermissionBehavior, denyMessage: String) -> Bool {
        defer { changed() }
        guard let body = store.answerPermission(id: id, behavior: behavior, denyMessage: denyMessage) else {
            // Unknown, or too late. A late answer changes nothing, and it must not leave the hook
            // of an expired request held: whatever is due gets its empty answer now.
            release(store.expirePermissions())
            return false
        }
        guard let hook = held[id] else { return false }
        respond(hook, HTTPResponse(status: 200, json: body))
        return true
    }

    /// Gives the empty answer to the hooks of requests that are over: the local dialog decides.
    private func release(_ ids: [String]) {
        for id in ids {
            if let c = held[id] { respond(c, .ok) }
        }
    }

    private func scheduleExpiry() {
        guard let next = store.nextExpiry else { return }
        let delay = max(0, next.timeIntervalSince(options.now())) + 0.02
        queue.asyncAfter(deadline: .now() + delay) { [weak self] in
            guard let self else { return }
            self.release(self.store.expirePermissions())
            self.changed()
            self.scheduleExpiry()
        }
    }

    /// Wakes the long polls and the menu when `seq` has moved.
    private func changed() {
        guard store.seq != notifiedSeq else { return }
        let snapshot = makeSnapshot()
        notifiedSeq = store.seq
        let json = snapshot.state.json()
        for w in Array(waiters.values) where snapshot.state.seq > w.since {
            respond(w.connection, HTTPResponse(status: 200, json: json))
        }
        changeHandler?(snapshot)
    }
}
