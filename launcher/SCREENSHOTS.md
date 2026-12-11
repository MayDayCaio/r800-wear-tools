# Screenshots

Every screen of the launcher is rendered off-device, on the JVM, at the watch's real geometry:
360 x 360 px at 300 dpi (192 dp), round. Robolectric's native graphics draw the real composables
with the real fonts (Radio Canada, Atkinson Hyperlegible Mono) and strings; everything outside the round screen is painted grey, so a pixel
the bezel would clip shows as missing.

```
./gradlew testDebugUnitTest                  # everything, about a minute
./gradlew :style-dial:testDebugUnitTest      # one module
```

| Module | Writes to | Scenarios in | Notes |
|---|---|---|---|
| `:app` (style switcher) | `screenshots/switcher/` | `app/src/test/.../SwitcherScreenshotTest.kt` | asserts the last 4 px before the edge stay dark |
| `:style-tarjetas` | `screenshots/tarjetas/` | `TarjetasScreenshotTest.kt` | asserts ambient lights < 8 % of the screen; see `style-tarjetas/SCREENSHOTS.md` |
| `:style-constelacion` | `screenshots/constelacion/` | `ScreenshotTest.kt`, `ScreenshotData.kt` | see `style-constelacion/SCREENSHOTS.md` |
| `:style-dial` | `screenshots/dial/` | `DialScreenshotTest.kt` | Roborazzi in record mode |
| `:style-terminal` | `screenshots/terminal/` | `TerminalScreenshotTest.kt` | asserts the edge margin and the ambient share |
| `:style-atlas` | `screenshots/atlas/` | `AtlasScreenshotTest.kt` | see `style-atlas/SCREENSHOTS.md` |

Each run deletes and rewrites its module's PNGs. Contact sheets (several scenarios in one image,
captioned) go to `screenshots/<key>/sheets/`; they are derived and git-ignored.

## What the pictures are, and are not

- They are for eyes: look at them next to `mockups/launcher/reference/<key>.png` after every
  visual change. A few properties are asserted (see the table), the look itself is not: there is
  no golden-image comparison, so a test run never fails because a pixel moved.
- The data is `SampleData` and variations of it: invented, for tests only.
- App icons are stand-ins (flat coloured discs); real launcher icons only exist on the watch.
- Not covered, to be checked on the wrist: motion and its timing, haptics, the bezel's step, real
  touch slop, brightness of dim text and hairlines on the AMOLED panel, ambient mode as the
  system drives it, and start-up time.

## Writing a scenario

Each module keeps its own small harness inside its screenshot test (a `shot(name, state, ...)`
function): it builds an activity, sets the composable, forces a 360 x 360 layout, draws the view
into a bitmap and masks the corners. Transient frames (a bezel click part-way) are reached through
a "frozen" parameter of the screen, never by racing the animation clock.

Two things to know:

- Keep all scenarios of a module in one test method. Compose binds its frame clock to the first
  Robolectric environment, and a second method gets no recompositions.
- The first run downloads Robolectric's Android runtime jars to `~/.m2` (network needed once).

The harness is test-only (`testImplementation`): nothing of it reaches the APK.
