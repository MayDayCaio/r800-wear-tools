package dev.caio.watchlauncher.style.atlas

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.Weather
import dev.caio.watchlauncher.core.mostUsed
import dev.caio.watchlauncher.core.nextTimed
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Pure logic of the "Atlas con pestañas" style: geometry in the watch's 360 px design space,
// navigation, and what each leaf says. No Android types, so all of it is unit tested.

/**
 * The index tabs on the right edge, top to bottom, with the arc each one takes on the rail.
 * [pages] is how many bezel clicks the tab holds: "Día" is the sky first, then the steps.
 */
enum class AtlasTab(val spanDegrees: Float, val pages: Int = 1) {
    HOY(40f), AGENDA(34f), DIA(30f, pages = 2), APPS(28f), CLAUDE(34f),
}

/** A tab's stretch of the rail in clock degrees (0 = 12 o'clock, clockwise). */
data class TabArc(val start: Float, val end: Float) {
    val sweep: Float get() = end - start
    val middle: Float get() = (start + end) / 2f
}

/** One star of the backdrop, in design units. */
data class Star(val x: Float, val y: Float, val radius: Float, val alpha: Float)

/** The two touch zones of the "Hoy" leaf. */
enum class HoyZone { DAY, STATS }

/** Measures of the style, all in the watch's 360 x 360 px design space. Scale by `screen / 360`. */
object AtlasGeometry {
    const val DESIGN = 360f
    const val RAIL_START = 22f
    const val RAIL_GAP = 4f
    /** The rail stops short of the glass edge, where the bezel's lip shades the screen. */
    const val RAIL_OUTER_RADIUS = 176f
    const val ACTIVE_WIDTH = 30f
    const val IDLE_WIDTH = 16f

    // The leaf is as large as the round glass and the rail allow: with this corner radius every
    // corner stays 11 px inside the glass on the left and 7 px clear of an active tab on the right.
    const val LEAF_LEFT = 35f
    const val LEAF_TOP = 72f
    const val LEAF_WIDTH = 251f
    const val LEAF_HEIGHT = 216f
    const val LEAF_CORNER = 30f
    /** Horizontal distance from the leaf's centre to the centre of the screen: what ambient mode gives back. */
    const val LEAF_OFF_CENTRE = DESIGN / 2f - (LEAF_LEFT + LEAF_WIDTH / 2f)

    /** Share of the "Hoy" leaf above its hairline (date, time, next event); the stats sit below. */
    const val HOY_SPLIT = 0.76f

    /** A touch this far from the centre, at a tab's angle and outside the leaf, selects the tab. */
    const val TAB_HIT_INNER_RADIUS = 84f

    val arcs: List<TabArc> = buildList {
        var angle = RAIL_START
        for (tab in AtlasTab.entries) {
            add(TabArc(angle, angle + tab.spanDegrees))
            angle += tab.spanDegrees + RAIL_GAP
        }
    }

    fun arcOf(tab: AtlasTab): TabArc = arcs[tab.ordinal]

    /**
     * True for the tabs on the lower part of the rail: their label is set the other way round,
     * so it reads left to right from outside the dial instead of upside down.
     */
    fun labelFlipped(tab: AtlasTab): Boolean = arcOf(tab).middle > 135f

    /**
     * The tab under a touch at ([x], [y]) on a square screen of side [size] (same unit), or null.
     * Half of each gap belongs to its neighbour, so the rail has no dead strips.
     */
    fun tabAt(x: Float, y: Float, size: Float): AtlasTab? {
        if (size <= 0f) return null
        val scale = DESIGN / size
        val dx = x * scale - DESIGN / 2f
        val dy = y * scale - DESIGN / 2f
        if (sqrt(dx * dx + dy * dy) < TAB_HIT_INNER_RADIUS) return null
        if (insideLeaf(x, y, size)) return null
        val angle = (Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat() + 360f) % 360f
        val half = RAIL_GAP / 2f
        for (tab in AtlasTab.entries) {
            val arc = arcs[tab.ordinal]
            if (angle >= arc.start - half && angle < arc.end + half) return tab
        }
        return null
    }

