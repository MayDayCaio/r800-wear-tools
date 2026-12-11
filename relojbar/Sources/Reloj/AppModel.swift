import AppKit
import Observation
import ServiceManagement
import RelojCore
import UniformTypeIdentifiers
import UserNotifications

@MainActor
@Observable
final class AppModel {
    private let service = WatchService()
    /// Claude Code: the bridge, its sessions and the hooks.
    let claude = ClaudeModel()
    /// Addresses, port and token last written to the watch; nil until that worked once.
    private var provisioned: String?
    private(set) var connection: WatchConnection?
    private(set) var status: WatchStatus?
    private(set) var message: String?
    private(set) var busy = false
    /// This Mac's Tailscale IPv4, used for the "allow this Mac" exception.
    private(set) var ownIP: String?
    /// Last online state seen by the background poll; nil before the first check.
    private var wasOnline: Bool?
    /// Whether macOS opens the app at login (a login item via SMAppService).
    private(set) var openAtLogin = SMAppService.mainApp.status == .enabled

    var connected: Bool { connection != nil && status?.online == true }
    var macTrusted: Bool { ownIP.map { status?.trusted.contains($0) == true } ?? false }

    init() {
        // Login item on by default, once: without it the notifications stop after a Mac restart.
        // The user's later choice in the menu wins.
        let key = "loginItemDefaulted"
        if !UserDefaults.standard.bool(forKey: key) {
            UserDefaults.standard.set(true, forKey: key)
            setOpenAtLogin(true)
        }
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
        // Poll in the background so the menu bar icon and the notifications stay current.
        Task { [weak self] in
            while !Task.isCancelled {
                await self?.refresh()
                try? await Task.sleep(for: .seconds(60))
            }
        }
    }

