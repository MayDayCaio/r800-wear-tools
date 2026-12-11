# :core API for style authors

Package `dev.caio.watchlauncher.core`. A style module depends only on `implementation(project(":core"))`,
which already brings Compose for Wear OS (material3 + foundation 1.5.0) and coroutines.
Test your module alone with `./gradlew :style-<key>:testDebugUnitTest`.

## Your module

One public `object` per module; keep its name, package and `key` (the app registry and the saved
choice depend on them): `dev.caio.watchlauncher.style.<key>.<Key>Style`, string `style_<key>_name`.
Prefix every resource you add with `style_<key>_` (resources of all modules are merged).

```kotlin
interface HomeStyle {
    val key: String                 // "dial"; persisted, never change
    val nameRes: Int                // @StringRes, Spanish name for the switcher
    @Composable fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier)
}
interface LauncherActions {
    fun launch(app: AppInfo)        // starts the app and counts the launch
    fun openStyleSwitcher()         // REQUIRED as an entry of your apps view
    fun requestPermissions()        // offer it where a datum is null for lack of permission
    fun refresh()
}
```

The host (`:app`) already gives you: `LauncherTheme`, a black window, back press (does nothing),
long-press anywhere -> style switcher, no swipe-to-dismiss, and the ambient (always-on) signal in
`state.ambient`. `Content` is re-keyed per style. You own everything inside: day view, apps view,
bezel handling.

Six styles are registered, in the switcher's order: `tarjetas`, `constelacion`, `dial`, `terminal`,
`atlas`, `companero`. A new style adds four things in `:app`: its module in `app/build.gradle.kts`,
its object in `StyleRegistry.styles`, its card in `SwitcherModel.kt` (`styleCard`: a line of 32
characters at most, string `switcher_about_<key>`, and a `StyleEmblem` of its own) and the drawing
of that emblem in `StyleSwitcher.kt` (`drawEmblem`). `SwitcherModelTest` fails while a registered
style has no line or shares an emblem.

## LauncherState (immutable snapshot)

Rule: `null` = unknown (draw an empty state, never a number); empty list = known, nothing there.

| Field | Type | Null / empty means |
|---|---|---|
| `now` | `ZonedDateTime` | never null; changes each minute |
| `ambient` | `Boolean` | true while the screen is always-on: see "Ambient" below |
| `homePresses` | `Int` | +1 per Home press while home: `LaunchedEffect(state.homePresses)` -> go to main view |
| `daylight` | `Daylight?` | `sunrise`, `sunset: LocalTime`; `isDay(t)`, `remaining(t): Duration?`, `length` |
| `battery` | `Battery?` | `level` 0..100, `charging` |
| `steps` | `Int?` | no sensor, no permission, or the day's count cannot be known (first day, gap of days); survives a restart |
| `events` | `List<CalendarEvent>?` | null = no permission/provider; empty = free next 24 h. Sorted by start |
| `weather` | `Weather?` | offline with nothing newer than 3 h |
| `tech` | `TechState` | `wlanIp: String?`, `tailscaleIp: String?`, `rootLock: RootLock?` (`LOCKED`/`OPEN`) |
| `claude` | `ClaudeSession?` | the most urgent Claude Code session; null = none known (see "Claude sessions") |
| `claudeState` | `ClaudeState` | never null: `link` says why, `sessions` may be empty |
| `apps` | `List<AppInfo>` | alphabetical; empty until first load |
| `permissions` | `Permissions` | `calendar`, `activity`, `allGranted` |

- `CalendarEvent(title, start, end: ZonedDateTime, allDay, location: String?)`, `isOngoing(now)`;
  `events.nextTimed(now)` = ongoing or next non-all-day event.
- `Weather(temperatureC, condition: WeatherCondition?, isDay, windKmh, minC, maxC, hourly, fetchedAt)`;
  `upcoming(now.toLocalDateTime(), n)`, `nextRain(now.toLocalDateTime(), threshold = 50)`.
  `HourForecast(time: LocalDateTime, temperatureC?, precipitationProbability?, condition?)`.
  `WeatherCondition.labelRes` is the Spanish label ("despejado", "lluvia"...), `isWet`.
- `AppInfo(label, packageName, activityName, launchCount)`, `key` (unique, use as list key).
  `apps.alphabetical()`, `apps.mostUsed()`. Icon: `rememberAppIcon(app, size = 48.dp): ImageBitmap?`
  (null while loading or missing: draw the initial letter instead).

