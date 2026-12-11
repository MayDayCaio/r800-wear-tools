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
import kotlin.math.roundToInt

/*
 * Pure logic of the Terminal style: what each line says, how the command list is built and
 * walked, and the geometry of the ring. No Android or Compose types, so all of it is unit tested.
 * Lengths are in "units": the mockup's pixels on its 360 x 360 canvas.
 */

/** Every Spanish text the logic needs; the composable fills it from strings.xml. */
data class TerminalStrings(
    val noAgenda: String,
    val grantHint: String,
    val calendarSilent: String,
    val free: String,
    val freeSub: String,
    val today: String,
    val tomorrow: String,
    val allDay: String,
    val now: String,
    /** "hasta %s" */
    val until: String,
    val noData: String,
    /** "ocaso %s" */
    val sunset: String,
    /** "orto %s" */
    val sunrise: String,
    val night: String,
    val charging: String,
    val low: String,
    val wifi: String,
    val tailscale: String,
    val noNetwork: String,
    val rootLocked: String,
    val rootOpen: String,
    val rootUnknown: String,
    val noSession: String,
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
)

/** Colour role of a piece of text. */
enum class Tone { PRIMARY, DIM, FAINT, AMBER, OK, WARN }

data class Span(val text: String, val tone: Tone)

private const val SEPARATOR = " · "

// ---------------------------------------------------------------------------------------------
// Home: the next event and the five status rows
// ---------------------------------------------------------------------------------------------

/** What a tap on the "next" block does. */
enum class NextAction { NONE, REQUEST_PERMISSIONS, REFRESH }

/**
 * The block under the clock. [time] is the amber prefix ("17:30", "hoy") or null in an empty
 * state; [live] is false for empty states, which are drawn dimmed.
 */
data class NextLine(
    val time: String?,
    val title: String,
    val sub: String,
    val live: Boolean,
    val action: NextAction,
)

fun nextLine(state: LauncherState, s: TerminalStrings): NextLine {
    val events = state.events
        ?: return if (!state.permissions.calendar) {
            NextLine(null, s.noAgenda, s.grantHint, live = false, action = NextAction.REQUEST_PERMISSIONS)
        } else {
            NextLine(null, s.noAgenda, s.calendarSilent, live = false, action = NextAction.REFRESH)
        }
    val now = state.now
    val timed = events.nextTimed(now)
    if (timed != null) {
        val whenText = if (timed.isOngoing(now)) {
            s.now + SEPARATOR + s.until.format(Es.time(timed.end.toLocalTime()))
        } else {
            Es.until(now, timed.start)
        }
        return NextLine(
            time = Es.time(timed.start.toLocalTime()),
            title = timed.title,
            sub = join(whenText, timed.location),
            live = true,
            action = NextAction.NONE,
        )
    }
    val allDay = events.firstOrNull { it.allDay && it.end.isAfter(now) }
        ?: return NextLine(null, s.free, s.freeSub, live = false, action = NextAction.NONE)
    val day = if (allDay.start.toLocalDate().isAfter(now.toLocalDate())) s.tomorrow else s.today
    return NextLine(day, allDay.title, join(s.allDay, allDay.location), live = true, action = NextAction.NONE)
}

private fun join(first: String, second: String?): String {
    val extra = second?.trim().orEmpty()
    return if (extra.isEmpty()) first else first + SEPARATOR + extra
}

/**
 * "9° despejado · ocaso 17:48". [conditionLabel] is the resolved Spanish label of the weather
 * condition, or null. When the whole line is longer than [maxChars] the sun part goes: the arc
 * over the clock already shows it.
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
    else -> Span(s.night, Tone.DIM)
}

/** At or under this level, off the charger, the battery row turns into a warning. */
const val LOW_BATTERY_PERCENT = 15

