package dev.caio.watchlauncher.style.terminal

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SPANISH
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.nextTimed
import java.text.Normalizer
import java.time.Duration
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Pure logic of the Terminal style: what each line says, how the command list is built and
 * walked, and the geometry of the ring. No Android or Compose types, so all of it is unit tested.
 * Lengths are in "units": the mockup's pixels on its 360 x 360 canvas.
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
    /** "ocaso %s" */
    val sunset: String,
    /** "alba %s" */
    val sunrise: String,
    /** "alba ~%s": tomorrow's, known only to within a couple of minutes. */
    val sunriseNext: String,
    val charging: String,
    val low: String,
    val wifi: String,
    val tailscale: String,
    val noNetwork: String,
    /** "sin permiso" */
    val noPermissionShort: String,
    val rootOpen: String,
    val rootUnknown: String,
    val labelSky: String,
    val labelBattery: String,
    val labelSteps: String,
    val labelNet: String,
    val labelRoot: String,
    val labelClaude: String,
    /** "sin" and "ni", for "sin cielo, pasos ni red". */
    val without: String,
    val nor: String,
    /** "hace ", the prefix a session's age loses to fit. */
    val agoPrefix: String,
    /** "ayer" */
    val yesterday: String,
    /** The Tailscale tunnel is connected / is not. */
    val up: String,
    val down: String,
    /** Name of the command that opens the style switcher. */
    val styles: String,
    /** This style's own name in lower case, shown next to that command. */
    val styleName: String,
    val stylesLine: String,
    /** "actual: %s" */
    val stylesCurrent: String,
    val neverOpened: String,
    val openedOnce: String,
    /** "abierta %d veces" */
    val openedMany: String,
    val tunnelDown: String,
    /** The card's button: "abrir", or "cambiar" on the style switcher. */
    val open: String,
    val change: String,
    /** "%1$d con %2$s": how many commands a fast spin has left. */
    val matches: String,
    /** "fin · %d en total" */
    val end: String,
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
}

private const val SEPARATOR = " · "

// ---------------------------------------------------------------------------------------------
// Home: the next event and the status rows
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
    val h = minutes / 60
    val m = minutes % 60
    val amount = when {
        h == 0L -> "$m min"
        h >= ROUND_FROM_HOURS -> "${(minutes + 30) / 60} h"
        m == 0L -> "$h h"
        else -> "$h h $m min"
    }
    return s.inTime.format(amount)
}

