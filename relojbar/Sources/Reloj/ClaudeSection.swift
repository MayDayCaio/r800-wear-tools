import AppKit
import RelojCore
import SwiftUI

/// The "Claude Code" part of the menu: bridge state, live sessions, pending permission, hooks.
struct ClaudeSection: View {
    let model: ClaudeModel
    /// More sessions than this are summed up in one line.
    private let maxRows = 4

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text("Claude Code").font(.headline)
                Spacer()
                Text(bridgeText).font(.caption).foregroundStyle(bridgeIsUp ? Color.secondary : Color.orange)
            }
            let sessions = model.visibleSessions
            ForEach(sessions.prefix(maxRows)) { SessionRow(session: $0, model: model) }
            if sessions.count > maxRows {
                Text("y \(sessions.count - maxRows) más").font(.caption).foregroundStyle(.secondary)
            } else if sessions.isEmpty {
                Text(model.hooks == .installed ? "Sin sesiones abiertas." : "Activa los hooks para ver tus sesiones.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            Toggle("Hooks de Claude Code", isOn: Binding(
                get: { model.hooks == .installed },
                set: { model.setHooks($0) }
            ))
            // A file Reloj will not touch makes the toggle useless until it is fixed.
            .disabled(model.settingsProblem != nil)
            if let problem = model.hooksProblem {
                HooksProblem(text: problem, file: model.settingsURL)
            } else {
                Text(model.hooksNote ?? "Avisan a Reloj de lo que hace Claude Code. Cambia ~/.claude/settings.json.")
                    .font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private var bridgeIsUp: Bool { model.bridge == .running || model.bridge == .starting }

    private var bridgeText: String {
        switch model.bridge {
        case .starting: "Puente arrancando…"
        case .running: model.watchListening ? "Puente activo · reloj atento" : "Puente activo"
        case .stopped(let why): "Puente parado: \(why)"
        }
    }
}

private struct SessionRow: View {
    let session: SessionState
    let model: ClaudeModel

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 6) {
                Circle().fill(color).frame(width: 7, height: 7)
                Text(session.title.isEmpty ? project : session.title).font(.callout).lineLimit(1).truncationMode(.tail)
                Spacer(minLength: 6)
                Text(statusText).font(.caption).foregroundStyle(.secondary).lineLimit(1).layoutPriority(1)
            }
            if !session.title.isEmpty {
                Text(project).font(.caption).foregroundStyle(.secondary).lineLimit(1).padding(.leading, 13)
            }
            if let p = session.pending {
                Text(p.tool == p.summary ? p.tool : "\(p.tool): \(p.summary)")
                    .font(.caption.monospaced()).lineLimit(3).fixedSize(horizontal: false, vertical: true)
                    .padding(.leading, 13)
                HStack(spacing: 8) {
                    // Same rule as the watch: allow only what this line shows whole.
                    if p.canAllowFromSummary {
                        Button("Permitir") { Task { await model.answer(p, allow: true) } }
                    }
                    Button("Denegar") { Task { await model.answer(p, allow: false) } }
                }
                .buttonStyle(.bordered).controlSize(.small).padding(.leading, 13)
                if !p.canAllowFromSummary {
                    Text("Aquí no se ve entero. Para permitirlo, revísalo en Claude Code.")
                        .font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                        .padding(.leading, 13)
                }
            }
        }
        .accessibilityElement(children: .contain)
    }

    private var project: String { session.project.isEmpty ? "Sesión" : session.project }

    private var color: Color {
        switch session.status {
        case .waiting: .orange
        case .working: .green
        case .idle, .ended: .secondary.opacity(0.5)
        }
    }

    private var statusText: String {
        switch session.status {
        case .waiting: session.pending == nil ? "Esperando" : "Pide permiso"
        case .working: session.activity.map { "Trabajando · \($0)" } ?? "Trabajando"
        case .idle: "En reposo"
        case .ended: "Terminada"
        }
    }
}

/// What keeps the hooks toggle from working, set apart so it cannot be missed, with a way to
/// open the file. Reloj never edits that file to fix it: it holds the user's Claude Code settings.
private struct HooksProblem: View {
    let text: String
    let file: URL

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 6) {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
                Text(text).font(.caption).fixedSize(horizontal: false, vertical: true)
            }
            if FileManager.default.fileExists(atPath: file.path) {
                Button("Abrir el archivo") { NSWorkspace.shared.open(file) }
                    .controlSize(.small)
            }
        }
        .padding(8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.orange.opacity(0.12), in: RoundedRectangle(cornerRadius: 6))
        .overlay(RoundedRectangle(cornerRadius: 6).strokeBorder(Color.orange.opacity(0.5)))
        .accessibilityElement(children: .combine)
    }
}