    /**
     * The zone of the "Hoy" leaf under a touch, or null outside the leaf's column. The zones run
     * past the leaf to the top and bottom of the screen so each is a comfortable target.
     */
    fun hoyZoneAt(x: Float, y: Float, size: Float): HoyZone? {
        if (size <= 0f) return null
        val scale = DESIGN / size
        val dx = x * scale
        if (dx < LEAF_LEFT - 10f || dx > LEAF_LEFT + LEAF_WIDTH) return null
        return if (y * scale < LEAF_TOP + HOY_SPLIT * LEAF_HEIGHT) HoyZone.DAY else HoyZone.STATS
    }

    /**
     * True when a touch at ([x], [y]) on a screen of side [size] lands on the leaf as it is drawn,
     * rounded corners included: the square corners would reach under the active tab's inner edge.
     */
    fun insideLeaf(x: Float, y: Float, size: Float): Boolean {
        if (size <= 0f) return false
        val dx = x * DESIGN / size
        val dy = y * DESIGN / size
        if (dx < LEAF_LEFT || dx > LEAF_LEFT + LEAF_WIDTH || dy < LEAF_TOP || dy > LEAF_TOP + LEAF_HEIGHT) return false
        // Distance past the centre of the nearest corner's arc, along each axis (0 on the straight sides).
        val cx = max(0f, max(LEAF_LEFT + LEAF_CORNER - dx, dx - (LEAF_LEFT + LEAF_WIDTH - LEAF_CORNER)))
        val cy = max(0f, max(LEAF_TOP + LEAF_CORNER - dy, dy - (LEAF_TOP + LEAF_HEIGHT - LEAF_CORNER)))
        return cx * cx + cy * cy <= LEAF_CORNER * LEAF_CORNER
    }

    /** The margin around the leaf that stars keep clear. */
    const val STAR_MARGIN = 8f

    /** True when a star at ([x], [y]) would sit behind the leaf, crowd its edge, or show through the rail. */
    fun starHidden(x: Float, y: Float): Boolean {
        val nearLeaf = x > LEAF_LEFT - STAR_MARGIN && x < LEAF_LEFT + LEAF_WIDTH + STAR_MARGIN &&
            y > LEAF_TOP - STAR_MARGIN && y < LEAF_TOP + LEAF_HEIGHT + STAR_MARGIN
        if (nearLeaf) return true
        val dx = x - DESIGN / 2f
        val dy = y - DESIGN / 2f
        if (sqrt(dx * dx + dy * dy) < RAIL_OUTER_RADIUS - ACTIVE_WIDTH - 3f) return false
        val angle = (Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat() + 360f) % 360f
        return angle > arcs.first().start - RAIL_GAP && angle < arcs.last().end + RAIL_GAP
    }

    /**
     * The mock-up's star field: same generator and seed, so the same sky. Stars that would sit
     * behind the leaf are left out; brightness follows magnitude.
     */
    fun starField(): List<Star> {
        var seed = 7L
        fun next(): Double {
            seed = seed * 16807L % 2147483647L
            return seed / 2147483647.0
        }
        val magnitudes = floatArrayOf(0.6f, 0.6f, 0.8f, 0.8f, 1f, 1.3f, 1.8f)
        val stars = ArrayList<Star>(64)
        repeat(90) {
            val a = next() * Math.PI * 2
            val r = 172 * sqrt(next())
            val x = (180 + r * cos(a)).toFloat()
            val y = (180 + r * sin(a)).toFloat()
            // The magnitude is drawn before the star is dropped, so the survivors keep their look.
            val m = magnitudes[(next() * 7).toInt().coerceAtMost(6)]
            if (!starHidden(x, y)) stars += Star(x, y, m, 0.16f + 0.1f * m)
        }
        return stars
    }
}

/**
 * A text size that makes a label of [measuredWidth] at [desired] fit [available]; never larger
 * than [desired] and never smaller than [floor] (below that the label is cut instead).
 */
fun fitTextSize(desired: Float, measuredWidth: Float, available: Float, floor: Float = 0f): Float =
    if (measuredWidth <= available || measuredWidth <= 0f) desired
    else (desired * available / measuredWidth).coerceAtLeast(min(floor, desired))

/**
 * How many of the leading items, [widths] wide and [spacing] apart, fit in [room] when the row
 * may be squeezed down to [minScale] of its size. Always at least one (when there is any).
 */
fun fitCount(widths: List<Float>, spacing: Float, room: Float, minScale: Float): Int {
    var count = widths.size
    while (count > 1 && (widths.take(count).sum() + spacing * (count - 1)) * minScale > room) count--
    return count
}

