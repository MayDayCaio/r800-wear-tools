import Foundation
import Testing
@testable import RelojCore

@Suite struct HookInstallerTests {
    private func json(_ d: Data) -> NSDictionary { try! JSONSerialization.jsonObject(with: d) as! NSDictionary }
    private func data(_ s: String) -> Data { Data(s.utf8) }

    static let expectedTimeouts = [
        "SessionStart": 5, "UserPromptSubmit": 5, "PreToolUse": 5, "PostToolUse": 5,
        "PermissionRequest": 75, "Notification": 5, "Stop": 5, "SessionEnd": 5,
    ]

    private func expectOurs(_ d: Data, sourceLocation: SourceLocation = #_sourceLocation) {
        let hooks = json(d)["hooks"] as! [String: [[String: Any]]]
        for (event, timeout) in Self.expectedTimeouts {
            let ours = (hooks[event] ?? []).flatMap { $0["hooks"] as! [[String: Any]] }
                .filter { $0["url"] as? String == "http://127.0.0.1:47800/hook" }
            #expect(ours.count == 1, "\(event)", sourceLocation: sourceLocation)
            #expect(ours.first?["type"] as? String == "http", sourceLocation: sourceLocation)
            #expect(ours.first?["timeout"] as? Int == timeout, "\(event)", sourceLocation: sourceLocation)
        }
    }

    static let existing = """
    {
      "model": "opus",
      "permissions": { "allow": ["Bash(npm test:*)"], "deny": [] },
      "hooks": {
        "PreToolUse": [
          { "matcher": "Bash", "hooks": [ { "type": "command", "command": "echo \\"pre\\" >> /tmp/x" } ] }
        ],
        "Stop": [
          { "hooks": [ { "type": "http", "url": "http://127.0.0.1:9999/other", "timeout": 3 } ] }
        ],
        "PostToolUse": [
          { "matcher": "Edit|Write", "hooks": [ { "type": "command", "command": "prettier --write" } ] }
        ]
      },
      "env": { "A": "1", "ratio": 0.1, "big": 12345678901234567890, "exp": 1e-7 },
      "zeta": null,
      "alpha": [true, false, "a/b", "tab\\there", "\\u00e9\\ud83d\\ude00"]
    }
    """

    @Test func missingAndEmptyFilesGetOnlyOurHooks() throws {
        for input in [nil, data(""), data("  \n"), data("{}")] as [Data?] {
            let out = try HookInstaller.install(into: input)
            expectOurs(out)
            #expect(json(out).allKeys as? [String] == ["hooks"])
            #expect((json(out)["hooks"] as! NSDictionary).count == 8)
            #expect(HookInstaller.status(of: out) == .installed)
        }
    }

    @Test func aFileWithoutHooksKeepsItsSettings() throws {
        let out = try HookInstaller.install(into: data("{\"model\":\"opus\",\"env\":{\"A\":\"1\"}}"))
        expectOurs(out)
        #expect(json(out)["model"] as? String == "opus")
        #expect(json(out)["env"] as? [String: String] == ["A": "1"])
    }

