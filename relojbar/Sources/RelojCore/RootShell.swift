import Foundation

public struct RootResult: Equatable, Sendable {
    public let output: String
    public let exitCode: Int
    public init(output: String, exitCode: Int) { self.output = output; self.exitCode = exitCode }
}

/// Builds and parses root commands sent through the watch's local telnetd.
public enum RootShell {
    // Same scripts as the watch app (rootctl LockScript): the state lives on the watch,
    // in a root-only folder, so both apps and the watch's boot worker share it.
    // Port 23 is dropped on every interface but loopback (Wi-Fi and the Tailscale tun),
    // except from the IPv4 addresses in DIR/trusted. One line each: they are typed into telnet.
    // No single quotes: adbShellScript wraps the line in them. lockCommand and unlockCommand
    // must stay the same text as the watch app's LOCK and UNLOCK; the tests of both apps pin it.
    public static let dir = "/data/misc/reloj"
    static let rule = "INPUT ! -i lo -p tcp --dport 23 -j DROP"
    /// Rule of older versions, which only covered Wi-Fi. Removed on unlock.
    static let legacyRule = "INPUT -i wlan0 -p tcp --dport 23 -j DROP"
    static let clearAccept =
        "$t -w -S INPUT | grep -e \"--dport 23 -j ACCEPT\" | sed \"s/^-A /-D /\" | while read -r r; do $t -w $r; done"
    public static let checkCommand = "iptables -w -C \(rule) 2>/dev/null && ip6tables -w -C \(rule) 2>/dev/null"

    /// Runs `body` alone: both apps, the watch's tile and its boot worker type scripts into the
    /// same watch, and each script is several steps. The lock is held on fd 9 until the subshell
    /// ends, and the subshell keeps the exit code of the last command of `body`.
    /// Without `flock` the body still runs, unserialised as before. Never nest two guards:
    /// the inner one would wait for the outer one forever.
    static func guarded(_ body: String) -> String {
        "mkdir -p \(dir); chmod 700 \(dir); ( flock -x 9 2>/dev/null; \(body) ) 9>\(dir)/.lk"
    }

    /// Puts the rules in place. Exceptions are inserted last so they sit above the DROP rule.
    static let applyRules =
        "for t in iptables ip6tables; do \(clearAccept); $t -w -C \(rule) 2>/dev/null || $t -w -I \(rule); done; "
        + "for ip in $(cat \(dir)/trusted 2>/dev/null); do iptables -w -I INPUT -s $ip -p tcp --dport 23 -j ACCEPT; done; "
        + checkCommand
    public static let lockCommand = guarded("echo 1 > \(dir)/locked; " + applyRules)
    public static let unlockCommand = guarded(
        "echo 0 > \(dir)/locked; "
        + "for t in iptables ip6tables; do \(clearAccept); "
        + "while $t -w -D \(rule) 2>/dev/null; do :; done; while $t -w -D \(legacyRule) 2>/dev/null; do :; done; done; true")
    public static let trustedCommand = "cat \(dir)/trusted 2>/dev/null"

    /// Adds or removes one IPv4 address from the exceptions and re-applies the lock if it is on.
    /// The edit and the re-apply share one guard, so a lock or unlock cannot run in between.
    /// nil for anything that is not a plain dotted IPv4 address (the value goes into a shell line).
    public static func trustCommand(ip: String, trusted: Bool) -> String? {
        guard isIPv4(ip) else { return nil }
        let f = "\(dir)/trusted"
        let edit = trusted
            ? "grep -qx \(ip) \(f) 2>/dev/null || echo \(ip) >> \(f)"
            : "grep -vx \(ip) \(f) > \(f).n 2>/dev/null; mv \(f).n \(f)"
        return guarded("\(edit); chmod 600 \(f); "
            + "if [ \"$(cat \(dir)/locked 2>/dev/null)\" = 1 ]; then \(applyRules); fi; true")
    }