/** The rail is dimmed by this factor: at night a bright ring glares. */
fun railDim(time: LocalTime): Float = if (time.hour >= 22 || time.hour < 7) 0.6f else 1f

/** The clock's size in design px: it gives way as the system font grows, so the day still fits. */
fun clockSize(fontScale: Float): Float = 64f - 12f * ((fontScale - 1f) / 0.3f).coerceIn(0f, 1f)

// ---------------------------------------------------------------- navigation

/** What is on screen, without the selection inside the full app list. */
data class AtlasView(val tab: AtlasTab = AtlasTab.HOY, val page: Int = 0, val allApps: Boolean = false)

/**
 * Where the user is. Normally the bezel walks the tabs (and the pages of a tab that has several).
 * Inside "Todas las apps" ([allApps]) it moves [selected] through the entries instead (see [allEntries]).
 */
data class AtlasNav(
    val tab: AtlasTab = AtlasTab.HOY,
    val page: Int = 0,
    val allApps: Boolean = false,
    val selected: Int = 0,
) {
    val view: AtlasView get() = AtlasView(tab, page, allApps)

    /** One bezel click: [step] is +1 clockwise, -1 counter-clockwise. [entryCount] = size of [allEntries]. */
    fun onDetent(step: Int, entryCount: Int): AtlasNav {
        if (!allApps) return walk(step)
        val target = selected + step
        // Turning back past the first row closes the full list; the far end just stops.
        return if (target < 0) closeAllApps() else copy(selected = target.coerceAtMost((entryCount - 1).coerceAtLeast(0)))
    }

    /**
     * A horizontal swipe: +1 next leaf, -1 previous. Over the full list a swipe back closes it,
     * as everywhere on the watch, and a swipe forward does nothing.
     */
    fun onSwipe(step: Int): AtlasNav = when {
        !allApps -> walk(step)
        step < 0 -> closeAllApps()
        else -> this
    }

    /** A tap on the rail: jumps to the tab; on the tab already open it turns to its next page. */
    fun select(tab: AtlasTab): AtlasNav =
        if (tab == this.tab && !allApps && tab.pages > 1) copy(page = (page + 1) % tab.pages) else AtlasNav(tab)

    /** Opens the full list on its first row. */
    fun openAllApps(): AtlasNav = AtlasNav(AtlasTab.APPS, allApps = true, selected = 0)

    fun closeAllApps(): AtlasNav = AtlasNav(AtlasTab.APPS)

    /** Inside the full list: moves the selection to [index]. */
    fun selecting(index: Int, entryCount: Int): AtlasNav =
        if (allApps) copy(selected = index.coerceIn(0, (entryCount - 1).coerceAtLeast(0))) else this

    /** Keeps [selected] valid after the app list changed. */
    fun clamped(entryCount: Int): AtlasNav {
        val last = (entryCount - 1).coerceAtLeast(0)
        return if (selected > last) copy(selected = last) else this
    }

    private fun walk(step: Int): AtlasNav {
        val target = page + step
        if (target in 0 until tab.pages) return copy(page = target)
        val tabs = AtlasTab.entries
        val next = tabs[Math.floorMod(tab.ordinal + step, tabs.size)]
        // Walking backwards enters a tab on its last page, so the way back retraces the way in.
        return AtlasNav(next, page = if (step < 0) next.pages - 1 else 0)
    }
}

/**
 * How much of an active tab [tab] is, from 0 (idle) to 1, [progress] of the way from the view
 * [from] to the view [to]. The rail draws thickness and colour from it.
 */
fun tabWeight(tab: AtlasTab, from: AtlasView, to: AtlasView, progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val before = if (from.tab == tab) 1f else 0f
    val after = if (to.tab == tab) 1f else 0f
    return before + (after - before) * p
}

/**
 * A turn is a fade-through, not a plain cross-fade: the outgoing leaf is gone before the incoming
 * one is half there, so two texts are never read on top of each other.
 */
fun turnOutAlpha(progress: Float): Float = (1f - progress / 0.4f).coerceIn(0f, 1f)

fun turnInAlpha(progress: Float): Float = ((progress - 0.3f) / 0.7f).coerceIn(0f, 1f)

/**
 * Tells a fast spin of the bezel from single clicks: true from the [needed]th click in a row
 * that came no more than [maxGapMillis] after the one before.
 */
