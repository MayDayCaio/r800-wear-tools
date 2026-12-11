package dev.caio.watchlauncher.style.constelacion

import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.SPANISH
import dev.caio.watchlauncher.core.WeatherCondition
import dev.caio.watchlauncher.core.nextTimed
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Pure text and ring decisions of the style: what each line says for a given LauncherState.
 * Nothing here invents a value: a missing datum becomes one of the Spanish empty states of [Words].
 */

/** The Spanish words of the style, read from strings.xml by the UI and passed in so this file stays pure. */
class Words(
    val noCalendar: String,
    val tapToAllow: String,
    val calendarUnavailable: String,
    val free: String,
    val next24h: String,
    val allDay: String,
    /** Format with the end time: "ahora · hasta las %s". */
    val nowUntil: String,
    val tomorrow: String,
    val noLight: String,
    val noDayData: String,
    val noSteps: String,
    val noWeather: String,
    val tunnelUp: String,
    val tunnelDown: String,
    val rootLocked: String,
    val rootOpen: String,
    val rootUnknown: String,
    val noClaude: String,
    /** Format with the percentage: "batería %s". */
    val battery: String,
    val charging: String,
    val noBattery: String,
    val switchStyle: String,
    val switcherLabel: String,
    val neverOpened: String,
    val openedOnce: String,
    /** Format with the count: "abierta %d veces". */
    val openedMany: String,
    val constellations: Map<Constellation, String>,
    val condition: (WeatherCondition) -> String,
)

/** How a line is coloured. */
enum class Tone {
    /** Amber: the live datum. */
    ACCENT,
    /** Chalk: primary text. */
    PLAIN,
    /** Soft grey-violet: secondary data. */
    SOFT,
    /** Dim: an empty state or tertiary data. */
    MUTED,
    /** Vermilion: something is wrong. */
    WARNING,
}

data class Line(val text: String, val tone: Tone)

// ---------------------------------------------------------------------------------------------
// The 24 h ring of the home screen
// ---------------------------------------------------------------------------------------------

enum class EventKind {
    /** The ongoing or next event: amber with a halo. */
    NEXT,
    /** Later today. */
    TODAY,
    /** After midnight: dimmer. */
    TOMORROW,
}

data class EventStar(val angle: Float, val kind: EventKind)

/** Everything the ring draws. Angles are clock degrees on a 24 h dial with noon on top. */
data class DayRing(
    /** Null when sunrise and sunset are unknown: no arc is drawn. */
    val sunriseAngle: Float?,
    /** Length of the day arc, clockwise from [sunriseAngle]. */
    val daySweep: Float?,
    val nowAngle: Float,
    /** Whether the sun is up; null when unknown. */
    val sunUp: Boolean?,
    val events: List<EventStar>,
    val showNoonLabel: Boolean,
    val showMidnightLabel: Boolean,
)

const val DAY_RING_MAX_EVENTS: Int = 12

/** Clock angle of [time] on the 24 h ring of this style: noon on top, 18:00 on the right. */
fun noonTopAngle(time: LocalTime): Float = (RoundScreen.angleOf24h(time.hour, time.minute) + 180f) % 360f

private fun angularDistance(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return min(d, 360f - d)
}

fun dayRing(state: LauncherState): DayRing {
    val now = state.now
    val daylight = state.daylight
    val next = state.events?.nextTimed(now)
    val events = state.events.orEmpty().asSequence()
        .filter { !it.allDay && it.end.isAfter(now) }
        .take(DAY_RING_MAX_EVENTS)
        .map { event ->
            EventStar(
                angle = noonTopAngle(event.start.toLocalTime()),
                kind = when {
                    event === next || event == next -> EventKind.NEXT
                    event.start.toLocalDate().isAfter(now.toLocalDate()) -> EventKind.TOMORROW
                    else -> EventKind.TODAY
                },
            )
        }
        .toList()
    val sunrise = daylight?.let { noonTopAngle(it.sunrise) }
    return DayRing(
        sunriseAngle = sunrise,
        daySweep = daylight?.let { (noonTopAngle(it.sunset) - sunrise!! + 360f) % 360f },
        nowAngle = noonTopAngle(now.toLocalTime()),
        sunUp = daylight?.isDay(now.toLocalTime()),
        events = events,
        showNoonLabel = events.none { angularDistance(it.angle, 0f) < LABEL_CLEARANCE },
        showMidnightLabel = events.none { angularDistance(it.angle, 180f) < LABEL_CLEARANCE },
    )
}