fun batteryLine(state: LauncherState, s: TerminalStrings): List<Span> {
    val battery = state.battery ?: return listOf(Span(s.noData, Tone.FAINT))
    val level = Es.percent(battery.level)
    return when {
        battery.charging -> listOf(Span(level, Tone.PRIMARY), Span(SEPARATOR, Tone.DIM), Span(s.charging, Tone.AMBER))
        battery.level <= LOW_BATTERY_PERCENT -> listOf(Span(level + SEPARATOR + s.low, Tone.WARN))
        else -> listOf(Span(level, Tone.PRIMARY))
    }
}

fun ipLine(state: LauncherState, s: TerminalStrings): List<Span> {
    val wlan = state.tech.wlanIp
    val tunnel = state.tech.tailscaleIp
    return when {
        wlan != null -> listOf(Span(wlan + SEPARATOR + s.wifi, Tone.PRIMARY))
        tunnel != null -> listOf(Span(tunnel + SEPARATOR + s.tailscale, Tone.PRIMARY))
        else -> listOf(Span(s.noNetwork, Tone.FAINT))
    }
}

fun rootLine(state: LauncherState, s: TerminalStrings): List<Span> = listOf(
    when (state.tech.rootLock) {
        RootLock.LOCKED -> Span(s.rootLocked, Tone.OK)
        RootLock.OPEN -> Span(s.rootOpen, Tone.WARN)
        null -> Span(s.rootUnknown, Tone.FAINT)
    },
)

fun claudeLine(state: LauncherState, s: TerminalStrings): List<Span> {
    val session = state.claude ?: return listOf(Span(s.noSession, Tone.FAINT))
    return listOf(Span(session.title + SEPARATOR + session.status, Tone.PRIMARY))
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
 * Every launchable app plus the style switcher, in lower case, sorted so that each initial is
 * one contiguous group ([OTHER_INITIAL] first, then a to z).
 */
fun buildCommands(apps: List<AppInfo>, tech: TechState, s: TerminalStrings): List<Command> {
    val all = ArrayList<Command>(apps.size + 1)
    for (app in apps) {
        val name = app.label.trim().lowercase(SPANISH)
        val tunnel = isTailscale(app)
        all += Command(name, initialOf(name), app, isTunnel = tunnel, tunnelIp = if (tunnel) tech.tailscaleIp else null)
    }
    all += Command(s.styles, initialOf(s.styles), app = null)
    return all.sortedWith(
        compareBy<Command> { if (it.initial == OTHER_INITIAL) 0 else 1 }
            .thenBy { it.initial }
            .thenBy { fold(it.name) }
            .thenBy { it.key },
    )
}

/** The short datum on the right of a command; null when there is nothing real to say. */
fun noteOf(command: Command, s: TerminalStrings): Span? {
    val app = command.app ?: return Span(s.styleName, Tone.DIM)
    return when {
        command.isTunnel -> if (command.tunnelIp != null) Span(s.up, Tone.OK) else Span(s.down, Tone.DIM)
        app.launchCount > 0 -> Span("×${app.launchCount}", Tone.DIM)
        else -> null
    }
}

/** The two lines of the detail card. */
fun detailOf(command: Command, s: TerminalStrings): Pair<String, String> {
    val app = command.app ?: return s.stylesLine to s.stylesCurrent.format(s.styleName)
    val opened = when (app.launchCount) {
        0 -> s.neverOpened
        1 -> s.openedOnce
        else -> s.openedMany.format(app.launchCount)
    }
    val first = if (command.isTunnel) command.tunnelIp ?: s.tunnelDown else app.packageName
    return first to opened
}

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
 * [trailFrom] is the initial the fast spin started from, for the dashed trail on the ring.
 */
data class Nav(
    val screen: Screen = Screen.HOME,
    val selected: Int = 0,
    val filter: Char? = null,
    val trailFrom: Char? = null,
    val trailClockwise: Boolean = true,
)

/**
 * One bezel click. [step] > 0 is clockwise. A slow click moves one line; a [fast] one (see
 * [SpinDetector]) jumps to the first command of the next initial and filters by it.
 * Home is one click counter-clockwise from the top of the unfiltered list.
 */
fun Nav.detent(step: Int, fast: Boolean, commands: List<Command>): Nav {
    if (step == 0 || commands.isEmpty()) return this
    val direction = if (step > 0) 1 else -1
    if (screen == Screen.HOME) return if (direction > 0) Nav(Screen.APPS, 0) else this
    val at = selected.coerceIn(0, commands.lastIndex)
    if (!fast) {
        val next = at + direction
        if (filter == null) {
            return if (next < 0) Nav() else copy(selected = next.coerceAtMost(commands.lastIndex), trailFrom = null)
        }
        val clamped = next.coerceIn(0, commands.lastIndex)
        return copy(selected = clamped, filter = commands[clamped].initial, trailFrom = null)
    }
    val current = commands[at].initial
    val range = groupRange(commands, current)
    val neighbour = if (direction > 0) range.last + 1 else range.first - 1
    if (neighbour !in commands.indices) return copy(selected = range.first, filter = current)
    val initial = commands[neighbour].initial
    val clockwise = direction > 0
    val from = if (trailFrom != null && trailClockwise == clockwise) trailFrom else current
    return copy(
        selected = groupRange(commands, initial).first,
        filter = initial,
        trailFrom = from,
        trailClockwise = clockwise,
    )
}

/** A tap on a ring letter: same as spinning fast until [initial]. Unknown initials are ignored. */
fun Nav.jumpTo(initial: Char, commands: List<Command>): Nav {
    val range = groupRange(commands, initial)
    if (range.isEmpty()) return this
    val current = commands.getOrNull(selected)?.initial
    return copy(
        screen = Screen.APPS,
        selected = range.first,
        filter = initial,
        trailFrom = current?.takeIf { it != initial },
        trailClockwise = range.first >= selected,
    )
}

/** Selects the row at [index], keeping the current mode. Rows that do not exist are ignored. */
fun Nav.select(index: Int, commands: List<Command>): Nav {
    if (index !in commands.indices) return this
    return copy(selected = index, filter = if (filter == null) null else commands[index].initial, trailFrom = null)
}

/** "Borrar": back to the whole list, on the same command. */
fun Nav.clearFilter(): Nav = copy(filter = null, trailFrom = null)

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
    return copy(selected = at, filter = if (filter == null) null else initial, trailFrom = null)
}

