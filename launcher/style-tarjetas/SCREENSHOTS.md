# Screenshots of "Pila de tarjetas"

`./gradlew :style-tarjetas:testDebugUnitTest` renders the style off-device (Robolectric native
graphics, the real fonts and strings) at the watch's geometry, 360 x 360 px at 300 dpi, and writes

- one PNG per scenario to `launcher/screenshots/tarjetas/<group>-<scenario>.png`
  (groups: `home`, `weather`, `body`, `notices`, `turn`, `apps`, `ambient`), and
- contact sheets of six to `launcher/screenshots/tarjetas/sheets/`.

Everything outside the round screen is painted grey. The pictures are for eyes, next to
`mockups/launcher/reference/tarjetas.png`; one thing is asserted: every `ambient-*` frame must
light less than 8 % of the round screen (the share is printed per frame), so the always-on screen
cannot grow back into a full card. The scenarios are listed in
`src/test/.../TarjetasScreenshotTest.kt`; add one with a `shot("group-name", state, nav, position)` line.

- `turn-<from>-to-<to>-a|b|c` are three frames inside each bezel step (early, middle, late): look
  there for overlapping faces, cut text and empty cards.
- `ambient-from-notices` and `ambient-from-apps` prove the always-on screen is the same wherever
  the stack was; `ambient-next-minute` shows the burn-in shift against `ambient-full`.
- `*-font-small` and `*-font-large` run at system font scales 0.85 and 1.3, which the style clamps
  to 0.9 and 1.15.
- `home-watch-scale*` run at 1.06, the scale measured on a capture of the real watch (its type
  is about 6 % wider than the renders at 1): look there for anything cut in the weather chip.

The data is `SampleData` and variations of it (invented, test only). The weather fixtures are
built by `weatherOf(...)` so that condition, day/night, hourly temperatures and rain agree with
each other. App icons are flat coloured discs registered with Robolectric's package manager;
every third app has none, to show the initial-letter fallback.

All scenarios run inside one test method on purpose: Compose binds its frame clock to the first
Robolectric environment, and a second test method would get no recompositions (no async icons).
