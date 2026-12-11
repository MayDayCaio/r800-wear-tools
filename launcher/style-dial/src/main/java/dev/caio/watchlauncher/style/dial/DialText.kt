package dev.caio.watchlauncher.style.dial

import androidx.annotation.StringRes
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.nextTimed
import java.time.Duration

/*
 * Text decisions of the Dial style as pure functions of LauncherState. The rule: show what exists.
 * A datum that is missing is left out, or becomes one quiet Spanish line from strings.xml when its
 * absence is itself worth knowing; no function here invents a value.
 */

/** A piece of text: already formatted data, or a string resource with its arguments. */
sealed interface DialText {
    data class Plain(val value: String) : DialText
    data class Res(@param:StringRes val id: Int, val args: List<String> = emptyList()) : DialText
}

enum class DialTone {
    /** Regular data. */
    NORMAL,
    /** Meant to be read, but not data: a prompt. */
    SOFT,
    /** Secondary data and empty states. */
    DIM,
    /** Needs attention: root open, tunnel down. */
    WARN,
    /** Healthy: tunnel up, root locked. */
    OK,
}

/**
 * One row: an optional amber [lead] ("17:30"), then [parts] joined with " · ". [leadJoin] is what
 * stands between the lead and the rest. [mono] rows are addresses: they keep the monospaced face.
 */
data class DialLine(
    val parts: List<DialText>,
    val lead: DialText? = null,
    val tone: DialTone = DialTone.NORMAL,
    val leadJoin: String = SEPARATOR,
    val mono: Boolean = false,
) {
    constructor(part: DialText, tone: DialTone = DialTone.NORMAL, mono: Boolean = false) :
        this(listOf(part), null, tone, SEPARATOR, mono)

    companion object {
        const val SEPARATOR = " · "
    }
}

/** The battery beside the date: a small glyph and the bare figure. */
data class BatteryBadge(val level: Int, val charging: Boolean) {
    /** A warning at [LOW_BATTERY] or less, unless it is charging. */
    val low: Boolean get() = level <= LOW_BATTERY && !charging
}

/** The home screen, index on "Hoy". Anything null or absent is simply not drawn. */
data class TodayModel(
    val date: String,
    val time: String,
    val battery: BatteryBadge?,
    /** "queda 1 h 08 de luz"; null when the sun times are unknown. */
    val light: DialLine?,
    /** True between sunset and sunrise: the light line and its arc turn from amber to grey. */
    val night: Boolean,
    /** At most two rows under the rule: the agenda, then the weather. */
    val rows: List<DialLine>,
    /** The one line the ambient screen keeps: an event that is near, else the light. */
    val ambientLine: DialLine?,
    /** True when [ambientLine] is the light line (it is then set like [light]). */
    val ambientIsLight: Boolean,
)

/** The centre of the dial for an app or the style switcher. */
data class SlotModel(
    val title: DialText,
    /** Live data of the app: none, one or two rows. */
    val rows: List<DialLine>,
    /** Label of the pill that activates the slot. */
    val action: DialText,
)

/** Battery level at or under which the figure turns into a warning (unless charging). */
const val LOW_BATTERY = 15

/** The ambient screen names the next event only when it starts within this long (or is on now). */
val AMBIENT_EVENT_HORIZON: Duration = Duration.ofHours(2)

private fun res(@StringRes id: Int, vararg args: String) = DialText.Res(id, args.toList())
private fun quiet(@StringRes id: Int) = DialLine(res(id), DialTone.DIM)

fun todayModel(state: LauncherState): TodayModel {
    val time = state.now.toLocalTime()
    val light = state.daylight?.let { DialLine(DialText.Plain(Es.daylightLeft(time, it))) }
    val near = state.events?.nextTimed(state.now)?.takeIf {
        it.isOngoing(state.now) || Duration.between(state.now, it.start) <= AMBIENT_EVENT_HORIZON
    }
    return TodayModel(
        date = Es.shortDate(state.now.toLocalDate()).uppercase(),
        time = Es.time(time),
        battery = state.battery?.let { BatteryBadge(it.level, it.charging) },
        light = light,
        night = state.daylight?.isDay(time) == false,
        rows = todayRows(state),
        ambientLine = if (near != null) agendaLine(state, home = true) else light,
        ambientIsLight = near == null,
    )
}

/**
 * The rows under the rule of the home screen: the agenda, then the weather if it is known.
 * With no source answered at all there is one quiet line instead of a list of apologies, and the
 * offer to allow the calendar when that is what is missing.
 */
fun todayRows(state: LauncherState): List<DialLine> {
    val nothing = state.daylight == null && state.weather == null && state.events == null
    if (nothing) {
        return listOfNotNull(
            quiet(R.string.style_dial_nothing_yet),
            allowCalendarLine().takeUnless { state.permissions.calendar },
        )
    }
    return listOfNotNull(agendaLine(state, home = true), weatherLine(state))
}

/** "permitir agenda", the verb in amber: the one thing on the home screen that asks for a tap. */
private fun allowCalendarLine() = DialLine(
    parts = listOf(res(R.string.style_dial_allow_calendar_what)),
    lead = res(R.string.style_dial_allow_calendar_verb),
    tone = DialTone.SOFT,
    leadJoin = " ",
)

/**
 * "17:30 · Revisión PR", "ahora · Revisión PR", "hoy · Festivo", "nada pendiente", or why there is
 * nothing to show. At [home] a missing permission is an offer ("permitir agenda"); under the
 * calendar app it is a status, because there the pill is the offer.
 */
