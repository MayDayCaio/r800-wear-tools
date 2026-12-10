import Foundation
import Darwin

public enum NetworkScan {
    /// All hosts of the /24 containing `ip`, excluding `ip` itself.
    public static func hosts(inSubnetOf ip: String) -> [String] {
        let o = ip.split(separator: ".")
        guard o.count == 4, o.allSatisfy({ UInt8($0) != nil }) else { return [] }
        let prefix = o[0...2].joined(separator: ".")
        let own = Int(o[3])!
        return (1...254).filter { $0 != own }.map { "\(prefix).\($0)" }
    }

    /// IPv4 addresses of active, non-loopback interfaces.
    public static func localIPv4Addresses() -> [String] {
        var head: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&head) == 0, let first = head else { return [] }
        defer { freeifaddrs(head) }
        var result: [String] = []
        var cur: UnsafeMutablePointer<ifaddrs>? = first
        while let p = cur {
            let f = p.pointee
            let flags = Int32(f.ifa_flags)
            if let addr = f.ifa_addr, addr.pointee.sa_family == sa_family_t(AF_INET),
               flags & IFF_UP != 0, flags & IFF_LOOPBACK == 0, flags & IFF_RUNNING != 0 {
                var buf = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
                var sin = UnsafeRawPointer(addr).load(as: sockaddr_in.self).sin_addr
                if inet_ntop(AF_INET, &sin, &buf, socklen_t(INET_ADDRSTRLEN)) != nil {
                    let s = String(cString: buf)
                    if !s.hasPrefix("169.254.") && !result.contains(s) { result.append(s) }
                }
            }
            cur = f.ifa_next
        }
        return result
    }

    /// Blocking TCP connect probe with timeout.
    static func probe(host: String, port: UInt16, timeoutMs: Int32) -> Bool {
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else { return false }
        defer { close(fd) }
        _ = fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) | O_NONBLOCK)
        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = port.bigEndian
        guard inet_pton(AF_INET, host, &addr.sin_addr) == 1 else { return false }
        let r = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                connect(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        if r == 0 { return true }
        guard errno == EINPROGRESS else { return false }
        var p = pollfd(fd: fd, events: Int16(POLLOUT), revents: 0)
        guard poll(&p, 1, timeoutMs) > 0 else { return false }
        var err: Int32 = 0
        var len = socklen_t(MemoryLayout<Int32>.size)
        getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &len)
        return err == 0
    }

    static func probeAsync(host: String, port: UInt16, timeoutMs: Int32) async -> Bool {
        await withCheckedContinuation { cont in
            DispatchQueue.global(qos: .utility).async {
                cont.resume(returning: probe(host: host, port: port, timeoutMs: timeoutMs))
            }
        }
    }

    /// Scans the Mac's active /24 subnets for an open TCP port with bounded concurrency.
    public static func scan(port: UInt16 = 5555, timeoutMs: Int32 = 300, concurrency: Int = 48) async -> [String] {
        var targets: [String] = []
        for ip in localIPv4Addresses() {
            for h in hosts(inSubnetOf: ip) where !targets.contains(h) { targets.append(h) }
        }
        var found: [String] = []
        await withTaskGroup(of: String?.self) { group in
            var running = 0
            for host in targets {
                if running >= concurrency, let r = await group.next() {
                    running -= 1
                    if let r { found.append(r) }
                }
                group.addTask { await probeAsync(host: host, port: port, timeoutMs: timeoutMs) ? host : nil }
                running += 1
            }
            for await r in group { if let r { found.append(r) } }
        }
        return found.sorted()
    }
}
