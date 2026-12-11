package dev.caio.watchlauncher.style.terminal

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.ClaudeLink
import dev.caio.watchlauncher.core.ClaudeStatus
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.MascotMood
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.mascotMood
import dev.caio.watchlauncher.core.mascotPose
import dev.caio.watchlauncher.core.night
import dev.caio.watchlauncher.core.SPANISH
import dev.caio.watchlauncher.core.nextTimed
import java.text.Normalizer
import java.time.Duration
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Pure logic of the Terminal style: the pages of the day (each one a command and its output),
 * what every line says, the list of apps and how the bezel walks all of it, and where things go
 * on the round screen. No Android or Compose types, so all of it is unit tested.
 * Lengths are in "units": one unit is one pixel of the 360 x 360 watch.
 */

/** Every Spanish text the logic needs; the composable fills it from strings.xml. */
data class TerminalStrings(
    /** "agenda sin permiso" / "toca para permitir" */
    val noPermission: String,
    val grantHint: String,
    /** "agenda sin respuesta" / "toca para reintentar" */
    val calendarSilent: String,
    val retryHint: String,
    val free: String,
    /** "resto del día libre", and from 21:00 on "sin citas en 24 h". */
    val freeRest: String,
    val freeNight: String,
    val today: String,
    val tomorrow: String,
    val allDay: String,
    val now: String,
    /** "hasta %s" */
    val until: String,
    /** "en %s" */
    val inTime: String,
    val noData: String,
    /** "tiempo sin datos": the status line of the first page with nothing to say. */
    val weatherNone: String,
    /** "ocaso %s" */
    val sunset: String,
    /** "alba %s" */
    val sunrise: String,
    /** "cargando", and "carga" where that does not fit. */
    val charging: String,
    val chargingShort: String,
    val low: String,
    val noNetwork: String,
    /** "sin permiso" */
    val noPermissionShort: String,
    /** "%1$s a %2$s": today's coldest and warmest. */
    val range: String,
    /** "%d km/h" */
    val wind: String,
    /** "lluvia a las %s" */
    val rainAt: String,
    val rootLocked: String,
    val rootOpen: String,
    val rootUnknown: String,
    /** The Tailscale tunnel is installed and has no address. */
    val down: String,
    val labelBattery: String,
    val labelSteps: String,
    val labelLight: String,
    val labelWifi: String,
    val labelVpn: String,
    val labelRoot: String,
    val labelClaude: String,
    /** The commands, one per page: "hoy", "tiempo", "estado", "red", "claude". */
    val cmdToday: String,
    val cmdWeather: String,
    val cmdStatus: String,
    val cmdNet: String,
    val cmdClaude: String,
    /** Why there is no session, and under each what that means or what to do about it. */
    val claudeNone: String,
    val claudeNoneHint: String,
    val claudeDenied: String,
    val claudeDeniedHint: String,
    val claudeMissing: String,
    val claudeMissingHint: String,
    val claudeUnreachable: String,
    val claudeUnreachableHint: String,
    /** "ha terminado": a turn ended a moment ago. */
    val claudeDone: String,
    /** "+%d más": the sessions that are not shown. */
    val more: String,
    /** Name of the command that opens the style switcher. */
    val styles: String,
    /** "%d app" / "%d apps": how many there are. */
    val appsOne: String,
    val appsMany: String,
    /** "fin · %s" with that count, and "fin" where it does not fit. */
    val end: String,
    val endShort: String,
)

/** Colour role of a piece of text. SOFT is secondary text, DIM labels, FAINT a missing value. */
enum class Tone { PRIMARY, SOFT, DIM, FAINT, AMBER, OK, WARN }

data class Span(val text: String, val tone: Tone)

/**
 * One line that never clips: [lead] and [tail] are always whole, and when the line is too long
 * for its place [flex] is the part that ends in an ellipsis.
 */
data class FitLine(val lead: List<Span> = emptyList(), val flex: Span? = null, val tail: List<Span> = emptyList()) {
    val text: String get() = (lead + listOfNotNull(flex) + tail).joinToString("") { it.text }
    private val fixed: Int get() = lead.sumOf { it.text.length } + tail.sumOf { it.text.length }

    /**
     * The same line for a place [chars] wide: when [flex] would be left with fewer than [least]
     * characters it goes whole, because "· M…" says less than nothing.
     */
    fun fitted(chars: Int, least: Int = MIN_FLEX_CHARS): FitLine {
        val part = flex ?: return this
        return if (fixed + part.text.length <= chars || chars - fixed >= least) this else copy(flex = null)
    }

    /**
     * The same line with a [flex] too long for a place [chars] wide cut here, not by the layout:
     * for a line with a [tail], where a cut on a space would leave a hole before it.
     */
    fun cut(chars: Int): FitLine {
        val part = flex ?: return this
        val room = chars - fixed
        if (part.text.length <= room || room < 2) return this
        return copy(flex = part.copy(text = part.text.take(room - 1).trimEnd() + "…"))
    }
}

private fun line(text: String, tone: Tone) = FitLine(listOf(Span(text, tone)))

private fun Span.recede(): Span = if (tone == Tone.PRIMARY) copy(tone = Tone.SOFT) else this

/** The same line with its primary text in the secondary tone; accents and warnings keep theirs. */
private fun FitLine.recede(): FitLine = FitLine(lead.map { it.recede() }, flex?.recede(), tail.map { it.recede() })

/** A cut text keeps at least this many characters, the ellipsis included. */
const val MIN_FLEX_CHARS = 8

private const val SEPARATOR = " · "

// ---------------------------------------------------------------------------------------------
// The next event
// ---------------------------------------------------------------------------------------------

/** What a tap on the "next" block does. */
enum class NextAction { NONE, REQUEST_PERMISSIONS, REFRESH }

/** What the block under the clock is saying. */
enum class NextKind { EVENT, FREE, NO_PERMISSION, SILENT }

/**
 * The block under the clock. [time] is the amber prefix ("17:30", "hoy") or null in an empty
 * state. In [sub] the countdown is the part that always shows whole; the place is what gets cut.
 */
data class NextLine(
    val time: String?,
    val title: String,
    val sub: FitLine,
    val kind: NextKind,
    val action: NextAction,
) {
    /** False for the empty states. */
    val live: Boolean get() = kind == NextKind.EVENT
}

