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

## Custom mascot packs

The launcher's two mascot styles (Terminal and Compañero) draw Tic, the launcher's own robot. You can put your own art in his place, for personal use, by copying a pack to the watch. The repository ships no art other than Tic.

One folder per pack, in the launcher's app folder on the watch:

```
/sdcard/Android/data/dev.caio.watchlauncher/files/mascots/
  mypack/
    pack.json        (optional)
    idle.png         (or idle.gif)
    sleeping.png
    typing.gif
    waving.png
    asking.png
    celebrating.png
    unplugged.png
```

- One picture per pose: `sleeping`, `idle`, `typing`, `waving`, `asking`, `celebrating`, `unplugged`, each `.gif` (animated) or `.png` (a horizontal strip of square frames: frame count = width / height). If both exist for a pose, the `.gif` is used. A missing pose uses `idle`; without `idle`, the missing poses show Tic and the pack is listed as incomplete.
- The launcher picks the pose from Claude's state, as it does for Tic:

  | Claude's state | File |
  | --- | --- |
  | no session | `sleeping` |
  | idle | `idle` (`sleeping` at night) |
  | working | `typing` |
  | waiting for you | `waving` |
  | asking for permission | `asking` |
  | done | `celebrating` (`sleeping` at night) |
  | unreachable | `unplugged` |

- `pack.json` is optional: `name` (shown in the switcher, up to 40 characters), `fps` (1 to 12, PNG strips only; GIFs keep their own frame delays), `scale` (`"integer"`, the default: whole-number pixel scaling; `"fit"`: fill the box). Example:

  ```json
  {"name": "My mascot", "fps": 6, "scale": "integer"}
  ```

- Limits: 2 MB and 64 frames per file, GIF canvas up to 1024 x 1024. Pictures are scaled without smoothing (pixel art stays sharp), shrunk if larger than the mascot's box. In always-on mode the first frame is drawn dimmed, still and at half size.
- Asking should look urgent: Tic holds up an exclamation mark, and the launcher draws the same mark over the left edge of your `asking` picture, so leave a little room there.
- A broken file never crashes the launcher: that pose shows Tic and the reason is logged once (`adb logcat -s MascotPacks`).

Open the launcher once after installing it, so the system creates its folder, then copy the pack:

```sh
adb push ./mypack /data/local/tmp/
adb shell "mkdir -p /sdcard/Android/data/dev.caio.watchlauncher/files/mascots/mypack && cp /data/local/tmp/mypack/* /sdcard/Android/data/dev.caio.watchlauncher/files/mascots/mypack/ && rm -r /data/local/tmp/mypack"
```

A direct `adb push` into that folder fails on Android 11 (`remote fchown failed`), so the pack goes through `/data/local/tmp` and is copied with `cp`.

Long-press the home screen to open the style switcher; the page after the styles is **Mascota**: tap it to go from Tic to each pack found. The packs are read again each time the switcher opens and each time the home screen comes back.

You are responsible for having the right to use the images you load.

## Boot script

[`watch-helper/android-helper.sh`](watch-helper/android-helper.sh) replaces `/oem/r800dev/android-helper.sh` on the watch. [`android-helper.patch`](watch-helper/android-helper.patch) shows the changes against the original:

- no fallback to the helper Wi-Fi mode without its config, which left Wi-Fi dead after a slow boot
- Wi-Fi is toggled every 4 minutes while it is down
- the network root lock is applied before telnet starts listening, so the shell is never reachable from the network during boot
- replies to Tailscale peers go back through the tunnel (`ip rule … pref 9990`)

The original script is part of the Depth118 port (MIT).