    /// Carries the token: send it with `adbShellInput`, never as an argument.
    /// Writes the bridge's address list and token to `DIR/bridge.json` (root, 0600), where the
    /// watch app reads it through its local root shell. The file appears whole or not at all.
    /// nil unless every value is exactly what it should be: they all go into a shell line.
    public static func bridgeCommand(hosts: [String], port: Int, token: String) -> String? {
        guard (1...BridgeProvisioning.maxHosts).contains(hosts.count), hosts.allSatisfy(isIPv4),
              (1...65535).contains(port), BridgeConfig.isToken(token) else { return nil }
        // Only digits, dots and a-f go between the quotes, so escaping the quotes is all the shell needs.
        let json = "{\"hosts\":[" + hosts.map { "\"\($0)\"" }.joined(separator: ",") + "],\"port\":\(port),\"token\":\"\(token)\"}"
        let f = "\(dir)/bridge.json"
        return guarded("umask 077; printf %s \"\(json.replacingOccurrences(of: "\"", with: "\\\""))\" > \(f).n"
            + " && chown root:root \(f).n && chmod 600 \(f).n && mv \(f).n \(f)")
    }

    static func isIPv4(_ s: String) -> Bool {
        let parts = s.split(separator: ".", omittingEmptySubsequences: false)
        return parts.count == 4 && parts.allSatisfy { p in
            !p.isEmpty && p.count <= 3 && p.allSatisfy(\.isASCII) && p.allSatisfy(\.isNumber) && Int(p)! <= 255
        }
    }

    /// Command line typed into telnetd. Markers are split with `""` so the echoed input never matches.
    public static func payload(for command: String) -> String {
        "echo __B\"\"EGIN__; \(command); echo __E\"\"ND__$?"
    }

    /// Where the watch's unprivileged shell may make a fifo.
    static let fifoDir = "/data/local/tmp"

    /// One line for the watch's unprivileged shell that pipes the payload into telnetd.
    /// telnetd drops the session if nc sees EOF on stdin before the shell answers, so stdin
    /// stays open through a fifo until nc exits (telnetd closes after `exit`).
    static func adbShellScript(for command: String, fifoDir: String = fifoDir) -> String {
        let quoted = payload(for: command).replacingOccurrences(of: "'", with: "'\\''")
        return "f=\(fifoDir)/.reloj.$$; rm -f $f; mkfifo $f; "
            + "toybox nc -w 12 127.0.0.1 23 < $f & p=$!; "
            + "{ printf '%s\\nexit\\n' '\(quoted)'; while kill -0 $p 2>/dev/null; do sleep 0.2; done; } > $f; "
            + "rm -f $f"
    }

    /// Single argument for `adb shell`. Arguments show in `ps` on this Mac, so a command that
    /// carries a secret goes through `adbShellInput` instead.
    public static func adbShellArgument(for command: String) -> String {
        adbShellScript(for: command)
    }

    /// The same script as standard input for `adb shell` run with no command: the watch's shell
    /// reads it line by line, and nothing of it is on a command line of this Mac. The closing
    /// `exit` ends the shell even if the end of input does not reach the watch.
    public static func adbShellInput(for command: String) -> Data {
        Data((adbShellScript(for: command) + "\nexit\n").utf8)
    }

    public static func parse(_ data: Data) -> RootResult? {
        // Strip telnet IAC sequences (0xFF cmd opt).
        var clean = [UInt8]()
        clean.reserveCapacity(data.count)
        let bytes = [UInt8](data)
        var i = 0
        while i < bytes.count {
            if bytes[i] == 0xFF { i += 3; continue }
            clean.append(bytes[i]); i += 1
        }
        let text = String(decoding: clean, as: UTF8.self).replacingOccurrences(of: "\r", with: "")
        guard let begin = text.range(of: "__BEGIN__") else { return nil }
        let rest = text[begin.upperBound...]
        guard let regex = try? NSRegularExpression(pattern: "__END__(\\d+)"),
              let m = regex.firstMatch(in: String(rest), range: NSRange(rest.startIndex..., in: rest)),
              let whole = Range(m.range, in: rest),
              let codeRange = Range(m.range(at: 1), in: rest),
              let code = Int(rest[codeRange]) else { return nil }
        let out = rest[..<whole.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines)
        return RootResult(output: out, exitCode: code)
    }
}
