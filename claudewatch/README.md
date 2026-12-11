**English** · [Español](README.es.md) · [Português (Brasil)](README.pt-BR.md)

# Claude for the watch

A Wear OS app that is a remote control for the Claude Code sessions running on your Mac: see what each one is doing, allow or deny a permission request, and send a message to a session that is idle. The interface is in Spanish.

It talks to the bridge inside the Reloj menu bar app. The contract between the two is [`docs/claude-bridge-protocol.md`](../docs/claude-bridge-protocol.md).

Built for a Samsung Galaxy Watch SM-R800 on an unofficial Wear OS 3.5 port (Android 11, round 360×360, rotating bezel).

## Build and test

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
```

JDK 17 and the Android SDK (`local.properties` with `sdk.dir`). The APK is `app/build/outputs/apk/debug/app-debug.apk`. A release build is signed when `../private/signing/release.properties` exists.

## Connecting

There is nothing to type on the watch. Reloj writes `/data/misc/reloj/bridge.json` (hosts, port, token) through the root shell. The app reads it once through the local root telnet (`127.0.0.1:23`), keeps a copy in its private storage, and reads it again when the bridge refuses its requests or cannot be reached. Hosts are tried in order. When the file has a Tailscale address (`100.64.0.0/10`), the app uses only that one; the LAN addresses are used only when there is no Tailscale address at all.

The bridge speaks plain HTTP, and the token never travels: it is the key of an HMAC-SHA256 signature that every request carries, together with the time and a nonce the bridge accepts once (protocol, "Version 2"). A copied request cannot be replayed or changed. If the watch's clock is wrong, the bridge's first refusal tells it the time and the app retries once. Signing is not encryption: over Tailscale the link is encrypted, on a LAN what the watch shows and sends can be read, so without Tailscale use it only on a network you trust.

## Screens

- **Sessions.** Whoever waits for you comes first. One row sits in the middle of the round screen; each click of the bezel moves one row, with a tick.
- **Session.** Status, title, the action, then the last message. The bezel scrolls it. A message to a busy session says "La sesión está ocupada"; if the Mac cannot start Claude, "Claude no está disponible en el Mac".
- **Permission.** The tool, what it wants to do, and the time left running around the rim. "Denegar" and "Permitir" have the same size: allowing runs a command on the Mac and cannot be undone, so it is not made easier to hit. Both ignore touches for the first 0.6 s, so a tap meant for the previous screen cannot answer. Denying needs no confirmation. If time runs out: "Caducó: decide en el Mac". The watch never allows on its own. The request is shown whole and scrolls (touch or bezel). "Permitir" is offered only when the watch can show everything: a `Bash`, `Write`, `Edit`, `MultiEdit` or `NotebookEdit` request that the bridge marks as `complete` (the summary is the whole command or path). For anything else there is only "Denegar", in the same place, and the note "Permitir: en el Mac" where the other button would be. An answer that arrives after the bridge let the request go says "Caducó: decide en el Mac".
- **Message**, only for an idle session. Dictation when the watch has a speech recogniser, the system keyboard otherwise, and four one-tap replies. You always read the text back before it is sent.
- **Empty and error states** say what happens and what to do: "Abre Reloj en el Mac y pulsa Conectar".

## Alerts

A foreground service keeps one long poll open to the bridge and notifies when a session starts waiting (with "Permitir" / "Denegar" on the notification for permission requests) or finishes a turn. Notifications go away when the session moves on. What was already announced is remembered across restarts of the service, so it comes back silently instead of buzzing again. A button on a notification answers only the request it was made for: if the session has moved on to another one, the tap does nothing. When the Mac is unreachable it backs off: up to one minute with the app open, up to ten minutes with only the service running. Opening the app retries at once. Because of that, after the Mac comes back the first alert can take up to ten minutes.

It is on by default and has a switch in *ajustes*. It costs some battery: the watch holds a connection open. With the switch off nothing runs in the background, and it does not start at boot.

## Tile

Shows the most urgent session (status and title). A tap opens the app on it.

## Reading the state from another app

A read-only content provider lets another app on the watch (the launcher) show Claude's state.

| | |
|---|---|
| URI | `content://dev.caio.claudewatch.state/urgent` |
| Permission | `dev.caio.claudewatch.permission.READ_STATE` (protection level `normal`: declare it with `<uses-permission>`) |
| Columns | `title` (text), `status` (text: `waiting`, `working`, `idle`, `unknown`) |
| Rows | One row for the most urgent session. No row when there is no live session, the bridge is not configured, or the Mac cannot be reached |

On Android 11 the reader also needs `<queries><provider android:authorities="dev.caio.claudewatch.state" /></queries>`.

Only those two values leave the app: no session ids, messages, projects or tokens. The projection, selection and sort order are ignored. A query can take a few seconds because it may ask the bridge, so call it off the main thread. The provider notifies the URI when the summary changes while alerts are on.

The permission is `normal` because the launcher and this app are debug builds signed with different keys, so a signature permission would not work. Any app installed on the watch can request it.

## Code

Decisions live in pure Kotlin with JUnit tests: `Model.kt` (protocol parsing), `Logic.kt` (order, urgency, labels, countdown, what to notify, polling pace), `Signing.kt` (the request signature, with the protocol's test vector pinned in `SigningTest`), `BridgeClient.kt` (HTTP, tested against a fake bridge on 127.0.0.1) and `ConfigStore.kt`. `Bridge.kt` owns the single poll loop shared by the activity, the service, the tile and the provider.

## Fonts

Cormorant and JetBrains Mono, both under the SIL Open Font License. The licences are in `app/src/main/assets/licenses/`.
