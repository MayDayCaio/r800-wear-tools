import Foundation
import Testing
@testable import RelojCore

@Suite struct HTTPParserTests {
    private func feed(_ chunks: [String]) -> HTTPRequestParser.Result {
        var p = HTTPRequestParser()
        var last = HTTPRequestParser.Result.incomplete
        for c in chunks { last = p.feed(Data(c.utf8)) }
        return last
    }

    @Test func parsesAGetWithQuery() {
        let r = feed(["GET /api/events?since=42&wait=5&x=a%20b HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer abc\r\n\r\n"])
        guard case .complete(let q) = r else { Issue.record("\(r)"); return }
        #expect(q.method == "GET")
        #expect(q.path == "/api/events")
        #expect(q.query == ["since": "42", "wait": "5", "x": "a b"])
        #expect(q.headers["authorization"] == "Bearer abc")
        #expect(q.body.isEmpty)
    }

    @Test func parsesAPostBody() {
        let r = feed(["POST /hook HTTP/1.1\r\nContent-Type: application/json\r\nContent-Length: 7\r\n\r\n{\"a\":1}"])
        guard case .complete(let q) = r else { Issue.record("\(r)"); return }
        #expect(q.method == "POST")
        #expect(String(decoding: q.body, as: UTF8.self) == "{\"a\":1}")
    }

    @Test func waitsForSlowAndPartialReads() {
        var p = HTTPRequestParser()
        let whole = "POST /hook HTTP/1.1\r\ncontent-length: 5\r\n\r\nhello"
        var result = HTTPRequestParser.Result.incomplete
        for (i, b) in whole.utf8.enumerated() {
            result = p.feed(Data([b]))
            if i < whole.utf8.count - 1 { #expect(result == .incomplete) }
        }
        guard case .complete(let q) = result else { Issue.record("\(result)"); return }
        #expect(String(decoding: q.body, as: UTF8.self) == "hello")
    }

    @Test func bytesAfterTheBodyAreIgnored() {
        let r = feed(["POST /hook HTTP/1.1\r\nContent-Length: 2\r\n\r\nhiEXTRA"])
        guard case .complete(let q) = r else { Issue.record("\(r)"); return }
        #expect(String(decoding: q.body, as: UTF8.self) == "hi")
    }

    @Test func aBodyOfExactlyOneMebibyteIsAccepted() {
        var p = HTTPRequestParser()
        #expect(p.feed(Data("POST /hook HTTP/1.1\r\nContent-Length: 1048576\r\n\r\n".utf8)) == .incomplete)
        guard case .complete(let q) = p.feed(Data(count: 1_048_576)) else { Issue.record("not complete"); return }
        #expect(q.body.count == 1_048_576)
    }

    @Test func aBiggerBodyIsRejectedBeforeItIsRead() {
        #expect(feed(["POST /hook HTTP/1.1\r\nContent-Length: 1048577\r\n\r\n"]) == .failed(413))
    }

    @Test func malformedInputIsABadRequest() {
        let bad = [
            "\r\n\r\n",
            "GET\r\n\r\n",
            "GET /x\r\n\r\n",
            "GET /x HTTP/2.0\r\n\r\n",
            "GET x HTTP/1.1\r\n\r\n",
            "get /x HTTP/1.1\r\n\r\n",
            "GET /x HTTP/1.1 extra\r\n\r\n",
            "GET /x HTTP/1.1\r\nNoColon\r\n\r\n",
            "GET /x HTTP/1.1\r\n: empty\r\n\r\n",
            "GET /x HTTP/1.1\r\nBad Name: v\r\n\r\n",
            "GET /x HTTP/1.1\r\nA: b\r\n folded\r\n\r\n",
            "POST /x HTTP/1.1\r\nContent-Length: abc\r\n\r\n",
            "POST /x HTTP/1.1\r\nContent-Length: -1\r\n\r\n",
            "POST /x HTTP/1.1\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\n",
            "POST /x HTTP/1.1\r\nContent-Length: 99999999999999999999999\r\n\r\n",
            "POST /x HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n",
        ]
        for b in bad { #expect(feed([b]) == .failed(400), "\(b.debugDescription)") }
    }

    @Test func aRequestWithNonUTF8HeadersIsABadRequest() {
        var p = HTTPRequestParser()
        var d = Data("GET /x HTTP/1.1\r\nA: ".utf8)
        d.append(contentsOf: [0xFF, 0xFE])
        d.append(Data("\r\n\r\n".utf8))
        #expect(p.feed(d) == .failed(400))
    }

    @Test func headersThatNeverEndAreRejected() {
        var p = HTTPRequestParser()
        #expect(p.feed(Data("GET /x HTTP/1.1\r\n".utf8)) == .incomplete)
        #expect(p.feed(Data(repeating: 0x61, count: 17 * 1024)) == .failed(431))
    }

    @Test func afterAResultTheParserStaysDone() {
        var p = HTTPRequestParser()
        #expect(p.feed(Data("BROKEN\r\n\r\n".utf8)) == .failed(400))
        #expect(p.feed(Data("GET /x HTTP/1.1\r\n\r\n".utf8)) == .failed(400))
    }

    @Test func responsesCarryLengthAndClose() {
        let empty = String(decoding: HTTPResponse(status: 200).serialized(), as: UTF8.self)
        #expect(empty == "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
        let json = String(decoding: HTTPResponse(status: 202, json: Data("{\"ok\":true}".utf8)).serialized(), as: UTF8.self)
        #expect(json == "HTTP/1.1 202 Accepted\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: 11\r\nConnection: close\r\n\r\n{\"ok\":true}")
    }

    @Test func tokensAreComparedInConstantTimeShape() {
        #expect(BridgeAuth.matches(header: "Bearer abc", token: "abc"))
        #expect(BridgeAuth.matches(header: "bearer abc", token: "abc"))
        #expect(!BridgeAuth.matches(header: "Bearer abd", token: "abc"))
        #expect(!BridgeAuth.matches(header: "Bearer ab", token: "abc"))
        #expect(!BridgeAuth.matches(header: "Bearer abcd", token: "abc"))
        #expect(!BridgeAuth.matches(header: "abc", token: "abc"))
        #expect(!BridgeAuth.matches(header: "Basic abc", token: "abc"))
        #expect(!BridgeAuth.matches(header: nil, token: "abc"))
        #expect(!BridgeAuth.matches(header: "Bearer ", token: ""))
    }
}
