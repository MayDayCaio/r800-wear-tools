import Foundation
import Testing
@testable import RelojCore

@Suite struct WatchServiceTests {
    /// A fake adb: the watch only answers after `adb connect`, like a freshly started adb
    /// server that has no TCP devices yet. Every call is appended to `log`.
    private func fakeAdb(reachable: Bool) throws -> (adb: AdbClient, log: URL, dir: URL) {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("reloj-test-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let script = dir.appendingPathComponent("adb")
        let body = """
        #!/bin/sh
        d="$(dirname "$0")"
        echo "$*" >> "$d/log"
        case "$1" in
          connect)
            if [ \(reachable ? 1 : 0) = 1 ]; then touch "$d/connected"; echo "connected to $2"; else echo "failed to connect to $2"; fi ;;
          -s)
            [ -f "$d/connected" ] || { echo "adb: device not found" >&2; exit 1; }
            case "$4" in "getprop ro.product.model") echo "Google Pixel Watch" ;; esac ;;
        esac
        """
        try body.write(to: script, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: script.path)
        return (AdbClient(path: script.path), dir.appendingPathComponent("log"), dir)
    }

    private func calls(_ log: URL) -> [String] {
        ((try? String(contentsOf: log, encoding: .utf8)) ?? "").split(separator: "\n").map(String.init)
    }

    // After a Mac restart the adb server knows no TCP device: the poll must connect by itself.
    @Test func pollReconnectsWhenTheWatchLooksOffline() async throws {
        let f = try fakeAdb(reachable: true)
        defer { try? FileManager.default.removeItem(at: f.dir) }
        let c = WatchConnection(serial: "10.0.0.7:5555", ip: "10.0.0.7")
        let s = await WatchService(adb: f.adb).statusReconnecting(of: c)
        #expect(s.online)
        #expect(calls(f.log).contains("connect 10.0.0.7:5555"))
    }

    // The background poll must never restart the adb server: that drops other devices and sessions.
    @Test func pollNeverRestartsTheAdbServer() async throws {
        let f = try fakeAdb(reachable: false)
        defer { try? FileManager.default.removeItem(at: f.dir) }
        let c = WatchConnection(serial: "10.0.0.7:5555", ip: "10.0.0.7")
        let s = await WatchService(adb: f.adb).statusReconnecting(of: c)
        #expect(!s.online)
        let log = calls(f.log)
        #expect(log.filter { $0.hasPrefix("connect ") }.count == 1)
        #expect(!log.contains { $0.contains("kill-server") || $0.contains("start-server") })
    }

    // An online watch is left alone: no extra adb connect on every poll.
    @Test func pollDoesNotConnectWhenAlreadyOnline() async throws {
        let f = try fakeAdb(reachable: true)
        defer { try? FileManager.default.removeItem(at: f.dir) }
        FileManager.default.createFile(atPath: f.dir.appendingPathComponent("connected").path, contents: nil)
        let c = WatchConnection(serial: "10.0.0.7:5555", ip: "10.0.0.7")
        let s = await WatchService(adb: f.adb).statusReconnecting(of: c)
        #expect(s.online)
        #expect(!calls(f.log).contains { $0.hasPrefix("connect ") })
    }
}
