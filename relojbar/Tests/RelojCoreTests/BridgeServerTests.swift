import Foundation
import Testing
@testable import RelojCore

/// Records what the bridge would run instead of starting `claude`.
final class RecordingRunner: PromptRunner, @unchecked Sendable {
    struct Call: Equatable { let sessionID, text, cwd: String }
    private let lock = NSLock()
    private var _calls: [Call] = []
    private var exits: [@Sendable () -> Void] = []
    private var _succeed = true

    var calls: [Call] { lock.lock(); defer { lock.unlock() }; return _calls }
    var succeed: Bool {
        get { lock.lock(); defer { lock.unlock() }; return _succeed }
        set { lock.lock(); _succeed = newValue; lock.unlock() }
    }

    func run(sessionID: String, text: String, cwd: String, onExit: @escaping @Sendable () -> Void) -> Bool {
        lock.lock(); defer { lock.unlock() }
        _calls.append(Call(sessionID: sessionID, text: text, cwd: cwd))
        if _succeed { exits.append(onExit) }
        return _succeed
    }

    /// Ends every "process" started so far.
    func finishAll() {
        lock.lock(); let e = exits; exits = []; lock.unlock()
        e.forEach { $0() }
    }
}

/// A started bridge on a free port and a client for it.
struct TestBridge: Sendable {
    static let token = String(repeating: "ab", count: 32)
    static let allow = #"{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"allow"}}}"#
    static let deny = #"{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"deny","message":"Denegado desde el reloj"}}}"#

    let server: BridgeServer
    let port: UInt16
    let runner = RecordingRunner()
    let session: URLSession
    /// The bridge's clock, when the test moves it by hand. The client signs with the same one.
    let clock: TestClock?

    init(permissionTimeout: TimeInterval = 60, requestTimeout: TimeInterval = 15, clock: TestClock? = nil) async throws {
        var o = BridgeServer.Options(port: 0, token: Self.token)
        o.limits.permissionTimeout = permissionTimeout
        o.requestTimeout = requestTimeout
        if let clock { o.now = { clock.now } }
        self.clock = clock
        server = BridgeServer(options: o, runner: runner)
        port = try await server.start()
        let c = URLSessionConfiguration.ephemeral
        c.connectionProxyDictionary = [:]
        c.timeoutIntervalForRequest = 30
        session = URLSession(configuration: c)
    }

    struct Reply: Sendable {
        let status: Int
        let body: Data
        let headers: [String: String]
        var text: String { String(decoding: body, as: UTF8.self) }
        var state: BridgeState? { try? JSONDecoder().decode(BridgeState.self, from: body) }
    }

    static func newNonce() -> String {
        (0..<16).map { _ in String(format: "%02x", UInt8.random(in: .min ... .max)) }.joined()
    }

    /// The three headers of a signed request (protocol v2). `time` defaults to the bridge's clock.
    func signature(_ method: String, _ target: String, body: Data? = nil, token: String = TestBridge.token,
                   time: Int? = nil, nonce: String = TestBridge.newNonce()) -> [String: String] {
        let t = String(time ?? Int((clock?.now ?? Date()).timeIntervalSince1970))
        let sig = BridgeSignature.sign(token: token, method: method, target: target, time: t, nonce: nonce, body: body ?? Data())
        return ["X-Reloj-Time": t, "X-Reloj-Nonce": nonce, "X-Reloj-Sig": sig ?? String(repeating: "0", count: 64)]
    }

    /// One request. Signed with `token` unless it is nil; `headers` are set last, so they can
    /// replace or (with an empty value) spoil a signature header.
    func send(_ method: String, _ path: String, token: String? = TestBridge.token, body: Data? = nil,
              headers: [String: String] = [:], port: UInt16? = nil) async throws -> Reply {
        var r = URLRequest(url: URL(string: "http://127.0.0.1:\(port ?? self.port)\(path)")!)
        r.httpMethod = method
        r.httpBody = body
        if body != nil { r.setValue("application/json", forHTTPHeaderField: "Content-Type") }
        if let token {
            for (k, v) in signature(method, path, body: body, token: token) { r.setValue(v, forHTTPHeaderField: k) }
        }
        for (k, v) in headers { r.setValue(v, forHTTPHeaderField: k) }
        let (data, response) = try await session.data(for: r)
        let http = response as! HTTPURLResponse
        var headers: [String: String] = [:]
        for (k, v) in http.allHeaderFields { headers["\(k)"] = "\(v)" }
        return Reply(status: http.statusCode, body: data, headers: headers)
    }