class FastTurn(private val maxGapMillis: Long = 170L, private val needed: Int = 3) {
    private var last = Long.MIN_VALUE
    private var run = 0

    fun onDetent(uptimeMillis: Long): Boolean {
        run = if (last != Long.MIN_VALUE && uptimeMillis - last <= maxGapMillis) run + 1 else 1
        last = uptimeMillis
        return run >= needed
    }
}

// ---------------------------------------------------------------- words

/** A true minus sign: "−2°" instead of the hyphen of "-2°". */
fun trueMinus(text: String): String = text.replace('-', '−')

/** Above this the minutes of a duration stop mattering and are dropped: "7 h". */
const val COARSE_HOURS = 6L

/**
 * A length of time with its units spelt out, so it never reads as a clock time:
 * "50 min", "1 h 08 min", "2 h", and from six hours on just "7 h".
 */
fun spelledDuration(duration: Duration): String {
    val minutes = duration.toMinutes().coerceAtLeast(0)
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0L -> "$m min"
        m == 0L || h >= COARSE_HOURS -> "$h h"
        else -> "%d h %02d min".format(Locale.ROOT, h, m)
    }
}

/** "en 50 min", "en 2 h 18 min", "en 7 h"; "ahora" for something under a minute away or already running. */
fun countdown(now: ZonedDateTime, target: ZonedDateTime): String {
    val d = Duration.between(now, target)
    return if (d.toMinutes() < 1) "ahora" else "en ${spelledDuration(d)}"
}

// ---------------------------------------------------------------- Hoy

/** "Viernes 11 de diciembre", or "Vie 11 dic" when [short]. */
fun dateLine(date: LocalDate, short: Boolean = false): String =
    (if (short) Es.shortDate(date) else Es.longDate(date)).replaceFirstChar { it.uppercase() }

/** An event this close is worth the accent colour. */
const val IMMINENT_MINUTES = 15L

/** The lines under the clock. */
sealed interface NextUp {
    /** The calendar permission is missing: nothing is known, and the user can fix it. */
    data object NoAccess : NextUp
    /** Permission granted, but the calendar gave no answer. */
    data object NoData : NextUp
    /** The calendar answered and no timed event is left in the next 24 h. */
    data object Free : NextUp
    /** [imminent]: running now or starting within [IMMINENT_MINUTES]. */
    data class Event(val time: String, val title: String, val until: String, val imminent: Boolean) : NextUp
}

fun nextUp(events: List<CalendarEvent>?, now: ZonedDateTime, calendarPermission: Boolean): NextUp {
    if (events == null) return if (calendarPermission) NextUp.NoData else NextUp.NoAccess
    val next = events.nextTimed(now) ?: return NextUp.Free
    return NextUp.Event(
        time = Es.time(next.start.toLocalTime()),
        title = next.title,
        until = countdown(now, next.start),
        imminent = Duration.between(now, next.start).toMinutes() < IMMINENT_MINUTES,
    )
}

enum class BatteryTone { NORMAL, CHARGING, LOW }

/** The figures under the hairline. A null text has no source and is not drawn at all. */
data class HoyStats(
    val battery: String?,
    val batteryLevel: Int?,
    val batteryTone: BatteryTone,
    val steps: String?,
    val temperature: String?,
    /** True when it is night (by the forecast, or by the sun when there is none): the weather mark is a moon. */
    val night: Boolean,
) {
    /** False when no source answered: the row and its hairline then go away. */
    val any: Boolean get() = battery != null || steps != null || temperature != null
}

/** Below this the battery is a warning. */
const val LOW_BATTERY_PERCENT = 15

fun hoyStats(state: LauncherState): HoyStats {
    val battery = state.battery
    return HoyStats(
        battery = battery?.let { Es.percent(it.level) },
        batteryLevel = battery?.level,
        batteryTone = when {
            battery == null -> BatteryTone.NORMAL
            battery.charging -> BatteryTone.CHARGING
            battery.level < LOW_BATTERY_PERCENT -> BatteryTone.LOW
            else -> BatteryTone.NORMAL
        },
        steps = state.steps?.let { Es.thousands(it) },
        temperature = state.weather?.let { trueMinus(Es.temperature(it.temperatureC)) },
        night = when (val forecastDay = state.weather?.isDay) {
            null -> state.daylight?.isDay(state.now.toLocalTime()) == false
            else -> !forecastDay
        },
    )
}

