import Foundation
import Network

struct HTTPRequest: Equatable, Sendable {
    var method: String
    /// The request target exactly as sent: path plus `?query`. It is what a client signs.
    var target: String
    var path: String
    var query: [String: String]
    /// Names in lower case.
    var headers: [String: String]
    var body: Data
}

/// Incremental parser for one HTTP/1.1 request: request line, headers and a `Content-Length` body.
/// Feed it whatever arrives; it answers `incomplete` until the request is whole.
struct HTTPRequestParser {
    static let maxHeaderBytes = 16 * 1024
    static let maxBodyBytes = 1 << 20

    enum Result: Equatable, Sendable {
        case incomplete
        case complete(HTTPRequest)
        /// The HTTP status to answer before closing.
        case failed(Int)
    }

    private var buffer = Data()
    private var head: HTTPRequest?
    private var bodyLength = 0
    private var done: Result?

    mutating func feed(_ data: Data) -> Result {
        if let done { return done }
        buffer.append(data)
        let r = step()
        if r != .incomplete {
            done = r
            buffer = Data()
        }
        return r
    }

    private mutating func step() -> Result {
        if head == nil {
            guard let end = buffer.range(of: Data("\r\n\r\n".utf8)) else {
                return buffer.count > Self.maxHeaderBytes ? .failed(431) : .incomplete
            }
            guard end.lowerBound <= Self.maxHeaderBytes else { return .failed(431) }
            guard let text = String(data: buffer[buffer.startIndex..<end.lowerBound], encoding: .utf8) else { return .failed(400) }
            buffer = Data(buffer[end.upperBound...])
            switch Self.parseHead(text) {
            case .failure(let f): return .failed(f.status)
            case .success(let (request, length)):
                head = request
                bodyLength = length
            }
        }
        guard var request = head, buffer.count >= bodyLength else { return .incomplete }
        request.body = Data(buffer.prefix(bodyLength))
        return .complete(request)
    }

    private struct Failure: Error { let status: Int }

    private static func parseHead(_ text: String) -> Swift.Result<(HTTPRequest, Int), Failure> {
        let bad = Swift.Result<(HTTPRequest, Int), Failure>.failure(Failure(status: 400))
        let lines = text.components(separatedBy: "\r\n")
        let parts = lines[0].components(separatedBy: " ")
        guard parts.count == 3,
              !parts[0].isEmpty, parts[0].unicodeScalars.allSatisfy({ ("A"..."Z").contains($0) }),
              parts[1].hasPrefix("/"), !parts[1].contains(where: { $0.isWhitespace || $0.asciiValue.map { $0 < 0x20 } ?? false }),
              parts[2] == "HTTP/1.1" || parts[2] == "HTTP/1.0" else { return bad }

        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            guard let colon = line.firstIndex(of: ":") else { return bad }
            let name = String(line[..<colon])
            guard !name.isEmpty, name.unicodeScalars.allSatisfy({ $0.isASCII && $0.value > 0x20 && $0.value != 0x7F }) else { return bad }
            let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            let key = name.lowercased()
            if key == "content-length", let old = headers[key], old != value { return bad }
            headers[key] = value
        }
        // Only bodies with a declared length: nothing that talks to the bridge sends chunks.
        guard headers["transfer-encoding"] == nil else { return bad }
        var length = 0
        if let raw = headers["content-length"] {
            guard !raw.isEmpty, raw.count <= 12, raw.unicodeScalars.allSatisfy({ ("0"..."9").contains($0) }),
                  let n = Int(raw) else { return bad }
            guard n <= maxBodyBytes else { return .failure(Failure(status: 413)) }
            length = n
        }

        let target = parts[1]
        var path = target, query: [String: String] = [:]
        if let q = target.firstIndex(of: "?") {
            path = String(target[..<q])
            for pair in target[target.index(after: q)...].split(separator: "&") {
                let kv = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
                guard let k = String(kv[0]).removingPercentEncoding else { continue }
                query[k] = kv.count > 1 ? (String(kv[1]).removingPercentEncoding ?? "") : ""
            }
        }
        return .success((HTTPRequest(method: parts[0], target: target, path: path, query: query, headers: headers, body: Data()), length))
    }
}

struct HTTPResponse: Equatable, Sendable {
    var status: Int
    var json: Data = Data()
    /// Extra response headers, sent in name order.
    var headers: [String: String] = [:]

    init(status: Int, json: Data = Data(), headers: [String: String] = [:]) {
        self.status = status
        self.json = json
        self.headers = headers
    }

    /// `401` with the bridge's clock, so a client whose clock is off can correct itself once.
    static func unauthorized(serverTime: Int) -> HTTPResponse {
        HTTPResponse(status: 401, headers: ["X-Reloj-Server-Time": String(serverTime)])
    }

    static let ok = HTTPResponse(status: 200)
    static func ok(_ json: String) -> HTTPResponse { HTTPResponse(status: 200, json: Data(json.utf8)) }

    private static let reasons = [
        200: "OK", 202: "Accepted", 400: "Bad Request", 401: "Unauthorized", 403: "Forbidden", 404: "Not Found",
        405: "Method Not Allowed", 408: "Request Timeout", 409: "Conflict", 413: "Content Too Large",
        431: "Request Header Fields Too Large", 500: "Internal Server Error", 503: "Service Unavailable",
    ]

    func serialized() -> Data {
        var head = "HTTP/1.1 \(status) \(Self.reasons[status] ?? "Status")\r\n"
        if !json.isEmpty { head += "Content-Type: application/json; charset=utf-8\r\n" }
        for (name, value) in headers.sorted(by: { $0.key < $1.key }) { head += "\(name): \(value)\r\n" }
        head += "Content-Length: \(json.count)\r\nConnection: close\r\n\r\n"
        return Data(head.utf8) + json
    }
}
