import Foundation

public struct WatchConnection: Equatable, Sendable {
    public let serial: String
    public let ip: String
    public init(serial: String, ip: String) { self.serial = serial; self.ip = ip }
}

public struct WatchStatus: Equatable, Sendable {
    public var online: Bool
    public var battery: Int?
    /// nil when the root shell did not answer.
    public var rootLocked: Bool?
    public var storage: String? = nil
    /// IPv4 addresses allowed through the lock.
    public var trusted: [String] = []
}

public enum WatchError: Error, Equatable, Sendable {
    case adbMissing, notFound, noRoute, unauthorized, rootUnavailable
    public var message: String {
        switch self {
        case .adbMissing: "No encuentro adb."
        case .notFound: "No encuentro el reloj en la red."
        case .noRoute: "Sin ruta al reloj. Revisa el acceso a la red local."
        case .unauthorized: "El reloj no acepta la clave. Acepta el aviso en el reloj."
        case .rootUnavailable: "El shell root no responde."
        }
    }
}

public struct WatchService: Sendable {
    public static let expectedModel = "Google Pixel Watch"
    public static let port = 5555
    static let lastIPKey = "lastWatchIP"

    public let adb: AdbClient
    public init(adb: AdbClient = .locate()) { self.adb = adb }

    public var lastIP: String? { UserDefaults.standard.string(forKey: Self.lastIPKey) }

    public func isWatch(_ serial: String) async -> Bool {
        let r = await adb.shell(serial, "getprop ro.product.model", timeout: 8)
        return r.text.trimmingCharacters(in: .whitespacesAndNewlines) == Self.expectedModel
    }

    /// `adb connect` with recovery: restart the server on "No route to host", wait on auth failures.
    public func connect(_ ep: Endpoint) async -> ConnectResult {
        func once() async -> ConnectResult {
            AdbParsers.classifyConnect((await adb.run(["connect", ep.serial], timeout: 10)).combinedText)
        }
        var r = await once()
        if r == .noRoute {
            _ = await adb.run(["kill-server"], timeout: 10)
            _ = await adb.run(["start-server"], timeout: 15)
            r = await once()
        }
        var tries = 0
        while r == .unauthorized && tries < 2 {
            tries += 1
            try? await Task.sleep(for: .seconds(3))
            r = await once()
        }
        return r
    }

    private func attempt(_ ep: Endpoint, lastResult: inout ConnectResult?) async -> WatchConnection? {
        let r = await connect(ep)
        lastResult = r
        guard r.isSuccess, await isWatch(ep.serial) else { return nil }
        UserDefaults.standard.set(ep.ip, forKey: Self.lastIPKey)
        return WatchConnection(serial: ep.serial, ip: ep.ip)
    }

    public func discover() async -> Result<WatchConnection, WatchError> {
        guard FileManager.default.isExecutableFile(atPath: adb.path) || !adb.path.hasPrefix("/") else {
            return .failure(.adbMissing)
        }
        var last: ConnectResult?
        var tried = Set<String>()

        // 1. Last known IP.
        if let ip = lastIP {
            let ep = Endpoint(ip: ip, port: Self.port)
            tried.insert(ep.serial)
            if let c = await attempt(ep, lastResult: &last) { return .success(c) }
        }
        // 2. Already connected TCP serials.
        let devs = AdbParsers.devices((await adb.run(["devices"])).text)
        for serial in AdbParsers.tcpSerials(devs) where !tried.contains(serial) {
            tried.insert(serial)
            if await isWatch(serial) {
                let ip = String(serial.split(separator: ":")[0])
                UserDefaults.standard.set(ip, forKey: Self.lastIPKey)
                return .success(WatchConnection(serial: serial, ip: ip))
            }
        }
        // 3. mDNS.
        for ep in AdbParsers.mdnsEndpoints((await adb.run(["mdns", "services"])).text) where !tried.contains(ep.serial) {
            tried.insert(ep.serial)
            if let c = await attempt(ep, lastResult: &last) { return .success(c) }
        }
        // 4. Tailscale peers: works when the Mac and the watch are on different networks.
        if let ts = Self.tailscaleCLI() {
            let out = await AdbClient.runProcess(ts, ["status", "--json"], timeout: 10)
            for ip in TailscaleParsers.androidPeerIPs(out.stdout) {
                let ep = Endpoint(ip: ip, port: Self.port)
                if tried.contains(ep.serial) { continue }
                tried.insert(ep.serial)
                if let c = await attempt(ep, lastResult: &last) { return .success(c) }
            }
        }
        // 5. Subnet scan.
        for ip in await NetworkScan.scan(port: UInt16(Self.port)) {
            let ep = Endpoint(ip: ip, port: Self.port)
            if tried.contains(ep.serial) { continue }
            tried.insert(ep.serial)
            if let c = await attempt(ep, lastResult: &last) { return .success(c) }
        }
        switch last {
        case .noRoute?: return .failure(.noRoute)
        case .unauthorized?: return .failure(.unauthorized)
        default: return .failure(.notFound)
        }
    }