// ---------------------------------------------------------------- ambient

/** Below this the always-on screen also says how much battery is left. */
const val AMBIENT_BATTERY_PERCENT = 20

/**
 * All the always-on screen shows: the time, the date and, only when there is one, the next event
 * in one line. [batteryLevel] is set only when the battery is running out. No placeholders.
 */
data class AmbientFace(val time: String, val date: LocalDate, val event: String?, val batteryLevel: String?)

fun ambientFace(state: LauncherState): AmbientFace {
    val next = state.events?.nextTimed(state.now)
    val battery = state.battery
    return AmbientFace(
        time = Es.time(state.now.toLocalTime()),
        date = state.now.toLocalDate(),
        event = next?.let { "${Es.time(it.start.toLocalTime())} ${it.title}" },
        batteryLevel = battery?.takeIf { !it.charging && it.level < AMBIENT_BATTERY_PERCENT }?.let { Es.percent(it.level) },
    )
}

/**
 * Burn-in protection: where the always-on block sits at [minuteOfDay], as an offset in design px.
 * It drifts one pixel a minute sideways and one every eight minutes up or down, within 2 px.
 */
fun ambientShift(minuteOfDay: Int): Pair<Int, Int> = DRIFT[Math.floorMod(minuteOfDay, 8)] to DRIFT[Math.floorMod(minuteOfDay / 8, 8)]

private val DRIFT = intArrayOf(0, 1, 2, 1, 0, -1, -2, -1)

// ---------------------------------------------------------------- Agenda

/**
 * One event row. [time] is null for an all-day event. [until] is "en 50 min" / "ahora", set only
 * on the [next] event, which is [imminent] when it runs now or starts within [IMMINENT_MINUTES].
 */
data class AgendaRow(
    val time: String?,
    val title: String,
    val until: String?,
    val place: String?,
    val next: Boolean,
    val imminent: Boolean = false,
    /** The event starts on a later day than today (the list covers the next 24 h). */
    val tomorrow: Boolean = false,
)

/** Null when the calendar is unknown; empty when the next 24 h are free. */
fun agendaRows(events: List<CalendarEvent>?, now: ZonedDateTime): List<AgendaRow>? {
    if (events == null) return null
    val next = events.nextTimed(now)
    return events.map { event ->
        val isNext = event === next
        AgendaRow(
            time = if (event.allDay) null else Es.time(event.start.toLocalTime()),
            title = event.title,
            until = if (isNext) countdown(now, event.start) else null,
            place = event.location?.takeIf { it.isNotBlank() },
            next = isNext,
            imminent = isNext && Duration.between(now, event.start).toMinutes() < IMMINENT_MINUTES,
            tomorrow = !event.allDay && event.start.toLocalDate().isAfter(now.toLocalDate()),
        )
    }
}

// ---------------------------------------------------------------- Día

/** The daily goal the steps are measured against: the usual one, fixed, so days compare. */
const val STEPS_GOAL = 10_000

/** Steps against [STEPS_GOAL]. [remaining] is what is left to it, null once it is [reached]. */
data class StepsMetric(val value: String, val fraction: Float, val reached: Boolean, val remaining: String?)

fun stepsMetric(steps: Int?): StepsMetric? {
    if (steps == null) return null
    val count = steps.coerceAtLeast(0)
    val reached = count >= STEPS_GOAL
    return StepsMetric(
        value = Es.thousands(count),
        fraction = (count.toFloat() / STEPS_GOAL).coerceAtMost(1f),
        reached = reached,
        remaining = if (reached) null else Es.thousands(STEPS_GOAL - count),
    )
}

sealed interface LightMetric {
    /** By day: light [left] until [sunset]. */
    data class Day(val left: String, val sunset: String) : LightMetric
    /** Before dawn: [until] the sun rises at [sunrise]. */
    data class BeforeSunrise(val until: String, val sunrise: String) : LightMetric
    /** After sunset. [sunrise] is today's: tomorrow's is within a couple of minutes of it, so it is shown as "about". */
    data class Night(val sunrise: String) : LightMetric
}

