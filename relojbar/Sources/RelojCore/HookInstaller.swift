import Foundation

/// Why a settings file cannot be used, said so a person can go and fix it.
public enum SettingsProblem: Equatable, Sendable {
    /// Not valid JSON. [line] is where to look; a missing comma is blamed on the line that lacks it.
    case syntax(line: Int)
    /// Not UTF-8 text.
    case encoding
    /// Valid JSON, but not shaped like Claude Code settings at [path] (dotted; "" for the root).
    case shape(String)

    /// One sentence for the menu (Spanish, Spain). [file] is the path as the user should read it.
    public func text(file: String) -> String {
        switch self {
        case .syntax(let line): "\(file) tiene un error en la línea \(line). Suele ser una coma que falta o que sobra. No lo he tocado."
        case .encoding: "\(file) no está en UTF-8. No lo he tocado."
        case .shape(""): "\(file) no es un objeto JSON. No lo he tocado."
        case .shape(let path): "En \(file), «\(path)» no tiene la forma que espera Claude Code. No lo he tocado."
        }
    }
}

/// Adds and removes the bridge's `http` hooks in a Claude Code `settings.json`.
/// Pure: contents in, contents out. Everything that is not ours comes back untouched,
/// in the same order and with the same numbers.
public enum HookInstaller {
    public enum Failure: Error, Equatable, Sendable {
        /// The file is not JSON, or not shaped like Claude Code settings. It is never rewritten.
        case unreadableSettings(SettingsProblem)
        case cannotWrite(String)
    }

    public enum Status: Equatable, Sendable {
        case installed, partial, notInstalled
    }

    /// The events the bridge listens to, with each hook's timeout in seconds. PermissionRequest
    /// outlasts the 60 s the bridge may hold it. PostToolUse is how the bridge learns that a
    /// permission it stopped holding was granted on the Mac.
    static let events: [(name: String, timeout: Int)] = [
        ("SessionStart", 5), ("UserPromptSubmit", 5), ("PreToolUse", 5), ("PostToolUse", 5),
        ("PermissionRequest", 75), ("Notification", 5), ("Stop", 5), ("SessionEnd", 5),
    ]

    public static func hookURL(port: Int = BridgeConfig.defaultPort) -> String { "http://127.0.0.1:\(port)/hook" }

    public static func install(into contents: Data?, port: Int = BridgeConfig.defaultPort) throws -> Data {
        try install(parse(contents), port: port).serialized()
    }

    public static func uninstall(from contents: Data?, port: Int = BridgeConfig.defaultPort) throws -> Data {
        try uninstall(parse(contents), port: port).serialized()
    }

    public static func status(of contents: Data?, port: Int = BridgeConfig.defaultPort) -> Status {
        guard let root = try? parse(contents), let hooks = root["hooks"] else { return .notInstalled }
        var exact = 0, any = 0
        for (event, timeout) in events {
            guard case .array(let groups)? = hooks[event] else { continue }
            let ours = groups.flatMap { g -> [OrderedJSON] in
                if case .array(let h)? = g["hooks"] { return h.filter { isOurs($0, port: port) } }
                return []
            }
            if !ours.isEmpty { any += 1 }
            if ours.count == 1, ours[0] == entry(timeout: timeout, port: port) { exact += 1 }
        }
        return exact == events.count ? .installed : any > 0 ? .partial : .notInstalled
    }

    /// What keeps [contents] from being used, or nil when install and uninstall would work.
    public static func problem(in contents: Data?) -> SettingsProblem? {
        do {
            _ = try parse(contents)
            return nil
        } catch Failure.unreadableSettings(let problem) {
            return problem
        } catch {
            return nil
        }
    }

    // MARK: on parsed values

    static func parse(_ contents: Data?) throws -> OrderedJSON {
        guard let contents, contents.contains(where: { !" \n\r\t".utf8.contains($0) }) else { return .object([]) }
        let root: OrderedJSON
        do {
            root = try OrderedJSON.parse(contents)
        } catch let e as OrderedJSON.ParseError {
            throw Failure.unreadableSettings(e.encoding ? .encoding : .syntax(line: e.line))
        }
        guard case .object = root else { throw Failure.unreadableSettings(.shape("")) }
        if let hooks = root["hooks"] {
            guard case .object(let members) = hooks else { throw Failure.unreadableSettings(.shape("hooks")) }
            for m in members {
                let shape = Failure.unreadableSettings(.shape("hooks.\(m.key)"))
                guard case .array(let groups) = m.value else { throw shape }
                for g in groups {
                    guard case .object = g else { throw shape }
                    if let inner = g["hooks"] { guard case .array = inner else { throw shape } }
                }
            }
        }
        return root
    }

    static func entry(timeout: Int, port: Int) -> OrderedJSON {
        .object([
            .init(key: "type", value: .string("http")),
            .init(key: "url", value: .string(hookURL(port: port))),
            .init(key: "timeout", value: .number(String(timeout))),
        ])
    }

