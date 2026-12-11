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

    /// A fake adb that records its arguments and its standard input, and answers like a root
    /// shell that ran the command with exit code `exit`.
    private func recordingAdb(exit: Int = 0) throws -> (adb: AdbClient, dir: URL) {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("reloj-test-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let script = dir.appendingPathComponent("adb")
        let body = """
        #!/bin/sh
        d="$(dirname "$0")"
        printf '%s\\n' "$*" >> "$d/args"
        cat >> "$d/stdin"
        echo __BEGIN__
        echo __END__\(exit)
        """
        try body.write(to: script, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: script.path)
        return (AdbClient(path: script.path), dir)
    }

    private func read(_ dir: URL, _ name: String) -> String {
        (try? String(contentsOf: dir.appendingPathComponent(name), encoding: .utf8)) ?? ""
    }

    static let token = String(repeating: "0123456789abcdef", count: 4)

    // Arguments of a process can be read by any user of the Mac with `ps`. The token goes to
    // adb through its standard input instead, and `adb shell` gets no command at all.
    @Test func provisioningNeverPutsTheTokenOnAdbsCommandLine() async throws {
        let f = try recordingAdb()
        defer { try? FileManager.default.removeItem(at: f.dir) }
        let c = WatchConnection(serial: "10.0.0.7:5555", ip: "10.0.0.7")
        let ok = await WatchService(adb: f.adb).provisionBridge(c, hosts: ["100.64.0.2", "192.168.1.20"], port: 47800, token: Self.token)
        #expect(ok)
        #expect(read(f.dir, "args") == "-s 10.0.0.7:5555 shell\n")
        let stdin = read(f.dir, "stdin")
        let command = try #require(RootShell.bridgeCommand(hosts: ["100.64.0.2", "192.168.1.20"], port: 47800, token: Self.token))
        #expect(stdin == RootShell.adbShellArgument(for: command) + "\nexit\n")
        #expect(stdin.contains(Self.token))
        #expect(stdin.contains("toybox nc -w 12 127.0.0.1 23 < $f & p=$!"))
    }

    @Test func provisioningReportsARefusalOrASilentShell() async throws {
        let refused = try recordingAdb(exit: 1)
        defer { try? FileManager.default.removeItem(at: refused.dir) }
        let c = WatchConnection(serial: "10.0.0.7:5555", ip: "10.0.0.7")
        #expect(await WatchService(adb: refused.adb).provisionBridge(c, hosts: ["10.0.0.1"], port: 47800, token: Self.token) == false)
        // Invalid values never reach adb.
        #expect(await WatchService(adb: refused.adb).provisionBridge(c, hosts: ["10.0.0.1"], port: 47800, token: "abc") == false)
        #expect(read(refused.dir, "args").split(separator: "\n").count == 1)
        let missing = AdbClient(path: refused.dir.appendingPathComponent("no-adb").path)
        #expect(await WatchService(adb: missing).provisionBridge(c, hosts: ["10.0.0.1"], port: 47800, token: Self.token) == false)
    }

    // Commands without a secret keep going as an argument, as before.
    @Test func otherRootCommandsStillGoAsAnArgument() async throws {
        let f = try recordingAdb()
        defer { try? FileManager.default.removeItem(at: f.dir) }
        let r = await f.adb.root("10.0.0.7:5555", RootShell.checkCommand)
        #expect(r == RootResult(output: "", exitCode: 0))
        #expect(read(f.dir, "args") == "-s 10.0.0.7:5555 shell \(RootShell.adbShellArgument(for: RootShell.checkCommand))\n")
        #expect(read(f.dir, "stdin").isEmpty)
    }

    // A process that exits without reading its input must not take the app down with SIGPIPE.
    @Test func aProcessThatDoesNotReadItsInputIsHarmless() async {
        let big = Data(repeating: 0x61, count: 4 << 20)
        let r = await AdbClient.runProcess("/usr/bin/true", [], stdin: big, timeout: 10)
        #expect(r.status == 0)
        let echoed = await AdbClient.runProcess("/bin/cat", [], stdin: Data("hola".utf8), timeout: 10)
        #expect(echoed.text == "hola")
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