fun lightMetric(now: LocalTime, daylight: Daylight?): LightMetric? {
    if (daylight == null) return null
    val left = daylight.remaining(now)
    return when {
        left != null -> LightMetric.Day(spelledDuration(left), Es.time(daylight.sunset))
        now.isBefore(daylight.sunrise) ->
            LightMetric.BeforeSunrise(spelledDuration(Duration.between(now, daylight.sunrise)), Es.time(daylight.sunrise))
        else -> LightMetric.Night(Es.time(daylight.sunrise))
    }
}

/** "3° / 14°", "−4° / 11°", or null unless both ends of the day are known. */
fun temperatureRange(weather: Weather?): String? {
    val min = weather?.minC ?: return null
    val max = weather.maxC ?: return null
    return trueMinus("${Es.temperature(min)} / ${Es.temperature(max)}")
}

// ---------------------------------------------------------------- Apps

/** The Apps leaf is a 2 x 2 block: three apps and the door to the full list. */
const val FREQUENT_APPS = 3

/** The short list of the Apps leaf: most launched first, alphabetical among ties. */
fun frequentApps(apps: List<AppInfo>, count: Int = FREQUENT_APPS): List<AppInfo> = apps.mostUsed().take(count)

/** A row of "Todas las apps": every app in the state's order, then the style switcher. */
sealed interface AllEntry {
    val key: String

    data class App(val app: AppInfo) : AllEntry { override val key get() = app.key }
    data object Switcher : AllEntry { override val key = "atlas:switcher" }
}

fun allEntries(apps: List<AppInfo>): List<AllEntry> = buildList(apps.size + 1) {
    apps.forEach { add(AllEntry.App(it)) }
    add(AllEntry.Switcher)
}

/** The capital shown large while the bezel spins through the list; null for a row that is not an app. */
fun entryLetter(entry: AllEntry?): String? = (entry as? AllEntry.App)?.let { appInitial(it.app.label) }

/** The first letter or digit of a label, in upper case. */
fun appInitial(label: String): String =
    label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·"

/**
 * What stands in for an icon that is missing or still loading: the first two letters of the
 * label ("Aj", "Al"), so apps that share an initial still differ.
 */
fun appMonogram(label: String): String {
    val letters = label.filter { it.isLetterOrDigit() }.take(2)
    return if (letters.isEmpty()) "·" else letters.take(1).uppercase() + letters.drop(1).lowercase()
}

/** The hue, in degrees, of an app's stand-in disc: always the same for the same package. */
fun monogramHue(packageName: String): Float {
    // Scrambled first: the hashes of "pkg.1" and "pkg.2" are neighbours, their colours should not be.
    val mixed = packageName.hashCode() * -1640531527
    return ((mixed ushr 8) % 360).toFloat()
}

/**
 * The full list is a wheel: the selected row sits in the middle of the screen at full size, its
 * neighbours shrink and fade, and the rows beyond them are gone before the round glass could cut
 * through their text. [d] is a row's distance from the selection, in rows.
 */
object AppWheel {
    const val ROW_HEIGHT = 90f
    private const val NEAR_PITCH = 86f
    private const val FAR_PITCH = 70f

    /** Vertical offset of the row's centre from the centre of the screen, in design px. */
    fun offset(d: Float): Float {
        val a = abs(d)
        val y = NEAR_PITCH * min(a, 1f) + FAR_PITCH * (a - 1f).coerceAtLeast(0f)
        return if (d < 0f) -y else y
    }

    fun scale(d: Float): Float = (1f - 0.15f * abs(d)).coerceAtLeast(0.7f)

    fun alpha(d: Float): Float {
        val a = abs(d)
        return if (a <= 1f) 1f - 0.3f * a else (0.7f * (2f - a)).coerceAtLeast(0f)
    }

    /** Rows this far from the selection are composed; anything farther is invisible anyway. */
    const val WINDOW = 2
}

// ---------------------------------------------------------------- Claude / developer leaf

enum class TechTone { OK, WARNING, UNKNOWN }

/** Network and root rows: a null address means that link is down. */
data class TechLines(val tailscale: String?, val wifi: String?, val root: TechTone)

fun techLines(tech: TechState): TechLines = TechLines(
    tailscale = tech.tailscaleIp,
    wifi = tech.wlanIp,
    root = when (tech.rootLock) {
        RootLock.LOCKED -> TechTone.OK
        RootLock.OPEN -> TechTone.WARNING
        null -> TechTone.UNKNOWN
    },
)
