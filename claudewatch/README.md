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

- **Opening the app** while a session asks for permission goes straight to the request (the one that expires first), also when the app was already open in the background; from a notification or the tile it goes to that session, and to its request if it has one. It never changes the screen once you have touched something, and a message you were writing stays under the request. **With the app on screen**, a request that comes in later takes the screen too, once the screen has gone untouched for a moment: it goes on top of whatever you were doing, and answering it brings you back there. It never takes away another request you are deciding on, nor the keyboard while you type; it comes next.
- **Sessions.** Whoever waits for you comes first. One row sits in the middle of the round screen, with its status on a line of its own, the title on up to two lines (cut after a whole word) and the project; the rows above and below show only their title. Each click of the bezel moves one row, with a tick.
- **Session.** Composed for the circle and centred: status, title, the one action (or a line saying why there is none), then the last message. Whatever scrolls towards the top or the bottom narrows with the screen instead of being cut, and the last line can rise to the middle. The bezel scrolls it. A message to a busy session says "La sesión está ocupada"; if the Mac cannot start Claude, "Claude no está disponible en el Mac".
- **Permission.** The tool, what it wants to do, and the time left running around the rim. "Denegar" and "Permitir" have the same size: allowing runs a command on the Mac and cannot be undone, so it is not made easier to hit. Both ignore touches for the first 0.6 s, so a tap meant for the previous screen cannot answer. Denying needs no confirmation. If time runs out: "Caducó: decide en el Mac". The watch never allows on its own. The request is shown whole and scrolls (touch or bezel). "Permitir" is offered only when the watch can show everything: a `Bash`, `Write`, `Edit`, `MultiEdit` or `NotebookEdit` request that the bridge marks as `complete` (the summary is the whole command or path). For anything else there is only "Denegar", in the same place, and the note "Permitir: en el Mac" where the other button would be. An answer that arrives after the bridge let the request go says "Caducó: decide en el Mac".
- **Message**, only for an idle session. Dictation when the watch has a speech recogniser, the system keyboard otherwise, and four one-tap replies. You always read the text back before it is sent.
- **Empty and error states** say what happens and what to do: "Abre Reloj en el Mac y pulsa Conectar".

## Alerts

A foreground service keeps one long poll open to the bridge and notifies when a session starts waiting (with "Permitir" / "Denegar" on the notification for permission requests) or finishes a turn. Notifications go away when the session moves on. What was already announced is remembered across restarts of the service, so it comes back silently instead of buzzing again. A button on a notification answers only the request it was made for: if the session has moved on to another one, the tap does nothing. When the Mac is unreachable it backs off: up to one minute with the app open, up to ten minutes with only the service running. Opening the app retries at once. Because of that, after the Mac comes back the first alert can take up to ten minutes.

It is on by default and has a switch in *ajustes*. It costs some battery: the watch holds a connection open. With the switch off nothing runs in the background, and it does not start at boot.

## Tile

Shows the most urgent session (status and title). A tap opens the app on it.

## Reading the state from another app

A read-only content provider lets another app on the watch (the launcher) show Claude's state: its mascot can tell a session asking for permission, a Mac out of reach and a turn that just finished.

| | |
|---|---|
| URI | `content://dev.caio.claudewatch.state/urgent` |
| Permission | `dev.caio.claudewatch.permission.READ_STATE` (protection level `normal`: declare it with `<uses-permission>`) |
| Rows | Every live session (`ended` ones left out), most urgent first in the app's own order (open permission requests, waiting, working, idle, unknown), at most 8. The first row is the most urgent session. No rows unless the bridge answered |
| Columns | see below; a projection is honoured |
| Cursor extra `link` | `online` (the bridge answered), `unreachable` (a bridge is configured but the Mac did not answer), `unconfigured` (never provisioned, or its key was refused). Absent while the app has not tried yet. Read it with `cursor.getExtras()` |

| Column | Type | Value |
|---|---|---|
| `title` | text | The session's title on one line; `Sesión sin título` when it has none (never the project) |
| `status` | text | The bridge's wire value: `waiting`, `working`, `idle`, `unknown` |
| `pending_seconds` | integer or null | Whole seconds left on an open permission request, 1 to 86400, worked out from the bridge's expiry and the Mac's clock at query time; null without an open request, never 0 or negative |
| `idle_seconds` | integer or null | On an `idle` row, seconds since the app saw that session go from `working` or `waiting` to `idle` (the bridge's `updatedAt` of the first idle state it saw); null when it did not see it (for example the turn ended while nothing was polling, or the session may have run another turn between two reads that the app could not follow), and on every other row. A wrong guess is never sent: unknown is null. The launcher does not read it yet; a later change will map `idle_seconds < 180` to its `DONE` mascot |

With no projection, all four columns come in that order. With one, the known columns asked for come in the order asked, once each, and unknown names are ignored; when none is known, the four come anyway. Selection and sort order are ignored. Readers that ask only for `title` and `status`, or read them by name, work as before.

On Android 11 the reader also needs `<queries><provider android:authorities="dev.caio.claudewatch.state" /></queries>`.

A query can take a few seconds because it may ask the bridge, so call it off the main thread. The provider notifies the URI whenever what it would return changes while the app polls the bridge, that is while the app is on screen or alerts are on: a session that changes status, a new or answered permission request, a turn that ends, the Mac lost or back. Watching starts with one notification of the current state. Changes to anything not exposed (what a session is doing, its project, its messages) do not notify. Nothing polls for it, and a countdown running down is not a change: a reader counts `pending_seconds` down itself from the moment it read it.

**Privacy.** The permission is `normal` because the launcher and this app are debug builds signed with different keys, so a signature permission would not work. That means any app installed on the watch can request it and read the provider. So only what the launcher's mascot needs leaves the app: the four columns and the `link` extra. No session ids, projects, activity, messages, commands, paths or tokens, and the title never falls back to the project name.

## Screenshots without a watch

`./gradlew testDebugUnitTest` also draws every screen and state off-device (Roborazzi on Robolectric native graphics, the real fonts and strings) at the watch's geometry, 360 × 360 px at 300 dpi, round, and writes one PNG per state to `screenshots/` and contact sheets of six to `screenshots/sheets/`. The PNGs are the round screen on black, like a screenshot from the watch; on the sheets the corners outside the circle are grey, so anything that reaches the rim shows cut against it. Nothing is asserted about pixels: the pictures are for eyes. The scenarios are in `ScreenshotTest.kt`; add one with a `shot("name") { … }` line.

## Code

Decisions live in pure Kotlin with JUnit tests: `Model.kt` (protocol parsing), `Logic.kt` (order, urgency, labels, countdown, what to notify, polling pace, what other apps may read), `Signing.kt` (the request signature, with the protocol's test vector pinned in `SigningTest`), `BridgeClient.kt` (HTTP, tested against a fake bridge on 127.0.0.1) and `ConfigStore.kt`. `Round.kt` has the geometry of the round screen (how much a line must shrink to stay inside the rim) and the page that uses it. `Bridge.kt` owns the single poll loop shared by the activity, the service, the tile and the provider.

## Fonts

Radio Canada (variable, width and weight) for every word and figure, and Atkinson Hyperlegible Mono only for what a tool will run on the Mac (a command, a path). Both under the SIL Open Font License; the licences are in `app/src/main/assets/licenses/`.

The watch is read at a glance, so nothing is set below 12 sp or below weight 500; `Theme.kt` has the roles (`Heading`, `Title`, `ProseLines`, `Label`, `Hint`, `Code`). A block of text takes the height its screen was composed for, not the one the font's metrics would give it, so changing a face does not move a layout.
