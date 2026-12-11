import CryptoKit
import Foundation
import Testing
@testable import RelojCore

/// Reference wrappers: `#expect` cannot call a mutating method on a captured value.
private final class Verifier {
    private var auth: BridgeAuthenticator
    init(token: String) { auth = BridgeAuthenticator(token: token) }
    func accepts(_ r: HTTPRequest, now: Date) -> Bool { auth.accepts(r, now: now) }
}

private final class Nonces {
    private var cache: NonceCache
    init(lifetime: Int = BridgeSignature.nonceLifetime, capacity: Int = 4096) {
        cache = NonceCache(lifetime: lifetime, capacity: capacity)
    }
    var lifetime: Int { cache.lifetime }
    var count: Int { cache.count }
    func insert(_ nonce: String, now: Int) -> Bool { cache.insert(nonce, now: now) }
}

/// Request signing of protocol version 2.
@Suite struct BridgeAuthTests {
    static let token = String(repeating: "ab", count: 32)
    static let nonce = "00112233445566778899aabbccddeeff"
    let now = Date(timeIntervalSince1970: 1_797_000_000)

    /// A request as the parser would hand it over, signed unless a header is overridden.
    private func request(_ method: String = "GET", _ target: String = "/api/state", time: String = "1797000000",
                         nonce: String = BridgeAuthTests.nonce, body: Data = Data(), token: String = BridgeAuthTests.token,
                         overriding: [String: String?] = [:]) -> HTTPRequest {
        var headers = [
            "x-reloj-time": time, "x-reloj-nonce": nonce,
            "x-reloj-sig": BridgeSignature.sign(token: token, method: method, target: target, time: time, nonce: nonce, body: body) ?? "",
        ]
        for (k, v) in overriding { headers[k] = v }
        let path = String(target.prefix { $0 != "?" })
        return HTTPRequest(method: method, target: target, path: path, query: [:], headers: headers, body: body)
    }

    // MARK: the signature