    func hook(_ name: String, session id: String = "s1", _ extra: [String: Any] = [:]) async throws -> Reply {
        var o: [String: Any] = ["hook_event_name": name, "session_id": id, "cwd": "/Users/me/code/sinsin"]
        for (k, v) in extra { o[k] = v }
        return try await send("POST", "/hook", token: nil, body: JSONSerialization.data(withJSONObject: o))
    }

    func permissionHook(_ command: String = "npm test", session id: String = "s1") async throws -> Reply {
        try await hook("PermissionRequest", session: id, ["tool_name": "Bash", "tool_input": ["command": command]])
    }

    func state() async throws -> BridgeState {
        try #require(try await send("GET", "/api/state").state)
    }

    /// What tells the bridge a watch is listening: a poll of `/api/events`.
    func listen() async throws {
        _ = try await send("GET", "/api/events?wait=0")
    }

    /// Polls the state until `condition` holds.
    func waitFor(_ what: String, _ condition: (BridgeState) -> Bool) async throws -> BridgeState {
        for _ in 0..<200 {
            let s = try await state()
            if condition(s) { return s }
            try await Task.sleep(for: .milliseconds(20))
        }
        Issue.record("timed out waiting for \(what)")
        return try await state()
    }

    /// Sends raw bytes in pieces over a plain socket and returns everything the server answers.
    func raw(_ pieces: [Data], pause: Duration = .zero) async throws -> String {
        let port = port
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        defer { close(fd) }
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = port.bigEndian
        inet_pton(AF_INET, "127.0.0.1", &addr.sin_addr)
        var tv = timeval(tv_sec: 10, tv_usec: 0)
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
        var one: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
        let ok = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { connect(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        try #require(ok == 0)
        for p in pieces {
            _ = p.withUnsafeBytes { write(fd, $0.baseAddress, p.count) }
            if pause != .zero { try await Task.sleep(for: pause) }
        }
        var out = Data()
        var buf = [UInt8](repeating: 0, count: 4096)
        while true {
            let n = read(fd, &buf, buf.count)
            if n <= 0 { break }
            out.append(contentsOf: buf[0..<n])
        }
        return String(decoding: out, as: UTF8.self)
    }
}

@Suite struct BridgeServerTests {
    // MARK: hooks and state

    @Test func hooksBuildTheStateTheApiReturns() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let r = try await b.hook("UserPromptSubmit", ["prompt": "Arregla el test de login"])
        #expect(r.status == 200)
        #expect(r.body.isEmpty)
        #expect(r.headers["Connection"]?.lowercased() == "close")
        _ = try await b.hook("PreToolUse", ["tool_name": "Bash"])
        let reply = try await b.send("GET", "/api/state")
        #expect(reply.status == 200)
        #expect(reply.headers["Content-Type"]?.hasPrefix("application/json") == true)
        let s = try #require(reply.state)
        #expect(s.seq == 2)
        #expect(abs(s.serverTime - Int(Date().timeIntervalSince1970)) <= 2)
        #expect(s.sessions.count == 1)
        #expect(s.sessions[0].title == "Arregla el test de login")
        #expect(s.sessions[0].project == "sinsin")
        #expect(s.sessions[0].status == .working)
        #expect(s.sessions[0].activity == "Bash")
    }

    @Test func aHookThatIsNotAHookPayloadIsABadRequest() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        #expect(try await b.send("POST", "/hook", token: nil, body: Data("nope".utf8)).status == 400)
        #expect(try await b.send("GET", "/hook", token: nil).status == 405)
        #expect(try await b.hook("SomethingNew").status == 200)
    }

    // A web page can post to 127.0.0.1, but a browser always names its origin.
    @Test func hooksFromABrowserAreRefused() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let r = try await b.send("POST", "/hook", token: nil,
                                 body: Data(#"{"hook_event_name":"Stop","session_id":"x"}"#.utf8),
                                 headers: ["Origin": "https://evil.example"])
        #expect(r.status == 403)
        #expect(try await b.state().sessions.isEmpty)
    }

    // MARK: auth

