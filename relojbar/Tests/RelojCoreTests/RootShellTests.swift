import Foundation
import Testing
@testable import RelojCore

@Suite struct RootShellTests {
    @Test func payloadUsesSplitMarkers() {
        let p = RootShell.payload(for: "id")
        #expect(p == "echo __B\"\"EGIN__; id; echo __E\"\"ND__$?")
        #expect(!p.contains("__BEGIN__"))
        #expect(!p.contains("__END__"))
    }

    @Test func adbShellArgumentQuotesSingleQuotes() {
        let a = RootShell.adbShellArgument(for: "echo 'hi'")
        #expect(a.contains("printf '%s\\nexit\\n' '"))
        #expect(a.contains("'\\''hi'\\''"))
    }

    // telnetd drops the session if nc sees EOF on stdin before the shell answers,
    // so the input side must stay open until nc exits (fifo + wait on nc's pid).
    @Test func adbShellArgumentKeepsStdinOpenUntilNcExits() {
        let a = RootShell.adbShellArgument(for: "id")
        #expect(a.contains("mkfifo"))
        #expect(a.contains("toybox nc -w 12 127.0.0.1 23 < $f & p=$!"))
        #expect(a.contains("while kill -0 $p 2>/dev/null; do sleep 0.2; done"))
        #expect(a.hasSuffix("rm -f $f"))
    }

    // A command with a secret is fed to `adb shell` on its standard input: the same script,
    // one line, then `exit` so the watch's shell ends even if the end of input is not passed on.
    @Test func adbShellInputIsTheSameScriptAsOneLineThenExit() {
        let input = String(decoding: RootShell.adbShellInput(for: "echo 'hi'"), as: UTF8.self)
        #expect(input == RootShell.adbShellArgument(for: "echo 'hi'") + "\nexit\n")
        #expect(input.components(separatedBy: "\n").count == 3)
        #expect(RootShell.adbShellArgument(for: "id").hasPrefix("f=/data/local/tmp/.reloj.$$; "))
    }

    // The script really works when a shell reads it from standard input: a stand-in for the
    // watch's `toybox nc` plays telnetd (a shell that runs what it is sent), with the fifo in a
    // temporary folder. Nothing of the command is on the shell's command line.
    @Test func theScriptRunsWhenAShellReadsItFromStandardInput() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent("reloj-fifo-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let toybox = dir.appendingPathComponent("toybox")
        try "#!/bin/sh\n[ \"$1\" = nc ] || exit 64\nexec /bin/sh\n".write(to: toybox, atomically: true, encoding: .utf8)
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: toybox.path)

