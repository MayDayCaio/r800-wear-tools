import Foundation
import Testing
@testable import RelojCore

@Suite struct TranscriptTests {
    private func lines(_ objects: [[String: Any]]) -> Data {
        Data(objects.map { String(data: try! JSONSerialization.data(withJSONObject: $0), encoding: .utf8)! }
            .joined(separator: "\n").utf8)
    }

    @Test func theOpeningFolderIsTheFirstCwdNotALaterOne() {
        let info = TranscriptInfo.parse(head: lines([
            ["type": "mode", "mode": "default"],
            ["type": "user", "cwd": "/Users/x/Projects/shop", "message": ["content": "Fix the login test"]],
            ["type": "user", "cwd": "/Users/x/Projects/shop/api", "message": ["content": "and the other one"]],
        ]))
        #expect(info.cwd == "/Users/x/Projects/shop")
    }

    @Test func theTitleIsTheFirstTypedPrompt() {
        let info = TranscriptInfo.parse(head: lines([
            ["type": "user", "isMeta": true, "message": ["content": "Caveat: generated"]],
            ["type": "user", "isCompactSummary": true, "message": ["content": "This session is being continued"]],
            ["type": "user", "message": ["content": "<command-name>/clear</command-name>"]],
            ["type": "user", "message": ["content": [["type": "tool_result", "content": "ok"]]]],
            ["type": "user", "message": ["content": "Fix the login test"]],
            ["type": "user", "message": ["content": "thanks"]],
        ]))
        #expect(info.title == "Fix the login test")
    }

    @Test func aNameGivenToTheSessionWinsAndTheNewestOneCounts() {
        let head = lines([
            ["type": "custom-title", "customTitle": "Old name"],
            ["type": "user", "message": ["content": "Fix the login test"]],
        ])
        let tail = Data("cut-off line\"}\n".utf8) + lines([["type": "custom-title", "customTitle": "New name"]])
        #expect(TranscriptInfo.parse(head: head).title == "Old name")
        #expect(TranscriptInfo.parse(head: head, tail: tail).title == "New name")
    }

    @Test func nothingUsefulGivesNothing() {
        #expect(TranscriptInfo.parse(head: Data("not json\n{\"type\":\"mode\"}".utf8)) == TranscriptInfo())
    }

    @Test func onlyJsonlFilesUnderTheRootAreRead() throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("reloj-transcript-\(UUID().uuidString)")
        let root = dir.appendingPathComponent("claude")
        try FileManager.default.createDirectory(at: root.appendingPathComponent("projects"), withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let body = lines([["type": "user", "cwd": "/w/shop", "message": ["content": "Hello"]]])
        let inside = root.appendingPathComponent("projects/a.jsonl")
        let wrongType = root.appendingPathComponent("projects/a.json")
        let outside = dir.appendingPathComponent("b.jsonl")
        for f in [inside, wrongType, outside] { try body.write(to: f) }

        #expect(TranscriptInfo.read(path: inside.path, root: root) == TranscriptInfo(cwd: "/w/shop", title: "Hello"))
        #expect(TranscriptInfo.read(path: wrongType.path, root: root) == nil)
        #expect(TranscriptInfo.read(path: outside.path, root: root) == nil)
        #expect(TranscriptInfo.read(path: root.path + "/projects/../../b.jsonl", root: root) == nil)
        #expect(TranscriptInfo.read(path: root.path + "/projects/missing.jsonl", root: root) == nil)
    }

    @Test func theStoreTakesProjectAndTitleFromTheTranscript() {
        var store = BridgeStore(now: { Date(timeIntervalSince1970: 1000) })
        var e = HookEvent(name: "UserPromptSubmit", sessionID: "s1", cwd: "/w/shop/api", prompt: "ya lo pulsé")
        e.transcript = TranscriptInfo(cwd: "/w/shop", title: "Sistema para el reloj\nsecond line")
        _ = store.handle(e)
        let s = store.state().sessions[0]
        #expect(s.project == "shop")
        #expect(s.title == "Sistema para el reloj")
    }

    @Test func withoutATranscriptTheStoreBehavesAsBefore() {
        var store = BridgeStore(now: { Date(timeIntervalSince1970: 1000) })
        _ = store.handle(HookEvent(name: "UserPromptSubmit", sessionID: "s1", cwd: "/w/shop", prompt: "Fix it"))
        let s = store.state().sessions[0]
        #expect(s.project == "shop")
        #expect(s.title == "Fix it")
    }

    @Test func aRenamedSessionChangesItsTitle() {
        var store = BridgeStore(now: { Date(timeIntervalSince1970: 1000) })
        var e = HookEvent(name: "UserPromptSubmit", sessionID: "s1", cwd: "/w/shop", prompt: "Fix it")
        _ = store.handle(e)
        e.name = "PreToolUse"
        e.transcript = TranscriptInfo(cwd: "/w/shop", title: "Login fix")
        _ = store.handle(e)
        #expect(store.state().sessions[0].title == "Login fix")
    }
}
