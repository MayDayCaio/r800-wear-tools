# Screenshots of "Compañero"

`./gradlew :style-companero:testDebugUnitTest` renders the style off-device (Robolectric native
graphics, the real fonts and strings) at the watch's geometry, 360 x 360 px at 300 dpi, and writes

- one PNG per scenario to `launcher/screenshots/style-companero/<group>-<scenario>.png`
  (groups: `home`, `ambient`, `sessions`, `agenda`, `day`, `apps`), and
- contact sheets of six to `launcher/screenshots/style-companero/sheets/` (derived, git-ignored).

Everything outside the round screen is painted grey. Two properties are asserted on every picture
(`judge` in `CompaneroScreenshotTest.kt`): nothing lit in the last 4 px before the round edge, and
in ambient less than 8 % of the screen lit. The look itself is for eyes. Add a scenario with a
`shot("group-name", state, nav, frame, fontScale)` line.

The data is `SampleData` and variations of it (invented, test only). App icons are flat coloured
discs registered with Robolectric's package manager; every fourth app has none, to show the
initial that stands in for it, and `apps-30-no-icons` has none at all.

The mascot is held at one frame of its loop (`frame`), chosen to show the pose: a still cannot
show the typing, the wave or the jump. All scenarios run inside one test method on purpose:
Compose binds its frame clock to the first Robolectric environment.

The always-on mascot is the module's own outline of the core sprite (`ambientSprite`), drawn at
3 px a cell instead of the home view's 5: at 4 and 5 the busiest line and pose go over the 8 % budget
(`ambient-worst-case` is the picture that proves the limit holds).

Not covered by these pictures, and to be checked on the watch: the mascot's motion at 6 fps and
that it stops with the screen off, the steam of the mug, the slow blink of a low battery, the two
steps of rain and snow, haptics and the bezel's step, what TalkBack says, real launcher icons, the
brightness of the dim ambient contour on the AMOLED panel, and opening claudewatch from a tap.
