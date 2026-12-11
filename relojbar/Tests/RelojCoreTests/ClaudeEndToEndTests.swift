import Foundation
import Testing
@testable import RelojCore

/// Drives a real `claude -p` through the bridge. It spends API credit and needs a signed-in
/// Claude Code, so it only runs on request:
///
///     RELOJ_E2E=1 swift test --filter ClaudeEndToEnd
///
/// Nothing global is touched: the hooks go into a project-level settings file in a temporary
/// folder, and the bridge listens on a free port.
@Suite(.enabled(if: ProcessInfo.processInfo.environment["RELOJ_E2E"] == "1"))
struct ClaudeEndToEndTests {
    private actor Log {
        var statuses: [SessionStatus] = []
        var summaries: [String] = []
        var answers: [Int] = []
        func see(_ s: SessionStatus) { if statuses.last != s { statuses.append(s) } }
        func asked(_ summary: String, answered status: Int) { summaries.append(summary); answers.append(status) }
    }

    @Test(.timeLimit(.minutes(5)))
    func aRealSessionAsksTheBridgeAndRunsTheAllowedCommand() async throws {
        let claude = try #require(ClaudeLocator.locate(), "claude is not installed")
        let b = try await TestBridge()
        defer { b.server.stop() }

        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("reloj-e2e-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir.appendingPathComponent(".claude"), withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        try HookInstaller.install(into: nil, port: Int(b.port)).write(to: dir.appendingPathComponent(".claude/settings.json"))

        // The "watch": long-polls with the token and allows whatever is asked.
        let log = Log()
        try await b.listen()
        let watch = Task {
            var seq = 0
            var answered = Set<String>()
            while !Task.isCancelled {
                guard let s = try? await b.send("GET", "/api/events?since=\(seq)&wait=5").state else { continue }
                seq = s.seq
                guard let session = s.sessions.first else { continue }
                await log.see(session.status)
                if let p = session.pending, !answered.contains(p.id) {
                    answered.insert(p.id)
                    let r = try? await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(p.id)","behavior":"allow"}"#.utf8))
                    await log.asked(p.summary, answered: r?.status ?? 0)
                }
            }
        }
        defer { watch.cancel() }

        let p = Process()
        p.executableURL = URL(fileURLWithPath: claude)
        p.arguments = ["-p", "Run this exact shell command with the Bash tool and then say done: touch e2e-file.txt",
                       "--output-format", "json"]
        p.currentDirectoryURL = dir
        p.standardInput = FileHandle.nullDevice
        let out = Pipe()
        p.standardOutput = out
        p.standardError = FileHandle.nullDevice
        try p.run()
        let output = try await Task.detached { out.fileHandleForReading.readDataToEndOfFile() }.value
        p.waitUntilExit()
        try await Task.sleep(for: .seconds(1))
        watch.cancel()

        let statuses = await log.statuses
        print("E2E exit status: \(p.terminationStatus)")
        print("E2E statuses seen by the API client: \(statuses.map(\.rawValue))")
        print("E2E permission summaries: \(await log.summaries), answers: \(await log.answers)")
        print("E2E claude output: \(String(decoding: output.prefix(1500), as: UTF8.self))")

        #expect(p.terminationStatus == 0)
        #expect(FileManager.default.fileExists(atPath: dir.appendingPathComponent("e2e-file.txt").path))
        #expect(await log.answers == [200])
        #expect(await log.summaries.first?.contains("touch e2e-file.txt") == true)
        // working -> waiting -> working -> idle, in that order (SessionEnd may add `ended` after).
        var expected: [SessionStatus] = [.working, .waiting, .working, .idle]
        for s in statuses where s == expected.first { expected.removeFirst() }
        #expect(expected.isEmpty, "saw \(statuses.map(\.rawValue))")
    }

    /// The real runner resumes a session the way `/api/prompt` does: `claude -p --resume <id> -- <text>`.
    @Test(.timeLimit(.minutes(5)))
    func theRunnerResumesASessionWithAPromptThatLooksLikeAnOption() async throws {
        let claude = try #require(ClaudeLocator.locate(), "claude is not installed")
        let b = try await TestBridge()
        defer { b.server.stop() }
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("reloj-e2e-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir.appendingPathComponent(".claude"), withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        try HookInstaller.install(into: nil, port: Int(b.port)).write(to: dir.appendingPathComponent(".claude/settings.json"))

        let first = Process()
        first.executableURL = URL(fileURLWithPath: claude)
        first.arguments = ["-p", "Reply with exactly: ping"]
        first.currentDirectoryURL = dir
        first.standardInput = FileHandle.nullDevice
        first.standardOutput = FileHandle.nullDevice
        first.standardError = FileHandle.nullDevice
        try first.run()
        await Task.detached { first.waitUntilExit() }.value
        let created = try await b.state()
        print("E2E resume, after the first run: \(created.sessions.map { "\($0.id) \($0.status.rawValue) \($0.lastMessage)" })")
        let id = try #require(created.sessions.first?.id)

        let (exits, done) = AsyncStream.makeStream(of: Void.self)
        let text = "--version is not what I want. Reply with exactly: pong"
        #expect(ClaudeProcessRunner().run(sessionID: id, text: text, cwd: dir.path) { done.yield(); done.finish() })
        for await _ in exits { break }
        try await Task.sleep(for: .seconds(1))
        let after = try await b.state()
        print("E2E resume, after the resumed run: \(after.sessions.map { "\($0.id) \($0.status.rawValue) \($0.lastMessage)" })")
        let session = try #require(after.sessions.first { $0.lastMessage.lowercased().contains("pong") })
        print("E2E resume kept the session id: \(session.id == id)")
    }
}
