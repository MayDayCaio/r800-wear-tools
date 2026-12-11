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
long-press anywhere -> style switcher, no swipe-to-dismiss. `Content` is re-keyed per style.
You own everything inside: day view, apps view, bezel handling.

## LauncherState (immutable snapshot)

Rule: `null` = unknown (draw an empty state, never a number); empty list = known, nothing there.

| Field | Type | Null / empty means |
|---|---|---|
| `now` | `ZonedDateTime` | never null; changes each minute |
| `ambient` | `Boolean` | reserved, false for now; when true draw outlines only |
| `homePresses` | `Int` | +1 per Home press while home: `LaunchedEffect(state.homePresses)` -> go to main view |
| `daylight` | `Daylight?` | `sunrise`, `sunset: LocalTime`; `isDay(t)`, `remaining(t): Duration?`, `length` |
| `battery` | `Battery?` | `level` 0..100, `charging` |
| `steps` | `Int?` | no sensor, no permission, or start of day not known yet |
| `events` | `List<CalendarEvent>?` | null = no permission/provider; empty = free next 24 h. Sorted by start |
| `weather` | `Weather?` | offline with nothing newer than 3 h |
| `tech` | `TechState` | `wlanIp: String?`, `tailscaleIp: String?`, `rootLock: RootLock?` (`LOCKED`/`OPEN`) |
| `claude` | `ClaudeSession?` | always null for now (`title`, `status`); render it when present |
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

## Bezel

```kotlin
Modifier.rotaryDetents(enabled = true, haptic = true) { step -> /* +1 clockwise, -1 counter */ }
```
One per screen, on your root node; it takes focus itself and ticks the haptics. Do not mix it with a
Wear lazy list that scrolls by bezel on the same screen. Pure logic: `DetentAccumulator(pixelsPerDetent)`.

## Round screen (`RoundScreen`, clock angles: 0 = 12 o'clock, clockwise, degrees)

`polar(center, radius, clockDegrees): Offset` · `angleOf24h(h, m)` (midnight on top) · `angleOf12h(h, m)`
· `chordWidth(diameter, yFromTop)` · `safeInset(diameter, yFromTop, margin)` (side inset for a text row)
· `inscribedSquareInset(diameter)` (53 px on 360: padding that never clips).

## Look

- `LauncherColors`: `Black` (only background), `Chalk`, `ChalkDim`, `Line`, `Amber` (accent),
  `AmberDeep`, `Vermilion` (warning), `Teal` (ok/connected).
- `LauncherType`: `Display` (clock), `Title`, `Body` (Cormorant, italic for display), `Data`, `Label`
  (JetBrains Mono; write labels in upper case). Families: `LauncherType.Serif`, `LauncherType.Mono`.
- `LauncherStroke`: `Hairline` 1 dp, `Line` 1.5 dp, `Accent` 3 dp. Touch targets >= 48 dp.

## Spanish text (`Es`, pure, unit tested)

`shortDate(date)` "vie 11 dic" · `longDate(date)` "viernes 11 de diciembre" · `time(t)` "16:40"
· `duration(d)` "50 min" / "1 h 08" / "2 h" · `until(now, target)` "en 50 min" / "ahora"
· `ago(now, past)` "hace 22 min" · `daylightLeft(time, daylight)` "queda 1 h 08 de luz" /
"amanece en 1 h 08" / "de noche" · `temperature(c)` "9°" · `percent(n)` "62 %"
· `thousands(n)` "4.812" · `steps(n)` "4.812 pasos".
Any other user-visible word goes in your module's `strings.xml`, in Spanish (Spain).

## Tests

`SampleData.full` (every source answered, Friday 11 Dec 2026 16:40 Madrid), `SampleData.empty`
(nothing answered), `SampleData.now`, `SampleData.apps`. Tests and previews only, never on screen.
Keep view logic in pure functions of `LauncherState` and test those with JUnit4.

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
            Text(Es.shortDate(state.now.toLocalDate()).uppercase(), style = LauncherType.Label, color = LauncherColors.ChalkDim)
            Text(Es.time(state.now.toLocalTime()), style = LauncherType.Display, color = LauncherColors.Chalk)
            state.daylight?.let { Text(Es.daylightLeft(state.now.toLocalTime(), it), style = LauncherType.Data, color = LauncherColors.Amber) }
            val next = state.events?.nextTimed(state.now)
            when {
                state.events == null -> Text(stringResource(R.string.style_dial_no_calendar),      // "sin agenda"
                    Modifier.clickable { actions.requestPermissions() }, style = LauncherType.Data)
                next == null -> Text(stringResource(R.string.style_dial_free), style = LauncherType.Data)   // "nada pendiente"
                else -> Text("${Es.time(next.start.toLocalTime())} · ${Es.until(state.now, next.start)}", style = LauncherType.Data)
            }
        }
    }
}
```