    // The vector of docs/claude-bridge-protocol.md. The watch app pins the same value: if this
    // changes, the two halves no longer talk to each other.
    @Test func theProtocolTestVector() throws {
        let token = (0..<32).map { String(format: "%02x", $0) }.joined()
        #expect(token == "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f")
        let sig = try #require(BridgeSignature.sign(token: token, method: "GET", target: "/api/state", time: "1797000000",
                                                    nonce: "00112233445566778899aabbccddeeff", body: Data()))
        print("Signature test vector: \(sig)")
        #expect(sig == "76f5a3bbb0b0691a6d99cb829ceeaae87b60d31be0ef438c0ae2c1adcd410e3b")
    }

    @Test func theSignedMessageIsFiveLinesWithNoTrailingNewline() {
        let m = BridgeSignature.message(method: "post", target: "/api/events?since=4&wait=25", time: "1797000000",
                                        nonce: Self.nonce, body: Data("{}".utf8))
        #expect(String(decoding: m, as: UTF8.self) == """
            POST
            /api/events?since=4&wait=25
            1797000000
            00112233445566778899aabbccddeeff
            44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a
            """)
        let empty = BridgeSignature.message(method: "GET", target: "/api/state", time: "1", nonce: Self.nonce, body: Data())
        #expect(String(decoding: empty, as: UTF8.self)
            .hasSuffix("\ne3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"))
    }

    @Test func theKeyIsTheBytesTheHexTokenStandsFor() throws {
        // Signed with the raw bytes, not with the 64 characters.
        let sig = try #require(BridgeSignature.sign(token: Self.token, method: "GET", target: "/x", time: "1", nonce: Self.nonce))
        let message = BridgeSignature.message(method: "GET", target: "/x", time: "1", nonce: Self.nonce, body: Data())
        let raw = HMAC<SHA256>.authenticationCode(for: message, using: SymmetricKey(data: Data(repeating: 0xAB, count: 32)))
        #expect(sig == raw.map { String(format: "%02x", $0) }.joined())
        #expect(sig.count == 64)
        for bad in ["", "abc", String(repeating: "AB", count: 32), String(repeating: "g", count: 64), Self.token + "ab"] {
            #expect(BridgeSignature.sign(token: bad, method: "GET", target: "/x", time: "1", nonce: Self.nonce) == nil)
        }
    }

    // MARK: verification

    @Test func aSignedRequestIsAccepted() {
        let a = Verifier(token: Self.token)
        #expect(a.accepts(request(), now: now))
        let b = Verifier(token: Self.token)
        #expect(b.accepts(request("POST", "/api/permission", body: Data(#"{"id":"x","behavior":"deny"}"#.utf8)), now: now))
    }

    @Test func missingOrMalformedHeadersAreRefused() {
        let upper = Self.nonce.uppercased()
        let cases: [[String: String?]] = [
            ["x-reloj-time": nil], ["x-reloj-nonce": nil], ["x-reloj-sig": nil],
            ["x-reloj-time": ""], ["x-reloj-time": "+1797000000"], ["x-reloj-time": "1797000000.0"],
            ["x-reloj-time": " 1797000000"], ["x-reloj-time": "1797000000000000000000"],
            ["x-reloj-nonce": ""], ["x-reloj-nonce": String(Self.nonce.dropLast())], ["x-reloj-nonce": Self.nonce + "0"],
            ["x-reloj-nonce": String(repeating: "g", count: 32)],
            ["x-reloj-sig": ""], ["x-reloj-sig": "abcd"], ["x-reloj-sig": String(repeating: "0", count: 64)],
            ["x-reloj-sig": String(repeating: "z", count: 64)],
        ]
        for headers in cases {
            let a = Verifier(token: Self.token)
            #expect(!a.accepts(request(overriding: headers), now: now), "\(headers)")
        }
        // Lowercase hex only, as the protocol says: an uppercase nonce or signature is malformed.
        let a = Verifier(token: Self.token)
        #expect(!a.accepts(request(nonce: upper), now: now))
        let sig = BridgeSignature.sign(token: Self.token, method: "GET", target: "/api/state", time: "1797000000", nonce: Self.nonce)!
        #expect(!a.accepts(request(overriding: ["x-reloj-sig": sig.uppercased()]), now: now))
        #expect(a.accepts(request(), now: now))
    }

    @Test func aSignatureCoversTheMethodTheTargetTheTimeTheNonceAndTheBody() {
        let sig = BridgeSignature.sign(token: Self.token, method: "GET", target: "/api/state", time: "1797000000", nonce: Self.nonce)!
        let other = String(Self.nonce.reversed())
        let tampered = [
            request("POST", overriding: ["x-reloj-sig": sig]),
            request("GET", "/api/events", overriding: ["x-reloj-sig": sig]),
            request("GET", "/api/state?x=1", overriding: ["x-reloj-sig": sig]),
            request(time: "1797000001", overriding: ["x-reloj-sig": sig]),
            request(nonce: other, overriding: ["x-reloj-sig": sig]),
            request(body: Data("x".utf8), overriding: ["x-reloj-sig": sig]),
            request(token: String(repeating: "ab", count: 31) + "ac"),
        ]
        let a = Verifier(token: Self.token)
        for (i, r) in tampered.enumerated() { #expect(!a.accepts(r, now: now), "case \(i)") }
        // None of them used up the nonce.
        #expect(a.accepts(request(), now: now))
    }

    @Test func aBridgeWithoutAValidTokenAcceptsNothing() {
        for token in ["", "short", String(repeating: "AB", count: 32)] {
            let a = Verifier(token: token)
            #expect(!a.accepts(request(token: token), now: now))
            #expect(!a.accepts(request(), now: now))
        }
    }

    @Test func theClockMayBeNinetySecondsOffAndNoMore() {
        for (offset, ok) in [(-91, false), (-90, true), (0, true), (90, true), (91, false), (3600, false)] {
            let a = Verifier(token: Self.token)
            #expect(a.accepts(request(time: String(1_797_000_000 + offset)), now: now) == ok, "\(offset)")
        }
    }

    @Test func aNonceIsGoodOnce() {
        let a = Verifier(token: Self.token)
        #expect(a.accepts(request(), now: now))
        #expect(!a.accepts(request(), now: now))
        #expect(!a.accepts(request(), now: now.addingTimeInterval(90)))
        // The same nonce under a new, valid signature is still a replay.
        #expect(!a.accepts(request(time: "1797000050"), now: now.addingTimeInterval(50)))
        #expect(!a.accepts(request("POST", "/api/permission", time: "1797000200"), now: now.addingTimeInterval(200)))
        // Past 200 s it is forgotten: by then the old request's time is out of range anyway.
        #expect(a.accepts(request(time: "1797000201"), now: now.addingTimeInterval(201)))
        #expect(a.accepts(request(nonce: String(Self.nonce.reversed())), now: now))
    }

    // MARK: the nonce cache

    @Test func theNonceCacheForgetsAfterItsLifetime() {
        let c = Nonces()
        #expect(c.lifetime == 200)
        #expect(c.insert("a", now: 1000))
        #expect(!c.insert("a", now: 1000))
        #expect(!c.insert("a", now: 1200))
        #expect(c.insert("a", now: 1201))
        #expect(c.insert("b", now: 1201))
        #expect(c.count == 2)
        // Old entries are swept, not kept for ever.
        for i in 0..<100 { #expect(c.insert("n\(i)", now: 2000 + i)) }
        #expect(c.insert("z", now: 5000))
        #expect(c.count == 1)
    }

    @Test func theNonceCacheIsBoundedAndRefusesWhenFull() {
        let c = Nonces(lifetime: 200, capacity: 8)
        for i in 0..<8 { #expect(c.insert("n\(i)", now: 1000 + i)) }
        // Full of fresh nonces: nothing is forgotten to make room, the request is refused.
        #expect(!c.insert("more", now: 1010))
        #expect(c.count == 8)
        #expect(!c.insert("n0", now: 1010))
        // Room again once the oldest have aged out.
        #expect(c.insert("more", now: 1203))
        #expect(c.count <= 8)
        #expect(!c.insert("n7", now: 1203))
    }

    @Test func aClockSetBackDoesNotKeepNoncesForEver() {
        let c = Nonces(lifetime: 200, capacity: 4)
        for i in 0..<4 { #expect(c.insert("n\(i)", now: 100_000)) }
        #expect(c.insert("later", now: 1000))
        #expect(c.count == 1)
    }
}
