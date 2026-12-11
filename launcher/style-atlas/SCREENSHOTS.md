# Screenshots of "Atlas con pestañas"

`./gradlew :style-atlas:testDebugUnitTest` renders the style off-device (Robolectric native
graphics, the real fonts and strings) at the watch's geometry, 360 x 360 px at 300 dpi, and writes

- one PNG per scenario to `launcher/screenshots/atlas/<group>-<scenario>.png`
  (groups: `home`, `ambient`, `turn`, `agenda`, `dia`, `apps`, `all-apps`, `claude`), and
- contact sheets of six to `launcher/screenshots/atlas/sheets/`.

Everything outside the round screen is painted grey. Nothing is asserted: the pictures are for
eyes. The scenarios are listed in `src/test/.../AtlasScreenshotTest.kt`; add one with a
`shot("group-name", state, nav, frozen, fontScale)` line.

The data is `SampleData` and variations of it (invented, test only). App icons are flat coloured
discs registered with Robolectric's package manager; every fourth app has none, to show the
two-letter stand-in, and the `no-icons` scenarios have none at all.

Frames that last an instant on the watch are held still through `AtlasFrozen`: a turn of the
bezel part-way (`turn-*`), the "Hoy" tab at full colour right after it is chosen
(`home-just-chosen`), the large letter of a fast spin (`all-apps-fast-spin`), and the app list
after it gave up waiting (`apps-none`, `all-apps-none`).

All scenarios run inside one test method on purpose: Compose binds its frame clock to the first
Robolectric environment, and a second test method would get no recompositions (no async icons).

Not covered by these pictures, and to be checked on the watch: the motion itself (the 180 ms
turn, the settling of the "Hoy" tab, the wheel's glide and fling, waking from ambient), haptics,
the bezel, and real launcher icons.
