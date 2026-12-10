[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# Reloj

macOS menu bar app to find, connect to and manage the rooted Wear OS watch over ADB (TCP 5555).

## Build

```sh
swift test         # parser and root-command tests
./build-app.sh     # builds build/Reloj.app (ad-hoc signed, menu bar only)
```

Requires macOS 14+, Swift 6 and `adb` (Android SDK platform-tools; found automatically). Optional: Tailscale (finds the watch on any network) and `scrcpy` (screen mirroring). Copy `build/Reloj.app` to `/Applications` so Spotlight and Raycast find it.

## Usage

A watch icon appears in the menu bar. Allow local network access and notifications when macOS asks.

- **Conectar**: tries the last IP, connected ADB devices, mDNS, online Android peers on Tailscale, then a scan of port 5555 on the Mac's /24 networks. It confirms the model `Google Pixel Watch` and recovers from "No route to host" by restarting the adb server.
- **Status**: IP, battery, free storage, network root lock and its exceptions. A background check every minute sends a notification when the watch connects or disconnects.
- **Actions**: see the screen (scrcpy), root shell in Terminal, screenshot to the Desktop, install an APK, lock/unlock root over the network, allow this Mac's Tailscale IP through the lock, reboot.
- **Abrir al iniciar sesión**: opens the app at login (on by default the first time, so notifications keep working after a restart).

UI text is in Spanish.