/** "5/10": the position while browsing, how many are left while filtering. */
fun counterText(nav: Nav, commands: List<Command>): String {
    val shown = if (nav.filter == null) nav.selected + 1 else groupRange(commands, nav.filter).count()
    return "$shown/${commands.size}"
}

/** How many lines the list shows: the selected one in the middle. */
const val VISIBLE_ROWS = 5

/** Command index for each of the [VISIBLE_ROWS] lines around [selected]; -1 where the list has ended. */
fun visibleRows(selected: Int, size: Int): IntArray = IntArray(VISIBLE_ROWS) { slot ->
    val index = selected + slot - VISIBLE_ROWS / 2
    if (index in 0 until size) index else -1
}

/** Lines fade away from the selected one, as in the mockup: 1, .72, .42. */
fun rowAlpha(offsetFromSelected: Int): Float = when (abs(offsetFromSelected)) {
    0 -> 1f
    1 -> 0.72f
    else -> 0.42f
}

/** The command shown under the detail card: the next one with the same initial, if any. */
fun restIndex(nav: Nav, commands: List<Command>): Int? {
    val filter = nav.filter ?: return null
    val next = nav.selected + 1
    return if (next in commands.indices && commands[next].initial == filter) next else null
}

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

/** An arc from [start], [sweep] degrees long; positive is clockwise. */
data class ArcSpan(val start: Float, val sweep: Float)

/**
 * The dashed trail a fast spin leaves between the marks of two initials, in the direction it
 * travelled. Null when there is nothing between them.
 */
