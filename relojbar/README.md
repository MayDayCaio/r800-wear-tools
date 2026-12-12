[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# Reloj

macOS menu bar app to find, connect to and manage the rooted Wear OS watch over ADB (TCP 5555).

## Build

```sh
swift test         # parsers, root commands, the Claude Code bridge and its HTTP server
./build-app.sh     # builds build/Reloj.app (ad-hoc signed, menu bar only)
```

Requires macOS 14+, Swift 6 and `adb` (Android SDK platform-tools; found automatically). Optional: Tailscale (finds the watch on any network) and `scrcpy` (screen mirroring). Copy `build/Reloj.app` to `/Applications` so Spotlight and Raycast find it.

## Usage

A watch icon appears in the menu bar. Allow local network access and notifications when macOS asks.

- **Conectar**: tries the last IP, connected ADB devices, mDNS, online Android peers on Tailscale, then a scan of port 5555 on the Mac's /24 networks. It confirms the model `Google Pixel Watch` and recovers from "No route to host" by restarting the adb server.
- **Status**: IP, battery, free storage, network root lock and its exceptions. A background check every minute sends a notification when the watch connects or disconnects.
- **Actions**: see the screen (scrcpy), root shell in Terminal, screenshot to the Desktop, install an APK, lock/unlock root over the network, allow this Mac's Tailscale IP through the lock, reboot.
- **Abrir al iniciar sesión**: opens the app at login (on by default the first time, so notifications keep working after a restart).

## Claude Code

Reloj also runs a small HTTP server, the bridge, so the watch can follow your Claude Code sessions: see what each one is doing, allow or deny a permission, and send a prompt. The contract is in [`docs/claude-bridge-protocol.md`](../docs/claude-bridge-protocol.md).

- **Bridge**: starts with the app on port 47800. Hooks are accepted only from this Mac. The watch signs every request (HMAC-SHA256 with a time and a one-use nonce) with a shared key that never travels over the network. The key is created on first start in `~/Library/Application Support/Reloj/bridge.json` (mode 0600).
- **Hooks de Claude Code**: the toggle adds eight `http` hooks to `~/.claude/settings.json`, or removes exactly those. Nothing is written until you flip it. A timestamped copy of the file is saved next to it first, and the rest of your settings stays as it was. New sessions pick the hooks up. If the file is broken, an orange note under the toggle says so as soon as you open the menu, with the line to look at and a button that opens the file; Reloj never fixes it for you, and the toggle stays off until it is fixed.
- **Sessions**: title, project and status of each live session. A pending permission shows what is asked, with **Permitir** and **Denegar**. **Permitir** is offered only when the whole command or file path fits on the line, here and on the watch; otherwise you can deny it, or review it in Claude Code. A notification arrives when a session starts waiting or finishes a turn.
- **Permissions**: a request waits for the watch for up to 60 s, and only if the watch app or its alerts were listening to the bridge in the last 90 s. Otherwise, or when the time is up, Claude Code's own dialog decides. The bridge never allows by itself.
- **Watch**: after a connect, Reloj writes this Mac's addresses (Tailscale first, then LAN) and the key to `/data/misc/reloj/bridge.json` on the watch through the root shell, and again when they change. The key is passed to `adb` on its standard input, never as an argument, so it does not show up in `ps`.
- **Prompts**: a prompt from the watch runs `claude -p --resume <id> -- <text>` in the session's folder, only while the session is idle.

`RELOJ_E2E=1 swift test --filter ClaudeEndToEnd` drives a real `claude -p` through the bridge on a free port, with project-level hooks in a temporary folder. It uses your Claude Code account.

UI text is in Spanish.