    @Test func existingHooksOnTheSameEventsAreKept() throws {
        let out = try HookInstaller.install(into: data(Self.existing))
        expectOurs(out)
        let before = json(data(Self.existing)), after = json(out)
        for key in ["model", "permissions", "env", "zeta", "alpha"] { #expect(before[key] as? NSObject == after[key] as? NSObject) }
        let hooks = after["hooks"] as! [String: [NSDictionary]]
        let old = before["hooks"] as! [String: [NSDictionary]]
        #expect(hooks["PreToolUse"]?.first == old["PreToolUse"]?.first)
        #expect(hooks["PreToolUse"]?.count == 2)
        #expect(hooks["Stop"]?.first == old["Stop"]?.first)
        #expect(hooks["Stop"]?.count == 2)
        #expect(hooks["PostToolUse"]?.first == old["PostToolUse"]?.first)
        #expect(hooks["PostToolUse"]?.count == 2)
    }

    @Test func installIsIdempotent() throws {
        for input in [nil, data(Self.existing)] as [Data?] {
            let once = try HookInstaller.install(into: input)
            let twice = try HookInstaller.install(into: once)
            #expect(once == twice)
        }
    }

    @Test func aStaleTimeoutOfOursIsRepairedInPlace() throws {
        let stale = data(#"{"hooks":{"PermissionRequest":[{"hooks":[{"type":"http","url":"http://127.0.0.1:47800/hook","timeout":5}]}]}}"#)
        #expect(HookInstaller.status(of: stale) == .partial)
        let out = try HookInstaller.install(into: stale)
        expectOurs(out)
    }

    @Test func uninstallAfterInstallReturnsTheOriginalStructure() throws {
        for original in ["{}", "{\"model\":\"opus\"}", Self.existing] {
            let installed = try HookInstaller.install(into: data(original))
            let removed = try HookInstaller.uninstall(from: installed)
            #expect(json(removed) == json(data(original)))
            #expect(HookInstaller.status(of: removed) == .notInstalled)
        }
    }

    @Test func uninstallRemovesOnlyOurEntryFromASharedGroup() throws {
        let shared = data(#"{"hooks":{"Stop":[{"hooks":[{"type":"command","command":"say done"},{"type":"http","url":"http://127.0.0.1:47800/hook","timeout":5}]}]}}"#)
        let out = try HookInstaller.uninstall(from: shared)
        #expect(json(out) == json(data(#"{"hooks":{"Stop":[{"hooks":[{"type":"command","command":"say done"}]}]}}"#)))
    }

    @Test func uninstallLeavesEmptyContainersItDidNotEmpty() throws {
        let odd = data(#"{"hooks":{"Stop":[],"PreToolUse":[{"matcher":"Bash","hooks":[]}]}}"#)
        #expect(json(try HookInstaller.uninstall(from: odd)) == json(odd))
        #expect(json(try HookInstaller.uninstall(from: nil)) == [:])
    }

    @Test func numbersStringsAndKeyOrderSurviveTheRoundTrip() throws {
        let out = String(decoding: try HookInstaller.install(into: data(Self.existing)), as: UTF8.self)
        #expect(out.contains("\"ratio\": 0.1,"))
        #expect(out.contains("\"big\": 12345678901234567890,"))
        #expect(out.contains("\"exp\": 1e-7"))
        #expect(out.contains("\"a/b\""))
        #expect(out.contains("\"tab\\there\""))
        #expect(out.contains("\"é😀\""))
        #expect(out.contains("echo \\\"pre\\\" >> /tmp/x"))
        let order = ["\"model\"", "\"permissions\"", "\"hooks\"", "\"env\"", "\"zeta\"", "\"alpha\""].map { out.range(of: $0)!.lowerBound }
        #expect(order == order.sorted())
        #expect(out.hasSuffix("}\n"))
    }

    @Test func statusDetection() throws {
        #expect(HookInstaller.status(of: nil) == .notInstalled)
        #expect(HookInstaller.status(of: data("")) == .notInstalled)
        #expect(HookInstaller.status(of: data(Self.existing)) == .notInstalled)
        #expect(HookInstaller.status(of: data("not json")) == .notInstalled)
        let installed = try HookInstaller.install(into: data(Self.existing))
        #expect(HookInstaller.status(of: installed) == .installed)
    }

    @Test func aBrokenFileIsNeverRewritten() {
        for bad in ["not json", "[1]", "{\"hooks\":[]}", "{\"hooks\":{\"Stop\":{}}}", "{\"a\":1,}", "{\"a\":1} trailing"] {
            #expect(throws: HookInstaller.Failure.self) { try HookInstaller.install(into: data(bad)) }
            #expect(throws: HookInstaller.Failure.self) { try HookInstaller.uninstall(from: data(bad)) }
        }
    }

    @Test func anotherPortGetsItsOwnEntries() throws {
        let out = try HookInstaller.install(into: nil, port: 51000)
        #expect(String(decoding: out, as: UTF8.self).contains("http://127.0.0.1:51000/hook"))
        #expect(HookInstaller.status(of: out, port: 51000) == .installed)
        #expect(HookInstaller.status(of: out) == .notInstalled)
    }

    // MARK: file writer

    private func tempDir() throws -> URL {
        let d = FileManager.default.temporaryDirectory.appendingPathComponent("reloj-hooks-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }

    private func file(_ dir: URL) -> HookSettingsFile {
        HookSettingsFile(url: dir.appendingPathComponent("settings.json"),
                         now: { Date(timeIntervalSince1970: 1_797_000_000) })
    }

    @Test func installBacksUpThenWritesAndUninstallRestoresTheMeaning() throws {
        let dir = try tempDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let url = dir.appendingPathComponent("settings.json")
        try data(Self.existing).write(to: url)
        try FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: url.path)
        let f = file(dir)
        #expect(f.status() == .notInstalled)

        let change = try f.install()
        #expect(change.changed)
        let backup = try #require(change.backup)
        #expect(backup.deletingLastPathComponent().path == dir.path)
        #expect(backup.lastPathComponent.hasPrefix("settings.json.reloj-backup-"))
        #expect(try Data(contentsOf: backup) == data(Self.existing))
        #expect(f.status() == .installed)
        expectOurs(try Data(contentsOf: url))
        let perms = try FileManager.default.attributesOfItem(atPath: url.path)[.posixPermissions] as? Int
        #expect(perms == 0o600)

        let again = try f.install()
        #expect(!again.changed)
        #expect(again.backup == nil)

        let removed = try f.uninstall()
        #expect(removed.changed)
        #expect(json(try Data(contentsOf: url)) == json(data(Self.existing)))
        #expect(removed.backup != nil && removed.backup != backup)
        let names = try FileManager.default.contentsOfDirectory(atPath: dir.path).sorted()
        #expect(names.count == 3)
        #expect(names.filter { $0.contains(".tmp") }.isEmpty)
    }

    @Test func aMissingFileIsCreatedWithoutBackupAndUninstallNeverCreatesOne() throws {
        let dir = try tempDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let f = HookSettingsFile(url: dir.appendingPathComponent("sub/settings.json"))
        let none = try f.uninstall()
        #expect(!none.changed)
        #expect(!FileManager.default.fileExists(atPath: dir.appendingPathComponent("sub").path))
        let change = try f.install()
        #expect(change.changed)
        #expect(change.backup == nil)
        #expect(f.status() == .installed)
    }

    @Test func aBrokenFileIsLeftUntouched() throws {
        let dir = try tempDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let url = dir.appendingPathComponent("settings.json")
        try data("{ broken").write(to: url)
        #expect(throws: HookInstaller.Failure.self) { try file(dir).install() }
        #expect(try Data(contentsOf: url) == data("{ broken"))
        #expect(try FileManager.default.contentsOfDirectory(atPath: dir.path) == ["settings.json"])
    }

    @Test func aSymlinkedSettingsFileStaysASymlink() throws {
        let dir = try tempDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let real = dir.appendingPathComponent("dotfiles-settings.json")
        try data("{\"model\":\"opus\"}").write(to: real)
        let link = dir.appendingPathComponent("settings.json")
        try FileManager.default.createSymbolicLink(at: link, withDestinationURL: real)
        _ = try file(dir).install()
        let type = try FileManager.default.attributesOfItem(atPath: link.path)[.type] as? FileAttributeType
        #expect(type == .typeSymbolicLink)
        expectOurs(try Data(contentsOf: real))
    }
}
