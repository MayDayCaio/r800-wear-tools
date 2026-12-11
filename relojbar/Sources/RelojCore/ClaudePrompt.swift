import Foundation

/// Finds the `claude` command line tool.
public enum ClaudeLocator {
    /// PATH first, then the places Claude Code installs itself.
    public static func locate(
        path: String? = ProcessInfo.processInfo.environment["PATH"],
        home: String = NSHomeDirectory(),
        isExecutable: (String) -> Bool = { FileManager.default.isExecutableFile(atPath: $0) }
    ) -> String? {
        var candidates = (path ?? "").split(separator: ":").map { "\($0)/claude" }
        candidates += ["/opt/homebrew/bin/claude", "/usr/local/bin/claude", "\(home)/.local/bin/claude", "\(home)/.claude/local/claude"]
        return candidates.first(where: isExecutable)
    }
}

public enum ClaudePrompt {
    /// `claude -p --resume <id> -- <text>`: the text is one argument, after `--`, so no part of it
    /// is ever read as an option, and no shell sees it.
    public static func arguments(sessionID: String, text: String) -> [String] {
        ["-p", "--resume", sessionID, "--", text]
    }
}

/// Starts the process that sends a prompt to a session. Injectable: tests never start `claude`.
public protocol PromptRunner: Sendable {
    /// Returns false when the process could not be started. `onExit` is called once when it ends.
    func run(sessionID: String, text: String, cwd: String, onExit: @escaping @Sendable () -> Void) -> Bool
}

public struct ClaudeProcessRunner: PromptRunner {
    public init() {}

    public func run(sessionID: String, text: String, cwd: String, onExit: @escaping @Sendable () -> Void) -> Bool {
        var isDir: ObjCBool = false
        guard let claude = ClaudeLocator.locate(),
              FileManager.default.fileExists(atPath: cwd, isDirectory: &isDir), isDir.boolValue else { return false }
        let p = Process()
        p.executableURL = URL(fileURLWithPath: claude)
        p.arguments = ClaudePrompt.arguments(sessionID: sessionID, text: text)
        p.currentDirectoryURL = URL(fileURLWithPath: cwd)
        // An app opened from the Finder has a bare PATH; claude needs its own folder (and node) on it.
        var env = ProcessInfo.processInfo.environment
        let extra = [URL(fileURLWithPath: claude).deletingLastPathComponent().path, "/opt/homebrew/bin", "/usr/local/bin"]
        env["PATH"] = (extra + (env["PATH"] ?? "/usr/bin:/bin").split(separator: ":").map(String.init))
            .reduce(into: [String]()) { if !$0.contains($1) { $0.append($1) } }.joined(separator: ":")
        p.environment = env
        p.standardInput = FileHandle.nullDevice
        p.standardOutput = FileHandle.nullDevice
        p.standardError = FileHandle.nullDevice
        p.terminationHandler = { _ in onExit() }
        do { try p.run() } catch { return false }
        return true
    }
}
