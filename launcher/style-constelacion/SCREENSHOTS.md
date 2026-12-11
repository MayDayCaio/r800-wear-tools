# Screenshots of "Constelación"

`./gradlew :style-constelacion:testDebugUnitTest` renders the style off-device (Robolectric native
graphics, the real fonts and strings) at the watch's geometry, 360 x 360 px at 300 dpi, and writes

- one PNG per scenario to `launcher/screenshots/constelacion/<group>-<scenario>.png`
  (groups: `home` for the day, `sky` for the apps), and
- contact sheets of six, at 1.5 x, to `launcher/screenshots/constelacion/sheets/`.

Everything outside the round screen is painted grey, so a clipped pixel shows as missing. The
pictures are for eyes; the assertions in `ScreenshotTest` only cover the interaction (bezel, touch,
Home, ambient, the permission bands). Add a scenario with a `@Test` that calls `show(state)` and
`shot("group-name")`; the apps sky is reached the way the user reaches it, with `bezel(steps)`.

The data is `SampleData` and variations of it, and the app lists of `ScreenshotData` (invented, test
only). The alarm of `sky-live-alarm` is set through the real `AlarmManager` of the test environment.

What the numbers in the code mean: lengths are mockup units, which are physical pixels on the
watch (1.875 px per dp). The lines of the home screen are set at 22.5 px (12 sp) or more, in Radio Canada; the date (20 to
22.5 px) and the apps sky (kicker 21, datum 21, star names 16) have no room for that and are set
semibold or bold. Which stars are named is decided with the box each name had in the system face at
15 px, so the choice of face never changes it; the name is set inside that box. A touch target is at least 64 px,
and a row that does not fit loses its least important part instead of shrinking (`layoutHome`,
`statsCandidates`, `fitName`).
