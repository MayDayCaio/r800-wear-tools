import Foundation
import Observation
import RelojCore
import UserNotifications

/// The Claude Code side of the app: runs the bridge, mirrors its sessions for the menu and
/// installs or removes the hooks when the user asks.
@MainActor
@Observable
final class ClaudeModel {
    enum Bridge: Equatable {
        case starting, running
        case stopped(String)
    }

    private(set) var bridge = Bridge.starting
    private(set) var sessions: [SessionState] = []
    /// A watch has polled the bridge for events in the last 90 s.
    private(set) var watchListening = false
    private(set) var hooks = HookInstaller.Status.notInstalled
    /// Result of the last change to the hooks, shown under the toggle.
    private(set) var hooksNote: String?
    /// What is wrong with the settings file, read again each time the menu opens, so it shows
    /// before the toggle is touched and goes away once the file is fixed.
    private(set) var settingsProblem: SettingsProblem?
    /// The last write that failed; cleared by the next change that works.
    private var writeError: String?

    /// Something the user has to fix, shown under the toggle in place of [hooksNote].
    var hooksProblem: String? { settingsProblem.map { $0.text(file: settingsPath) } ?? writeError }
    /// The settings file, for the button that opens it.
    var settingsURL: URL { settings.url }
    private var settingsPath: String { Self.tilde(settings.url.path) }
    /// Token and port, for provisioning the watch. nil until the bridge has its config.
    private(set) var config: BridgeConfig?

    private var server: BridgeServer?
    private let settings = HookSettingsFile.user
    /// Status of each session at the last update; nil before the first one, so launching is silent.
    private var lastStatus: [String: SessionStatus]?
    /// `seq` of the newest state applied.
    private var lastSeq = 0

    /// Sessions worth a line in the menu: the live ones, most urgent first.
    var visibleSessions: [SessionState] { sessions.filter { $0.status != .ended } }

    init() {
        hooks = settings.status()
        settingsProblem = settings.problem()
        Task { [weak self] in
            // Port 47800 can be busy for a moment (another copy of the app quitting): keep trying.
            while !Task.isCancelled {
                guard let self else { return }
                if self.bridge != .running { await self.start() }
                try? await Task.sleep(for: .seconds(15))
            }
        }
    }

    private func start() async {
        do {
            let server = try self.server ?? makeServer()
            _ = try await server.start()
            bridge = .running
            apply(await server.snapshot())
        } catch BridgeServer.StartError.noNetwork {
            bridge = .stopped("sin red")
        } catch is BridgeServer.StartError {
            bridge = .stopped("puerto \(BridgeConfig.defaultPort) ocupado")
        } catch {
            bridge = .stopped("sin clave")
        }
    }

    /// One server for the life of the app: it holds the sessions, and an idle session never
    /// reports again, so a listener that dies is restarted on the same server.
    private func makeServer() throws -> BridgeServer {
        let config = try self.config ?? BridgeConfig.loadOrCreate()
        self.config = config
        let server = BridgeServer(options: .init(token: config.token))
        server.onChange { [weak self] snapshot in
            Task { @MainActor in self?.apply(snapshot) }
        }
        server.onFailure { [weak self] in
            Task { @MainActor in self?.bridge = .stopped("parado") }
        }
        self.server = server
        return server
    }

    /// Called while the menu is open.
    func refresh() async {
        hooks = settings.status()
        settingsProblem = settings.problem()
        if let server { apply(await server.snapshot()) }
    }

    private func apply(_ snapshot: BridgeSnapshot) {
        // Updates hop here one by one; an older one must not undo a newer one.
        guard snapshot.state.seq >= lastSeq else { return }
        lastSeq = snapshot.state.seq
        watchListening = snapshot.watchListening
        sessions = snapshot.state.sessions
        let now = Dictionary(uniqueKeysWithValues: sessions.map { ($0.id, $0.status) })
        defer { lastStatus = now }
        guard let before = lastStatus else { return }
        for s in sessions {
            let was = before[s.id]
            let name = s.project.isEmpty ? "Claude Code" : s.project
            if s.status == .waiting, was == .working || (was == nil && s.pending != nil) {
                // Mid-turn: Claude needs a permission or an answer.
                Self.notify("Claude espera · \(name)", s.pending.map { "Permiso: \($0.summary)" } ?? Self.short(s.lastMessage, or: "Necesita tu respuesta."))
            } else if s.status == .idle, was == .working || was == .waiting {
                Self.notify("Claude ha terminado · \(name)", Self.short(s.lastMessage, or: s.title))
            }
        }
    }

    func answer(_ pending: PendingPermission, allow: Bool) async {
        guard let server else { return }
        _ = await server.answerPermission(id: pending.id, behavior: allow ? .allow : .deny,
                                          denyMessage: "Denegado desde el Mac")
        apply(await server.snapshot())
    }

    /// Installs or removes the hooks in ~/.claude/settings.json. Only ever called from the toggle.
    func setHooks(_ on: Bool) {
        writeError = nil
        do {
            let change = try on ? settings.install() : settings.uninstall()
            let backup = change.backup.map { " Copia: \(Self.tilde($0.path))" } ?? ""
            hooksNote = (on ? "Hooks activados. Valen para las sesiones nuevas." : "Hooks quitados.") + backup
        } catch HookInstaller.Failure.unreadableSettings {
            // Said by settingsProblem, which is read again just below.
            hooksNote = nil
        } catch {
            hooksNote = nil
            writeError = "No pude escribir \(settingsPath). No he cambiado nada."
        }
        hooks = settings.status()
        settingsProblem = settings.problem()
    }

    private static func tilde(_ path: String) -> String {
        let home = NSHomeDirectory()
        return path.hasPrefix(home) ? "~" + path.dropFirst(home.count) : path
    }

    private static func short(_ text: String, or fallback: String) -> String {
        let line = text.split(whereSeparator: \.isNewline).first.map(String.init) ?? ""
        let t = line.isEmpty ? fallback : line
        return t.count <= 140 ? t : String(t.prefix(139)) + "…"
    }

    private static func notify(_ title: String, _ body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: UUID().uuidString, content: content, trigger: nil))
    }
}