fun nextLine(state: LauncherState, s: TerminalStrings): NextLine {
    val events = state.events
        ?: return if (!state.permissions.calendar) {
            // The one thing on the screen that asks for a tap: it gets the accent.
            NextLine(null, s.noPermission, FitLine(listOf(Span(s.grantHint, Tone.AMBER))), NextKind.NO_PERMISSION, NextAction.REQUEST_PERMISSIONS)
        } else {
            NextLine(null, s.calendarSilent, FitLine(listOf(Span(s.retryHint, Tone.SOFT))), NextKind.SILENT, NextAction.REFRESH)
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

/**
 * "9° despejado · ocaso 17:48". [conditionLabel] is the resolved Spanish label of the weather
 * condition, or null. Before sunrise the sun part is "alba 08:28"; after sunset "alba ~08:28",
 * today's time standing in for tomorrow's (they differ by a minute or two, hence the tilde).
 * When the whole line is longer than [maxChars] the sun part goes: the arc over the clock
 * already shows it.
 */
fun skyLine(state: LauncherState, conditionLabel: String?, s: TerminalStrings, maxChars: Int): List<Span> {
    val weather = state.weather
    val sky = if (weather == null) {
        Span(s.noData, Tone.FAINT)
    } else {
        val temperature = Es.temperature(weather.temperatureC)
        Span(if (conditionLabel.isNullOrBlank()) temperature else "$temperature $conditionLabel", Tone.PRIMARY)
    }
    val sun = sunSpan(state.now.toLocalTime(), state.daylight, s) ?: return listOf(sky)
    val length = sky.text.length + SEPARATOR.length + sun.text.length
    return if (length > maxChars) listOf(sky) else listOf(sky, Span(SEPARATOR, Tone.DIM), sun)
}

private fun sunSpan(time: LocalTime, daylight: Daylight?, s: TerminalStrings): Span? = when {
    daylight == null -> null
    daylight.isDay(time) -> Span(s.sunset.format(Es.time(daylight.sunset)), Tone.AMBER)
    time.isBefore(daylight.sunrise) -> Span(s.sunrise.format(Es.time(daylight.sunrise)), Tone.DIM)
    else -> Span(s.sunriseNext.format(Es.time(daylight.sunrise)), Tone.DIM)
}

/** At or under this level, off the charger, the battery row turns into a warning. */
const val LOW_BATTERY_PERCENT = 20

fun batteryLine(state: LauncherState, s: TerminalStrings): List<Span> {
    val battery = state.battery ?: return listOf(Span(s.noData, Tone.FAINT))
    val level = Es.percent(battery.level)
    return when {
        battery.charging -> listOf(Span(level, Tone.PRIMARY), Span(SEPARATOR, Tone.DIM), Span(s.charging, Tone.AMBER))
        battery.level <= LOW_BATTERY_PERCENT -> listOf(Span(level + SEPARATOR + s.low, Tone.WARN))
        else -> listOf(Span(level, Tone.PRIMARY))
    }
}

/**
 * "6.240". Without the permission it offers to grant it, in the accent only when nothing else
 * on the screen is already asking for the same tap.
 */
fun stepsLine(state: LauncherState, s: TerminalStrings): List<Span> {
    val steps = state.steps
    return when {
        steps != null -> listOf(Span(Es.thousands(steps), Tone.PRIMARY))
        state.permissions.activity -> listOf(Span(s.noData, Tone.FAINT))
        state.permissions.calendar -> listOf(Span(s.grantHint, Tone.AMBER))
        else -> listOf(Span(s.noPermissionShort, Tone.FAINT))
    }
}

/** "wifi · 192.168.1.42": the address always whole, the name of the network is what gives way. */
fun netLine(state: LauncherState, s: TerminalStrings): FitLine {
    val wlan = state.tech.wlanIp
    val tunnel = state.tech.tailscaleIp
    fun line(name: String, ip: String) =
        FitLine(flex = Span(name, Tone.PRIMARY), tail = listOf(Span(SEPARATOR, Tone.DIM), Span(ip, Tone.PRIMARY)))
    return when {
        wlan != null -> line(s.wifi, wlan)
        tunnel != null -> line(s.tailscale, tunnel)
        else -> FitLine(listOf(Span(s.noNetwork, Tone.FAINT)))
    }
}

/**
 * The root row exists only when there is something to act on: the telnet is open to the
 * network, or the watch could not find out. Locked, the normal state, says nothing.
 */
fun rootLine(state: LauncherState, s: TerminalStrings): List<Span>? = when (state.tech.rootLock) {
    RootLock.LOCKED -> null
    RootLock.OPEN -> listOf(Span(s.rootOpen, Tone.WARN))
    null -> listOf(Span(s.rootUnknown, Tone.WARN))
}

private val AGE_HOURS = Regex("""(\d+) h(?: \d+(?: min)?)?""")

/**
 * A session's age as short as it reads: "hace 22 min" is "22 min", "hace 3 h 12" is "3 h",
 * a day or more is "ayer" or "3 d". Anything in another shape is left as it came.
 */
fun compactAge(status: String, s: TerminalStrings): String {
    val age = status.trim().removePrefix(s.agoPrefix)
    val hours = AGE_HOURS.matchEntire(age)?.groupValues?.get(1)?.toLongOrNull() ?: return age
    return when {
        hours < 24 -> "$hours h"
        hours < 48 -> s.yesterday
        else -> "${hours / 24} d"
    }
}

/** "launcher · 22 min": the age always whole, the title is what gets cut. Null without a session. */
fun claudeLine(state: LauncherState, s: TerminalStrings): FitLine? {
    val session = state.claude ?: return null
    return FitLine(
        flex = Span(session.title, Tone.PRIMARY),
        tail = listOf(Span(SEPARATOR, Tone.DIM), Span(compactAge(session.status, s), Tone.PRIMARY)),
    )
}

enum class RowKind { SKY, BATTERY, STEPS, NET, ROOT, CLAUDE, MISSING }

/** One status row. [known] is false when its source did not answer. [label] is empty for MISSING. */
data class StatusRow(val kind: RowKind, val label: String, val value: FitLine, val known: Boolean = true)

/** With this many sources silent, their rows fold into one line instead of repeating "sin datos". */
const val COLLAPSE_FROM = 3

/** Which rows go first when there are more than fit. */
private val DROP_ORDER = listOf(RowKind.NET, RowKind.STEPS, RowKind.CLAUDE, RowKind.BATTERY)

/**
 * The status block: sky, battery, steps and network always; root only when it is not locked;
 * Claude only with a session. At most [maxRows] of them.
 */
fun statusRows(state: LauncherState, conditionLabel: String?, s: TerminalStrings, valueChars: Int, maxRows: Int): List<StatusRow> {
    val all = ArrayList<StatusRow>(6)
    all += StatusRow(RowKind.SKY, s.labelSky, FitLine(skyLine(state, conditionLabel, s, valueChars)), known = state.weather != null)
    all += StatusRow(RowKind.BATTERY, s.labelBattery, FitLine(batteryLine(state, s)), known = state.battery != null)
    all += StatusRow(RowKind.STEPS, s.labelSteps, FitLine(stepsLine(state, s)), known = state.steps != null)
    all += StatusRow(RowKind.NET, s.labelNet, netLine(state, s), known = state.tech.wlanIp != null || state.tech.tailscaleIp != null)
    rootLine(state, s)?.let { all += StatusRow(RowKind.ROOT, s.labelRoot, FitLine(it), known = state.tech.rootLock != null) }
    claudeLine(state, s)?.let { all += StatusRow(RowKind.CLAUDE, s.labelClaude, it) }

    val silent = all.filter { !it.known }
    var rows: List<StatusRow> = all
    if (silent.size >= COLLAPSE_FROM) {
        val text = if (silent.size == all.size) {
            s.noData + SEPARATOR + s.noNetwork
        } else {
            val names = silent.map { it.label }
            "${s.without} ${names.dropLast(1).joinToString(", ")} ${s.nor} ${names.last()}"
        }
        rows = all.filter { it.known } + StatusRow(RowKind.MISSING, "", FitLine(flex = Span(text, Tone.DIM)), known = false)
    }
    for (kind in DROP_ORDER) {
        if (rows.size <= maxRows) break
        rows = rows.filter { it.kind != kind }
    }
    return rows.take(maxRows)
}

/** How many lines [text] takes in a place [capacity] monospaced characters wide: one, or two at most. */
fun lineCount(text: String, capacity: Int): Int = if (text.length > capacity) 2 else 1

/**
 * Where everything on the home screen goes, in units from the top. The block is as tall as what
 * it holds and sits a little above the middle of the round screen, where the lines are widest.
 */
data class HomeLayout(
    val dateTop: Float,
    val dateHeight: Float,
    val clockTop: Float,
    val clockBox: Float,
    /** With two status rows or fewer the clock takes the room they left. */
    val bigClock: Boolean,
    val eventTop: Float,
    val titleTop: Float,
    val titleHeight: Float,
    val subTop: Float,
    val subHeight: Float,
    val eventBottom: Float,
    val statusTop: Float,
    val rowHeight: Float,
    val rows: Int,
    /** Where the "$" and its cursor go; null when the rows need the line. */
    val promptTop: Float?,
    val bottom: Float,
)

const val CLOCK_BOX = 46f
const val CLOCK_BOX_BIG = 58f
const val HOME_ROW = 23f
/** The row height once the font scale is above 1. */
const val HOME_ROW_LARGE = 26f
/** How many status rows fit: five lines in all, the prompt being one of them when there is room. */
const val HOME_MAX_ROWS = 5
const val HOME_MAX_ROWS_LARGE = 4
private const val HOME_GAP = 12f
/** How far above the exact middle the block sits, and the lowest line it may reach. */
private const val HOME_LIFT = 6f
private const val HOME_MAX_BOTTOM = 300f
private const val HOME_MIN_TOP = 28f

fun homeMaxRows(scale: Float): Int = if (scale > 1f) HOME_MAX_ROWS_LARGE else HOME_MAX_ROWS

fun homeLayout(rows: Int, titleLines: Int, scale: Float): HomeLayout {
    val large = scale > 1f
    // Line boxes grow with the type and never shrink under it.
    val s = max(scale, 1f)
    val rowHeight = if (large) HOME_ROW_LARGE else HOME_ROW
    val prompt = !large && rows < HOME_MAX_ROWS
    val big = rows <= 2
    val dateHeight = 16f * s
    val clockBox = if (big) CLOCK_BOX_BIG else CLOCK_BOX
    val titleHeight = titleLines * 20f * s
    val subHeight = 20f * s
    val eventHeight = 3f + titleHeight + subHeight + 3f
    val statusHeight = rows * rowHeight + if (prompt) rowHeight else 0f
    val total = dateHeight + 2f + clockBox + HOME_GAP + eventHeight + HOME_GAP + statusHeight
    // Near the bottom the round screen is too narrow for the label column: a tall block moves up instead.
    val top = min((360f - total) / 2f - HOME_LIFT, HOME_MAX_BOTTOM - total).coerceAtLeast(HOME_MIN_TOP)
    val clockTop = top + dateHeight + 2f
    val eventTop = clockTop + clockBox + HOME_GAP
    val statusTop = eventTop + eventHeight + HOME_GAP
    val rowsBottom = statusTop + rows * rowHeight
    return HomeLayout(
        dateTop = top, dateHeight = dateHeight, clockTop = clockTop, clockBox = clockBox, bigClock = big,
        eventTop = eventTop, titleTop = eventTop + 3f, titleHeight = titleHeight,
        subTop = eventTop + 3f + titleHeight, subHeight = subHeight, eventBottom = eventTop + eventHeight,
        statusTop = statusTop, rowHeight = rowHeight, rows = rows,
        promptTop = if (prompt) rowsBottom else null, bottom = statusTop + statusHeight,
    )
}

/** Everything the home screen draws, decided in one place. */
data class HomeModel(val next: NextLine, val titleLines: Int, val rows: List<StatusRow>, val layout: HomeLayout)

/**
 * [valueChars] and [titleChars] are how many characters fit in a status value and in the event
 * title, as measured; [scale] is the type scale in use.
 */
fun homeModel(state: LauncherState, conditionLabel: String?, s: TerminalStrings, scale: Float, valueChars: Int, titleChars: Int): HomeModel {
    val next = nextLine(state, s)
    val title = if (next.time == null) next.title else next.time + " " + next.title
    val titleLines = lineCount(title, titleChars)
    val rows = statusRows(state, conditionLabel, s, valueChars, homeMaxRows(scale))
    return HomeModel(next, titleLines, rows, homeLayout(rows.size, titleLines, scale))
}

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

/** Which daylight the arc over the clock shows. */
enum class SunPhase { BEFORE_DAWN, DAY, NIGHT }

fun sunPhase(time: LocalTime, daylight: Daylight?): SunPhase? = when {
    daylight == null -> null
    daylight.isDay(time) -> SunPhase.DAY
    time.isBefore(daylight.sunrise) -> SunPhase.BEFORE_DAWN
    else -> SunPhase.NIGHT
}

/**
 * Always-on: how far the whole face moves this [minute], in units. It walks a 5 x 5 grid, two
 * units either way, so no pixel is lit for the whole day.
 */
fun ambientShift(minute: Int): Pair<Int, Int> = (minute % 5 - 2) to (minute / 5 % 5 - 2)

/** Always-on shows the battery only when it matters: charging, or low. */
fun ambientBattery(state: LauncherState, s: TerminalStrings): List<Span>? {
    val battery = state.battery ?: return null
    return if (battery.charging || battery.level <= LOW_BATTERY_PERCENT) batteryLine(state, s) else null
}

/** Where the sun is between sunrise (0) and sunset (1); null at night or without [daylight]. */
fun sunProgress(time: LocalTime, daylight: Daylight?): Float? {
    if (daylight == null || !daylight.isDay(time)) return null
    val length = daylight.length.toMillis()
    if (length <= 0L) return null
    return (Duration.between(daylight.sunrise, time).toMillis().toFloat() / length).coerceIn(0f, 1f)
}

// ---------------------------------------------------------------------------------------------
// Commands: the apps and the style switcher, as a terminal would list them
// ---------------------------------------------------------------------------------------------

/**
 * One line of the apps view. [app] is null for the command that opens the style switcher.
 * [tunnelIp] is set only on the Tailscale app, and only while the tunnel is up.
 */
data class Command(
    val name: String,
    val initial: Char,
    val app: AppInfo?,
    val isTunnel: Boolean = false,
    val tunnelIp: String? = null,
) {
    /** Unique and stable. */
    val key: String get() = app?.key ?: "terminal:styles"
}

/** Initial used for the ring and the prompt when a name does not start with a letter. */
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
fun buildCommands(apps: List<AppInfo>, tech: TechState, s: TerminalStrings): List<Command> {
    val all = ArrayList<Command>(apps.size + 1)
    for (app in apps) {
        val name = app.label.trim().lowercase(SPANISH)
        val tunnel = isTailscale(app)
        all += Command(name, initialOf(name), app, isTunnel = tunnel, tunnelIp = if (tunnel) tech.tailscaleIp else null)
    }
    all += Command(s.styles, STYLES_INITIAL, app = null)
    return all.sortedWith(
        compareBy<Command> { if (it.initial == OTHER_INITIAL) 0 else if (it.initial == STYLES_INITIAL) 2 else 1 }
            .thenBy { it.initial }
            .thenBy { fold(it.name) }
            .thenBy { it.key },
    )
}

/**
 * The short datum on the right of a command; null when there is nothing real to say, which is
 * the case of most apps: the launcher knows their name and nothing else worth a glance.
 */
fun noteOf(command: Command, s: TerminalStrings): Span? = when {
    command.app == null -> Span(s.styleName, Tone.DIM)
    // A tunnel that is down is a failure: it must show more than one that is up, not less.
    command.isTunnel -> if (command.tunnelIp != null) Span(s.up, Tone.OK) else Span(s.down, Tone.WARN)
    else -> null
}

/**
 * A package name cut to [maxChars] by dropping its leading segments, which say the least:
 * "com.google.android.deskclock" becomes "…android.deskclock".
 */
fun fitPackage(packageName: String, maxChars: Int): String {
    if (packageName.length <= maxChars) return packageName
    var rest = packageName
    while (rest.length + 1 > maxChars) {
        val dot = rest.indexOf('.')
        if (dot < 0) return "…" + rest.takeLast((maxChars - 1).coerceAtLeast(0))
        rest = rest.substring(dot + 1)
    }
    return "…$rest"
}

/** The two lines of the detail card, each at most [maxChars] long where the logic can help it. */
fun detailOf(command: Command, s: TerminalStrings, maxChars: Int = Int.MAX_VALUE): Pair<String, String> {
    val app = command.app ?: return s.stylesLine to s.stylesCurrent.format(s.styleName)
    val opened = when (app.launchCount) {
        0 -> s.neverOpened
        1 -> s.openedOnce
        else -> s.openedMany.format(app.launchCount)
    }
    val first = if (command.isTunnel) command.tunnelIp ?: s.tunnelDown else fitPackage(app.packageName, maxChars)
    return first to opened
}

/** What the card's one button says: it opens the app, or on the style switcher changes the style. */
fun actionLabel(command: Command, s: TerminalStrings): String = if (command.app == null) s.change else s.open

/** The distinct initials in list order: the letters drawn around the ring. */
fun ringInitials(commands: List<Command>): List<Char> {
    val out = ArrayList<Char>()
    for (command in commands) if (out.isEmpty() || out[out.size - 1] != command.initial) out += command.initial
    return out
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

enum class Screen { HOME, APPS }

/**
 * Where the user is. [filter] is the initial typed at the prompt by a fast spin (or a tap on the
 * ring): the view then shows only that group, with the selected command opened as a card.
 * [trailFrom] is the initial the fast spin started from, for the trail it leaves on the ring.
 * [settled] is false while that spin is still going: the group is listed, and only once the
 * bezel stops ([settle]) does the selected command open as a card.
 */
data class Nav(
    val screen: Screen = Screen.HOME,
    val selected: Int = 0,
    val filter: Char? = null,
    val trailFrom: Char? = null,
    val trailClockwise: Boolean = true,
    val settled: Boolean = true,
) {
    /** True while a fast spin is filtering and has not stopped yet. */
    val spinning: Boolean get() = screen == Screen.APPS && filter != null && !settled

    /** True when the selected command is open as a card. */
    val detail: Boolean get() = screen == Screen.APPS && filter != null && settled
}

/** How long the bezel must rest after a fast spin before the command opens its detail. */
const val SETTLE_MILLIS = 320L

/** The bezel stopped: the filtered command opens its card. */
fun Nav.settle(): Nav = if (settled) this else copy(settled = true)

/**
 * One bezel click. [step] > 0 is clockwise. A slow click moves one line; a [fast] one (see
 * [SpinDetector]) jumps to the first command of the next initial and filters by it.
 * Home is one click counter-clockwise from the top of the unfiltered list, and the unfiltered
 * list is one click counter-clockwise from the first card.
 */
fun Nav.detent(step: Int, fast: Boolean, commands: List<Command>): Nav {
    if (step == 0 || commands.isEmpty()) return this
    val direction = if (step > 0) 1 else -1
    if (screen == Screen.HOME) return if (direction > 0) Nav(Screen.APPS, 0) else this
    val at = selected.coerceIn(0, commands.lastIndex)
    if (!fast) {
        val next = at + direction
        if (filter == null) {
            return if (next < 0) Nav() else copy(selected = next.coerceAtMost(commands.lastIndex), trailFrom = null, settled = true)
        }
        // Counter-clockwise past the first card closes it, so the bezel alone can always get home.
        if (next < 0) return clearFilter()
        val clamped = next.coerceAtMost(commands.lastIndex)
        return copy(selected = clamped, filter = commands[clamped].initial, trailFrom = null, settled = true)
    }
    val current = commands[at].initial
    val range = groupRange(commands, current)
    val neighbour = if (direction > 0) range.last + 1 else range.first - 1
    if (neighbour !in commands.indices) return copy(selected = range.first, filter = current, settled = false)
    val initial = commands[neighbour].initial
    val clockwise = direction > 0
    val from = if (trailFrom != null && trailClockwise == clockwise) trailFrom else current
    return copy(
        selected = groupRange(commands, initial).first,
        filter = initial,
        trailFrom = from,
        trailClockwise = clockwise,
        settled = false,
    )
}

/** A tap on a ring letter: same as spinning fast until [initial]. Unknown initials are ignored. */
fun Nav.jumpTo(initial: Char, commands: List<Command>): Nav {
    val range = groupRange(commands, initial)
    if (range.isEmpty()) return this
    // No trail: nothing turned, and the card opens at once.
    return copy(screen = Screen.APPS, selected = range.first, filter = initial, trailFrom = null, settled = true)
}

/** Selects the row at [index], keeping the current mode. Rows that do not exist are ignored. */
fun Nav.select(index: Int, commands: List<Command>): Nav {
    if (index !in commands.indices) return this
    return copy(selected = index, filter = if (filter == null) null else commands[index].initial, trailFrom = null, settled = true)
}

/** "Volver": back to the whole list, on the same command. */
fun Nav.clearFilter(): Nav = copy(filter = null, trailFrom = null, settled = true)

/** The back button: clears the prompt first, then leaves the apps view. */
fun Nav.back(): Nav = when {
    screen == Screen.HOME -> this
    filter != null -> clearFilter()
    else -> Nav()
}

/** Keeps the selection valid when the app list changes under it. */
fun Nav.reconcile(commands: List<Command>): Nav {
    if (screen == Screen.HOME) return this
    if (commands.isEmpty()) return Nav()
    val at = selected.coerceIn(0, commands.lastIndex)
    val initial = commands[at].initial
    if (at == selected && (filter == null || filter == initial)) return this
    return copy(selected = at, filter = if (filter == null) null else initial, trailFrom = null, settled = true)
}

/**
 * What is typed at the prompt: the initial alone while browsing, and "t*" (every name that
 * starts with t, as a shell would write it) while that initial is filtering.
 */
fun promptText(nav: Nav, initial: Char): String = if (nav.filter == null) initial.toString() else "$initial*"

/**
 * The right end of the prompt, one meaning per shape: "27/31" is the position in the whole list,
 * "4 con t" in amber how many a fast spin has left, "…" that the list has not arrived. The card
 * shows none: there is nothing to count.
 */
fun counter(nav: Nav, commands: List<Command>, loading: Boolean, s: TerminalStrings): Span? {
    val filter = nav.filter
    return when {
        loading -> Span("…", Tone.DIM)
        filter == null -> Span("${nav.selected + 1}/${commands.size}", Tone.DIM)
        nav.spinning -> Span(s.matches.format(groupRange(commands, filter).count(), filter.toString()), Tone.AMBER)
        else -> null
    }
}

/** How many lines the list shows: the selected one in the middle. */
const val VISIBLE_ROWS = 5

/**
 * Lines recede from the selected one, but stay legible outdoors: its neighbours at full
 * strength, the outer two at 80 % (6.7:1 for a name). The amber box marks the selection; the
 * fade only hints at it.
 */
fun rowAlpha(offsetFromSelected: Int): Float = if (abs(offsetFromSelected) <= 1) 1f else 0.8f

/**
 * Tells a fast spin from deliberate clicks: a click is fast when it follows the previous one,
 * in the same direction, within [fastGapMillis]. The first click of a burst is never fast.
 */
class SpinDetector(private val fastGapMillis: Long = FAST_GAP_MILLIS) {
    private var lastMillis = Long.MIN_VALUE
    private var lastDirection = 0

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
// Ring geometry (clock degrees: 0 at 12 o'clock, clockwise)
// ---------------------------------------------------------------------------------------------

/** Angle of the letter at [index] among [count] initials spread evenly, the first at 12 o'clock. */
fun ringAngle(index: Int, count: Int): Float = if (count <= 0) 0f else index * 360f / count

/** Half the sweep of the amber mark: half a sector in all, between 8 and 30 degrees. */
fun ringHalfSweep(count: Int): Float = (360f / max(count, 1) / 4f).coerceIn(4f, 15f)

/** The letter nearest to [clockDegrees]. */
fun nearestRingIndex(clockDegrees: Float, count: Int): Int {
    if (count <= 0) return 0
    val sector = 360f / count
    return Math.floorMod((clockDegrees / sector).roundToInt(), count)
}

/** Clock angle of the vector ([dx], [dy]) in screen coordinates (y grows downwards). */
fun clockAngle(dx: Float, dy: Float): Float {
    val degrees = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat()
    return if (degrees < 0f) degrees + 360f else degrees
}

/** How many letters apart two initials are, going round the shorter way. */
fun ringDistance(index: Int, selected: Int, count: Int): Int {
    val d = abs(index - selected)
    return if (count <= 0) d else min(d, count - d)
}

/**
 * The current letter and two on each side are drawn at full strength; the rest step back, but
 * only as far as 4.5:1: each one is small text and a tap target, and together they show how far
 * there is to turn.
 */
fun ringLetterAlpha(distance: Int): Float = if (distance <= 2) 1f else 0.9f

/** An arc from [start], [sweep] degrees long; positive is clockwise. */
data class ArcSpan(val start: Float, val sweep: Float)

/**
 * The trail a fast spin leaves on the ring: from the letter it started at to the one it is on,
 * the way it turned. Null when they are the same letter.
 */
fun trailArc(fromIndex: Int, toIndex: Int, count: Int, clockwise: Boolean): ArcSpan? {
    if (count < 2 || fromIndex == toIndex) return null
    val from = ringAngle(fromIndex, count)
    val to = ringAngle(toIndex, count)
    val sweep = if (clockwise) mod360(to - from) else -mod360(from - to)
    return if (sweep == 0f) null else ArcSpan(from, sweep)
}

private fun mod360(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

// ---------------------------------------------------------------------------------------------
// Touch: one hit test for the whole round screen
// ---------------------------------------------------------------------------------------------

sealed interface Hit {
    data object None : Hit
    /** Home: the prompt line and everything under it. */
    data object EnterApps : Hit
    /** Home: the clock and the next-event block. */
    data object Next : Hit
    /** Home: the status rows. */
    data object Status : Hit
    /** Apps: the prompt line; it does what the back button does. */
    data object Prompt : Hit
    /** Apps: the list line [offset] rows away from the selected one (0 = the selected one). */
    data class Row(val offset: Int) : Hit
    /** Detail: the whole card, button included. */
    data object Open : Hit
    /** Detail: under the card, where the hint says how to go back. */
    data object Clear : Hit
    /** Apps: the outer band where the initials are. */
    data class Ring(val angle: Float) : Hit
}

private const val CENTER = 180f
private const val RING_INNER_RADIUS = 140f

/** The list: the selected line's centre, the distance between lines, and their heights. */
const val LIST_CENTER = 190f
const val ROW_PITCH = 48f
/** The selected line is taller: a long name gets its second line there. */
const val SELECTED_ROW_HEIGHT = 52f
const val ROW_HEIGHT = 44f
/** Everything above this is the prompt line. */
const val PROMPT_BOTTOM = 76f

/**
 * Height of the band that launches the selected command. On this watch one unit is one physical
 * pixel and a finger needs about 64 of them; the main action of the screen gets more. The lines
 * around it only move the selection, so a near miss never opens the wrong app.
 */
const val LAUNCH_BAND = 72f

/** A finger's worth of screen: no zone that acts is shorter. */
const val MIN_TOUCH = 64f

/** Home's three bands: the clock and next event above [statusTop], the apps from [appsTop] down. */
data class HomeZones(val statusTop: Float, val appsTop: Float)

fun homeZones(layout: HomeLayout): HomeZones {
    // Low enough to leave the event block whole, never so low that the two bands under it get thin.
    val statusTop = (layout.eventBottom + 6f).coerceAtMost(360f - 2f * MIN_TOUCH)
    val wanted = layout.promptTop ?: layout.bottom
    return HomeZones(statusTop, wanted.coerceAtMost(360f - MIN_TOUCH).coerceAtLeast(statusTop + MIN_TOUCH))
}

/** The detail card, in units. */
const val CARD_X = 84f
const val CARD_W = 192f
const val CARD_TOP = 84f
const val CARD_PAD = 10f
const val CARD_BUTTON = 56f

/** Where the parts of the detail card go: it grows when the name needs a second line. */
data class CardLayout(val titleHeight: Float, val linesTop: Float, val lineHeight: Float, val buttonTop: Float, val bottom: Float)

fun cardLayout(titleLines: Int, scale: Float): CardLayout {
    val s = max(scale, 1f)
    val titleHeight = if (titleLines > 1) 16f + 2f * 18f * s else 34f * s
    val lineHeight = 19f * s
    val linesTop = CARD_TOP + titleHeight
    val buttonTop = linesTop + 2f * lineHeight + 9f
    return CardLayout(titleHeight, linesTop, lineHeight, buttonTop, buttonTop + CARD_BUTTON + CARD_PAD)
}

/**
 * What is under the finger at ([x], [y]) units. [home] is where the home bands are and
 * [cardBottom] where the open card ends.
 */
fun hitTest(x: Float, y: Float, nav: Nav, home: HomeZones, cardBottom: Float): Hit {
    if (nav.screen == Screen.HOME) {
        return when {
            y >= home.appsTop -> Hit.EnterApps
            y >= home.statusTop -> Hit.Status
            else -> Hit.Next
        }
    }
    if (hypot(x - CENTER, y - CENTER) >= RING_INNER_RADIUS) return Hit.Ring(clockAngle(x - CENTER, y - CENTER))
    if (y < PROMPT_BOTTOM) return Hit.Prompt
    if (!nav.detail) {
        val fromCenter = y - LIST_CENTER
        if (abs(fromCenter) <= LAUNCH_BAND / 2f) return Hit.Row(0)
        val rows = (fromCenter / ROW_PITCH).roundToInt().coerceIn(-2, 2)
        return Hit.Row(if (rows != 0) rows else if (fromCenter > 0f) 1 else -1)
    }
    // The card is one target, as tall as it is: the button only says what the tap does.
    return if (y <= cardBottom + 4f) Hit.Open else Hit.Clear
}

// ---------------------------------------------------------------------------------------------
// Type
// ---------------------------------------------------------------------------------------------

/**
 * The system font scale, kept within what the fixed line grid can hold: past 1.15 the labels
 * of the status rows run into their values on a 360-pixel screen.
 */
fun typeScale(fontScale: Float): Float = fontScale.coerceIn(0.85f, 1.15f)

/** The clock does not grow: it is already the biggest thing on the screen, and the rows need the room. */
fun displayScale(fontScale: Float): Float = fontScale.coerceIn(0.85f, 1f)

/** How many monospaced characters, each [advancePx] wide as measured, fit in [widthPx]. */
fun monoCapacity(widthPx: Float, advancePx: Float): Int =
    if (advancePx <= 0f) 0 else (widthPx / advancePx + 0.001f).toInt()