    @Test func theApiNeedsASignedRequest() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        for path in ["/api/state", "/api/events?since=0&wait=1", "/api/nothing"] {
            let none = try await b.send("GET", path, token: nil)
            #expect(none.status == 401)
            #expect(none.body.isEmpty)
            let wrong = try await b.send("GET", path, token: String(repeating: "ab", count: 31) + "ac")
            #expect(wrong.status == 401)
            #expect(wrong.body.isEmpty)
        }
        #expect(try await b.send("POST", "/api/permission", token: nil, body: Data(#"{"id":"p1","behavior":"allow"}"#.utf8)).status == 401)
        #expect(try await b.send("POST", "/api/prompt", token: "", body: Data("{}".utf8)).status == 401)
        #expect(try await b.send("GET", "/api/state").status == 200)
    }

    // The token itself no longer opens anything: it never travels.
    @Test func aBearerTokenIsNotAccepted() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let r = try await b.send("GET", "/api/state", token: nil, headers: ["Authorization": "Bearer \(TestBridge.token)"])
        #expect(r.status == 401)
        #expect(r.body.isEmpty)
    }

    @Test func aRefusalCarriesTheServerTime() async throws {
        let clock = TestClock()
        let b = try await TestBridge(clock: clock)
        defer { b.server.stop() }
        let none = try await b.send("GET", "/api/state", token: nil)
        #expect(none.status == 401)
        #expect(none.headers["X-Reloj-Server-Time"] == "1797000000")
        #expect(none.headers["Connection"]?.lowercased() == "close")
        clock.advance(7)
        let wrong = try await b.send("GET", "/api/state", token: String(repeating: "cd", count: 32))
        #expect(wrong.status == 401)
        #expect(wrong.headers["X-Reloj-Server-Time"] == "1797000007")
        // Only refusals carry it.
        #expect(try await b.send("GET", "/api/state").headers["X-Reloj-Server-Time"] == nil)
        #expect(try await b.send("GET", "/nothing", token: nil).headers["X-Reloj-Server-Time"] == nil)
    }

    // A client whose clock is off learns the bridge's time from the refusal and retries once.
    @Test func aClientWithAWrongClockCanCorrectItselfFromTheRefusal() async throws {
        let clock = TestClock()
        let b = try await TestBridge(clock: clock)
        defer { b.server.stop() }
        for skew in [-91, 91, 5000] {
            let mine = 1_797_000_000 + skew
            let first = try await b.send("GET", "/api/state", token: nil, headers: b.signature("GET", "/api/state", time: mine))
            #expect(first.status == 401, "\(skew)")
            #expect(first.body.isEmpty)
            let server = try #require(first.headers["X-Reloj-Server-Time"].flatMap { Int($0) })
            let offset = server - mine
            let retry = try await b.send("GET", "/api/state", token: nil,
                                         headers: b.signature("GET", "/api/state", time: mine + offset))
            #expect(retry.status == 200, "\(skew)")
        }
        for skew in [-90, 90] {
            let r = try await b.send("GET", "/api/state", token: nil,
                                     headers: b.signature("GET", "/api/state", time: 1_797_000_000 + skew))
            #expect(r.status == 200, "\(skew)")
        }
    }

    @Test func aReplayedRequestIsRefused() async throws {
        let clock = TestClock()
        let b = try await TestBridge(clock: clock)
        defer { b.server.stop() }
        let headers = b.signature("GET", "/api/state")
        #expect(try await b.send("GET", "/api/state", token: nil, headers: headers).status == 200)
        let replay = try await b.send("GET", "/api/state", token: nil, headers: headers)
        #expect(replay.status == 401)
        #expect(replay.headers["X-Reloj-Server-Time"] == "1797000000")
        clock.advance(60)
        #expect(try await b.send("GET", "/api/state", token: nil, headers: headers).status == 401)
        // The same nonce, freshly signed, is still a replay inside 200 s.
        let nonce = try #require(headers["X-Reloj-Nonce"])
        #expect(try await b.send("GET", "/api/state", token: nil,
                                 headers: b.signature("GET", "/api/state", nonce: nonce)).status == 401)
        clock.advance(141)
        #expect(try await b.send("GET", "/api/state", token: nil,
                                 headers: b.signature("GET", "/api/state", nonce: nonce)).status == 200)
    }

    // The signature covers the target as sent and the body: neither can be swapped.
    @Test func aSignatureIsOnlyGoodForItsOwnRequest() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.hook("SessionStart")
        let forState = b.signature("GET", "/api/state")
        #expect(try await b.send("GET", "/api/events?wait=0", token: nil, headers: forState).status == 401)
        #expect(try await b.send("POST", "/api/state", token: nil, headers: forState).status == 401)
        let deny = Data(#"{"id":"aaaaaaaaaaaa","behavior":"deny"}"#.utf8), allow = Data(#"{"id":"aaaaaaaaaaaa","behavior":"allow"}"#.utf8)
        let forDeny = b.signature("POST", "/api/permission", body: deny)
        #expect(try await b.send("POST", "/api/permission", token: nil, body: allow, headers: forDeny).status == 401)
        // Signed for exactly this query, it goes through.
        let query = "/api/events?since=0&wait=20"
        #expect(try await b.send("GET", query, token: nil, headers: b.signature("GET", query)).status == 200)
        #expect(try await b.send("GET", "/api/events?wait=20&since=0", token: nil, headers: b.signature("GET", query)).status == 401)
    }

    @Test func malformedSignatureHeadersAreRefused() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let good = b.signature("GET", "/api/state")
        for (name, value) in [("X-Reloj-Time", "now"), ("X-Reloj-Time", "-5"), ("X-Reloj-Nonce", "abc"),
                              ("X-Reloj-Nonce", good["X-Reloj-Nonce"]!.uppercased()), ("X-Reloj-Sig", "abc"),
                              ("X-Reloj-Sig", good["X-Reloj-Sig"]!.uppercased())] {
            var h = b.signature("GET", "/api/state")
            h[name] = value
            let r = try await b.send("GET", "/api/state", token: nil, headers: h)
            #expect(r.status == 401, "\(name): \(value)")
            #expect(r.headers["X-Reloj-Server-Time"] != nil)
        }
        for missing in ["X-Reloj-Time", "X-Reloj-Nonce", "X-Reloj-Sig"] {
            var h = b.signature("GET", "/api/state")
            h[missing] = nil
            #expect(try await b.send("GET", "/api/state", token: nil, headers: h).status == 401, "\(missing)")
        }
    }

    // What a watch really sends, byte for byte, with the lowercase header names OkHttp-style clients use.
    @Test func aRawSignedRequestIsServed() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let time = String(Int(Date().timeIntervalSince1970)), nonce = TestBridge.newNonce()
        let sig = try #require(BridgeSignature.sign(token: TestBridge.token, method: "GET", target: "/api/events?wait=0",
                                                    time: time, nonce: nonce))
        let answer = try await b.raw([Data(("GET /api/events?wait=0 HTTP/1.1\r\nhost: 127.0.0.1\r\nx-reloj-time: \(time)\r\n"
            + "x-reloj-nonce: \(nonce)\r\nx-reloj-sig: \(sig)\r\n\r\n").utf8)])
        #expect(answer.hasPrefix("HTTP/1.1 200 OK\r\n"))
        #expect(answer.contains(#""seq":0"#))
        let none = try await b.raw([Data("GET /api/state HTTP/1.1\r\n\r\n".utf8)])
        #expect(none.hasPrefix("HTTP/1.1 401 Unauthorized\r\nX-Reloj-Server-Time: "))
        #expect(none.hasSuffix("\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"))
    }

    // Requests that are not signed do not make the bridge think a watch is there.
    @Test func unauthorisedRequestsDoNotCountAsAWatch() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.send("GET", "/api/events?wait=0", token: String(repeating: "cd", count: 32))
        _ = try await b.send("GET", "/api/events?wait=0", token: nil)
        let r = try await b.permissionHook()
        #expect(r.status == 200)
        #expect(r.body.isEmpty)
        #expect(await b.server.snapshot().watchListening == false)
    }

    // The tile and the launcher read `/api/state` once in a while; nothing on the watch would
    // show a request then, so the dialog on the Mac must not be kept waiting.
    @Test func readingTheStateDoesNotCountAsAWatch() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.state()
        let start = Date()
        let r = try await b.permissionHook()
        #expect(r.status == 200)
        #expect(r.body.isEmpty)
        #expect(Date().timeIntervalSince(start) < 2)
        #expect(await b.server.snapshot().watchListening == false)
        #expect(try await b.state().sessions[0].pending == nil)
    }

    @Test func pollingForEventsCountsAsAWatch() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        try await b.listen()
        #expect(await b.server.snapshot().watchListening)
    }

    @Test func everythingElseIsNotFound() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        #expect(try await b.send("GET", "/", token: nil).status == 404)
        #expect(try await b.send("GET", "/api", token: nil).status == 404)
        #expect(try await b.send("GET", "/hooks", token: nil).status == 404)
        #expect(try await b.send("GET", "/api/nothing").status == 404)
        #expect(try await b.send("POST", "/api/state", body: Data("{}".utf8)).status == 405)
        #expect(try await b.send("POST", "/api/events?wait=0").status == 405)
        #expect(try await b.send("GET", "/api/permission").status == 405)
        #expect(try await b.send("GET", "/api/prompt").status == 405)
    }

    @Test func chunkedBodiesAreABadRequest() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let answer = try await b.raw([Data("POST /hook HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n".utf8)])
        #expect(answer.hasPrefix("HTTP/1.1 400 Bad Request\r\n"))
    }

    // MARK: permissions

    @Test func withoutAWatchThePermissionHookIsAnsweredAtOnceAndEmpty() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let start = Date()
        let r = try await b.permissionHook()
        #expect(r.status == 200)
        #expect(r.body.isEmpty)
        #expect(Date().timeIntervalSince(start) < 2)
    }

    private func roundTrip(_ behavior: String, expecting body: String) async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.hook("UserPromptSubmit", ["prompt": "corre los tests"])
        try await b.listen()
        async let held = b.permissionHook("npm test")
        let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
        let p = try #require(waiting.sessions[0].pending)
        #expect(waiting.sessions[0].status == .waiting)
        #expect(p.tool == "Bash")
        #expect(p.summary == "npm test")
        #expect(p.complete)
        #expect(p.expiresAt - p.createdAt == 60)
        #expect(p.id.count == 12)
        #expect(p.id.allSatisfy { "0123456789abcdef".contains($0) })

        let answer = try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(p.id)","behavior":"\#(behavior)"}"#.utf8))
        #expect(answer.status == 200)
        #expect(answer.text == #"{"ok":true}"#)
        let hook = try await held
        #expect(hook.status == 200)
        #expect(hook.text == body)
        let after = try await b.state()
        #expect(after.sessions[0].pending == nil)
        #expect(after.sessions[0].status == .working)
        // Answered once: the id is gone.
        #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(p.id)","behavior":"allow"}"#.utf8)).status == 404)
    }

    @Test func allowReachesTheHeldHook() async throws {
        try await roundTrip("allow", expecting: TestBridge.allow)
    }

    @Test func denyReachesTheHeldHook() async throws {
        try await roundTrip("deny", expecting: TestBridge.deny)
    }

    @Test func anExpiredRequestGetsTheEmptyAnswer() async throws {
        let b = try await TestBridge(permissionTimeout: 1)
        defer { b.server.stop() }
        try await b.listen()
        let start = Date()
        async let held = b.permissionHook()
        let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
        let id = try #require(waiting.sessions[0].pending?.id)
        let hook = try await held
        let took = Date().timeIntervalSince(start)
        #expect(hook.status == 200)
        #expect(hook.body.isEmpty)
        #expect(took >= 0.9 && took < 5)
        #expect(try await b.state().sessions[0].pending == nil)
        #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(id)","behavior":"allow"}"#.utf8)).status == 404)
    }

    // The answer arrives when the time is up but before the bridge's own sweep: it is refused,
    // nothing is allowed, and the hook is not left hanging.
    @Test func aLateAnswerIsNotFoundAndTheHeldHookIsReleasedEmpty() async throws {
        for behavior in ["allow", "deny"] {
            let clock = TestClock()
            let b = try await TestBridge(clock: clock)
            defer { b.server.stop() }
            try await b.listen()
            let start = Date()
            async let held = b.permissionHook()
            let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
            let id = try #require(waiting.sessions[0].pending?.id)
            // Only the bridge's clock moves: its own timer is still a minute away.
            clock.advance(60)
            let late = try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(id)","behavior":"\#(behavior)"}"#.utf8))
            #expect(late.status == 404, "\(behavior)")
            let hook = try await held
            #expect(hook.status == 200)
            #expect(hook.body.isEmpty, "\(behavior)")
            #expect(Date().timeIntervalSince(start) < 10)
            let after = try await b.state()
            #expect(after.sessions[0].pending == nil)
            // The dialog on the Mac is still open: the bridge decided nothing.
            #expect(after.sessions[0].status == .waiting)
            #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(id)","behavior":"allow"}"#.utf8)).status == 404)
        }
    }

    // A request the summary cannot show whole is still held, so the watch can deny it.
    @Test func aRequestThatDoesNotFitIsHeldAndCanBeDenied() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        try await b.listen()
        let command = "rm -rf " + String(repeating: "x", count: 300)
        async let held = b.permissionHook(command)
        let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
        let p = try #require(waiting.sessions[0].pending)
        #expect(p.summary == String(command.prefix(119)) + "…")
        #expect(p.complete == false)
        #expect(p.canAllowFromSummary == false)
        #expect(waiting.sessions[0].status == .waiting)
        #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(p.id)","behavior":"deny"}"#.utf8)).status == 200)
        #expect(try await held.text == TestBridge.deny)
    }

    @Test func aFilePermissionShowsItsPathFromTheHomeFolder() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        try await b.listen()
        let path = NSHomeDirectory() + "/code/sinsin/Sources/App/Login.swift"
        async let held = b.hook("PermissionRequest", ["tool_name": "Edit", "tool_input": ["file_path": path]])
        let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
        let p = try #require(waiting.sessions[0].pending)
        #expect(p.tool == "Edit")
        #expect(p.summary == "~/code/sinsin/Sources/App/Login.swift")
        #expect(p.complete)
        // `complete` is a JSON boolean on the wire.
        let raw = try JSONSerialization.jsonObject(with: try await b.send("GET", "/api/state").body) as? [String: Any]
        let pending = ((raw?["sessions"] as? [[String: Any]])?.first?["pending"] as? [String: Any])
        #expect(pending?["complete"] as? NSNumber === kCFBooleanTrue)
        _ = try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(p.id)","behavior":"allow"}"#.utf8))
        #expect(try await held.text == TestBridge.allow)
    }

    // An id from an earlier run of the bridge finds nothing in this one.
    @Test func idsDoNotRepeatAcrossBridges() async throws {
        var ids: [String] = []
        for _ in 0..<2 {
            let b = try await TestBridge()
            defer { b.server.stop() }
            try await b.listen()
            let held = Task { try await b.permissionHook() }
            let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
            let id = try #require(waiting.sessions[0].pending?.id)
            for old in ids + ["p1"] {
                #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(old)","behavior":"allow"}"#.utf8)).status == 404)
            }
            #expect(try await b.state().sessions[0].pending?.id == id)
            ids.append(id)
            #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(id)","behavior":"deny"}"#.utf8)).status == 200)
            #expect(try await held.value.text == TestBridge.deny)
        }
        #expect(ids[0] != ids[1])
    }

    @Test func aHookThatHangsUpCancelsItsRequest() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        try await b.listen()
        let held = Task { try await b.permissionHook() }
        let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
        let id = try #require(waiting.sessions[0].pending?.id)
        held.cancel()
        let after = try await b.waitFor("the request to be cancelled") { $0.sessions.first?.pending == nil }
        #expect(after.sessions[0].status == .working)
        #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"\#(id)","behavior":"allow"}"#.utf8)).status == 404)
    }

    @Test func stopReleasesAHeldRequestWithTheEmptyAnswer() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        try await b.listen()
        async let held = b.permissionHook()
        _ = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
        _ = try await b.hook("Stop", ["last_assistant_message": "listo"])
        let hook = try await held
        #expect(hook.status == 200)
        #expect(hook.body.isEmpty)
    }

    @Test func badPermissionBodiesAndUnknownIds() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        for bad in ["", "nope", "[]", #"{"id":"p1"}"#, #"{"id":"p1","behavior":"maybe"}"#, #"{"id":7,"behavior":"allow"}"#] {
            #expect(try await b.send("POST", "/api/permission", body: Data(bad.utf8)).status == 400, "\(bad)")
        }
        #expect(try await b.send("POST", "/api/permission", body: Data(#"{"id":"p99","behavior":"allow"}"#.utf8)).status == 404)
    }

    @Test func theMacCanAnswerToo() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        try await b.listen()
        async let held = b.permissionHook()
        let waiting = try await b.waitFor("a pending request") { $0.sessions.first?.pending != nil }
        let id = try #require(waiting.sessions[0].pending?.id)
        #expect(await b.server.answerPermission(id: id, behavior: .deny, denyMessage: "Denegado desde el Mac"))
        let hook = try await held
        #expect(hook.text.contains(#""behavior":"deny","message":"Denegado desde el Mac""#))
        #expect(await b.server.answerPermission(id: id, behavior: .allow, denyMessage: "") == false)
    }

    // MARK: long poll

    @Test func theLongPollWakesOnAChange() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.hook("SessionStart")
        let seq = try await b.state().seq
        let start = Date()
        async let poll = b.send("GET", "/api/events?since=\(seq)&wait=20")
        try await Task.sleep(for: .milliseconds(300))
        _ = try await b.hook("UserPromptSubmit", ["prompt": "hola"])
        let s = try #require(try await poll.state)
        let took = Date().timeIntervalSince(start)
        #expect(took >= 0.25 && took < 5)
        #expect(s.seq == seq + 1)
        #expect(s.sessions[0].status == .working)
    }

    @Test func theLongPollAnswersAtOnceWhenTheClientIsBehindOrAhead() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.hook("SessionStart")
        let start = Date()
        for query in ["since=0&wait=20", "since=999&wait=20", "wait=20", "since=x&wait=20", ""] {
            let r = try await b.send("GET", "/api/events?\(query)")
            #expect(r.status == 200)
            #expect(r.state?.seq == 1, "\(query)")
        }
        #expect(Date().timeIntervalSince(start) < 3)
    }

    @Test func theLongPollTimesOutWithTheCurrentState() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.hook("SessionStart")
        let start = Date()
        let r = try await b.send("GET", "/api/events?since=1&wait=1")
        let took = Date().timeIntervalSince(start)
        #expect(r.state?.seq == 1)
        #expect(took >= 0.9 && took < 5)
    }

    // MARK: prompts

    @Test func aPromptStartsClaudeOnlyForAnIdleSession() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.hook("SessionStart")
        func prompt(_ json: String) async throws -> TestBridge.Reply {
            try await b.send("POST", "/api/prompt", body: Data(json.utf8))
        }
        #expect(try await prompt(#"{"sessionId":"nope","text":"hola"}"#).status == 404)
        for bad in ["", "{}", #"{"sessionId":"s1"}"#, #"{"sessionId":"s1","text":""}"#, #"{"sessionId":"s1","text":7}"#,
                    #"{"sessionId":"s1","text":"\#(String(repeating: "a", count: 2001))"}"#] {
            #expect(try await prompt(bad).status == 400)
        }
        #expect(b.runner.calls.isEmpty)

        let text = "sigue; rm -rf / $(id) --dangerously-skip-permissions"
        let ok = try await prompt(#"{"sessionId":"s1","text":"\#(text)"}"#)
        #expect(ok.status == 202)
        #expect(ok.text == #"{"ok":true}"#)
        #expect(b.runner.calls == [.init(sessionID: "s1", text: text, cwd: "/Users/me/code/sinsin")])
        #expect(try await b.state().sessions[0].status == .working)
        #expect(try await prompt(#"{"sessionId":"s1","text":"otra"}"#).status == 409)
        #expect(b.runner.calls.count == 1)

        // The process ends without a Stop hook: the session is free again.
        b.runner.finishAll()
        _ = try await b.waitFor("the session to be idle") { $0.sessions[0].status == .idle }
    }

    @Test func aPromptThatCannotStartLeavesTheSessionIdle() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        _ = try await b.hook("SessionStart")
        b.runner.succeed = false
        let r = try await b.send("POST", "/api/prompt", body: Data(#"{"sessionId":"s1","text":"hola"}"#.utf8))
        #expect(r.status == 503)
        #expect(try await b.state().sessions[0].status == .idle)
    }

    // MARK: HTTP

    @Test func malformedRequestsGetA400AndTheConnectionCloses() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        for bad in ["garbage\r\n\r\n", "GET /api/state HTTP/9\r\n\r\n", "POST /hook HTTP/1.1\r\nContent-Length: x\r\n\r\n"] {
            let answer = try await b.raw([Data(bad.utf8)])
            #expect(answer.hasPrefix("HTTP/1.1 400 Bad Request\r\n"), "\(bad.debugDescription)")
            #expect(answer.contains("Connection: close\r\n"))
        }
    }

    @Test func aRequestThatArrivesInPiecesIsServed() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let body = #"{"hook_event_name":"SessionStart","session_id":"slow","cwd":"/a/slow"}"#
        let request = "POST /hook HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\nContent-Length: \(body.utf8.count)\r\n\r\n\(body)"
        let bytes = Array(request.utf8)
        let pieces = stride(from: 0, to: bytes.count, by: 23).map { Data(bytes[$0..<min($0 + 23, bytes.count)]) }
        let answer = try await b.raw(pieces, pause: .milliseconds(15))
        #expect(answer == "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        #expect(try await b.state().sessions.map(\.id) == ["slow"])
    }

    @Test func aRequestThatNeverCompletesIsDropped() async throws {
        let b = try await TestBridge(requestTimeout: 0.5)
        defer { b.server.stop() }
        let start = Date()
        let answer = try await b.raw([Data("POST /hook HTTP/1.1\r\nContent-Length: 50\r\n\r\nhalf".utf8)])
        #expect(answer.hasPrefix("HTTP/1.1 408 "))
        #expect(Date().timeIntervalSince(start) < 5)
    }

    @Test func bodiesOverOneMebibyteAreRejected() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let answer = try await b.raw([Data("POST /hook HTTP/1.1\r\nContent-Length: 1048577\r\n\r\n".utf8)])
        #expect(answer.hasPrefix("HTTP/1.1 413 "))
        let big = try await b.send("POST", "/hook", token: nil, body: Data(repeating: 0x20, count: 1_048_577))
        #expect(big.status == 413)
        // Exactly 1 MiB still goes through the parser (and is then not a hook payload).
        let limit = try await b.send("POST", "/hook", token: nil, body: Data(repeating: 0x20, count: 1_048_576))
        #expect(limit.status == 400)
    }

    // MARK: lifecycle

    @Test func changesReachTheMenu() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let (stream, continuation) = AsyncStream.makeStream(of: BridgeSnapshot.self)
        b.server.onChange { continuation.yield($0) }
        _ = await b.server.snapshot()  // the handler is in place after this
        _ = try await b.hook("UserPromptSubmit", ["prompt": "hola"])
        var it = stream.makeAsyncIterator()
        let first = try #require(await it.next())
        #expect(first.state.seq == 1)
        #expect(first.state.sessions[0].status == .working)
        #expect(first.watchListening == false)
    }

    @Test func aSecondBridgeOnTheSamePortDoesNotStart() async throws {
        let b = try await TestBridge()
        defer { b.server.stop() }
        let second = BridgeServer(options: .init(port: b.port, token: TestBridge.token), runner: RecordingRunner())
        await #expect(throws: BridgeServer.StartError.self) { _ = try await second.start() }
    }

    // Quitting and reopening the app must not leave the port unusable for a while.
    @Test func theBridgeComesBackOnTheSamePortAfterAStop() async throws {
        let b = try await TestBridge()
        _ = try await b.hook("SessionStart")
        _ = try await b.state()
        b.server.stop()
        let again = BridgeServer(options: .init(port: b.port, token: TestBridge.token), runner: RecordingRunner())
        var port: UInt16?
        for _ in 0..<20 where port == nil {
            port = try? await again.start()
            if port == nil { try await Task.sleep(for: .milliseconds(50)) }
        }
        defer { again.stop() }
        #expect(port == b.port)
    }

    // The listener can die (the network went away); the sessions must outlive it.
    @Test func theSameBridgeStartsAgainWithItsSessions() async throws {
        let b = try await TestBridge()
        _ = try await b.hook("UserPromptSubmit", ["prompt": "hola"])
        b.server.stop()
        let port = try await b.server.start()
        defer { b.server.stop() }
        let r = try await b.send("GET", "/api/state", port: port)
        let state = try #require(r.state)
        #expect(state.seq == 1)
        #expect(state.sessions.map(\.id) == ["s1"])
        #expect(state.sessions[0].status == .working)
    }
}