/** An event star this close (degrees) to the "12" or "00" label hides the label. */
private const val LABEL_CLEARANCE = 8f

// ---------------------------------------------------------------------------------------------
// Home text
// ---------------------------------------------------------------------------------------------

data class HomeText(
    val kicker: String,
    val time: String,
    val light: Line,
    val eventTitle: Line,
    val eventDetail: Line,
    val stats: Line,
    /** True when a datum is missing for lack of a permission: the lower block then asks for it on tap. */
    val asksPermission: Boolean,
)

fun homeText(state: LauncherState, words: Words): HomeText {
    val now = state.now
    val time = now.toLocalTime()
    val events = state.events
    val next = events?.nextTimed(now)
    val allDay = events?.firstOrNull { it.allDay && it.end.isAfter(now) }
    val asksCalendar = events == null && !state.permissions.calendar
    val asksActivity = state.steps == null && !state.permissions.activity

    val title: Line
    val detail: Line
    when {
        events == null -> {
            title = Line(words.noCalendar, Tone.MUTED)
            detail = Line(if (asksCalendar) words.tapToAllow else words.calendarUnavailable, Tone.SOFT)
        }
        next != null -> {
            title = Line(next.title, Tone.PLAIN)
            detail = Line(eventWhen(next, state, words), Tone.SOFT)
        }
        allDay != null -> {
            title = Line(allDay.title, Tone.PLAIN)
            detail = Line(words.allDay, Tone.SOFT)
        }
        else -> {
            title = Line(words.free, Tone.MUTED)
            detail = Line(words.next24h, Tone.SOFT)
        }
    }

    val parts = ArrayList<String>(3)
    state.weather?.let { parts += Es.temperature(it.temperatureC) }
    state.battery?.let { parts += Es.percent(it.level) }
    val steps = state.steps
    if (steps != null) parts += Es.steps(steps) else if (asksActivity) parts += words.noSteps

    return HomeText(
        kicker = Es.shortDate(now.toLocalDate()).uppercase(SPANISH),
        time = Es.time(time),
        light = state.daylight?.let { Line(Es.daylightLeft(time, it), Tone.ACCENT) } ?: Line(words.noLight, Tone.MUTED),
        eventTitle = title,
        eventDetail = detail,
        stats = Line(if (parts.isEmpty()) words.noDayData else parts.joinToString(" · "), Tone.MUTED),
        asksPermission = asksCalendar || asksActivity,
    )
}

/** "17:30 · en 50 min", "mañana 09:00 · en 16 h 20", "ahora · hasta las 18:00". */
private fun eventWhen(event: CalendarEvent, state: LauncherState, words: Words): String {
    val now = state.now
    if (event.isOngoing(now)) return words.nowUntil.format(SPANISH, Es.time(event.end.toLocalTime()))
    val day = if (event.start.toLocalDate().isAfter(now.toLocalDate())) "${words.tomorrow} " else ""
    return "$day${Es.time(event.start.toLocalTime())} · ${Es.until(now, event.start)}"
}

// ---------------------------------------------------------------------------------------------
// The selected star, under the horizon
// ---------------------------------------------------------------------------------------------

data class StarInfo(val kicker: String, val name: String, val datum: Line)

/** The longest datum that fits the row under the name at the base size. */
const val DATUM_MAX_CHARS: Int = 27

fun starInfo(star: Star, state: LauncherState, words: Words): StarInfo = StarInfo(
    kicker = "${(words.constellations[star.constellation] ?: star.constellation.name).uppercase(SPANISH)} · ${Es.time(state.now.toLocalTime())}",
    name = star.label,
    datum = liveDatum(star, state, words),
)

