import Foundation

/// A JSON value that keeps what `JSONSerialization` loses: the order of object keys and the
/// exact text of numbers. Used to edit the user's settings file and change nothing else in it.
indirect enum OrderedJSON: Equatable, Sendable {
    case object([Member])
    case array([OrderedJSON])
    case string(String)
    /// The number literal as written.
    case number(String)
    case bool(Bool)
    case null

    struct Member: Equatable, Sendable {
        var key: String
        var value: OrderedJSON
    }

    subscript(key: String) -> OrderedJSON? {
        get {
            guard case .object(let m) = self else { return nil }
            return m.first { $0.key == key }?.value
        }
        set {
            guard case .object(var m) = self else { return }
            if let i = m.firstIndex(where: { $0.key == key }) {
                if let newValue { m[i].value = newValue } else { m.remove(at: i) }
            } else if let newValue {
                m.append(Member(key: key, value: newValue))
            }
            self = .object(m)
        }
    }

    // MARK: parsing

    struct ParseError: Error {
        /// The text is not UTF-8; there is no line to point at.
        var encoding = false
        /// 1-based line where a person would look for the mistake. 0 when unknown.
        var line = 0
    }

    /// Strict JSON (RFC 8259). Throws on anything else, including trailing text.
    static func parse(_ data: Data) throws -> OrderedJSON {
        var bytes = [UInt8](data)
        if bytes.starts(with: [0xEF, 0xBB, 0xBF]) { bytes.removeFirst(3) }
        guard String(bytes: bytes, encoding: .utf8) != nil else { throw ParseError(encoding: true) }
        var p = Parser(bytes: bytes)
        p.skipSpace()
        let v: OrderedJSON
        do {
            v = try p.value(depth: 0)
        } catch {
            throw ParseError(line: lineToBlame(bytes, failedAt: p.i))
        }
        p.skipSpace()
        guard p.i == bytes.count else { throw ParseError(line: line(bytes, at: p.i)) }
        return v
    }

    /// Where the parser stopped is often the line after the mistake: a missing comma is only
    /// noticed at the next value, a trailing comma at the closing bracket. When only blanks lie
    /// between the last real character and that point, the last real character is to blame.
    static func lineToBlame(_ bytes: [UInt8], failedAt offset: Int) -> Int {
        var j = min(offset, bytes.count)
        while j > 0, isSpace(bytes[j - 1]) { j -= 1 }
        return line(bytes, at: j < offset && j > 0 ? j - 1 : offset)
    }

    static func line(_ bytes: [UInt8], at offset: Int) -> Int {
        1 + bytes.prefix(max(0, min(offset, bytes.count))).reduce(0) { $1 == 0x0A ? $0 + 1 : $0 }
    }

    private static func isSpace(_ c: UInt8) -> Bool { c == 0x20 || c == 0x0A || c == 0x0D || c == 0x09 }

    private struct Parser {
        let bytes: [UInt8]
        var i = 0

        var peek: UInt8? { i < bytes.count ? bytes[i] : nil }

        mutating func skipSpace() {
            while let c = peek, c == 0x20 || c == 0x0A || c == 0x0D || c == 0x09 { i += 1 }
        }

        mutating func expect(_ c: Character) throws {
            guard peek == c.asciiValue else { throw ParseError() }
            i += 1
        }

        mutating func literal(_ word: String, _ v: OrderedJSON) throws -> OrderedJSON {
            let w = Array(word.utf8)
            guard i + w.count <= bytes.count, Array(bytes[i..<i + w.count]) == w else { throw ParseError() }
            i += w.count
            return v
        }

        mutating func value(depth: Int) throws -> OrderedJSON {
            guard depth < 200, let c = peek else { throw ParseError() }
            switch c {
            case UInt8(ascii: "{"):
                i += 1
                var members: [Member] = []
                skipSpace()
                if peek == UInt8(ascii: "}") { i += 1; return .object(members) }
                while true {
                    skipSpace()
                    let key = try string()
                    skipSpace()
                    try expect(":")
                    skipSpace()
                    let v = try value(depth: depth + 1)
                    // A repeated key keeps its last value, as every JSON reader does.
                    if let at = members.firstIndex(where: { $0.key == key }) { members[at].value = v }
                    else { members.append(Member(key: key, value: v)) }
                    skipSpace()
                    if peek == UInt8(ascii: ",") { i += 1; continue }
                    try expect("}")
                    return .object(members)
                }
            case UInt8(ascii: "["):
                i += 1
                var items: [OrderedJSON] = []
                skipSpace()
                if peek == UInt8(ascii: "]") { i += 1; return .array(items) }
                while true {
                    skipSpace()
                    items.append(try value(depth: depth + 1))
                    skipSpace()
                    if peek == UInt8(ascii: ",") { i += 1; continue }
                    try expect("]")
                    return .array(items)
                }
            case UInt8(ascii: "\""): return .string(try string())
            case UInt8(ascii: "t"): return try literal("true", .bool(true))
            case UInt8(ascii: "f"): return try literal("false", .bool(false))
            case UInt8(ascii: "n"): return try literal("null", .null)
            default: return try number()
            }
        }

        mutating func number() throws -> OrderedJSON {
            let start = i
            func digit(_ c: UInt8?) -> Bool { c.map { $0 >= 0x30 && $0 <= 0x39 } ?? false }
            if peek == UInt8(ascii: "-") { i += 1 }
            guard digit(peek) else { throw ParseError() }
            if peek == UInt8(ascii: "0") { i += 1 } else { while digit(peek) { i += 1 } }
            if peek == UInt8(ascii: ".") {
                i += 1
                guard digit(peek) else { throw ParseError() }
                while digit(peek) { i += 1 }
            }
            if peek == UInt8(ascii: "e") || peek == UInt8(ascii: "E") {
                i += 1
                if peek == UInt8(ascii: "+") || peek == UInt8(ascii: "-") { i += 1 }
                guard digit(peek) else { throw ParseError() }
                while digit(peek) { i += 1 }
            }
            return .number(String(decoding: bytes[start..<i], as: UTF8.self))
        }

        mutating func hex4() throws -> UInt32 {
            guard i + 4 <= bytes.count, let v = UInt32(String(decoding: bytes[i..<i + 4], as: UTF8.self), radix: 16),
                  bytes[i..<i + 4].allSatisfy({ $0 != UInt8(ascii: "+") && $0 != UInt8(ascii: "-") }) else { throw ParseError() }
            i += 4
            return v
        }

        mutating func string() throws -> String {
            try expect("\"")
            var out = [UInt8]()
            while true {
                guard let c = peek else { throw ParseError() }
                i += 1
                switch c {
                case UInt8(ascii: "\""):
                    return String(decoding: out, as: UTF8.self)
                case UInt8(ascii: "\\"):
                    guard let e = peek else { throw ParseError() }
                    i += 1
                    switch e {
                    case UInt8(ascii: "\""), UInt8(ascii: "\\"), UInt8(ascii: "/"): out.append(e)
                    case UInt8(ascii: "b"): out.append(0x08)
                    case UInt8(ascii: "f"): out.append(0x0C)
                    case UInt8(ascii: "n"): out.append(0x0A)
                    case UInt8(ascii: "r"): out.append(0x0D)
                    case UInt8(ascii: "t"): out.append(0x09)
                    case UInt8(ascii: "u"):
                        var code = try hex4()
                        if (0xD800...0xDBFF).contains(code) {
                            guard peek == UInt8(ascii: "\\") else { throw ParseError() }
                            i += 1
                            try expect("u")
                            let low = try hex4()
                            guard (0xDC00...0xDFFF).contains(low) else { throw ParseError() }
                            code = 0x10000 + ((code - 0xD800) << 10) + (low - 0xDC00)
                        }
                        guard let scalar = Unicode.Scalar(code) else { throw ParseError() }
                        out.append(contentsOf: Array(String(Character(scalar)).utf8))
                    default: throw ParseError()
                    }
                case 0..<0x20:
                    throw ParseError()
                default:
                    out.append(c)
                }
            }
        }
    }

    // MARK: writing

    /// Pretty-printed with two spaces, the way Claude Code writes its settings, and a final newline.
    func serialized() -> Data {
        var out = ""
        write(into: &out, indent: 0)
        out += "\n"
        return Data(out.utf8)
    }

    private func write(into out: inout String, indent: Int) {
        let pad = String(repeating: "  ", count: indent + 1), close = String(repeating: "  ", count: indent)
        switch self {
        case .object(let members):
            if members.isEmpty { out += "{}"; return }
            out += "{\n"
            for (n, m) in members.enumerated() {
                out += pad + Self.quote(m.key) + ": "
                m.value.write(into: &out, indent: indent + 1)
                out += n == members.count - 1 ? "\n" : ",\n"
            }
            out += close + "}"
        case .array(let items):
            if items.isEmpty { out += "[]"; return }
            out += "[\n"
            for (n, v) in items.enumerated() {
                out += pad
                v.write(into: &out, indent: indent + 1)
                out += n == items.count - 1 ? "\n" : ",\n"
            }
            out += close + "]"
        case .string(let s): out += Self.quote(s)
        case .number(let raw): out += raw
        case .bool(let b): out += b ? "true" : "false"
        case .null: out += "null"
        }
    }

    static func quote(_ s: String) -> String {
        var out = "\""
        for u in s.unicodeScalars {
            switch u {
            case "\"": out += "\\\""
            case "\\": out += "\\\\"
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            case _ where u.value < 0x20 || u.value == 0x7F || u.value == 0x2028 || u.value == 0x2029:
                out += String(format: "\\u%04x", u.value)
            default: out.unicodeScalars.append(u)
            }
        }
        return out + "\""
    }
}
