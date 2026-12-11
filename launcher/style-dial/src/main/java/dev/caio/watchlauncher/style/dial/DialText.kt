package dev.caio.watchlauncher.style.dial

import androidx.annotation.StringRes
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.nextTimed

/*
 * Text decisions of the Dial style as pure functions of LauncherState. Every datum that is
 * missing becomes a Spanish empty state from strings.xml; no function here invents a value.
 */

/** A piece of text: already formatted data, or a string resource with its arguments. */
sealed interface DialText {
    data class Plain(val value: String) : DialText
    data class Res(@param:StringRes val id: Int, val args: List<String> = emptyList()) : DialText
}

enum class DialTone {
    /** Regular data. */
    NORMAL,
    /** Secondary data and empty states. */
    DIM,
    /** Needs attention: root open, battery low. */
    WARN,
    /** Healthy: tunnel up, root locked. */
    OK,
}

/** One row: an optional amber [lead] ("17:30") and [parts] joined with " · ". */
data class DialLine(
    val parts: List<DialText>,
    val lead: DialText? = null,
    val tone: DialTone = DialTone.NORMAL,
) {
    constructor(part: DialText, tone: DialTone = DialTone.NORMAL) : this(listOf(part), null, tone)
}

/** The home screen, index on "Hoy". */
data class TodayModel(
    val date: String,
    val time: String,
    val light: DialLine,
    val agenda: DialLine,
    val weather: DialLine,
    val battery: DialLine,
)

/** The centre of the dial for an app or the style switcher. */
data class SlotModel(
    val title: DialText,
    val primary: DialLine,
    val secondary: DialLine?,
    /** Label of the pill that activates the slot. */
    val action: DialText,
)

/** Battery level at or under which the figure turns into a warning (unless charging). */
const val LOW_BATTERY = 15

private fun res(@StringRes id: Int, vararg args: String) = DialText.Res(id, args.toList())
private fun empty(@StringRes id: Int) = DialLine(res(id), DialTone.DIM)

fun todayModel(state: LauncherState): TodayModel = TodayModel(
    date = Es.shortDate(state.now.toLocalDate()).uppercase(),
    time = Es.time(state.now.toLocalTime()),
    light = state.daylight
        ?.let { DialLine(DialText.Plain(Es.daylightLeft(state.now.toLocalTime(), it))) }
        ?: empty(R.string.style_dial_no_light),
    agenda = agendaLine(state, offerPermission = true),
    weather = weatherLine(state),
    battery = batteryLine(state.battery, restingTone = DialTone.DIM),
)

/** "17:30 · Revisión PR", "ahora · Revisión PR", "hoy · Festivo", or why there is nothing to show. */
fun agendaLine(state: LauncherState, offerPermission: Boolean): DialLine {
    val events = state.events ?: return when {
        state.permissions.calendar -> empty(R.string.style_dial_no_calendar)
        offerPermission -> empty(R.string.style_dial_calendar_permission_tap)
        else -> empty(R.string.style_dial_calendar_permission)
    }
    val next = events.nextTimed(state.now)
    if (next != null) {
        val lead = if (next.isOngoing(state.now)) res(R.string.style_dial_now) else DialText.Plain(Es.time(next.start.toLocalTime()))
        return DialLine(listOf(DialText.Plain(next.title)), lead)
    }
    val allDay = events.firstOrNull { it.allDay } ?: return empty(R.string.style_dial_free)
    return DialLine(listOf(DialText.Plain(allDay.title)), res(R.string.style_dial_all_day))
}

/** Second row for the calendar app: "en 50 min · Meet" or "hasta las 18:00 · Meet"; null with no timed event. */
fun agendaDetailLine(state: LauncherState): DialLine? {
    val next = state.events?.nextTimed(state.now) ?: return null
    val whenText = if (next.isOngoing(state.now)) {
        res(R.string.style_dial_until, Es.time(next.end.toLocalTime()))
    } else {
        DialText.Plain(Es.until(state.now, next.start))
    }
    val place = next.location?.trim()?.takeIf { it.isNotEmpty() }?.let { DialText.Plain(it) }
    return DialLine(listOfNotNull(whenText, place), tone = DialTone.DIM)
}

/** "12° · lluvia a las 18", "12° · lluvia ahora", "12° · despejado", "12°". */
fun weatherLine(state: LauncherState): DialLine {
    val weather = state.weather ?: return empty(R.string.style_dial_no_weather)
    val now = state.now.toLocalDateTime()
    val rain = weather.nextRain(now)
    val sky = when {
        rain != null && rain.time.hour == now.hour -> res(R.string.style_dial_rain_now)
        rain != null -> res(R.string.style_dial_rain_at, rain.time.hour.toString())
        else -> weather.condition?.let { res(it.labelRes) }
    }
    return DialLine(listOfNotNull(DialText.Plain(Es.temperature(weather.temperatureC)), sky))
}