/** Under this many minutes the countdown turns amber. */
const val URGENT_MINUTES = 15L

/** From this many hours on the countdown is rounded to whole hours: "en 11 h". */
const val ROUND_FROM_HOURS = 6L

/** From this hour on a free day is told as the next 24 hours rather than as "the rest of the day". */
const val NIGHT_FROM_HOUR = 21

/** "en 50 min", "en 4 h 32 min", "en 2 h", "en 11 h" (rounded from six hours on); "ahora" under a minute. */
fun countdown(left: Duration, s: TerminalStrings): String {
    val minutes = left.toMinutes()
    if (minutes < 1) return s.now
    return s.inTime.format(if (minutes / 60 >= ROUND_FROM_HOURS) "${(minutes + 30) / 60} h" else span(minutes))
}

/** A length of time with its units, always: "50 min", "2 h", "1 h 8 min". */
fun span(minutes: Long): String {
    val h = max(minutes, 0L) / 60
    val m = max(minutes, 0L) % 60
    return when {
        h == 0L -> "$m min"
        m == 0L -> "$h h"
        else -> "$h h $m min"
    }
}

fun nextLine(state: LauncherState, s: TerminalStrings): NextLine {
    val events = state.events
        ?: return if (!state.permissions.calendar) {
            // The one thing on the screen that asks for a tap: it gets the accent.
            NextLine(null, s.noPermission, FitLine(listOf(Span(s.grantHint, Tone.AMBER))), NextKind.NO_PERMISSION, NextAction.REQUEST_PERMISSIONS)
        } else {
            // Every line that asks for a tap is in the accent, whatever it mends.
            NextLine(null, s.calendarSilent, FitLine(listOf(Span(s.retryHint, Tone.AMBER))), NextKind.SILENT, NextAction.REFRESH)
        }
    val now = state.now
    val timed = events.nextTimed(now)
    if (timed != null) {
        val lead = if (timed.isOngoing(now)) {
            listOf(Span(s.now, Tone.AMBER), Span(SEPARATOR + s.until.format(Es.time(timed.end.toLocalTime())), Tone.PRIMARY))
        } else {
            val left = Duration.between(now, timed.start)
            val count = Span(countdown(left, s), if (left.toMinutes() < URGENT_MINUTES) Tone.AMBER else Tone.PRIMARY)
            // "09:00" alone would read as this morning.
            if (timed.start.toLocalDate().isAfter(now.toLocalDate())) listOf(Span(s.tomorrow + SEPARATOR, Tone.DIM), count) else listOf(count)
        }
        return NextLine(Es.time(timed.start.toLocalTime()), timed.title, FitLine(lead, place(timed.location)), NextKind.EVENT, NextAction.NONE)
    }
    val allDay = events.firstOrNull { it.allDay && it.end.isAfter(now) }
    if (allDay == null) {
        // The calendar answers for the next 24 hours and no further: late in the day "the rest
        // of the day" says nothing, and "tomorrow is free" would be more than is known.
        val sub = if (now.hour >= NIGHT_FROM_HOUR) s.freeNight else s.freeRest
        return NextLine(null, s.free, FitLine(listOf(Span(sub, Tone.SOFT))), NextKind.FREE, NextAction.NONE)
    }
    val day = if (allDay.start.toLocalDate().isAfter(now.toLocalDate())) s.tomorrow else s.today
    return NextLine(day, allDay.title, FitLine(listOf(Span(s.allDay, Tone.PRIMARY)), place(allDay.location)), NextKind.EVENT, NextAction.NONE)
}

private fun place(location: String?): Span? {
    val text = location?.trim().orEmpty()
    return if (text.isEmpty()) null else Span(SEPARATOR + text, Tone.DIM)
}

/** With less daylight than this left, the hour of sunset takes the accent. */
const val SUNSET_SOON_MINUTES = 60L

/**
 * "ocaso 17:48" by day, "alba 08:28" by night (after sunset it is tomorrow's, which differs from
 * today's by a minute or two at most). The accent is for a sunset that is close, not for every one.
 */
private fun sunSpan(time: LocalTime, daylight: Daylight?, s: TerminalStrings): Span? = when {
    daylight == null -> null
    daylight.isDay(time) -> {
        val left = daylight.remaining(time)
        Span(s.sunset.format(Es.time(daylight.sunset)), if (left != null && left.toMinutes() < SUNSET_SOON_MINUTES) Tone.AMBER else Tone.SOFT)
    }
    else -> Span(s.sunrise.format(Es.time(daylight.sunrise)), Tone.SOFT)
}


/** At or under this level, off the charger, the battery is a warning. */
const val LOW_BATTERY_PERCENT = 20

// ---------------------------------------------------------------------------------------------
// Pages: one command each, and the few lines it prints
// ---------------------------------------------------------------------------------------------

/** The day, one screen per command, in the order the bezel walks them. The apps come after the last. */
enum class Page { TODAY, WEATHER, STATUS, NET, CLAUDE }

/** How many stops the bezel has: every page and the list of apps. */
val POSITIONS: Int = Page.entries.size + 1

fun commandOf(page: Page, s: TerminalStrings): String = when (page) {
    Page.TODAY -> s.cmdToday
    Page.WEATHER -> s.cmdWeather
    Page.STATUS -> s.cmdStatus
    Page.NET -> s.cmdNet
    Page.CLAUDE -> s.cmdClaude
}

/**
 * One line of output. [label] is its key column ("bat", "wifi"), empty for a plain line.
 * [strong] is the line the page is about, and [focal] sets it a size larger ([FOCAL_SIZE]) when it
 * has something to say and fits at that size. [rows] is 2 for the one text that may wrap.
 */
data class OutLine(val value: FitLine, val label: String = "", val strong: Boolean = false, val rows: Int = 1, val focal: Boolean = false)

/** How many lines of output a page has room for under its command. */
const val PAGE_LINES = 3

/**
 * A page as it is drawn: "$ [command]" with [aside] at the other end of that line (the date on
 * the first page, "2/6" on the others), then [lines]. [labelChars] is the width of the key column.
 * [compact] says its lines are set at the base size whatever the type scale, because one of them
 * (an address next to its key) only fits that way.
 */