## Claude sessions

The companion app claudewatch exposes the Mac's Claude Code sessions through a read-only provider
(`content://dev.caio.claudewatch.state/urgent`). `:core` reads it off the main thread while the
home is visible and not ambient: once when the home shows, again whenever the provider notifies a
change (it does only while the companion's alerts are on) and every 60 s otherwise
(`LauncherRepository.CLAUDE_REFRESH_MILLIS`). `:core`'s manifest carries what that needs, merged
into the app: `<uses-permission android:name="dev.caio.claudewatch.permission.READ_STATE" />` and
`<queries><provider android:authorities="dev.caio.claudewatch.state" /></queries>`.

```kotlin
state.claude            // ClaudeSession? = state.claudeState.urgent
state.claudeState       // ClaudeState(link, sessions, finishedAt)
state.mascotMood        // MascotMood at state.now
state.night             // true from 23:00 to 07:00 (isNight(time))
```

- `ClaudeSession(title, status, project?, state, activity?, lastMessage?, pendingUntil?)`.
  `status` is a short Spanish phrase ready to draw: "pide permiso", "te espera", "trabajando",
  "en reposo", "sin datos" (`Es.claudeStatus`). `state` is the enum: `WAITING`, `WORKING`, `IDLE`,
  `UNKNOWN`. `pendingSecondsLeft(now: Instant): Int?` counts a permission request down; null
  without one or once expired.
- `ClaudeState.sessions` is sorted: open permission requests, waiting, working, idle, unknown.
- `ClaudeState.link`:

| `ClaudeLink` | Means | Draw |
|---|---|---|
| `UNKNOWN` | not read yet, or the read failed | nothing, or the empty state |
| `NOT_INSTALLED` | claudewatch is not on the watch | "sin sesión"; do not offer anything |
| `DENIED` | installed, but the read permission is not granted | the empty state |
| `SILENT` | it answered with no session: nothing running, bridge not configured **or** Mac out of reach | "sin sesión" |
| `UNREACHABLE` | the companion said the Mac cannot be reached | the unplugged mascot |
| `ONLINE` | at least one session | the sessions |

- `MascotMood` (one for all sessions, by priority): `UNREACHABLE` (link) · `NONE` (no session) ·
  `ASKING` (a permission request still open) · `WAITING` · `WORKING` · `DONE` (a turn ended less than 3 min ago,
  `CLAUDE_DONE_WINDOW`) · `IDLE`.
- In ambient the provider is read only on the minute tick, and only while the mood is `ASKING`,
  `WAITING`, `WORKING` or `DONE` (`MascotMood.staleInAmbient`); quiet moods keep the last state seen.

What claudewatch sends (its README has the full contract):

| Column / extra | Meaning | Used for |
|---|---|---|
| `title`, `status` | every non-ended session, most urgent first (8 at most) | the sessions |
| `pending_seconds` | seconds left on an open permission request, on a `waiting` row | `ASKING` |
| `idle_seconds` | on an `idle` row, seconds since that turn ended, when the companion knows | `DONE` even if the launcher did not see it end |
| extra `link` | `online`, `unreachable`, `unconfigured` | `UNREACHABLE` |

It sends no project, activity or message, on purpose: any app on the watch may hold the read
permission. The reader still accepts `project`, `activity` and `last_message` if a provider sends
them. Rows without a title or with status `ended` are dropped; texts are cut to 240 characters.
`DONE` uses the newest of: the moment the launcher saw a session go working -> idle, and
`now - idle_seconds` of any idle row.

## Mascot (Tic)

An original pixel-art character of this project, drawn in code on a 22 x 22 grid: a round-headed
little robot with a lamp on its antenna, a dark visor with two lit eyes, ears and mittens. Any
style may use it and tint it. It is not, and must not be turned into, a likeness of any brand's
mascot or logo: whatever the tint, keep the antenna, the visor and the eyes on it (they are what
makes it this character), and do not draw it without them or as a bare coloured block.

```kotlin
Mascot(
    mood = state.mascotMood, night = state.night, ambient = state.ambient,
    palette = MascotPalette(body = LauncherColors.Chalk, accent = LauncherColors.Amber),
    pixelPx = 4,                         // real pixels per cell: 4 -> 88 px, 3 -> 66 px
)
```

- That overload keeps its own clock (6 fps, `MASCOT_FPS`): only the mascot node is redrawn, it
  stops when the activity is not resumed (screen off, another app) and in ambient.
- `Mascot(mood, frame = n, ...)` and `Mascot(pose, frame = { n }, ...)` draw a frame you choose
  (tests, screenshots, a style with its own clock: `rememberMascotFrame(fps, running): State<Int>`).
- `ambient = true` draws one still contour per pose with dim eyes (`mascotAmbient(pose)`); one
  mascot at 4 px lights about 1.2 % of the screen. Shift it with the rest of your ambient block.
- Size: `MASCOT_GRID * pixelPx` px square (22 cells; the character is about 14 x 19 of them, the
  rest is room for its arms, jumps and props). Use 3 or 4 px a cell: 2 px (44 px) is too small to
  read the pose on the wrist. Keep `pixelPx` an integer; never scale the node.
- `MascotPalette(body, accent, shade, eye, ink, light, ambient, ambientEye)`: give `body` and
  `accent`, the rest derives (shade = body darkened, eyes = accent, light = accent towards white).

| Mood | Pose (`mascotPose(mood, night)`) | What it does | Loop |
|---|---|---|---|
| `NONE`; `IDLE`/`DONE` at night | `SLEEPING` | sits, eyes shut, lamp out, breathes, z's drift up | 5.3 s |
| `IDLE` | `IDLE` | breathes, blinks, looks left and right, reads a book, stretches | 16 s |
| `WORKING` | `TYPING` | hands alternate on a keyboard (keys and a space bar), lines of text grow, stops to think | 8 s |
| `WAITING` | `WAVING` | one arm up, waving calmly; two ticks trail the mitten so a still reads as a wave | 4 s |
| `ASKING` | `ASKING` | waves fast, hops, lamp flashes, "!" beside it | 2 s |
| `DONE` | `CELEBRATING` | jumps with both arms up among confetti | 2 s |
| `UNREACHABLE` | `UNPLUGGED` | lamp out, its own loose plug held at the waist with the lead on the floor, "?" above | 6 s |

A pose alone does not say why: next to `ASKING`, `WAITING` and `UNPLUGGED` a style also writes
the state in words ("pide permiso", "te espera", "sin conexión"). The first second of `SLEEPING`
(frames 0-7) has no "z" yet: a still picture of it should use frame 12.

Pure and testable: `mascotFrame(pose, frame): MascotFrame` (22 strings of `MascotCell` characters),
`mascotPeriod(pose)`, `mascotFrameAt(elapsedMillis, fps)`. Pictures of every pose, mood, palette
and the ambient contours are written to `screenshots/mascot/` by `:core:testDebugUnitTest`
(`MascotScreenshotTest`; whole animations frame by frame under `screenshots/mascot/sheets/`).

## Custom mascot packs

The owner can put their own art in Tic's place, for personal use: a pack is a folder on the watch,
`<getExternalFilesDir(null)>/mascots/<pack>/` = `/sdcard/Android/data/dev.caio.watchlauncher/files/mascots/<pack>/`
(no permission needed for the app to read it). The system creates `files/` as 0700, so the launcher
chmods `files/` and `mascots/` to 2770 when it scans: adb's shell shares their group and can then
create folders there. Checked on the watch (Android 11): `adb push` straight into the folder fails
with `remote fchown failed`, while pushing to `/data/local/tmp` and copying with `cp` works; the README
gives those commands. The repository ships no
art but Tic; tests generate their own coloured blocks. User guide: "Custom mascot packs" in the
repository's README.

- Files: one per pose, `mascotPackFileBase(pose)` + `.gif` (animated) or `.png` (a horizontal strip
  of square frames, `stripFrameCount(w, h)` = w / h). A GIF wins over a PNG of the same pose; names
  are matched without case. A pose without a file uses idle's; without idle, those poses are Tic
  and the pack is incomplete (`MascotPackInfo.complete`). Moods map to files through `mascotPose(mood, night)`,
  exactly like Tic (`MascotPackInfo.fileFor(mood, night)`).
- `pack.json` (optional, lenient, `parseMascotPackConfig`): `name` (40 chars), `fps` (1..12, PNG
  strips; GIFs keep their delays, 0/1 hundredths read as 100 ms), `scale` `"integer"` (default:
  the largest whole factor that fits) or `"fit"` (`mascotPackDrawSize`).
- Limits: 2 MB (`MASCOT_PACK_MAX_BYTES`) and 64 frames (`MASCOT_PACK_MAX_FRAMES`) per file, GIF canvas
  1024 x 1024, and every GIF frame inside its canvas (checked before its pixels are allocated). A
  refused, corrupt, missing or unreadable file is logged once (tag `MascotPacks`) and that pose is
  Tic; nothing throws.
- `MascotPackStore(root)`: `scan()` (names and pack.json only, off the main thread), `source(info)`,
  `load(info, pose, box)` (blocking decode, frames shrunk nearest-neighbour to fit `box`), `cached(...)`
  (memory only). An LRU cache of 4 MB holds decoded frames. One pose may take at most half of it once
  decoded: frames that would take more are shrunk (logged once), so every pose stays cacheable. The
  drawing holds the strips on screen too, so the worst case is about the cache plus one evicted strip
  per box on screen (2 MB each). A file changed through adb is decoded again after the next scan. GIFs go through `GifDecoder` (pure Kotlin): `ImageDecoder` gives only a GIF's
  first frame, `AnimatedImageDrawable` cannot pick a frame, and `Movie` returns null under Robolectric.
- Choice: SharedPreferences `launcher`, key `mascot` = `"tic"` (`MASCOT_TIC`) or a pack's folder name;
  `resolveMascotChoice`, `mascotChoices`, `nextMascotChoice` (Tic first, then packs by folder name;
  an unknown or removed pack is Tic). The switcher's "Mascota" page cycles it; the host rescans on
  every resume and each time the switcher opens (one store, scans never overlap), and provides the result as `LocalMascotChoice`: `MascotChoice.Tic`,
  `Pending` (a pack is saved and the first scan is running: nothing drawn, so Tic does not flash) or
  `Pack(source)`. Without the host (tests, previews) it is Tic.

```kotlin
ChosenMascot(mood, modifier, palette, pixelPx, night, ambient)          // own clock, like Mascot(mood, ...)
ChosenMascot(pose, frame = { n }, modifier, palette, pixelPx, ambient,
    animate = running, size = null, askMark = true, tic = null)          // a style that owns the clock
```

- Use it wherever a style draws Tic: same box (`MASCOT_GRID * pixelPx` px square, or `size`), so
  layouts need no change. `palette` and `frame` only apply to Tic; `tic` lets a style keep its own way
  of drawing him in that spot (Compañero's head crop and ambient contour).
- A pack is centred in the box, nearest neighbour (`FilterQuality.None`) on whole pixels, decoded on
  `Dispatchers.IO` (the box stays empty until then). It animates on its own `rememberMascotFrame`
  at the pack's pace only while `animate`, not ambient and RESUMED.
- Ambient: the pose's first frame, still, at about 40 % luminance, fitted to half the box's side (the
  art is unchanged, only a smaller whole scale), so a filled picture keeps the always-on screen within
  the styles' budget (under 8 % lit).
- Asking: Tic's "!" is part of his asking pose, so with a pack `ChosenMascot` draws the same mark over
  the box's left edge in `palette.accent` (dimmed in ambient). `askMark = false` where the style shows
  its own (Compañero's sessions header).
- Terminal and Compañero draw the chosen mascot; Pictures: `screenshots/mascot-packs/` (`MascotPackScreenshotTest`)
  and `pack*` scenarios of both styles and `mascot-*` of the switcher.

## Ambient (always-on)

The host sets `state.ambient` through `androidx.wear`'s `AmbientLifecycleObserver`. While it is true:

- every source is paused and `now` moves about once a minute (the system's ambient update), so
  nothing may animate and no coroutine of yours should expect to run on time;
- draw the day view only, sparse: dim text and hairlines on true black, no fills, no app list
  (the styles keep under about 8 % of the pixels lit, and shift the lit block a few pixels each
  minute against burn-in);
- pass `enabled = !state.ambient` to `rotaryDetents`, and return to your main view when it turns
  true (`LaunchedEffect(state.ambient)`).

If the system image has no wearable ambient support the flag simply stays false.

## Bezel

```kotlin
Modifier.rotaryDetents(enabled = true, haptic = true) { step -> /* +1 clockwise, -1 counter */ }
```
One per screen, on your root node; it takes focus itself and ticks the haptics. Do not mix it with a
Wear lazy list that scrolls by bezel on the same screen. Pure logic: `DetentAccumulator(pixelsPerDetent)`.
With `haptic = true` every click ticks, also one that changes nothing (the end of a list): if your
view has ends, pass `haptic = false` and tick yourself only when the step moved something
(`view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)`).

## Round screen (`RoundScreen`, clock angles: 0 = 12 o'clock, clockwise, degrees)

`polar(center, radius, clockDegrees): Offset` · `angleOf24h(h, m)` (midnight on top) · `angleOf12h(h, m)`
· `chordWidth(diameter, yFromTop)` · `safeInset(diameter, yFromTop, margin)` (side inset for a text row)
· `inscribedSquareInset(diameter)` (53 px on 360: padding that never clips).

## Look

- `LauncherColors`: `Black` (only background), `Chalk`, `ChalkDim`, `Line`, `Amber` (accent),
  `AmberDeep`, `Vermilion` (warning), `Teal` (ok/connected).
- Type: see "Type" below.
- `LauncherStroke`: `Hairline` 1 dp, `Line` 1.5 dp, `Accent` 3 dp.

## Type

Tarjetas, Constelación, Dial and Atlas keep the layouts their owner approved: in them only the
typeface changed (family, weight, width, letter-spacing, figures), and text that was too small
grew where it fitted or got weight 600 or more.

Terminal (remodelled) and Compañero (new) follow the floors for new layouts, which any later
layout must follow too:

- nothing meant to be read under 12 sp (22.5 px);
- reading text and data at 14 sp (26 px) or more, small text at weight 500 or more;
- the one thing that matters now at 18 sp (34 px) or more;
- touch targets of 64 px or more;
- fewer, larger things on a view: the rest goes to another view one bezel click away.

Families (variable fonts in `:core`, SIL OFL 1.1, licences in `res/raw/ofl_*.txt`):

| Token | Face | Axes | Use |
|---|---|---|---|
| `LauncherType.Sans` | Radio Canada, width 100 | wght 300-700 | everything |
| `LauncherType.SansCondensed` | Radio Canada, width 75 | wght 300-700 | a long label that must stay on one line |
| `LauncherType.sans(width)` | Radio Canada, any width 75..100 | wght 300-700 | fit a line: narrow it before truncating |
| `LauncherType.Mono` | Atkinson Hyperlegible Mono | wght 300-800 | Terminal style, columns that must align |

- Weight: set `fontWeight` (`Normal` 400, `Medium` 500, `SemiBold` 600, `Bold` 700; mono also
  `ExtraBold` 800; `Light` 300 exists in both faces for an ambient clock only). Every listed weight is the real cut. Radio Canada stops at 700: 800 gives Bold.
- Width: pick the family, `fontFamily = LauncherType.sans(84f)`. Families are cached; do not build
  your own `FontFamily` from `R.font.*`. The one exception is text drawn with an Android `Paint`
  (the Atlas rail labels on a curved path), which builds its `Typeface` from `R.font.radio_canada_vf`.
- Figures: both faces draw tabular lining figures by default. `LauncherType.TABULAR_FIGURES`
  (`"tnum, lnum"`) or `style.tabular()` keeps a clock or a column explicit about it. The mono zero
  is slashed and the sans zero is not: do not mix mono figures into a sans style.
- No italic. A line that used to be italic keeps its role through weight and colour:
  `with(LauncherType) { Body.accent() }` (SemiBold, amber; pass another colour if needed).

Roles (sp at font scale 1.0; px on this watch = sp x 1.875, `LauncherType.PX_PER_SP`):

| Role | sp | px | Family | Weight | Width | For |
|---|---|---|---|---|---|---|
| `Time` | 60 | 112.5 | Sans | 600 | 88 | the clock alone on its screen |
| `TimeAmbient` | 60 | 112.5 | Sans | 300 | 88 | the same clock in ambient: only the weight changes |
| `TimeSmall` | 44 | 82.5 | Sans | 600 | 92 | the clock sharing a card |
| `TimeMono` | 30 | 56.25 | Mono | 700 | - | the clock of a mono style |
| `Title` | 18 | 33.75 | Sans | 600 | 84 | the one thing that matters now |
| `Body` | 15 | 28.1 | Sans | 500 | 90 | words next to a figure, list rows |
| `Data` | 15 | 28.1 | Sans | 600 | 95 | figures |
| `DataMono` | 14 | 26.25 | Mono | 600 | - | rows of a mono style (700 for emphasis) |
| `Label` | 13 | 24.4 | Sans | 600 | 92 | short header labels, lowercase |

Floors (pinned by `LauncherTypeTest`):

- nothing under 12 sp = 22.5 px (`LauncherType.MIN_TEXT_SP`);
- text meant to be read at 14 sp = 26 px or more (`LauncherType.READING_TEXT_SP`);
- anything between the two is weight 600 or more;
- no weight under 400, except the ambient clock (300, very large numerals only).

`:core` is the only module that bundles fonts: `res/font/radio_canada_vf.ttf` and
`res/font/atkinson_hyperlegible_mono_vf.ttf`. No style module has a `res/font` of its own, and the
app keeps both licence texts through `app/res/raw/keep.xml`.

## This screen (measured on the watch)

360 x 360 physical px at 300 dpi: density 1.875, so the screen is only 192 x 192 dp. The mock-ups
are 360 units wide: 1 unit = 1 px. Lay out in those units (`side / 360`), not in dp guesses.

- Text meant to be read at a glance: 26 px (14 sp, about 2.2 mm) or more; 22.5 px (12 sp) is the
  floor, and only with weight 600 or more. See "Type".
- Touch targets: at least 64 px (about 34 dp) in both directions, the main action larger. The
  usual 48 dp would be 90 px, a quarter of the screen.
- Keep the last 4 px before the round edge dark: the bezel lip hides them.
- Font scale: turn a pixel size into sp with the density itself, `with(density) { px.toSp() }`.
  Never divide by `fontScale`: above 1.0 Compose scales large text less than small text, so the
  division makes big text shrink. Cap the scale you honour (the styles use 1.15) and decide what
  does not grow at all (the clock).
- Compose does not shrink a text line below the font's natural height: a line with a
  `lineHeight` smaller than its size still measures taller. Size such lines yourself.
- Cold start costs seconds on this watch: compose the apps view only when it is opened, load icons
  only for what is visible, and animate nothing at rest.

## Spanish text (`Es`, pure, unit tested)

`shortDate(date)` "vie 11 dic" · `longDate(date)` "viernes 11 de diciembre" · `time(t)` "16:40"
· `duration(d)` "50 min" / "1 h 08" / "2 h" · `until(now, target)` "en 50 min" / "ahora"
· `ago(now, past)` "hace 22 min" · `daylightLeft(time, daylight)` "queda 1 h 08 de luz" /
"amanece en 1 h 08" / "de noche" · `temperature(c)` "9°" / "−2°" (true minus, U+2212) · `percent(n)` "62 %"
· `thousands(n)` "4.812" · `steps(n)` "4.812 pasos".
Any other user-visible word goes in your module's `strings.xml`, in Spanish (Spain).

## Tests

`SampleData.full` (every source answered, Friday 11 Dec 2026 16:40 Madrid), `SampleData.empty`
(nothing answered), `SampleData.now`, `SampleData.apps`, `SampleData.claude(mood)` (`full` with the
bridge in the state that gives that mood). Tests and previews only, never on screen.
Keep view logic in pure functions of `LauncherState` and test those with JUnit4.
Every module also renders its screens off-device under `screenshots/`: see `SCREENSHOTS.md`.

## Example

```kotlin
object DialStyle : HomeStyle {
    override val key = "dial"
    override val nameRes = R.string.style_dial_name

    @Composable
    override fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier) {
        var index by remember { mutableIntStateOf(0) }           // 0 = today, 1.. = apps, last = switcher
        val apps = remember(state.apps) { state.apps.mostUsed() }
        LaunchedEffect(state.homePresses) { index = 0 }
        Column(
            modifier.fillMaxSize().background(LauncherColors.Black)
                .rotaryDetents { step -> index = (index + step).coerceIn(0, apps.size + 1) },
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(Es.shortDate(state.now.toLocalDate()), style = LauncherType.Label, color = LauncherColors.ChalkDim)
            Text(Es.time(state.now.toLocalTime()), style = LauncherType.Time, color = LauncherColors.Chalk)
            state.daylight?.let { Text(Es.daylightLeft(state.now.toLocalTime(), it), style = with(LauncherType) { Body.accent() }) }
            val next = state.events?.nextTimed(state.now)
            when {
                state.events == null -> Text(stringResource(R.string.style_dial_no_calendar),      // "sin agenda"
                    Modifier.clickable { actions.requestPermissions() }, style = LauncherType.Body)
                next == null -> Text(stringResource(R.string.style_dial_free), style = LauncherType.Body)   // "nada pendiente"
                else -> Text("${Es.time(next.start.toLocalTime())} · ${Es.until(state.now, next.start)}", style = LauncherType.Body)
            }
        }
    }
}
```