/** "máx 14° · mín 6°"; null unless both extremes are known. */
fun weatherRangeLine(state: LauncherState): DialLine? {
    val max = state.weather?.maxC ?: return null
    val min = state.weather?.minC ?: return null
    return DialLine(res(R.string.style_dial_max_min, Es.temperature(max), Es.temperature(min)), DialTone.DIM)
}

/** "62 %", "62 % · carga"; a warning at [LOW_BATTERY] or less while not charging. */
fun batteryLine(battery: Battery?, restingTone: DialTone): DialLine {
    battery ?: return empty(R.string.style_dial_no_battery)
    val parts = listOfNotNull(
        DialText.Plain(Es.percent(battery.level)),
        if (battery.charging) res(R.string.style_dial_charging) else null,
    )
    val low = battery.level <= LOW_BATTERY && !battery.charging
    return DialLine(parts, tone = if (low) DialTone.WARN else restingTone)
}

/** Apps the launcher has live data for; every other app shows how often it was opened from here. */
enum class AppKind { WEATHER, CALENDAR, TAILSCALE, ROOT, SETTINGS, CLAUDE, HEALTH, OTHER }

fun appKind(app: AppInfo): AppKind {
    val pkg = app.packageName.lowercase()
    val label = app.label.lowercase()
    fun pkgHas(vararg words: String) = words.any { it in pkg }
    fun labelIs(vararg words: String) = words.any { label == it || label.startsWith("$it ") }
    return when {
        pkgHas("tailscale") -> AppKind.TAILSCALE
        pkgHas("rootctl") -> AppKind.ROOT
        pkgHas("claude") || labelIs("claude") -> AppKind.CLAUDE
        pkgHas("weather") || labelIs("tiempo", "el tiempo", "clima", "weather") -> AppKind.WEATHER
        pkgHas("calendar") || labelIs("agenda", "calendario", "calendar") -> AppKind.CALENDAR
        pkg == "com.android.settings" || pkgHas(".settings") && labelIs("ajustes", "settings") -> AppKind.SETTINGS
        pkgHas("fitness", "health", "fitbit") || labelIs("pasos", "fit") -> AppKind.HEALTH
        else -> AppKind.OTHER
    }
}

/** "sin abrir todavía", "abierta 1 vez", "abierta 9 veces": the one datum every app has. */
fun usageLine(app: AppInfo): DialLine = when {
    app.launchCount <= 0 -> empty(R.string.style_dial_never_opened)
    app.launchCount == 1 -> DialLine(res(R.string.style_dial_opened_once), DialTone.DIM)
    else -> DialLine(res(R.string.style_dial_opened_times, Es.thousands(app.launchCount)), DialTone.DIM)
}

fun slotModel(slot: DialSlot, state: LauncherState): SlotModel? = when (slot) {
    DialSlot.Today -> null
    DialSlot.Styles -> SlotModel(
        title = res(R.string.style_dial_styles),
        primary = DialLine(res(R.string.style_dial_styles_hint)),
        secondary = DialLine(res(R.string.style_dial_styles_current), DialTone.DIM),
        action = res(R.string.style_dial_choose),
    )
    is DialSlot.App -> appModel(slot.app, state)
}

private fun appModel(app: AppInfo, state: LauncherState): SlotModel {
    val usage = usageLine(app)
    val wifi = state.tech.wlanIp?.let { DialLine(DialText.Plain(it), DialTone.DIM) } ?: empty(R.string.style_dial_no_wifi)
    val (primary, secondary) = when (appKind(app)) {
        AppKind.WEATHER -> weatherLine(state) to (weatherRangeLine(state) ?: usage)
        AppKind.CALENDAR -> agendaLine(state, offerPermission = false) to (agendaDetailLine(state) ?: usage)
        AppKind.TAILSCALE -> state.tech.tailscaleIp
            ?.let { DialLine(res(R.string.style_dial_tunnel_up), DialTone.OK) to DialLine(DialText.Plain(it), DialTone.DIM) }
            ?: (empty(R.string.style_dial_tunnel_down) to usage)
        AppKind.ROOT -> when (state.tech.rootLock) {
            RootLock.LOCKED -> DialLine(res(R.string.style_dial_root_locked), DialTone.OK)
            RootLock.OPEN -> DialLine(res(R.string.style_dial_root_open), DialTone.WARN)
            null -> empty(R.string.style_dial_root_unknown)
        } to wifi
        AppKind.SETTINGS -> batteryLine(state.battery, restingTone = DialTone.NORMAL) to wifi
        AppKind.CLAUDE -> state.claude
            ?.let { DialLine(DialText.Plain(it.title)) to DialLine(DialText.Plain(it.status), DialTone.DIM) }
            ?: (empty(R.string.style_dial_no_session) to usage)
        AppKind.HEALTH -> (state.steps?.let { DialLine(DialText.Plain(Es.steps(it))) } ?: empty(R.string.style_dial_no_steps)) to usage
        AppKind.OTHER -> usage to null
    }
    return SlotModel(DialText.Plain(app.label), primary, secondary, res(R.string.style_dial_open))
}