data class PageModel(
    val page: Page,
    val command: String,
    val aside: String,
    val labelChars: Int,
    val lines: List<OutLine>,
    val compact: Boolean = false,
)

/**
 * The one status line of the first page. Something that needs the owner takes it ([urgent]), and
 * what expires goes before what stays: a Claude session asking for a permission, then the root
 * shell open, a low battery, a session waiting. Otherwise it is the sky and the battery,
 * "9° despejado · 62 %"; the battery gives way first when that is too long.
 */
data class Status(val line: FitLine, val urgent: Boolean)

/** "claude te espera": the session that needs the owner, the same words awake and always-on. */
private fun claudeCall(state: LauncherState, s: TerminalStrings, vararg moods: MascotMood): FitLine? {
    val session = state.claude ?: return null
    if (state.mascotMood !in moods) return null
    return FitLine(lead = listOf(Span(s.labelClaude + " ", Tone.AMBER)), flex = Span(session.status, Tone.AMBER))
}

fun statusLine(state: LauncherState, conditionLabel: String?, s: TerminalStrings, chars: Int): Status {
    // A permission request runs out; an open shell and a low battery will still be there after it.
    claudeCall(state, s, MascotMood.ASKING)?.let { return Status(it, true) }
    if (state.tech.rootLock == RootLock.OPEN) return Status(line("${s.labelRoot} ${s.rootOpen}", Tone.WARN), true)
    val battery = state.battery
    if (battery != null && !battery.charging && battery.level <= LOW_BATTERY_PERCENT) {
        return Status(line(s.labelBattery + " " + Es.percent(battery.level) + SEPARATOR + s.low, Tone.WARN), true)
    }
    claudeCall(state, s, MascotMood.WAITING)?.let { return Status(it, true) }
    // Not urgent, but the owner may be waiting on a session that can no longer report.
    if (state.mascotMood == MascotMood.UNREACHABLE) return Status(line("${s.labelClaude} ${s.claudeUnreachable}", Tone.WARN), false)
    // Charging is said with a sign as well as with the accent: "+62 %".
    val level = battery?.let { if (it.charging) Span("+" + Es.percent(it.level), Tone.AMBER) else Span(Es.percent(it.level), Tone.PRIMARY) }
    val weather = state.weather
    val quiet = when {
        weather != null -> {
            val sky = FitLine(
                lead = listOf(Span(Es.temperature(weather.temperatureC), Tone.PRIMARY)),
                flex = if (conditionLabel.isNullOrBlank()) null else Span(" $conditionLabel", Tone.PRIMARY),
            )
            val whole = if (level == null) sky else sky.copy(tail = listOf(Span(SEPARATOR, Tone.DIM), level))
            if (whole.text.length <= chars) whole else sky
        }
        level != null -> batteryValue(state, s, chars - s.labelBattery.length - 1).let { it.copy(lead = listOf(Span(s.labelBattery + " ", Tone.DIM)) + it.lead) }
        // Under the calendar's lines a bare "sin datos" would read as more about the calendar.
        else -> line(s.weatherNone, Tone.FAINT)
    }
    return Status(quiet, false)
}

/**
 * "$ hoy": the next event (or why there is none), when, and the status line. A title too long
 * for one line takes two, and the status line makes room for it unless it is [Status.urgent].
 */
private fun todayLines(state: LauncherState, conditionLabel: String?, s: TerminalStrings, chars: Int, focalChars: Int): List<OutLine> {
    val next = nextLine(state, s)
    val tone = when (next.kind) {
        NextKind.EVENT -> Tone.PRIMARY
        NextKind.FREE -> Tone.SOFT
        NextKind.NO_PERMISSION, NextKind.SILENT -> Tone.DIM
    }
    val time = next.time
    val timed = state.events?.nextTimed(state.now)
    val sub = when {
        time == null -> next.sub
        // "ahora · hasta 17:00" already says when; the hour it started at is no longer news.
        timed != null && timed.isOngoing(state.now) -> next.sub
        else -> {
            val whole = next.sub.copy(lead = listOf(Span("$time ", Tone.AMBER)) + next.sub.lead)
            val tomorrow = timed != null && timed.start.toLocalDate().isAfter(state.now.toLocalDate())
            // "09:00 mañana · en 10 h" does not fit: the day stays, the count of hours goes.
            if (tomorrow && whole.lead.sumOf { it.text.length } > chars) {
                FitLine(listOf(Span("$time ", Tone.AMBER), Span(s.tomorrow, Tone.PRIMARY)), next.sub.flex)
            } else {
                whole
            }
        }
    }
    val status = statusLine(state, conditionLabel, s, chars)
    val wrap = next.title.length > chars && !status.urgent
    // On this page the event leads: a status that asks for nothing steps back to the secondary tone.
    val quiet = if (status.urgent) status.line else status.line.recede()
    // An event (or a free day) is the news of the page; an empty state is not, its remedy is.
    val focal = (next.kind == NextKind.EVENT || next.kind == NextKind.FREE) && (wrap || next.title.length <= focalChars)
    return listOfNotNull(
        OutLine(FitLine(flex = Span(next.title, tone)), strong = true, rows = if (wrap) 2 else 1, focal = focal),
        OutLine(sub.fitted(chars)),
        if (wrap) null else OutLine(quiet.fitted(chars)),
    )
}

/**
 * "$ tiempo": now, today's range and the wind, then the next rain of the day if one is coming
 * and otherwise the sun. Without a forecast it says so and never invents a temperature.
 */
