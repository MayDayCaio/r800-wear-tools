import Foundation
import Network
import Testing
@testable import RelojCore

@Suite struct BridgeSupportTests {
    private func tempDir() -> URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("reloj-bridge-\(UUID().uuidString)")
    }

    // MARK: config

    @Test func firstStartCreatesThePrivateConfig() throws {
        let dir = tempDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let c = try BridgeConfig.loadOrCreate(in: dir)
        #expect(c.port == 47800)
        #expect(c.token.count == 64)
        #expect(c.token.allSatisfy { "0123456789abcdef".contains($0) })
        let url = dir.appendingPathComponent("bridge.json")
        let o = try JSONSerialization.jsonObject(with: Data(contentsOf: url)) as! [String: Any]
        #expect(o["token"] as? String == c.token)
        #expect(o["port"] as? Int == 47800)
        #expect(o.count == 2)
        #expect(try FileManager.default.attributesOfItem(atPath: url.path)[.posixPermissions] as? Int == 0o600)
    }

    @Test func theTokenSurvivesRestartsAndDiffersBetweenInstalls() throws {
        let a = tempDir(), b = tempDir()
        defer { try? FileManager.default.removeItem(at: a); try? FileManager.default.removeItem(at: b) }
        let first = try BridgeConfig.loadOrCreate(in: a)
        #expect(try BridgeConfig.loadOrCreate(in: a) == first)
        #expect(try BridgeConfig.loadOrCreate(in: b).token != first.token)
    }

    @Test func aLooseOrBrokenConfigIsRepaired() throws {
        let dir = tempDir()
        defer { try? FileManager.default.removeItem(at: dir) }
        let first = try BridgeConfig.loadOrCreate(in: dir)
        let url = dir.appendingPathComponent("bridge.json")
        try FileManager.default.setAttributes([.posixPermissions: 0o644], ofItemAtPath: url.path)
        #expect(try BridgeConfig.loadOrCreate(in: dir) == first)
        #expect(try FileManager.default.attributesOfItem(atPath: url.path)[.posixPermissions] as? Int == 0o600)
        try Data("{\"token\":\"short\",\"port\":47800}".utf8).write(to: url)
        let fresh = try BridgeConfig.loadOrCreate(in: dir)
        #expect(fresh.token.count == 64)
        #expect(fresh.token != first.token)
    }

    // MARK: claude

    @Test func claudeIsLookedUpOnPathThenInTheUsualPlaces() {
        let home = "/Users/me"
        func locate(_ existing: Set<String>, path: String? = "/usr/bin:/custom/bin") -> String? {
            ClaudeLocator.locate(path: path, home: home) { existing.contains($0) }
        }
        #expect(locate([]) == nil)
        #expect(locate(["/custom/bin/claude", "/opt/homebrew/bin/claude"]) == "/custom/bin/claude")
        #expect(locate(["/opt/homebrew/bin/claude", "/usr/local/bin/claude"]) == "/opt/homebrew/bin/claude")
        #expect(locate(["/usr/local/bin/claude", "/Users/me/.local/bin/claude"]) == "/usr/local/bin/claude")
        #expect(locate(["/Users/me/.local/bin/claude", "/Users/me/.claude/local/claude"]) == "/Users/me/.local/bin/claude")
        #expect(locate(["/Users/me/.claude/local/claude"], path: nil) == "/Users/me/.claude/local/claude")
    }

    @Test func thePromptIsOneArgumentAfterTheOptions() {
        let text = "arregla esto; rm -rf / && echo 'x' \"y\" $(id)\n--dangerously-skip-permissions"
        #expect(ClaudePrompt.arguments(sessionID: "a9882b48-1111", text: text)
            == ["-p", "--resume", "a9882b48-1111", "--", text])
        #expect(ClaudePrompt.arguments(sessionID: "id", text: "--help") == ["-p", "--resume", "id", "--", "--help"])
    }

    // MARK: loopback

    @Test func onlyLoopbackPeersAreLocal() {
        func ep(_ host: NWEndpoint.Host) -> NWEndpoint { .hostPort(host: host, port: 50000) }
        #expect(BridgeAuth.isLoopback(ep(.ipv4(IPv4Address("127.0.0.1")!))))
        #expect(BridgeAuth.isLoopback(ep(.ipv4(IPv4Address("127.9.9.9")!))))
        #expect(BridgeAuth.isLoopback(ep(.ipv6(IPv6Address("::1")!))))
        #expect(BridgeAuth.isLoopback(ep(.ipv6(IPv6Address("::ffff:127.0.0.1")!))))
        #expect(!BridgeAuth.isLoopback(ep(.ipv4(IPv4Address("192.168.1.20")!))))
        #expect(!BridgeAuth.isLoopback(ep(.ipv4(IPv4Address("100.64.0.3")!))))
        #expect(!BridgeAuth.isLoopback(ep(.ipv6(IPv6Address("::ffff:192.168.1.20")!))))
        #expect(!BridgeAuth.isLoopback(ep(.ipv6(IPv6Address("fe80::1")!))))
        #expect(!BridgeAuth.isLoopback(ep(.name("localhost", nil))))
        #expect(!BridgeAuth.isLoopback(nil))
    }

    // MARK: watch provisioning

    static let token = String(repeating: "0123456789abcdef", count: 4)

    @Test func hostsPutTailscaleFirstThenTheLan() {
        #expect(BridgeProvisioning.hosts(tailscale: "100.101.102.103", local: ["192.168.1.20", "100.101.102.103", "10.0.0.5"])
            == ["100.101.102.103", "192.168.1.20", "10.0.0.5"])
        // Without the CLI the Tailscale range still goes first.
        #expect(BridgeProvisioning.hosts(tailscale: nil, local: ["192.168.1.20", "100.64.0.9"]) == ["100.64.0.9", "192.168.1.20"])
        #expect(BridgeProvisioning.hosts(tailscale: nil, local: ["192.168.1.20", "192.168.1.20", "bad"]) == ["192.168.1.20"])
        #expect(BridgeProvisioning.hosts(tailscale: "nope", local: []) == [])
        #expect(BridgeProvisioning.hosts(tailscale: nil, local: (1...20).map { "10.0.0.\($0)" }).count == 6)
    }

    @Test func theProvisioningScriptWritesTheExactFile() throws {
        let c = try #require(RootShell.bridgeCommand(hosts: ["100.101.102.103", "192.168.1.20"], port: 47800, token: Self.token))
        #expect(c == "mkdir -p /data/misc/reloj; chmod 700 /data/misc/reloj; ( flock -x 9 2>/dev/null; "
            + "umask 077; printf %s "
            + "\"{\\\"hosts\\\":[\\\"100.101.102.103\\\",\\\"192.168.1.20\\\"],\\\"port\\\":47800,\\\"token\\\":\\\"\(Self.token)\\\"}\""
            + " > /data/misc/reloj/bridge.json.n && chown root:root /data/misc/reloj/bridge.json.n"
            + " && chmod 600 /data/misc/reloj/bridge.json.n && mv /data/misc/reloj/bridge.json.n /data/misc/reloj/bridge.json"
            + " ) 9>/data/misc/reloj/.lk")
        #expect(!c.contains("\n"))
        #expect(!c.contains("'"))
        #expect(c.count < 1000)
    }

    // What a POSIX shell makes of the quoted text is the JSON of the protocol.
    @Test func theQuotedTextIsTheProtocolJSONOnceAShellReadsIt() async throws {
        let c = try #require(RootShell.bridgeCommand(hosts: ["100.101.102.103", "192.168.1.20"], port: 47800, token: Self.token))
        let start = try #require(c.range(of: "printf %s "))
        let end = try #require(c.range(of: " > /data/misc/reloj/bridge.json.n"))
        let printf = String(c[start.lowerBound..<end.lowerBound])
        let r = await AdbClient.runProcess("/bin/sh", ["-c", printf], timeout: 10)
        #expect(r.text == "{\"hosts\":[\"100.101.102.103\",\"192.168.1.20\"],\"port\":47800,\"token\":\"\(Self.token)\"}")
    }

    @Test func everyInterpolatedValueIsValidated() {
        let ok = ["10.0.0.1"]
        #expect(RootShell.bridgeCommand(hosts: ok, port: 47800, token: Self.token) != nil)
        #expect(RootShell.bridgeCommand(hosts: [], port: 47800, token: Self.token) == nil)
        #expect(RootShell.bridgeCommand(hosts: ["10.0.0.1; reboot"], port: 47800, token: Self.token) == nil)
        #expect(RootShell.bridgeCommand(hosts: ["10.0.0.1", "$(id)"], port: 47800, token: Self.token) == nil)
        #expect(RootShell.bridgeCommand(hosts: (1...7).map { "10.0.0.\($0)" }, port: 47800, token: Self.token) == nil)
        #expect(RootShell.bridgeCommand(hosts: ok, port: 0, token: Self.token) == nil)
        #expect(RootShell.bridgeCommand(hosts: ok, port: 70000, token: Self.token) == nil)
        #expect(RootShell.bridgeCommand(hosts: ok, port: 47800, token: "abc") == nil)
        #expect(RootShell.bridgeCommand(hosts: ok, port: 47800, token: String(repeating: "g", count: 64)) == nil)
        #expect(RootShell.bridgeCommand(hosts: ok, port: 47800, token: String(repeating: "A", count: 64)) == nil)
        #expect(RootShell.bridgeCommand(hosts: ok, port: 47800, token: String(repeating: "a", count: 63) + "\"") == nil)
    }
}