    static func isOurs(_ hook: OrderedJSON, port: Int) -> Bool {
        hook["type"] == .string("http") && hook["url"] == .string(hookURL(port: port))
    }

    static func install(_ root: OrderedJSON, port: Int) -> OrderedJSON {
        // Start from a file without our entries, so stale or repeated ones are replaced, not kept.
        var root = uninstall(root, port: port)
        var hooks = root["hooks"] ?? .object([])
        for (event, timeout) in events {
            var groups: [OrderedJSON] = []
            if case .array(let g)? = hooks[event] { groups = g }
            groups.append(.object([.init(key: "hooks", value: .array([entry(timeout: timeout, port: port)]))]))
            hooks[event] = .array(groups)
        }
        root["hooks"] = hooks
        return root
    }

    /// Removes our entries, and only the containers that removing them left empty.
    static func uninstall(_ root: OrderedJSON, port: Int) -> OrderedJSON {
        guard case .object(let events)? = root["hooks"] else { return root }
        var kept: [OrderedJSON.Member] = []
        var removedAny = false
        for event in events {
            guard case .array(let groups) = event.value else { kept.append(event); continue }
            var newGroups: [OrderedJSON] = []
            var emptiedEvent = false
            for group in groups {
                guard case .array(let list)? = group["hooks"] else { newGroups.append(group); continue }
                let rest = list.filter { !isOurs($0, port: port) }
                if rest.count == list.count { newGroups.append(group); continue }
                removedAny = true
                if rest.isEmpty { emptiedEvent = true; continue }
                var g = group
                g["hooks"] = .array(rest)
                newGroups.append(g)
            }
            if newGroups.isEmpty && emptiedEvent { continue }
            kept.append(.init(key: event.key, value: .array(newGroups)))
        }
        guard removedAny else { return root }
        var root = root
        root["hooks"] = kept.isEmpty ? nil : .object(kept)
        return root
    }
}

/// Applies `HookInstaller` to a settings file on disk. Nothing here runs unless the user asks.
public struct HookSettingsFile: Sendable {
    public struct Change: Equatable, Sendable {
        /// False when the file already said what was asked; then nothing was written.
        public let changed: Bool
        /// The copy of the previous contents, made before writing. nil when there was no file.
        public let backup: URL?
    }

    public let url: URL
    private let port: Int
    private let now: @Sendable () -> Date

    public init(url: URL, port: Int = BridgeConfig.defaultPort, now: @escaping @Sendable () -> Date = { Date() }) {
        self.url = url
        self.port = port
        self.now = now
    }

    /// Claude Code's user settings.
    public static var user: HookSettingsFile {
        HookSettingsFile(url: FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".claude/settings.json"))
    }

    public func status() -> HookInstaller.Status {
        HookInstaller.status(of: try? Data(contentsOf: url), port: port)
    }

    /// What keeps the file from being used, or nil. Only reads it.
    public func problem() -> SettingsProblem? {
        HookInstaller.problem(in: try? Data(contentsOf: url))
    }

    public func install() throws -> Change {
        try apply { HookInstaller.install($0, port: port) }
    }

    public func uninstall() throws -> Change {
        try apply { HookInstaller.uninstall($0, port: port) }
    }

    private func apply(_ edit: (OrderedJSON) -> OrderedJSON) throws -> Change {
        let fm = FileManager.default
        // Write through a symlink (dotfiles), never over it.
        let target = url.resolvingSymlinksInPath()
        let exists = fm.fileExists(atPath: target.path)
        var original: Data?
        if exists {
            do { original = try Data(contentsOf: target) } catch { throw HookInstaller.Failure.cannotWrite(error.localizedDescription) }
        }
        let before = try HookInstaller.parse(original)
        let after = edit(before)
        guard after != before else { return Change(changed: false, backup: nil) }

        do {
            var backup: URL?
            if let original {
                let f = DateFormatter()
                f.locale = Locale(identifier: "en_US_POSIX")
                f.dateFormat = "yyyyMMdd-HHmmss"
                let base = target.lastPathComponent + ".reloj-backup-" + f.string(from: now())
                var candidate = target.deletingLastPathComponent().appendingPathComponent(base)
                var n = 2
                while fm.fileExists(atPath: candidate.path) {
                    candidate = target.deletingLastPathComponent().appendingPathComponent("\(base)-\(n)")
                    n += 1
                }
                try original.write(to: candidate, options: .withoutOverwriting)
                try fm.setAttributes([.posixPermissions: 0o600], ofItemAtPath: candidate.path)
                backup = candidate
            } else {
                try fm.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            }
            let mode = exists ? try fm.attributesOfItem(atPath: target.path)[.posixPermissions] : nil
            try after.serialized().write(to: target, options: .atomic)
            if let mode { try fm.setAttributes([.posixPermissions: mode], ofItemAtPath: target.path) }
            return Change(changed: true, backup: backup)
        } catch let e as HookInstaller.Failure {
            throw e
        } catch {
            throw HookInstaller.Failure.cannotWrite(error.localizedDescription)
        }
    }
}