private fun weatherLines(state: LauncherState, conditionLabel: String?, s: TerminalStrings, chars: Int, focalChars: Int): List<OutLine> {
    val out = ArrayList<OutLine>(4)
    val weather = state.weather
    if (weather == null) {
        out += OutLine(line(s.noData, Tone.FAINT), strong = true)
        out += OutLine(line(s.retryHint, Tone.AMBER))
    } else {
        val sky = FitLine(
            lead = listOf(Span(Es.temperature(weather.temperatureC), Tone.PRIMARY)),
            flex = if (conditionLabel.isNullOrBlank()) null else Span(" $conditionLabel", Tone.PRIMARY),
        )
        out += OutLine(sky, strong = true, focal = sky.text.length <= focalChars)
        val range = if (weather.minC != null && weather.maxC != null) {
            s.range.format(Es.temperature(weather.minC!!), Es.temperature(weather.maxC!!))
        } else {
            null
        }
        val wind = weather.windKmh?.let { s.wind.format(it.roundToInt()) }
        when {
            range != null && wind != null && range.length + SEPARATOR.length + wind.length <= chars ->
                out += OutLine(FitLine(listOf(Span(range, Tone.SOFT), Span(SEPARATOR, Tone.DIM), Span(wind, Tone.SOFT))))
            range != null -> out += OutLine(line(range, Tone.SOFT))
            wind != null -> out += OutLine(line(wind, Tone.SOFT))
        }
        weather.nextRain(state.now.toLocalDateTime())?.let { out += OutLine(line(s.rainAt.format(Es.time(it.time.toLocalTime())), Tone.AMBER)) }
    }
    if (out.size < PAGE_LINES) sunSpan(state.now.toLocalTime(), state.daylight, s)?.let { out += OutLine(FitLine(listOf(it))) }
    return out
}

/**
 * "62 %", "100 % cargando", "9 % · baja". In a place [chars] wide that cannot hold "cargando" it
 * is "carga": the word is always there, the accent is never the only thing that says it.
 */
fun batteryValue(state: LauncherState, s: TerminalStrings, chars: Int = Int.MAX_VALUE): FitLine {
    val battery = state.battery ?: return line(s.noData, Tone.FAINT)
    val level = Es.percent(battery.level)
    return when {
        battery.charging -> line("$level ${s.charging}".takeIf { it.length <= chars } ?: "$level ${s.chargingShort}", Tone.AMBER)
        battery.level <= LOW_BATTERY_PERCENT -> line(level + SEPARATOR + s.low, Tone.WARN)
        else -> line(level, Tone.PRIMARY)
    }
}

/** "4.812", or why there is no count. Without the permission it is in the accent: a tap on the page asks for it. */
fun stepsValue(state: LauncherState, s: TerminalStrings): FitLine {
    val steps = state.steps
    return when {
        steps != null -> line(Es.thousands(steps), Tone.PRIMARY)
        state.permissions.activity -> line(s.noData, Tone.FAINT)
        else -> line(s.noPermissionShort, Tone.AMBER)
    }
}

/**
 * How much daylight is left, "1 h 8 min"; with none, when it comes back: "alba 08:28", before
 * sunrise and after sunset alike. Null without [Daylight].
 */
fun lightValue(time: LocalTime, daylight: Daylight?, s: TerminalStrings): FitLine? {
    if (daylight == null) return null
    val left = daylight.remaining(time)
    return if (left != null) line(span(left.toMinutes()), Tone.PRIMARY) else line(s.sunrise.format(Es.time(daylight.sunrise)), Tone.SOFT)
}

private fun statusLines(state: LauncherState, s: TerminalStrings, chars: Int): List<OutLine> {
    val key = maxOf(s.labelBattery.length, s.labelSteps.length, s.labelLight.length) + 1
    return listOfNotNull(
        OutLine(batteryValue(state, s, chars - key), s.labelBattery),
        OutLine(stepsValue(state, s), s.labelSteps),
        lightValue(state.now.toLocalTime(), state.daylight, s)?.let { OutLine(it, s.labelLight) },
    )
}

/**
 * "$ red": the two addresses and the root shell. The tunnel has a line only when Tailscale is
 * installed: without an address it is down, and that is a warning. Root says "cerrado" when it
 * is, so the page always answers the question.
 */
private fun netLines(state: LauncherState, s: TerminalStrings): List<OutLine> {
    val tech = state.tech
    val tunnel = tech.tailscaleIp
    return listOfNotNull(
        OutLine(tech.wlanIp?.let { line(it, Tone.PRIMARY) } ?: line(s.noNetwork, Tone.FAINT), s.labelWifi),
        when {
            tunnel != null -> OutLine(line(tunnel, Tone.PRIMARY), s.labelVpn)
            state.apps.any(::isTailscale) -> OutLine(line(s.down, Tone.WARN), s.labelVpn)
            else -> null
        },
        OutLine(
            when (tech.rootLock) {
                RootLock.LOCKED -> line(s.rootLocked, Tone.OK)
                RootLock.OPEN -> line(s.rootOpen, Tone.WARN)
                null -> line(s.rootUnknown, Tone.WARN)
            },
            s.labelRoot,
        ),
    )
}

/**
 * The page [page] for a line [chars] monospaced characters wide; [focalChars] is what the same
 * line holds at [FOCAL_SIZE], and [baseChars] at the base size when the type scale has made
 * [chars] smaller. The Claude page has no lines here: it is drawn from [claudePage].
 *
 * A key is never dropped while there is a way to keep it: a table whose address does not fit next
 * to its key at the scaled size is set whole at the base size ([PageModel.compact], the rule the
 * clock follows). Only an address too long even for that loses its key; it is never cut.
 */
fun pageModel(
    page: Page,
    state: LauncherState,
    conditionLabel: String?,
    s: TerminalStrings,
    chars: Int,
    focalChars: Int = chars,
    baseChars: Int = chars,
): PageModel {
    fun raw(width: Int) = when (page) {
        Page.TODAY -> todayLines(state, conditionLabel, s, width, focalChars)
        Page.WEATHER -> weatherLines(state, conditionLabel, s, width, focalChars)
        Page.STATUS -> statusLines(state, s, width)
        Page.NET -> netLines(state, s)
        Page.CLAUDE -> emptyList()
    }.take(PAGE_LINES)
    fun keyOf(lines: List<OutLine>) = lines.maxOfOrNull { it.label.length }?.let { if (it == 0) 0 else it + 1 } ?: 0
    fun overflows(lines: List<OutLine>, width: Int) = keyOf(lines).let { key -> lines.any { it.label.isNotEmpty() && key + it.value.text.length > width } }

    val scaled = raw(chars)
    val compact = baseChars > chars && overflows(scaled, chars)
    val width = if (compact) baseChars else chars
    val fitting = if (compact) raw(width) else scaled
    val labelChars = keyOf(fitting)
    val lines = fitting.map { if (it.label.isNotEmpty() && labelChars + it.value.text.length > width) it.copy(label = "") else it }
    val aside = if (page == Page.TODAY) Es.shortDate(state.now.toLocalDate()) else "${page.ordinal + 1}/$POSITIONS"
    return PageModel(page, commandOf(page, s), aside, labelChars, lines, compact)
}

