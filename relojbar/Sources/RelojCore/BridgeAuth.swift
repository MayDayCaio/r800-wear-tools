import CryptoKit
import Foundation
import Network

/// Request signing of docs/claude-bridge-protocol.md, version 2. The token never travels: each
/// `/api/*` request carries a time, a nonce and an HMAC-SHA256 over the request, keyed with the
/// 32 bytes the hex token stands for.
public enum BridgeSignature {
    /// How far the client's clock may be from the bridge's, in seconds.
    public static let maxSkew = 90
    /// How long a nonce is remembered, in seconds. More than twice `maxSkew`, so a request
    /// cannot be replayed while its time is still acceptable.
    public static let nonceLifetime = 200

    /// The key a token stands for, or nil unless it is exactly 64 lowercase hex characters.
    static func key(fromToken token: String) -> SymmetricKey? {
        guard BridgeConfig.isToken(token), let bytes = bytes(fromHex: token) else { return nil }
        return SymmetricKey(data: bytes)
    }

    /// The five signed lines, joined with `\n`, no trailing newline.
    static func message(method: String, target: String, time: String, nonce: String, body: Data) -> Data {
        Data([method.uppercased(), target, time, nonce, hex(SHA256.hash(data: body))].joined(separator: "\n").utf8)
    }

    /// The value of `X-Reloj-Sig` for a request, or nil when `token` is not a valid token.
    public static func sign(token: String, method: String, target: String, time: String, nonce: String,
                            body: Data = Data()) -> String? {
        guard let key = key(fromToken: token) else { return nil }
        let message = message(method: method, target: target, time: time, nonce: nonce, body: body)
        return hex(HMAC<SHA256>.authenticationCode(for: message, using: key))
    }

    static func hex(_ bytes: some Sequence<UInt8>) -> String {
        let digits = Array("0123456789abcdef".utf8)
        var out = [UInt8]()
        for b in bytes {
            out.append(digits[Int(b >> 4)])
            out.append(digits[Int(b & 0x0F)])
        }
        return String(decoding: out, as: UTF8.self)
    }

    static func isLowerHex(_ s: String, count: Int) -> Bool {
        s.utf8.count == count && s.utf8.allSatisfy { ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) }
    }

    /// nil unless `s` is lowercase hex with an even number of digits.
    static func bytes(fromHex s: String) -> [UInt8]? {
        guard isLowerHex(s, count: s.utf8.count), s.utf8.count % 2 == 0 else { return nil }
        func value(_ c: UInt8) -> UInt8 { c <= 0x39 ? c - 0x30 : c - 0x61 + 10 }
        let u = Array(s.utf8)
        return stride(from: 0, to: u.count, by: 2).map { value(u[$0]) << 4 | value(u[$0 + 1]) }
    }
}

/// The nonces of the requests accepted lately. Memory is bounded: when it is full of nonces that
/// are still fresh, new requests are refused rather than old nonces forgotten.
struct NonceCache {
    let lifetime: Int
    let capacity: Int
    private var seen: [String: Int] = [:]
    private var nextSweep = Int.min

    init(lifetime: Int = BridgeSignature.nonceLifetime, capacity: Int = 4096) {
        self.lifetime = lifetime
        self.capacity = capacity
    }

    var count: Int { seen.count }

    /// Remembers `nonce` as used at `now` (Unix seconds). False when it was already used within
    /// the lifetime, or when there is no room to remember it.
    mutating func insert(_ nonce: String, now: Int) -> Bool {
        if let t = seen[nonce], abs(now - t) <= lifetime { return false }
        if seen.count >= capacity || now >= nextSweep {
            // `abs`: a clock set back must not keep entries alive for ever.
            seen = seen.filter { abs(now - $0.value) <= lifetime }
            nextSweep = now + 30
        }
        guard seen.count < capacity else { return false }
        seen[nonce] = now
        return true
    }
}

/// Decides whether an `/api/*` request was signed by whoever holds the token.
struct BridgeAuthenticator {
    private let key: SymmetricKey?
    private var nonces = NonceCache()

    init(token: String) { key = BridgeSignature.key(fromToken: token) }

    /// True for a request with well-formed `X-Reloj-Time`, `X-Reloj-Nonce` and `X-Reloj-Sig`, a
    /// matching signature, a time within `maxSkew` of `now` and a nonce not seen lately.
    /// The nonce is only remembered once everything else holds, so unsigned traffic costs no memory.
    mutating func accepts(_ r: HTTPRequest, now: Date) -> Bool {
        guard let key,
              let time = r.headers["x-reloj-time"], (1...12).contains(time.utf8.count),
              time.utf8.allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }), let seconds = Int(time),
              let nonce = r.headers["x-reloj-nonce"], BridgeSignature.isLowerHex(nonce, count: 32),
              let sig = r.headers["x-reloj-sig"], BridgeSignature.isLowerHex(sig, count: 64),
              let given = BridgeSignature.bytes(fromHex: sig) else { return false }
        let message = BridgeSignature.message(method: r.method, target: r.target, time: time, nonce: nonce, body: r.body)
        // CryptoKit compares in constant time.
        guard HMAC<SHA256>.isValidAuthenticationCode(Data(given), authenticating: message, using: key) else { return false }
        let t = BridgeAuth.seconds(now)
        guard abs(t - seconds) <= BridgeSignature.maxSkew else { return false }
        return nonces.insert(nonce, now: t)
    }
}

enum BridgeAuth {
    static func seconds(_ d: Date) -> Int { Int(d.timeIntervalSince1970.rounded(.down)) }

    /// True only for peers on this Mac: 127.0.0.0/8, ::1 and the IPv4-mapped form of the former.
    static func isLoopback(_ endpoint: NWEndpoint?) -> Bool {
        guard case .hostPort(let host, _)? = endpoint else { return false }
        switch host {
        case .ipv4(let a): return a.rawValue.first == 127
        case .ipv6(let a):
            if let mapped = a.asIPv4 { return a.isIPv4Mapped && mapped.rawValue.first == 127 }
            return a.isLoopback
        default: return false
        }
    }
}
