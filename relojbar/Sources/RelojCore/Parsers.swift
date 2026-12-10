import Foundation

public struct AdbDevice: Equatable, Sendable {
    public let serial: String
    public let state: String
    public init(serial: String, state: String) { self.serial = serial; self.state = state }
}

public struct Endpoint: Equatable, Sendable {
    public let ip: String
    public let port: Int
    public init(ip: String, port: Int) { self.ip = ip; self.port = port }
    public var serial: String { "\(ip):\(port)" }
}

public enum ConnectResult: Equatable, Sendable {
    case connected, alreadyConnected, noRoute, unauthorized, refused, timeout
    case other(String)
    public var isSuccess: Bool { self == .connected || self == .alreadyConnected }
}

/// Pure parsers for adb command output.
public enum AdbParsers {
    public static func devices(_ output: String) -> [AdbDevice] {
        output.split(whereSeparator: \.isNewline).compactMap { line in
            let l = line.trimmingCharacters(in: .whitespaces)
            if l.isEmpty || l.hasPrefix("*") || l.hasPrefix("List of devices") { return nil }
            let parts = l.split(whereSeparator: { $0 == " " || $0 == "\t" })
            guard parts.count >= 2 else { return nil }
            return AdbDevice(serial: String(parts[0]), state: String(parts[1]))
        }
    }

    public static func tcpSerials(_ devices: [AdbDevice]) -> [String] {
        devices.filter { $0.state == "device" && $0.serial.contains(":") }.map(\.serial)
    }

    public static func mdnsEndpoints(_ output: String) -> [Endpoint] {
        var result: [Endpoint] = []
        for line in output.split(whereSeparator: \.isNewline) {
            let l = String(line)
            guard l.contains("_adb._tcp") || l.contains("_adb-tls-connect._tcp") else { continue }
            guard let last = l.split(whereSeparator: { $0 == " " || $0 == "\t" }).last else { continue }
            let pieces = last.split(separator: ":")
            guard pieces.count == 2, let port = Int(pieces[1]) else { continue }
            let ip = String(pieces[0])
            let octets = ip.split(separator: ".")
            guard octets.count == 4, octets.allSatisfy({ Int($0) != nil }) else { continue }
            let ep = Endpoint(ip: ip, port: port)
            if !result.contains(ep) { result.append(ep) }
        }
        return result
    }

    public static func classifyConnect(_ output: String) -> ConnectResult {
        let t = output.trimmingCharacters(in: .whitespacesAndNewlines)
        let l = t.lowercased()
        if l.contains("already connected to") { return .alreadyConnected }
        if l.contains("no route to host") { return .noRoute }
        if l.contains("failed to authenticate") || l.contains("unauthorized") { return .unauthorized }
        if l.contains("connection refused") { return .refused }
        if l.contains("timed out") { return .timeout }
        if l.contains("connected to") && !l.contains("failed") { return .connected }
        return .other(t)
    }

    public static func batteryLevel(_ output: String) -> Int? {
        for line in output.split(whereSeparator: \.isNewline) {
            let l = line.trimmingCharacters(in: .whitespaces)
            if l.hasPrefix("level:"), let v = Int(l.dropFirst(6).trimmingCharacters(in: .whitespaces)) { return v }
        }
        return nil
    }

    /// "828M libres de 1.2G" from the last line of `df -h <path>`.
    public static func freeStorage(_ output: String) -> String? {
        guard let line = output.split(whereSeparator: \.isNewline).last, !line.hasPrefix("Filesystem") else { return nil }
        let f = line.split(whereSeparator: \.isWhitespace)
        guard f.count >= 4 else { return nil }
        return "\(f[3]) libres de \(f[1])"
    }
}

/// Parses `tailscale status --json`.
public enum TailscaleParsers {
    private struct Status: Decodable { let Peer: [String: Peer]? }
    private struct Peer: Decodable {
        let HostName: String?
        let OS: String?
        let Online: Bool?
        let TailscaleIPs: [String]?
    }

    /// IPv4 addresses of online Android peers, watches first (the Wear OS port reports as Android).
    public static func androidPeerIPs(_ json: Data) -> [String] {
        guard let status = try? JSONDecoder().decode(Status.self, from: json) else { return [] }
        let peers = (status.Peer ?? [:]).values
            .filter { $0.OS == "android" && $0.Online == true }
            .sorted { a, b in
                let wa = (a.HostName ?? "").lowercased().contains("watch")
                let wb = (b.HostName ?? "").lowercased().contains("watch")
                return wa != wb ? wa : (a.HostName ?? "") < (b.HostName ?? "")
            }
        return peers.compactMap { p in (p.TailscaleIPs ?? []).first { $0.contains(".") } }
    }
}