/**
 * "$ claude": what the most urgent session is doing ([status], next to the mascot) and under it
 * [detail], on up to two lines: the session's title, or without a session what that means and
 * what to do about it. [extra] is one more line when there is something real to add: what the
 * session is running, its last message, how many other sessions there are.
 */
data class ClaudePage(val status: Span, val detail: Span?, val extra: FitLine?)

fun claudePage(state: LauncherState, s: TerminalStrings, chars: Int = Int.MAX_VALUE): ClaudePage {
    val session = state.claude
        ?: return when (state.claudeState.link) {
            // Nothing the watch can do installs the companion or grants its permission: no accent, no "toca".
            ClaudeLink.NOT_INSTALLED -> ClaudePage(Span(s.claudeMissing, Tone.FAINT), Span(s.claudeMissingHint, Tone.DIM), null)
            ClaudeLink.DENIED -> ClaudePage(Span(s.claudeDenied, Tone.FAINT), Span(s.claudeDeniedHint, Tone.DIM), null)
            ClaudeLink.UNREACHABLE -> ClaudePage(Span(s.claudeUnreachable, Tone.WARN), Span(s.claudeUnreachableHint, Tone.DIM), null)
            // Not read yet, or the read failed: a tap reads again.
            ClaudeLink.UNKNOWN -> ClaudePage(Span(s.noData, Tone.FAINT), Span(s.retryHint, Tone.AMBER), null)
            ClaudeLink.SILENT, ClaudeLink.ONLINE -> ClaudePage(Span(s.claudeNone, Tone.FAINT), Span(s.claudeNoneHint, Tone.DIM), null)
        }
    val tone = when (session.state) {
        ClaudeStatus.WAITING -> Tone.AMBER
        ClaudeStatus.WORKING -> Tone.OK
        ClaudeStatus.IDLE, ClaudeStatus.UNKNOWN -> Tone.SOFT
    }
    // A turn that has just ended is news for a few minutes; then it is one more session at rest.
    val status = if (state.mascotMood == MascotMood.DONE) Span(s.claudeDone, Tone.OK) else Span(session.status, tone)
    return ClaudePage(status, Span(session.title, Tone.PRIMARY), claudeExtra(state, s, chars))
}

/**
 * "Bash · ./gradlew assem… · +1 más". While the session works or waits, what it is running leads
 * and is never cut; the last message is the part that gives way; the count of the other sessions
 * closes the line whenever there are any, so a second session waiting is never hidden.
 */
private fun claudeExtra(state: LauncherState, s: TerminalStrings, chars: Int): FitLine? {
    val session = state.claude ?: return null
    val busy = session.state == ClaudeStatus.WORKING || session.state == ClaudeStatus.WAITING
    val activity = session.activity?.trim()?.takeIf { busy && it.isNotEmpty() }
    val message = session.lastMessage?.trim()?.takeIf { it.isNotEmpty() }
    val others = state.claudeState.sessions.size - 1
    val more = if (others > 0) s.more.format(others) else null
    if (activity == null && message == null && more == null) return null
    val lead = activity?.let { listOf(Span(it, Tone.SOFT)) }.orEmpty()
    val flex = message?.let { Span(if (activity == null) it else SEPARATOR + it, Tone.DIM) }
    val tail = more?.let { listOf(Span(if (activity == null && message == null) it else SEPARATOR + it, Tone.DIM)) }.orEmpty()
    return FitLine(lead, flex, tail).fitted(chars).cut(chars)
}

/**
 * What Tic is doing. He follows the Claude sessions ([mascotPose]) with one difference: with no
 * session he sleeps only when that is what is known ("sin sesión") or it is night. When the
 * bridge was never read, is not installed or may not be read, by day he just stands around:
 * asleep at five in the afternoon next to "toca para permitir" would be the wrong mood.
 */
fun ticPose(state: LauncherState): MascotPose {
    val mood = state.mascotMood
    val unknown = when (state.claudeState.link) {
        ClaudeLink.UNKNOWN, ClaudeLink.NOT_INSTALLED, ClaudeLink.DENIED -> true
        ClaudeLink.SILENT, ClaudeLink.UNREACHABLE, ClaudeLink.ONLINE -> false
    }
    return if (mood == MascotMood.NONE && unknown && !state.night) MascotPose.IDLE else mascotPose(mood, state.night)
}

/** The first frame of the sleeping loop that has a "z" over him, and how many follow it. */
private const val SLEEP_FIRST = 8
private const val SLEEP_FRAMES = 24

/**
 * The frame of [pose] to draw at [frame] of the clock. Asleep he loops over the part of his
 * drawing that has a "z" in the air: without one he is a grey shape doing nothing.
 */
fun ticFrame(pose: MascotPose, frame: Int): Int =
    if (pose == MascotPose.SLEEPING) SLEEP_FIRST + Math.floorMod(frame, SLEEP_FRAMES) else frame

/** What a screen reader says for him: "claude: trabajando", "claude: sin sesión". */
fun ticDescription(state: LauncherState, s: TerminalStrings): String = "${s.labelClaude}: ${claudePage(state, s).status.text}"

/** What a tap on a page does. */
sealed interface PageAction {
    data object RequestPermissions : PageAction
    data object Refresh : PageAction
    data class Launch(val app: AppInfo) : PageAction
}

private fun isClaudeWatch(app: AppInfo): Boolean = app.packageName.startsWith("dev.caio.claudewatch")

/**
 * A tap on a page first mends what the page is missing (a permission, an answer); with nothing
 * to mend it opens the app the page is about, if the watch has one: the calendar, the weather,
 * Tailscale, the Claude companion. Otherwise it asks every source again.
 */
