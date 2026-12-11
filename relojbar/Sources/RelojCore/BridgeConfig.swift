import Foundation

/// The bridge's token and port, kept in `~/Library/Application Support/Reloj/bridge.json` (0600).
/// The token is a shared secret: it keys the signature of every API request and is never sent.
public struct BridgeConfig: Codable, Equatable, Sendable {
    public static let defaultPort = 47800

    public let token: String
    public let port: Int

    public static var defaultDirectory: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Reloj")
    }

    /// 32 random bytes in hex, from the system's secure generator.
    static func newToken() -> String {
        var g = SystemRandomNumberGenerator()
        return (0..<32).map { _ in String(format: "%02x", UInt8.random(in: .min ... .max, using: &g)) }.joined()
    }

    static func isToken(_ s: String) -> Bool {
        s.utf8.count == 64 && s.utf8.allSatisfy { ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) }
    }

    /// Reads the config, creating it (and its folder) on first start. A file that is not a valid
    /// config is replaced with a new token; loose permissions are tightened.
    public static func loadOrCreate(in directory: URL = defaultDirectory) throws -> BridgeConfig {
        let fm = FileManager.default
        let url = directory.appendingPathComponent("bridge.json")
        if let data = try? Data(contentsOf: url), let c = try? JSONDecoder().decode(BridgeConfig.self, from: data),
           isToken(c.token), c.port == defaultPort {
            try fm.setAttributes([.posixPermissions: 0o600], ofItemAtPath: url.path)
            return c
        }
        let c = BridgeConfig(token: newToken(), port: defaultPort)
        try fm.createDirectory(at: directory, withIntermediateDirectories: true)
        // Born private: the token never sits in a file other users can read, not even for a moment.
        let tmp = directory.appendingPathComponent(".bridge.json.\(UUID().uuidString)")
        guard fm.createFile(atPath: tmp.path, contents: try JSONEncoder().encode(c), attributes: [.posixPermissions: 0o600]) else {
            throw CocoaError(.fileWriteUnknown)
        }
        guard rename(tmp.path, url.path) == 0 else {
            try? fm.removeItem(at: tmp)
            throw CocoaError(.fileWriteUnknown)
        }
        try fm.setAttributes([.posixPermissions: 0o600], ofItemAtPath: url.path)
        return c
    }
}

/// The addresses the watch should try, in order.
public enum BridgeProvisioning {
    public static let maxHosts = 6

    /// This Mac's Tailscale IPv4 first, then its other IPv4 addresses. Without the Tailscale CLI,
    /// addresses in Tailscale's range (100.64.0.0/10) still go first.
    public static func hosts(tailscale: String?, local: [String]) -> [String] {
        func inTailscaleRange(_ ip: String) -> Bool {
            let o = ip.split(separator: ".").compactMap { Int($0) }
            return o.count == 4 && o[0] == 100 && (64...127).contains(o[1])
        }
        var out: [String] = []
        let ordered = [tailscale].compactMap { $0 } + local.filter(inTailscaleRange) + local.filter { !inTailscaleRange($0) }
        for ip in ordered where RootShell.isIPv4(ip) && !ip.hasPrefix("127.") && !out.contains(ip) { out.append(ip) }
        return Array(out.prefix(maxHosts))
    }
}
