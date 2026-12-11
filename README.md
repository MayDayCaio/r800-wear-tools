[English](README.md) | [Español](README.es.md) | [Português (Brasil)](README.pt-BR.md)

# r800-wear-tools

[![CI](https://github.com/MayDayCaio/r800-wear-tools/actions/workflows/ci.yml/badge.svg)](https://github.com/MayDayCaio/r800-wear-tools/actions/workflows/ci.yml)

Tools for a 2018 Samsung Galaxy Watch (SM-R800) running the unofficial [Depth118 Wear OS 3.5 port](https://github.com/Depth118/galaxy-watch-wearos), rooted through its developer-mode telnet shell.

| Folder | What it is |
|---|---|
| [`rootctl/`](rootctl) | **Root**, a Wear OS app and tile: shows the root shell state and locks root access from the network |
| [`relojbar/`](relojbar) | **Reloj**, a macOS menu bar app: finds the watch (local network or Tailscale), shows status, mirrors the screen and manages the lock |
| [`watchface/`](watchface) | **Carta celeste**, a watch face with a real sky map and a 24-hour daylight ring |
| [`launcher/`](launcher) | A minimal app launcher |
| [`watch-helper/`](watch-helper) | Patched developer-mode boot script (Wi-Fi recovery, Tailscale routing) |
| [`mockups/`](mockups) | HTML design mockups for the watch faces |

## Security

The developer-mode telnet on port 23 is a root shell **with no password**. The lock (both apps) drops port 23 on every interface but loopback, Wi-Fi and Tailscale included. Trusted IPv4 addresses can be let through. `adb shell` keeps working because it reaches telnet through loopback, and ADB itself needs an authorised key.

The lock state lives on the watch in `/data/misc/reloj/` (root only), so both apps share it and the watch re-applies it at boot:

- `locked`: `1` or `0`
- `trusted`: one IPv4 address per line

If you use Tailscale, you can also restrict who reaches the watch in the [access control policy](https://login.tailscale.com/admin/acls). For example, tag your servers `tag:server` and let only your own devices reach everything:

```json
{
  "tagOwners": { "tag:server": ["autogroup:admin"] },
  "acls": [
    { "action": "accept", "src": ["autogroup:member"], "dst": ["*:*"] },
    { "action": "accept", "src": ["tag:server"], "dst": ["tag:server:*"] }
  ]
}
```

Check it in the policy editor's preview before saving: tagged servers lose access to your personal devices.

## Download

Signed APKs (Root, Carta celeste) and `Reloj.app` are on the [Releases](https://github.com/MayDayCaio/r800-wear-tools/releases) page. `Reloj.app` is ad-hoc signed: the first time, right-click it and choose Open. The release APKs use a different key from local debug builds, so uninstall a debug build first.

## Build

- Watch apps: Android SDK 36, JDK 17. Run `./gradlew testDebugUnitTest assembleDebug` in `rootctl/`, `watchface/` or `launcher/`. Install with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Release builds are signed only when `private/signing/release.properties` exists (not in the repo).
- Mac app: see [`relojbar/README.md`](relojbar/README.md).

## Boot script

[`watch-helper/android-helper.sh`](watch-helper/android-helper.sh) replaces `/oem/r800dev/android-helper.sh` on the watch. [`android-helper.patch`](watch-helper/android-helper.patch) shows the changes against the original:

- no fallback to the helper Wi-Fi mode without its config, which left Wi-Fi dead after a slow boot
- Wi-Fi is toggled every 4 minutes while it is down
- the network root lock is applied before telnet starts listening, so the shell is never reachable from the network during boot
- replies to Tailscale peers go back through the tunnel (`ip rule … pref 9990`)

The original script is part of the Depth118 port (MIT).