fun agendaLine(state: LauncherState, home: Boolean): DialLine {
    val events = state.events ?: return when {
        state.permissions.calendar -> quiet(R.string.style_dial_no_calendar)
        home -> allowCalendarLine()
        else -> quiet(R.string.style_dial_calendar_permission)
    }
    val next = events.nextTimed(state.now)
    if (next != null) {
        val lead = if (next.isOngoing(state.now)) res(R.string.style_dial_now) else DialText.Plain(Es.time(next.start.toLocalTime()))
        return DialLine(listOf(DialText.Plain(next.title)), lead)
    }
    val allDay = events.firstOrNull { it.allDay } ?: return quiet(R.string.style_dial_free)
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

/** "12° · lluvia a las 18", "12° · lluvia ahora", "12° · despejado", "12°"; null when the weather is unknown. */
fun weatherLine(state: LauncherState): DialLine? {
    val weather = state.weather ?: return null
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

/** "batería 62 %", "batería 62 % · cargando"; a warning when low. Null when the level is unknown. */
fun batteryLine(battery: Battery?): DialLine? {
    battery ?: return null
    val badge = BatteryBadge(battery.level, battery.charging)
    val parts = listOfNotNull(
        res(R.string.style_dial_battery, Es.percent(battery.level)),
        if (battery.charging) res(R.string.style_dial_charging) else null,
    )
    return DialLine(parts, tone = if (badge.low) DialTone.WARN else DialTone.NORMAL)
}

/**
 * The state of a Claude session in a fixed vocabulary, so the row never needs cutting:
 * "espera respuesta", "trabajando", "terminado", each with "hace 22 min" when the source says
 * when. A status that says none of that is shown as it comes.
 */
fun claudeStatus(status: String): DialLine {
    val text = status.trim().lowercase()
    val ago = AGO.find(text)?.value?.let { DialText.Plain(it) }
    val state = when {
        WAITING.any { it in text } -> res(R.string.style_dial_claude_waiting)
        WORKING.any { it in text } -> res(R.string.style_dial_claude_working)
        DONE.any { it in text } -> res(R.string.style_dial_claude_done)
        else -> null
    }
    return when {
        state != null -> DialLine(listOfNotNull(state, ago), tone = DialTone.DIM)
        else -> DialLine(DialText.Plain(status.trim()), DialTone.DIM)
    }
}

private val AGO = Regex("""hace \d+ (?:min|h(?: \d{2})?)""")
private val WAITING = listOf("esper", "wait", "pregunta", "permiso")
private val WORKING = listOf("trabaj", "work", "running", "ejecut", "pensando", "thinking")
private val DONE = listOf("termin", "done", "finish", "complet", "listo")

/** Apps the launcher has live data for; every other app shows its name and nothing else. */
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

/**
 * True while [app]'s datum is missing only because its permission was never granted: then its
 * row says so and its pill asks for it ("Permitir").
 */
fun needsPermission(app: AppInfo, state: LauncherState): Boolean = when (appKind(app)) {
    AppKind.CALENDAR -> state.events == null && !state.permissions.calendar
    AppKind.HEALTH -> state.steps == null && !state.permissions.activity
    else -> false
}

fun slotModel(slot: DialSlot, state: LauncherState): SlotModel? = when (slot) {
    DialSlot.Today -> null
    DialSlot.Styles -> SlotModel(
        title = res(R.string.style_dial_styles),
        rows = listOf(DialLine(res(R.string.style_dial_styles_hint), DialTone.DIM)),
        action = res(R.string.style_dial_choose),
    )
    is DialSlot.App -> appModel(slot.app, state)
}

private fun appModel(app: AppInfo, state: LauncherState): SlotModel {
    val wifi = state.tech.wlanIp?.let { DialLine(DialText.Plain(it), DialTone.DIM, mono = true) } ?: quiet(R.string.style_dial_no_wifi)
    val steps = state.steps
    val rows: List<DialLine> = when (appKind(app)) {
        AppKind.WEATHER -> weatherLine(state)?.let { listOfNotNull(it, weatherRangeLine(state)) }
            ?: listOf(quiet(R.string.style_dial_no_weather))
        AppKind.CALENDAR -> listOfNotNull(agendaLine(state, home = false), agendaDetailLine(state))
        AppKind.TAILSCALE -> state.tech.tailscaleIp
            ?.let { listOf(DialLine(res(R.string.style_dial_tunnel_up), DialTone.OK), DialLine(DialText.Plain(it), DialTone.DIM, mono = true)) }
            ?: listOf(DialLine(res(R.string.style_dial_tunnel_down), DialTone.WARN))
        AppKind.ROOT -> listOf(
            when (state.tech.rootLock) {
                RootLock.LOCKED -> DialLine(res(R.string.style_dial_root_locked), DialTone.OK)
                RootLock.OPEN -> DialLine(res(R.string.style_dial_root_open), DialTone.WARN)
                null -> quiet(R.string.style_dial_root_unknown)
            },
            wifi,
        )
        AppKind.SETTINGS -> listOfNotNull(batteryLine(state.battery), wifi)
        AppKind.CLAUDE -> state.claude
            ?.let { listOf(DialLine(DialText.Plain(it.title.trim())), claudeStatus(it.status)) }
            ?: listOf(quiet(R.string.style_dial_no_session))
        AppKind.HEALTH -> listOf(
            when {
                steps != null -> DialLine(DialText.Plain(Es.steps(steps)))
                needsPermission(app, state) -> quiet(R.string.style_dial_steps_permission)
                else -> quiet(R.string.style_dial_no_steps)
            },
        )
        AppKind.OTHER -> emptyList()
    }
    val action = if (needsPermission(app, state)) R.string.style_dial_allow else R.string.style_dial_open
    return SlotModel(DialText.Plain(app.label), rows, res(action))
}