fun pageAction(page: Page, state: LauncherState, s: TerminalStrings): PageAction {
    fun open(match: (AppInfo) -> Boolean): PageAction = state.apps.firstOrNull(match)?.let { PageAction.Launch(it) } ?: PageAction.Refresh
    return when (page) {
        Page.TODAY -> when (nextLine(state, s).action) {
            NextAction.REQUEST_PERMISSIONS -> PageAction.RequestPermissions
            NextAction.REFRESH -> PageAction.Refresh
            NextAction.NONE -> open { "calendar" in it.packageName.lowercase() }
        }
        Page.WEATHER -> if (state.weather == null) PageAction.Refresh else open { "weather" in it.packageName.lowercase() }
        Page.STATUS -> if (state.steps == null && !state.permissions.activity) PageAction.RequestPermissions else PageAction.Refresh
        Page.NET -> open(::isTailscale)
        // "toca para reintentar" must do what it says, with or without the companion on the watch.
        Page.CLAUDE -> if (state.claude == null && state.claudeState.link == ClaudeLink.UNKNOWN) PageAction.Refresh else open(::isClaudeWatch)
    }
}

// ---------------------------------------------------------------------------------------------
// Where things go (units from the top-left of the 360 x 360 screen)
// ---------------------------------------------------------------------------------------------

private const val CENTER = 180f

/** The clock, the session header of every screen: same place, same size, it never moves. */
const val CLOCK_TOP = 30f
const val CLOCK_BOX = 60f
/** The rule under it. */
const val RULE_Y = 98f
/** The command line; the output follows it one [linePitch] apart. */
const val LINES_TOP = 105f
/** Every line runs between these: clear of the round edge on the left, of the position arc on the right. */
const val TEXT_LEFT = 30f
const val TEXT_RIGHT = 322f
const val TEXT_SIZE = 26f
/** The line a page is about: the event, the sky, what Claude is doing. */
const val FOCAL_SIZE = 28f
const val LINE_PITCH = 32f

/** The distance between lines for a type scale: the type grows 15 % at most, the lines 2 units. */
fun linePitch(scale: Float): Float = LINE_PITCH + 14f * (max(scale, 1f) - 1f)

/** Top of line [index] under the rule: 0 is the command, 1.. its output. */
fun lineTop(index: Int, scale: Float): Float = LINES_TOP + index * linePitch(scale)

/** The mascot at the foot of a page: an 88-unit box (4 units a cell), its feet on the last row. */
const val TIC_CELL = 4
const val TIC_TOP = 246f
const val TIC_LEFT = 166f
/** The waiting prompt, to the left of the mascot. */
const val PROMPT_TOP = 286f
const val PROMPT_LEFT = 116f
/** On the Claude page he moves up, next to what the session says, and the prompt waits alone in the middle. */
const val TIC_SIDE_LEFT = 22f
const val PROMPT_LEFT_ALONE = 158f
/** There the text starts this far from the left: clear of his waving arm and of the plug in his hand. */
const val CLAUDE_TEXT_LEFT = TIC_SIDE_LEFT + 22 * TIC_CELL + 8f
/** And the line under him starts this far below his box. */
const val CLAUDE_EXTRA_GAP = 6f

/**
 * The right end of a line between [top] and [bottom] units: [limit], or less where the round
 * screen is narrower than that. [margin] is what to keep clear of the edge.
 */
fun rightEdge(top: Float, bottom: Float, limit: Float, margin: Float = 8f): Float {
    val r = CENTER - margin
    val dy = max(abs(top - CENTER), abs(bottom - CENTER))
    if (dy >= r) return CENTER
    return min(limit, CENTER + sqrt(r * r - dy * dy))
}

/** The left end of the same line: the mirror of [rightEdge]. */
fun leftEdge(top: Float, bottom: Float, limit: Float, margin: Float = 8f): Float = 360f - rightEdge(top, bottom, 360f - limit, margin)

/** An arc in clock degrees (0 at 12 o'clock, clockwise) from [start], [sweep] degrees long. */
data class ArcSpan(val start: Float, val sweep: Float)

/** The position arc sits at 3 o'clock, this many degrees long in all. */
const val ARC_CENTER = 90f
const val ARC_SPAN = 48f
const val ARC_GAP = 3f
const val ARC_RADIUS = 171f

/** One mark per stop of the bezel, top to bottom, with [ARC_GAP] degrees between them. */
fun positionMarks(count: Int): List<ArcSpan> {
    if (count <= 0) return emptyList()
    val sweep = (ARC_SPAN - ARC_GAP * (count - 1)) / count
    return List(count) { ArcSpan(ARC_CENTER - ARC_SPAN / 2f + it * (sweep + ARC_GAP), sweep) }
}

/** In the list of apps the same arc is a scroll bar: where [selected] of [count] is on it. */
fun scrollThumb(selected: Int, count: Int): ArcSpan {
    val sweep = (ARC_SPAN / max(count, 1)).coerceAtLeast(MIN_THUMB)
    val travel = ARC_SPAN - sweep
    val at = if (count <= 1) 0f else selected.coerceIn(0, count - 1).toFloat() / (count - 1)
    return ArcSpan(ARC_CENTER - ARC_SPAN / 2f + travel * at, sweep)
}

private const val MIN_THUMB = 8f

/**
 * Always-on: how far the whole face moves this [minute], in units. It walks a 5 x 5 grid, two
 * units either way, so no pixel is lit for the whole day.
 */
fun ambientShift(minute: Int): Pair<Int, Int> = (minute % 5 - 2) to (minute / 5 % 5 - 2)

/** Always-on shows the battery only when it matters: charging, or low. */
fun ambientBattery(state: LauncherState, s: TerminalStrings): FitLine? {
    val battery = state.battery ?: return null
    return if (battery.charging || battery.level <= LOW_BATTERY_PERCENT) batteryValue(state, s) else null
}

/** Always-on has room for this many lines between the clock and the mascot. */
const val AMBIENT_LINES = 3

/**
 * The lines under the always-on clock, only what there is to say: the next event on two lines
 * (its title, then when), a Claude session that needs the owner, and the battery when it is low
 * or charging. Only when all three are there does the event give up a line and go after its hour.
 */