    /// The Tailscale CLI: the Mac app's bundled binary or one on PATH.
    static func tailscaleCLI() -> String? {
        var candidates = ["/Applications/Tailscale.app/Contents/MacOS/Tailscale", "/opt/homebrew/bin/tailscale", "/usr/local/bin/tailscale"]
        if let env = ProcessInfo.processInfo.environment["PATH"] {
            candidates += env.split(separator: ":").map { "\($0)/tailscale" }
        }
        return candidates.first { FileManager.default.isExecutableFile(atPath: $0) }
    }

    public func status(of c: WatchConnection) async -> WatchStatus {
        async let model = isWatch(c.serial)
        async let battery = adb.shell(c.serial, "dumpsys battery", timeout: 8)
        async let storage = adb.shell(c.serial, "df -h /data", timeout: 8)
        async let lock = adb.root(c.serial, RootShell.checkCommand)
        async let trusted = adb.root(c.serial, RootShell.trustedCommand)
        let online = await model
        guard online else { return WatchStatus(online: false, battery: nil, rootLocked: nil) }
        let b = AdbParsers.batteryLevel(await battery.text)
        let l = await lock
        let t = (await trusted)?.output.split(whereSeparator: \.isWhitespace).map(String.init) ?? []
        return WatchStatus(online: true, battery: b, rootLocked: l.map { $0.exitCode == 0 },
                           storage: AdbParsers.freeStorage(await storage.text), trusted: t)
    }

    /// Status for the background poll. adb forgets its TCP devices when its server restarts
    /// (a Mac restart, a watch reboot, a long absence), so an offline watch gets one plain
    /// `adb connect` to the known address and a second look.
    /// Not `connect(_:)`: that one restarts the adb server and waits on auth failures, which
    /// on every poll would drop other devices whenever the watch is simply away.
    public func statusReconnecting(of c: WatchConnection) async -> WatchStatus {
        let first = await status(of: c)
        if first.online { return first }
        let r = AdbParsers.classifyConnect((await adb.run(["connect", c.serial], timeout: 10)).combinedText)
        return r.isSuccess ? await status(of: c) : first
    }

    /// This Mac's Tailscale IPv4, if Tailscale is installed and up.
    public func ownTailscaleIP() async -> String? {
        guard let ts = Self.tailscaleCLI() else { return nil }
        let r = await AdbClient.runProcess(ts, ["ip", "-4"], timeout: 8)
        let ip = String(decoding: r.stdout, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
        return r.status == 0 && RootShell.isIPv4(ip) ? ip : nil
    }

    /// Adds or removes an IPv4 from the lock exceptions. Returns the new list.
    public func setTrusted(_ c: WatchConnection, ip: String, trusted: Bool) async -> Result<[String], WatchError> {
        guard let cmd = RootShell.trustCommand(ip: ip, trusted: trusted),
              await adb.root(c.serial, cmd) != nil,
              let list = await adb.root(c.serial, RootShell.trustedCommand) else { return .failure(.rootUnavailable) }
        return .success(list.output.split(whereSeparator: \.isWhitespace).map(String.init))
    }

    /// Gives the watch the bridge's addresses and token. False when the root shell refused or
    /// did not answer. The token goes through adb's standard input, never its arguments.
    public func provisionBridge(_ c: WatchConnection, hosts: [String], port: Int, token: String) async -> Bool {
        guard let cmd = RootShell.bridgeCommand(hosts: hosts, port: port, token: token) else { return false }
        return await adb.root(c.serial, cmd, secret: true)?.exitCode == 0
    }

    /// Locks or unlocks network access to the root shell. Returns the new locked state.
    public func setRootLock(_ c: WatchConnection, locked: Bool) async -> Result<Bool, WatchError> {
        guard await adb.root(c.serial, locked ? RootShell.lockCommand : RootShell.unlockCommand) != nil,
              let check = await adb.root(c.serial, RootShell.checkCommand) else { return .failure(.rootUnavailable) }
        return .success(check.exitCode == 0)
    }
}