fun trailArc(fromIndex: Int, toIndex: Int, count: Int, clockwise: Boolean): ArcSpan? {
    if (count < 2 || fromIndex == toIndex) return null
    val half = ringHalfSweep(count)
    val from = ringAngle(fromIndex, count)
    val to = ringAngle(toIndex, count)
    return if (clockwise) {
        val start = from + half
        val sweep = mod360(to - half - start)
        if (sweep <= 0f) null else ArcSpan(mod360(start), sweep)
    } else {
        val start = from - half
        val sweep = mod360(start - (to + half))
        if (sweep <= 0f) null else ArcSpan(mod360(start), -sweep)
    }
}

private fun mod360(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

// ---------------------------------------------------------------------------------------------
// Touch: one hit test for the whole round screen
// ---------------------------------------------------------------------------------------------

sealed interface Hit {
    data object None : Hit
    /** Home: the prompt line. */
    data object EnterApps : Hit
    /** Home: the next-event block. */
    data object Next : Hit
    /** Home: the status rows. */
    data object Refresh : Hit
    /** Apps: the prompt line. */
    data object Prompt : Hit
    /** Apps: the list line [offset] rows away from the selected one (0 = the selected one). */
    data class Row(val offset: Int) : Hit
    /** Detail card: the card itself and "abrir". */
    data object Open : Hit
    /** Detail card: "borrar". */
    data object Clear : Hit
    /** The line under the detail card. */
    data object Rest : Hit
    /** Apps: the outer band where the initials are. */
    data class Ring(val angle: Float) : Hit
}

private const val CENTER = 180f
private const val ROW_HEIGHT = 48f
private const val SELECTED_ROW_CENTER = 186f
private const val RING_INNER_RADIUS = 140f

/**
 * What is under the finger at ([x], [y]) units. [minTarget] is 48 dp expressed in units: the
 * selected line (the only one that launches) is at least that tall, its neighbours only select.
 */
fun hitTest(x: Float, y: Float, nav: Nav, hasRest: Boolean, minTarget: Float): Hit {
    if (nav.screen == Screen.HOME) {
        return when {
            y >= 264f -> Hit.EnterApps
            y >= 152f -> Hit.Refresh
            y >= 96f -> Hit.Next
            else -> Hit.None
        }
    }
    if (hypot(x - CENTER, y - CENTER) >= RING_INNER_RADIUS) return Hit.Ring(clockAngle(x - CENTER, y - CENTER))
    if (y < 66f) return Hit.Prompt
    if (nav.filter == null) {
        val fromCenter = y - SELECTED_ROW_CENTER
        if (abs(fromCenter) <= max(ROW_HEIGHT, minTarget) / 2f) return Hit.Row(0)
        val rows = (fromCenter / ROW_HEIGHT).roundToInt().coerceIn(-2, 2)
        return Hit.Row(if (rows != 0) rows else if (fromCenter > 0f) 1 else -1)
    }
    return when {
        y < 148f -> Hit.Open
        y < 219f -> if (x < CENTER) Hit.Open else Hit.Clear
        y < 268f && hasRest -> Hit.Rest
        else -> Hit.None
    }
}

// ---------------------------------------------------------------------------------------------
// Type
// ---------------------------------------------------------------------------------------------

/** The system font scale, kept within what the fixed line grid can hold. */
fun typeScale(fontScale: Float): Float = fontScale.coerceIn(0.85f, 1.3f)

/** The clock grows less: it is already the biggest thing on the screen. */
fun displayScale(fontScale: Float): Float = fontScale.coerceIn(0.85f, 1.1f)

/** Advance of one character of JetBrains Mono, in em. */
private const val MONO_ADVANCE_EM = 0.6f

/** How many monospaced characters of [fontUnits] fit in [widthUnits] at [scale]. */
fun monoCapacity(widthUnits: Float, fontUnits: Float, scale: Float): Int =
    (widthUnits / (fontUnits * scale * MONO_ADVANCE_EM) + 0.001f).toInt()
