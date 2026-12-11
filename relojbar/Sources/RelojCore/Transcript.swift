import Foundation

/// What a Claude Code transcript says about its session: the folder the session was opened in
/// and the name it goes by. A hook's `cwd` is where the last command ran, and the first prompt
/// the bridge happens to see is rarely the first of the conversation, so both come from here.
public struct TranscriptInfo: Equatable, Sendable {
    public var cwd: String?
    public var title: String?

    public init(cwd: String? = nil, title: String? = nil) {
        self.cwd = cwd
        self.title = title
    }

    /// How much of each end of the file is read. Sessions run to many megabytes.
    static let headBytes = 512 * 1024
    static let tailBytes = 128 * 1024

    /// Reads the two ends of a transcript. Nil for anything that is not a `.jsonl` file under
    /// `root` (the user's `~/.claude`): the path comes from a hook payload and is not trusted.
    public static func read(path: String, root: URL = defaultRoot) -> TranscriptInfo? {
        let url = URL(fileURLWithPath: path).resolvingSymlinksInPath().standardizedFileURL
        let base = root.resolvingSymlinksInPath().standardizedFileURL.path
        guard url.pathExtension == "jsonl", url.path.hasPrefix(base.hasSuffix("/") ? base : base + "/"),
              let h = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? h.close() }
        let head = (try? h.read(upToCount: headBytes)) ?? Data()
        var tail = Data()
        if let size = try? h.seekToEnd(), size > UInt64(headBytes) {
            try? h.seek(toOffset: size - UInt64(min(UInt64(tailBytes), size - UInt64(headBytes))))
            tail = (try? h.readToEnd()) ?? Data()
        }
        return parse(head: head, tail: tail)
    }

    public static var defaultRoot: URL {
        FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".claude")
    }

    /// The opening folder is the first `cwd` in the file. The title is the newest name the user
    /// or the app gave the session, else the first prompt a person typed.
    static func parse(head: Data, tail: Data = Data()) -> TranscriptInfo {
        var info = TranscriptInfo()
        var named: String?
        var firstPrompt: String?
        for (lines, isHead) in [(objects(head), true), (objects(tail), false)] {
            for o in lines {
                if isHead, info.cwd == nil, let cwd = o["cwd"] as? String, !cwd.isEmpty { info.cwd = cwd }
                if o["type"] as? String == "custom-title", let t = o["customTitle"] as? String,
                   !t.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { named = t }
                if isHead, firstPrompt == nil, let p = typedPrompt(o) { firstPrompt = p }
            }
        }
        info.title = named ?? firstPrompt
        return info
    }

    /// The text of a line a person typed: not a tool result, a summary or an injected note.
    private static func typedPrompt(_ o: [String: Any]) -> String? {
        guard o["type"] as? String == "user", o["isMeta"] as? Bool != true,
              o["isCompactSummary"] as? Bool != true, o["isSidechain"] as? Bool != true,
              let text = (o["message"] as? [String: Any])?["content"] as? String else { return nil }
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return t.isEmpty || t.hasPrefix("<") ? nil : t
    }

    /// Every complete JSON object line; a line cut by the read window is skipped.
    private static func objects(_ data: Data) -> [[String: Any]] {
        data.split(separator: UInt8(ascii: "\n")).compactMap {
            (try? JSONSerialization.jsonObject(with: Data($0))) as? [String: Any]
        }
    }
}

/// Remembers what each session's transcript said, reading the file again at most every
/// `maxAge` seconds: a session can be renamed while it runs. Not thread-safe; the bridge
/// uses it from its one queue.
final class TranscriptCache {
    private var entries: [String: (at: Date, info: TranscriptInfo)] = [:]
    private let root: URL
    private let maxAge: TimeInterval
    private let now: @Sendable () -> Date

    init(root: URL = TranscriptInfo.defaultRoot, maxAge: TimeInterval = 30, now: @escaping @Sendable () -> Date = { Date() }) {
        self.root = root
        self.maxAge = maxAge
        self.now = now
    }

    func info(for event: HookEvent) -> TranscriptInfo? {
        guard let path = event.transcriptPath, !path.isEmpty else { return nil }
        if let e = entries[event.sessionID], now().timeIntervalSince(e.at) < maxAge { return e.info }
        guard let info = TranscriptInfo.read(path: path, root: root) else { return entries[event.sessionID]?.info }
        if entries.count > 200 { entries.removeAll() }
        entries[event.sessionID] = (now(), info)
        return info
    }
}