        let secret = "secreto-\(UUID().uuidString)"
        let script = RootShell.adbShellScript(for: "printf %s \"\(secret)\"; false", fifoDir: dir.path) + "\nexit\n"
        let r = await AdbClient.runProcess("/usr/bin/env", ["PATH=\(dir.path):/usr/bin:/bin", "/bin/sh"],
                                           stdin: Data(script.utf8), timeout: 20)
        #expect(!r.timedOut)
        #expect(RootShell.parse(r.stdout) == RootResult(output: secret, exitCode: 1))
        // The fifo is gone afterwards.
        #expect(try FileManager.default.contentsOfDirectory(atPath: dir.path) == ["toybox"])
    }

    @Test func parseIgnoresEchoedInputAndIac() {
        var raw = Data([0xFF, 0xFD, 0x01, 0xFF, 0xFB, 0x03])
        let text = "# echo __B\"\"EGIN__; id; echo __E\"\"ND__$?\r\n__BEGIN__\r\nuid=0(root)\r\n__END__0\r\n# exit\r\n"
        raw.append(Data(text.utf8))
        let r = RootShell.parse(raw)
        #expect(r == RootResult(output: "uid=0(root)", exitCode: 0))
    }

    @Test func parseExitCode() {
        let raw = Data("__BEGIN__\r\n__END__1\r\n".utf8)
        #expect(RootShell.parse(raw) == RootResult(output: "", exitCode: 1))
    }

    @Test func parseMissingMarkersIsNil() {
        #expect(RootShell.parse(Data("connection refused".utf8)) == nil)
        #expect(RootShell.parse(Data("__BEGIN__\r\npartial".utf8)) == nil)
    }

    // Same scripts as the watch app: DROP on every interface but loopback, state on the watch,
    // trusted IPv4 exceptions inserted after the DROP so they sit above it.
    @Test func lockScripts() {
        let r = "INPUT ! -i lo -p tcp --dport 23 -j DROP"
        #expect(RootShell.checkCommand == "iptables -w -C \(r) 2>/dev/null && ip6tables -w -C \(r) 2>/dev/null")
        #expect(RootShell.lockCommand.contains("echo 1 > /data/misc/reloj/locked"))
        #expect(RootShell.lockCommand.contains("$t -w -C \(r) 2>/dev/null || $t -w -I \(r)"))
        let drop = RootShell.lockCommand.range(of: "-I \(r)")!.lowerBound
        let accept = RootShell.lockCommand.range(of: "-s $ip -p tcp --dport 23 -j ACCEPT")!.lowerBound
        #expect(drop < accept)
        #expect(RootShell.unlockCommand.contains("echo 0 > /data/misc/reloj/locked"))
        #expect(RootShell.unlockCommand.contains("while $t -w -D INPUT -i wlan0 -p tcp --dport 23 -j DROP"))
        for s in [RootShell.lockCommand, RootShell.unlockCommand] {
            #expect(!s.contains("\n"))
            #expect(!s.contains("'"))
        }
    }

    // The IP goes into a shell line, so only plain dotted IPv4 is accepted.
    @Test func trustCommandValidatesIPv4() {
        #expect(RootShell.trustCommand(ip: "100.64.0.10", trusted: true)?.contains("echo 100.64.0.10 >> /data/misc/reloj/trusted") == true)
        #expect(RootShell.trustCommand(ip: "100.64.0.10", trusted: false)?.contains("grep -vx 100.64.0.10") == true)
        for bad in ["", "1.2.3", "1.2.3.4; reboot", "256.1.1.1", "1.2.3.4.5", "a.b.c.d", "fd7a::1"] {
            #expect(RootShell.trustCommand(ip: bad, trusted: true) == nil)
        }
    }

    // Re-applies the lock only when the stored choice is "locked".
    @Test func trustCommandReappliesLockWhenLocked() {
        let c = RootShell.trustCommand(ip: "10.0.0.1", trusted: true)!
        #expect(c.contains("if [ \"$(cat /data/misc/reloj/locked 2>/dev/null)\" = 1 ]; then \(RootShell.applyRules); fi; true"))
    }

    // Both apps type these into the same watch, so every script that changes the rules runs
    // under one lock file. The exact text is pinned here and in the watch app's tests
    // (NetworkLockRuleTest.lockAndUnlockAreSerialisedAndMatchTheMacApp): the two must stay identical.
    @Test func lockScriptsMatchTheWatchApp() {
        let r = "INPUT ! -i lo -p tcp --dport 23 -j DROP"
        let clear = "$t -w -S INPUT | grep -e \"--dport 23 -j ACCEPT\" | sed \"s/^-A /-D /\" | while read -r r; do $t -w $r; done"
        #expect(RootShell.lockCommand ==
            "mkdir -p /data/misc/reloj; chmod 700 /data/misc/reloj; ( flock -x 9 2>/dev/null; "
            + "echo 1 > /data/misc/reloj/locked; "
            + "for t in iptables ip6tables; do \(clear); "
            + "$t -w -C \(r) 2>/dev/null || $t -w -I \(r); done; "
            + "for ip in $(cat /data/misc/reloj/trusted 2>/dev/null); do "
            + "iptables -w -I INPUT -s $ip -p tcp --dport 23 -j ACCEPT; done; "
            + "iptables -w -C \(r) 2>/dev/null && ip6tables -w -C \(r) 2>/dev/null"
            + " ) 9>/data/misc/reloj/.lk")
        #expect(RootShell.unlockCommand ==
            "mkdir -p /data/misc/reloj; chmod 700 /data/misc/reloj; ( flock -x 9 2>/dev/null; "
            + "echo 0 > /data/misc/reloj/locked; "
            + "for t in iptables ip6tables; do \(clear); "
            + "while $t -w -D \(r) 2>/dev/null; do :; done; "
            + "while $t -w -D INPUT -i wlan0 -p tcp --dport 23 -j DROP 2>/dev/null; do :; done; done; true"
            + " ) 9>/data/misc/reloj/.lk")
    }

    // Editing the exceptions and re-applying the rules is one critical section. The guard is
    // taken once: a second one inside it would wait for the first forever.
    @Test func trustCommandTakesTheLockOnce() {
        for trusted in [true, false] {
            let c = RootShell.trustCommand(ip: "10.0.0.1", trusted: trusted)!
            #expect(c.hasPrefix("mkdir -p /data/misc/reloj; chmod 700 /data/misc/reloj; ( flock -x 9 2>/dev/null; "))
            #expect(c.hasSuffix(" ) 9>/data/misc/reloj/.lk"))
            #expect(c.components(separatedBy: "flock").count == 2)
            #expect(c.components(separatedBy: "9>").count == 2)
            #expect(!c.contains("\n"))
            #expect(!c.contains("'"))
        }
    }

    @Test func subnetHostsExcludeSelf() {
        let hosts = NetworkScan.hosts(inSubnetOf: "192.168.1.10")
        #expect(hosts.count == 253)
        #expect(!hosts.contains("192.168.1.10"))
        #expect(hosts.first == "192.168.1.1")
        #expect(hosts.last == "192.168.1.254")
        #expect(NetworkScan.hosts(inSubnetOf: "bad").isEmpty)
    }
}