/** The live datum a star tells when it crosses the meridian, or the honest lack of it. */
fun liveDatum(star: Star, state: LauncherState, words: Words): Line {
    val app = star.app ?: return Line(words.switchStyle, Tone.ACCENT)
    val now = state.now
    return when (roleOf(app)) {
        AppRole.CALENDAR -> {
            val events = state.events
            val next = events?.nextTimed(now)
            when {
                events == null -> Line(words.noCalendar, Tone.MUTED)
                next == null -> Line(words.free, Tone.MUTED)
                else -> {
                    val head = "${Es.time(next.start.toLocalTime())} "
                    val tail = " · ${Es.until(now, next.start)}"
                    Line(head + fitTitle(next.title, DATUM_MAX_CHARS - head.length - tail.length) + tail, Tone.ACCENT)
                }
            }
        }
        AppRole.CLOCK -> state.daylight?.let { Line(Es.daylightLeft(now.toLocalTime(), it), Tone.ACCENT) }
            ?: Line(words.noLight, Tone.MUTED)
        AppRole.WEATHER -> state.weather?.let { w ->
            val sky = w.condition?.let { " · ${words.condition(it)}" }.orEmpty()
            Line(Es.temperature(w.temperatureC) + sky, Tone.ACCENT)
        } ?: Line(words.noWeather, Tone.MUTED)
        AppRole.FITNESS -> state.steps?.let { Line(Es.steps(it), Tone.ACCENT) } ?: Line(words.noSteps, Tone.MUTED)
        AppRole.TAILSCALE -> state.tech.tailscaleIp?.let { Line("${words.tunnelUp} · $it", Tone.ACCENT) }
            ?: Line(words.tunnelDown, Tone.MUTED)
        AppRole.ROOT -> when (state.tech.rootLock) {
            RootLock.LOCKED -> Line(words.rootLocked, Tone.ACCENT)
            RootLock.OPEN -> Line(words.rootOpen, Tone.WARNING)
            null -> Line(words.rootUnknown, Tone.MUTED)
        }
        AppRole.CLAUDE -> state.claude?.let { c ->
            val tail = " · ${c.status}"
            Line(fitTitle(c.title, DATUM_MAX_CHARS - tail.length) + tail, Tone.ACCENT)
        } ?: Line(words.noClaude, Tone.MUTED)
        AppRole.SETTINGS -> state.battery?.let { b ->
            val charging = if (b.charging) " · ${words.charging}" else ""
            Line(words.battery.format(SPANISH, Es.percent(b.level)) + charging, Tone.ACCENT)
        } ?: Line(words.noBattery, Tone.MUTED)
        AppRole.OTHER -> when (app.launchCount) {
            0 -> Line(words.neverOpened, Tone.MUTED)
            1 -> Line(words.openedOnce, Tone.ACCENT)
            else -> Line(words.openedMany.format(SPANISH, app.launchCount), Tone.ACCENT)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Fitting text to a round screen
// ---------------------------------------------------------------------------------------------

/**
 * [title] cut to at most [maxChars]: whole words while they fit, otherwise the first word cut with
 * an ellipsis. Empty when there is no room at all.
 */
fun fitTitle(title: String, maxChars: Int): String {
    val clean = title.trim()
    if (maxChars <= 0) return ""
    if (clean.length <= maxChars) return clean
    val out = StringBuilder()
    for (word in clean.split(' ')) {
        if (word.isEmpty()) continue
        val needed = if (out.isEmpty()) word.length else out.length + 1 + word.length
        if (needed > maxChars) break
        if (out.isNotEmpty()) out.append(' ')
        out.append(word)
    }
    return if (out.isNotEmpty()) out.toString() else clean.take(maxChars - 1) + "…"
}

/** Advance of one JetBrains Mono character, in em. */
const val MONO_ADVANCE: Float = 0.6f
const val MONO_MIN_SIZE: Float = 10f

/**
 * Font size for a monospaced line of [chars] characters so it fits [maxWidth]: [base] when it
 * fits, smaller when it does not, never under [MONO_MIN_SIZE] (the line then ends in an ellipsis).
 * [advance] is the width of one character in em, letter spacing included.
 */
fun fitMonoSize(chars: Int, base: Float, maxWidth: Float, advance: Float = MONO_ADVANCE): Float {
    if (chars <= 0) return base
    return max(min(base, MONO_MIN_SIZE), min(base, maxWidth / (chars * advance)))
}

const val FONT_SCALE_MIN: Float = 0.9f
const val FONT_SCALE_MAX: Float = 1.2f

/** The system font scale, kept within what a 360 px round screen can hold without clipping. */
fun effectiveFontScale(system: Float): Float = system.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)

/** Radius of the disc the home text stays in: inside the ring of event stars. */
private const val TEXT_DISC = 140f

/** Width available to a home text row centred at height [y] (mockup units from the top). */
fun rowWidth(y: Float): Float {
    val dy = y - 180f
    if (abs(dy) >= TEXT_DISC) return 0f
    return max(0f, 2f * sqrt(TEXT_DISC * TEXT_DISC - dy * dy) - 8f)
}