    private func notify(_ title: String, _ body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil))
    }

    /// Notifies only on a change after the first check, so launching the app is silent.
    private func track(online: Bool) {
        defer { wasOnline = online }
        guard let was = wasOnline, was != online else { return }
        if online {
            notify("Reloj conectado", connection.map { "En \($0.ip)." } ?? "")
        } else {
            notify("Reloj desconectado", "Se ha perdido la conexión con el reloj.")
        }
    }

    /// Bumped by every user action, so a poll that was already waiting can tell its result is old.
    private var generation = 0
    /// True while a poll is waiting for the watch; the two poll loops do not overlap.
    private var refreshing = false
    /// Polls in a row that found the watch offline.
    private var missedPolls = 0

    private func run(_ label: String? = nil, _ work: () async -> Void) async {
        guard !busy else { return }
        busy = true
        generation += 1
        if let label { message = label }
        await work()
        busy = false
    }

    func refresh() async {
        guard !busy, !refreshing else { return }
        if connection == nil { connection = service.lastIP.map { WatchConnection(serial: "\($0):\(WatchService.port)", ip: $0) } }
        guard var c = connection else { status = nil; return }
        refreshing = true
        defer { refreshing = false }
        let gen = generation
        let asked = c
        var s = await service.statusReconnecting(of: c)
        // The watch's address changes (new DHCP lease, another network): after two missed polls
        // look for it again, then every fifth miss, instead of asking the old address forever.
        if s.online { missedPolls = 0 } else {
            missedPolls += 1
            if missedPolls == 2 || missedPolls % 5 == 0,
               gen == generation, !busy, case .success(let found) = await service.discover(),
               gen == generation, !busy, connection == asked {
                connection = found
                c = found
                s = await service.status(of: found)
                if s.online { missedPolls = 0 }
            }
        }
        // A user action started (or is still running) since this poll began: it wrote newer
        // state, and it may have restarted adb under this poll. Drop the result.
        guard gen == generation, !busy, connection == c else { return }
        status = s
        track(online: s.online)
        if !s.online { message = "Reloj sin conexión." } else if message == "Reloj sin conexión." { message = nil }
        if ownIP == nil {
            let ip = await service.ownTailscaleIP()
            if ownIP == nil { ownIP = ip }
        }
        if s.online, gen == generation, !busy { await provisionBridge(c) }
    }

    /// Writes the bridge's addresses and token to the watch, so its Claude app needs no typing.
    /// Runs after a connect and again whenever the token or this Mac's addresses change.
    private func provisionBridge(_ c: WatchConnection) async {
        guard let config = claude.config else { return }
        let local = NetworkScan.localIPv4Addresses()
        // A Tailscale address learned earlier only counts while this Mac still has it.
        let hosts = BridgeProvisioning.hosts(tailscale: ownIP.flatMap { local.contains($0) ? $0 : nil }, local: local)
        let key = "\(hosts.joined(separator: ","))|\(config.port)|\(config.token)"
        guard !hosts.isEmpty, key != provisioned else { return }
        if await service.provisionBridge(c, hosts: hosts, port: config.port, token: config.token) { provisioned = key }
    }

    func connect() async {
        await run("Buscando el reloj…") {
            switch await service.discover() {
            case .success(let c):
                connection = c
                status = await service.status(of: c)
                if ownIP == nil { ownIP = await service.ownTailscaleIP() }
                track(online: status?.online == true)
                message = "Conectado a \(c.ip)."
                if status?.online == true { await provisionBridge(c) }
            case .failure(let e):
                connection = nil; status = nil
                message = e.message
            }
        }
    }

    func openRootShell() {
        guard let c = connection else { return }
        let cmd = "\(service.adb.path) -s \(c.serial) shell -t toybox nc 127.0.0.1 23"
        let escaped = cmd.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "\"", with: "\\\"")
        let script = "tell application \"Terminal\"\nactivate\ndo script \"\(escaped)\"\nend tell"
        Task.detached {
            let r = await AdbClient.runProcess("/usr/bin/osascript", ["-e", script], timeout: 15)
            if r.status != 0 { await MainActor.run { self.message = "No pude abrir Terminal." } }
        }
    }

    func screenshot() async {
        guard let c = connection else { return }
        await run("Capturando pantalla…") {
            let r = await service.adb.run(["-s", c.serial, "exec-out", "screencap", "-p"], timeout: 30)
            guard r.status == 0, r.stdout.starts(with: [0x89, 0x50, 0x4E, 0x47]) else {
                message = "No pude capturar la pantalla."
                return
            }
            let f = DateFormatter()
            f.dateFormat = "yyyyMMdd-HHmmss"
            let url = FileManager.default.homeDirectoryForCurrentUser
                .appendingPathComponent("Desktop/reloj-\(f.string(from: Date())).png")
            do {
                try r.stdout.write(to: url)
                NSWorkspace.shared.activateFileViewerSelecting([url])
                message = "Captura guardada en el Escritorio."
            } catch {
                message = "No pude guardar la captura."
            }
        }
    }

    func installAPK() async {
        guard let c = connection, !busy else { return }
        let panel = NSOpenPanel()
        panel.title = "Instalar APK"
        panel.allowedContentTypes = [UTType(filenameExtension: "apk")].compactMap { $0 }
        panel.allowsMultipleSelection = false
        NSApp.activate(ignoringOtherApps: true)
        guard panel.runModal() == .OK, let url = panel.url else { return }
        await run("Instalando \(url.lastPathComponent)…") {
            let r = await service.adb.run(["-s", c.serial, "install", "-r", url.path], timeout: 180)
            let out = r.combinedText
            if out.contains("Success") {
                message = "APK instalado."
            } else {
                let line = out.split(whereSeparator: \.isNewline).last.map(String.init) ?? "error desconocido"
                message = "Fallo al instalar: \(line)"
            }
        }
    }

    func setRootLock(_ locked: Bool) async {
        guard let c = connection else { return }
        await run(locked ? "Bloqueando root…" : "Abriendo root…") {
            switch await service.setRootLock(c, locked: locked) {
            case .success(let l):
                status?.rootLocked = l
                message = l ? "Root desde la red bloqueado." : "Root desde la red abierto."
            case .failure(let e):
                message = e.message
            }
        }
    }

    func reboot() async {
        guard let c = connection, !busy else { return }
        let alert = NSAlert()
        alert.messageText = "¿Reiniciar el reloj?"
        alert.informativeText = "Se perderá la conexión hasta que arranque de nuevo."
        alert.addButton(withTitle: "Reiniciar")
        alert.addButton(withTitle: "Cancelar")
        NSApp.activate(ignoringOtherApps: true)
        guard alert.runModal() == .alertFirstButtonReturn else { return }
        await run("Reiniciando…") {
            _ = await service.adb.run(["-s", c.serial, "reboot"], timeout: 15)
            status = nil
            message = "Reloj reiniciando. Pulsa Conectar en un minuto."
        }
    }

    func setMacTrusted(_ trusted: Bool) async {
        guard let c = connection, let ip = ownIP else { return }
        await run(trusted ? "Permitiendo este Mac…" : "Quitando este Mac…") {
            switch await service.setTrusted(c, ip: ip, trusted: trusted) {
            case .success(let list):
                status?.trusted = list
                message = trusted ? "Este Mac puede entrar aunque esté bloqueado." : "Este Mac ya no tiene excepción."
            case .failure(let e):
                message = e.message
            }
        }
    }

    /// Mirrors the watch screen with scrcpy, if it is installed.
    func mirrorScreen() {
        guard let c = connection else { return }
        let candidates = ["/opt/homebrew/bin/scrcpy", "/usr/local/bin/scrcpy"]
        guard let scrcpy = candidates.first(where: { FileManager.default.isExecutableFile(atPath: $0) }) else {
            message = "Instala scrcpy para ver la pantalla (brew install scrcpy)."
            return
        }
        let p = Process()
        p.executableURL = URL(fileURLWithPath: scrcpy)
        p.arguments = ["-s", c.serial, "--window-title", "Reloj", "--stay-awake"]
        var env = ProcessInfo.processInfo.environment
        env["ADB"] = service.adb.path
        p.environment = env
        do {
            try p.run()
            message = "Abriendo la pantalla del reloj…"
        } catch {
            message = "No pude abrir scrcpy."
        }
    }

    func setOpenAtLogin(_ on: Bool) {
        do {
            if on { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() }
        } catch {
            message = "No pude cambiar el inicio de sesión: \(error.localizedDescription)"
        }
        openAtLogin = SMAppService.mainApp.status == .enabled
    }
}
