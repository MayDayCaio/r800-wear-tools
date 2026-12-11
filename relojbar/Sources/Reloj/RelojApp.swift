import RelojCore
import SwiftUI

@main
struct RelojApp: App {
    @State private var model = AppModel()

    var body: some Scene {
        MenuBarExtra {
            MenuView(model: model)
        } label: {
            Image(systemName: model.connected ? "applewatch" : "applewatch.slash")
        }
        .menuBarExtraStyle(.window)
    }
}

struct MenuView: View {
    let model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Image(systemName: model.connected ? "applewatch" : "applewatch.slash").font(.title2)
                Text(model.connected ? "Conectado" : "Desconectado").font(.headline)
                Spacer()
                if model.busy { ProgressView().controlSize(.small) }
            }
            if let c = model.connection { row("IP", c.ip) }
            if model.connected {
                row("Batería", model.status?.battery.map { "\($0) %" } ?? "—")
                row("Almacenamiento", model.status?.storage ?? "—")
                row("Root desde la red", lockText)
                if let t = model.status?.trusted, !t.isEmpty, model.status?.rootLocked == true {
                    row("Salvo", t.joined(separator: "\n"))
                }
            }
            if let m = model.message {
                Text(m).font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
            Divider()
            Button("Conectar") { Task { await model.connect() } }.disabled(model.busy)
            if model.connected {
                Button("Abrir shell root") { model.openRootShell() }
                Button("Ver pantalla") { model.mirrorScreen() }
                Button("Captura de pantalla") { Task { await model.screenshot() } }.disabled(model.busy)
                Button("Instalar APK…") { Task { await model.installAPK() } }.disabled(model.busy)
                Toggle("Bloquear root desde la red", isOn: Binding(
                    get: { model.status?.rootLocked == true },
                    set: { v in Task { await model.setRootLock(v) } }
                ))
                .disabled(model.busy || model.status?.rootLocked == nil)
                if let ip = model.ownIP {
                    Toggle("Permitir este Mac (\(ip))", isOn: Binding(
                        get: { model.macTrusted },
                        set: { v in Task { await model.setMacTrusted(v) } }
                    ))
                    .disabled(model.busy || model.status?.rootLocked == nil)
                }
                Button("Reiniciar reloj") { Task { await model.reboot() } }.disabled(model.busy)
            }
            Divider()
            ClaudeSection(model: model.claude)
            Divider()
            Toggle("Abrir al iniciar sesión", isOn: Binding(
                get: { model.openAtLogin },
                set: { model.setOpenAtLogin($0) }
            ))
            Button("Salir") { NSApplication.shared.terminate(nil) }
        }
        .buttonStyle(.plain)
        .padding(12)
        .frame(width: 280)
        .task {
            // Refresh on open and every 30 s while the window is visible (the model also polls every minute).
            while !Task.isCancelled {
                await model.refresh()
                try? await Task.sleep(for: .seconds(30))
            }
        }
        .task {
            // The bridge pushes session changes; this keeps the rest (watch presence, hooks) fresh.
            while !Task.isCancelled {
                await model.claude.refresh()
                try? await Task.sleep(for: .seconds(5))
            }
        }
    }

    private var lockText: String {
        switch model.status?.rootLocked {
        case true?: "bloqueado"
        case false?: "abierto"
        case nil: "desconocido"
        }
    }

    private func row(_ k: String, _ v: String) -> some View {
        HStack(alignment: .top) { Text(k).foregroundStyle(.secondary); Spacer(); Text(v).multilineTextAlignment(.trailing) }.font(.callout)
    }
}