fun ambientLines(state: LauncherState, s: TerminalStrings): List<FitLine> {
    val next = nextLine(state, s)
    val time = listOfNotNull(next.time?.let { Span("$it ", Tone.AMBER) })
    val event = if (next.live) listOf(FitLine(flex = Span(next.title, Tone.DIM)), FitLine(time + next.sub.lead)) else emptyList()
    val power = ambientBattery(state, s)?.let { it.copy(lead = listOf(Span(s.labelBattery + " ", Tone.DIM)) + it.lead) }
    val rest = listOfNotNull(claudeCall(state, s, MascotMood.ASKING, MascotMood.WAITING), power)
    return if (event.size + rest.size <= AMBIENT_LINES) event + rest else listOf(FitLine(time, Span(next.title, Tone.DIM))) + rest
}

// ---------------------------------------------------------------------------------------------
// Commands: the apps and the style switcher, as a terminal would list them
// ---------------------------------------------------------------------------------------------

/** One line of the apps view. [app] is null for the command that opens the style switcher. */
data class Command(val name: String, val initial: Char, val app: AppInfo?) {
    /** Unique and stable. */
    val key: String get() = app?.key ?: "terminal:styles"
}

/** Initial typed at the prompt when a name does not start with a letter. */
const val OTHER_INITIAL = '#'

/**
 * Where the style switcher is filed: on its own mark after the last letter, so that it is the
 * last entry of the apps view in every home style. "~" is home, as in any shell.
 */
const val STYLES_INITIAL = '~'

private val COMBINING_MARKS = Regex("\\p{M}+")

/** Lower case without accents, so "Óptica" sorts and groups with "oca". */
private fun fold(text: String): String =
    COMBINING_MARKS.replace(Normalizer.normalize(text.lowercase(SPANISH), Normalizer.Form.NFD), "")

/** The letter a name is filed under: its first letter without accent, or [OTHER_INITIAL]. */
fun initialOf(name: String): Char {
    val first = fold(name).firstOrNull { it.isLetterOrDigit() } ?: return OTHER_INITIAL
    return if (first in 'a'..'z') first else OTHER_INITIAL
}

private fun isTailscale(app: AppInfo): Boolean = app.packageName.startsWith("com.tailscale")

/**
 * Every launchable app in lower case, sorted so that each initial is one contiguous group
 * ([OTHER_INITIAL] first, then a to z), and the style switcher as the last entry.
 */
fun buildCommands(apps: List<AppInfo>, s: TerminalStrings): List<Command> {
    val all = ArrayList<Command>(apps.size + 1)
    for (app in apps) {
        val name = app.label.trim().lowercase(SPANISH)
        all += Command(name, initialOf(name), app)
    }
    all += Command(s.styles, STYLES_INITIAL, app = null)
    return all.sortedWith(
        compareBy<Command> { if (it.initial == OTHER_INITIAL) 0 else if (it.initial == STYLES_INITIAL) 2 else 1 }
            .thenBy { it.initial }
            .thenBy { fold(it.name) }
            .thenBy { it.key },
    )
}

/** Indices of the commands filed under [initial]; empty when there are none. */
fun groupRange(commands: List<Command>, initial: Char): IntRange {
    val first = commands.indexOfFirst { it.initial == initial }
    if (first < 0) return IntRange.EMPTY
    var last = first
    while (last + 1 < commands.size && commands[last + 1].initial == initial) last++
    return first..last
}


// ---------------------------------------------------------------------------------------------
// Navigation
// ---------------------------------------------------------------------------------------------

enum class Screen { DAY, APPS }

/**
 * Where the user is: on [page] of the day, or in the list of apps on the command [selected].
 * The bezel walks it all as one line: the pages, then the apps one by one.
 */
data class Nav(val screen: Screen = Screen.DAY, val page: Int = 0, val selected: Int = 0) {
    /** Which stop of the bezel this is, for the position arc: the page, or the last one for the apps. */
    val position: Int get() = if (screen == Screen.APPS) Page.entries.size else page.coerceIn(0, Page.entries.lastIndex)

    companion object {
        /** The top of the apps list. */
        val Apps = Nav(Screen.APPS, Page.entries.lastIndex, 0)
    }
}

/**
 * One bezel click. [step] > 0 is clockwise. On the day it turns one page; past the last page it
 * enters the apps. There a slow click moves one line and a [fast] one (see [SpinDetector]) jumps
 * to the first command of the next initial. Counter-clockwise from the first app is the last page.
 */
fun Nav.detent(step: Int, fast: Boolean, commands: List<Command>): Nav {
    if (step == 0) return this
    val direction = if (step > 0) 1 else -1
    val last = Page.entries.lastIndex
    if (screen == Screen.DAY) {
        val next = page + direction
        return when {
            next < 0 -> this
            next <= last -> copy(page = next)
            commands.isEmpty() -> this
            else -> Nav.Apps
        }
    }
    if (commands.isEmpty()) return Nav()
    val at = selected.coerceIn(0, commands.lastIndex)
    if (!fast) {
        val next = at + direction
        return if (next < 0) Nav(Screen.DAY, last) else copy(selected = next.coerceAtMost(commands.lastIndex))
    }
    val range = groupRange(commands, commands[at].initial)
    val neighbour = if (direction > 0) range.last + 1 else range.first - 1
    // At either end a fast spin stops on the first command of the group it is in; it never leaves the list.
    if (neighbour !in commands.indices) return copy(selected = range.first)
    return copy(selected = groupRange(commands, commands[neighbour].initial).first)
}

/** Selects the row at [index]. Rows that do not exist are ignored. */
fun Nav.select(index: Int, commands: List<Command>): Nav =
    if (screen != Screen.APPS || index !in commands.indices) this else copy(selected = index)

/** The back button: from anywhere, the first page. */
fun Nav.back(): Nav = Nav()

/** Keeps the selection valid when the app list changes under it. */
fun Nav.reconcile(commands: List<Command>): Nav = when {
    screen == Screen.DAY -> if (page in Page.entries.indices) this else copy(page = page.coerceIn(0, Page.entries.lastIndex))
    commands.isEmpty() -> Nav()
    selected in commands.indices -> this
    else -> copy(selected = selected.coerceIn(0, commands.lastIndex))
}

/** "1 app", "31 apps": the apps in the list. The style switcher is a command, not an app. */
fun appsCount(commands: List<Command>, s: TerminalStrings): String {
    val count = commands.count { it.app != null }
    return (if (count == 1) s.appsOne else s.appsMany).format(count)
}

/**
 * The right end of the apps prompt: how many there are, or "…" while the list has not arrived.
 * Never "n/N": on the pages that slot says which page this is, and where the selection is in the
 * list is the scroll bar's to say.
 */
fun appsAside(commands: List<Command>, loading: Boolean, s: TerminalStrings): String = if (loading) "…" else appsCount(commands, s)

/** The line under the last command, "fin · 31 apps"; just "fin" in a place too narrow for that. It is never cut. */
fun endLine(commands: List<Command>, s: TerminalStrings, chars: Int): String =
    s.end.format(appsCount(commands, s)).takeIf { it.length <= chars } ?: s.endShort

/** The selected name is set big; one too long for that takes two lines of the reading size. */
fun nameRows(name: String, bigChars: Int): Int = if (name.length > bigChars) 2 else 1

/**
 * Tells a fast spin from deliberate clicks: a click is fast when it follows the previous one,
 * in the same direction, within [fastGapMillis]. The first click of a burst is never fast.
 */
class SpinDetector(private val fastGapMillis: Long = FAST_GAP_MILLIS) {
    private var lastMillis = Long.MIN_VALUE
    private var lastDirection = 0

    /** Forgets the last click: the next one starts a new burst. */
    fun reset() {
        lastMillis = Long.MIN_VALUE
        lastDirection = 0
    }

    fun isFast(step: Int, uptimeMillis: Long): Boolean {
        val direction = if (step > 0) 1 else if (step < 0) -1 else 0
        val fast = lastMillis != Long.MIN_VALUE && direction != 0 && direction == lastDirection &&
            uptimeMillis - lastMillis in 0..fastGapMillis
        lastMillis = uptimeMillis
        lastDirection = direction
        return fast
    }

    companion object {
        /** The bezel has 24 clicks per turn: a flick sends them 30 to 60 ms apart, browsing 150 ms or more. */
        const val FAST_GAP_MILLIS = 80L
    }
}


// ---------------------------------------------------------------------------------------------
// The list of apps, and touch
// ---------------------------------------------------------------------------------------------

/**
 * A drag turns one step per [ROW_HEIGHT] dragged in the list of apps. On the pages a whole swipe
 * is one page, however long: an ordinary swipe would otherwise skip two commands.
 */
class SwipeGate {
    private var single = false
    private var spent = false

    /** A finger went down on [screen]. */
    fun begin(screen: Screen) {
        single = screen == Screen.DAY
        spent = false
    }

    /** The steps to take of the [steps] this move adds up to. */
    fun take(steps: Int): Int {
        if (steps == 0 || (single && spent)) return 0
        spent = true
        return if (single) (if (steps > 0) 1 else -1) else steps
    }
}

/** The selected line: its centre and height; its neighbours are [ROW_HEIGHT] tall above and below it. */
const val LIST_CENTER = 226f
const val SELECTED_ROW_HEIGHT = 76f
const val ROW_HEIGHT = 46f
/** The size of the selected name: the one thing that matters on that screen. */
const val SELECTED_SIZE = 34f
/** Where the names start, and the box of the selected one. */
const val LIST_TEXT_X = 60f
const val LIST_BOX_X = 30f

/** Top of the list row [offset] lines from the selected one (-1, 0, 1). */
fun rowTop(offset: Int): Float = when {
    offset == 0 -> LIST_CENTER - SELECTED_ROW_HEIGHT / 2f
    offset < 0 -> LIST_CENTER - SELECTED_ROW_HEIGHT / 2f + offset * ROW_HEIGHT
    else -> LIST_CENTER + SELECTED_ROW_HEIGHT / 2f + (offset - 1) * ROW_HEIGHT
}

/** A finger's worth of screen: no zone that acts is shorter. */
const val MIN_TOUCH = 64f

/** Day: from here down a tap goes straight to the apps (the waiting prompt and the mascot). */
const val DAY_PROMPT_TOP = 244f
/** On the Claude page that band starts lower: the line under the mascot belongs to the page. */
const val CLAUDE_PROMPT_TOP = 268f

/** Where the band of the waiting prompt starts on [page]. */
fun promptTop(page: Int): Float = if (page == Page.CLAUDE.ordinal) CLAUDE_PROMPT_TOP else DAY_PROMPT_TOP

sealed interface Hit {
    /** Day: the page itself; see [pageAction]. */
    data object Body : Hit
    /** Day: the prompt at the foot. */
    data object EnterApps : Hit
    /** Apps: the clock and the upper half of the prompt line; it does what the back button does. */
    data object Prompt : Hit
    /** Apps: the list line [offset] rows away from the selected one (0 = the selected one). */
    data class Row(val offset: Int) : Hit
}

/**
 * What is under the finger at height [y]. The screen is cut in horizontal bands, each at least
 * [MIN_TOUCH] tall; only the band of the selected app launches, so a near miss never opens another.
 */
fun hitTest(y: Float, nav: Nav): Hit {
    if (nav.screen == Screen.DAY) return if (y >= promptTop(nav.page)) Hit.EnterApps else Hit.Body
    val top = LIST_CENTER - SELECTED_ROW_HEIGHT / 2f
    return when {
        y < top - MIN_TOUCH -> Hit.Prompt
        y < top -> Hit.Row(-1)
        y <= top + SELECTED_ROW_HEIGHT -> Hit.Row(0)
        else -> Hit.Row(1)
    }
}

// ---------------------------------------------------------------------------------------------
// Type
// ---------------------------------------------------------------------------------------------

/**
 * The system font scale, kept within what the screen can hold. Never under 1: the type is
 * already at the floor of what reads on the wrist. Never over 1.15: a line is 20 characters at
 * scale 1 and 17 at 1.15, and past that an address no longer fits on its line.
 */
fun typeScale(fontScale: Float): Float = fontScale.coerceIn(1f, 1.15f)

/** How many monospaced characters, each [advancePx] wide as measured, fit in [widthPx]. */
fun monoCapacity(widthPx: Float, advancePx: Float): Int =
    if (advancePx <= 0f) 0 else (widthPx / advancePx + 0.001f).toInt()

/** The cursor is on for this many frames of the 6 fps clock, then off for as many: about one blink a second. */
const val CURSOR_FRAMES = 3

fun cursorOn(frame: Int): Boolean = Math.floorMod(frame, 2 * CURSOR_FRAMES) < CURSOR_FRAMES
