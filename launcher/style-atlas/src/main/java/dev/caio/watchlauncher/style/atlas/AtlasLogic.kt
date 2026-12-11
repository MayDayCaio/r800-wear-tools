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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Pure logic of the "Atlas con pestañas" style: geometry in the 360 design space of the mock-up,
// navigation, and what each leaf says. No Android types, so all of it is unit tested.

/** The index tabs on the right edge, top to bottom, with the arc each one takes on the rail. */
enum class AtlasTab(val spanDegrees: Float) {
    HOY(40f), AGENDA(34f), SALUD(30f), APPS(28f), CLAUDE(34f),
}

/** A tab's stretch of the rail in clock degrees (0 = 12 o'clock, clockwise). */
data class TabArc(val start: Float, val end: Float) {
    val sweep: Float get() = end - start
}

/** One star of the backdrop, in design units. */
data class Star(val x: Float, val y: Float, val radius: Float, val alpha: Float)

/** The two touch zones of the "Hoy" leaf. */
enum class HoyZone { DAY, STATS }

/** Measures of the mock-up, all in its 360 x 360 design space. Scale by `screen / 360`. */
object AtlasGeometry {
    const val DESIGN = 360f
    const val RAIL_START = 22f
    const val RAIL_GAP = 4f
    const val ACTIVE_RADIUS = 165f
    const val ACTIVE_WIDTH = 28f
    const val IDLE_RADIUS = 171f
    const val IDLE_WIDTH = 15f

    const val LEAF_LEFT = 40f
    const val LEAF_TOP = 66f
    const val LEAF_WIDTH = 222f
    const val LEAF_HEIGHT = 228f
    const val LEAF_CORNER = 18f

    /** Share of the "Hoy" leaf above its hairline (date, time, next event); the stats sit below. */
    const val HOY_SPLIT = 0.70f

    /** A touch this far from the centre, at a tab's angle, selects the tab. Wider than the drawn band. */
    const val TAB_HIT_INNER_RADIUS = 132f

    val arcs: List<TabArc> = buildList {
        var angle = RAIL_START
        for (tab in AtlasTab.entries) {
            add(TabArc(angle, angle + tab.spanDegrees))
            angle += tab.spanDegrees + RAIL_GAP
        }
    }

    fun arcOf(tab: AtlasTab): TabArc = arcs[tab.ordinal]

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
        if (insideLeaf(x * scale, y * scale)) return null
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

    private fun insideLeaf(x: Float, y: Float): Boolean =
        x >= LEAF_LEFT && x <= LEAF_LEFT + LEAF_WIDTH && y >= LEAF_TOP && y <= LEAF_TOP + LEAF_HEIGHT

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
            if (x > 30f && x < 270f && y > 56f && y < 304f) return@repeat
            val m = magnitudes[(next() * 7).toInt().coerceAtMost(6)]
            stars += Star(x, y, m, 0.16f + 0.1f * m)
        }
        return stars
    }
}

/** A text size that makes a label of [measuredWidth] at [desired] fit [available]; never larger than [desired]. */
fun fitTextSize(desired: Float, measuredWidth: Float, available: Float): Float =
    if (measuredWidth <= available || measuredWidth <= 0f) desired else desired * available / measuredWidth

// ---------------------------------------------------------------- navigation

/**
 * Where the user is. Normally the bezel walks the tabs. Inside "Todas las apps" ([allApps]) it
 * moves [selected] through the entries instead (see [allEntries]).
 */
data class AtlasNav(val tab: AtlasTab = AtlasTab.HOY, val allApps: Boolean = false, val selected: Int = 0) {

    /** One bezel click: [step] is +1 clockwise, -1 counter-clockwise. [entryCount] = size of [allEntries]. */
    fun onDetent(step: Int, entryCount: Int): AtlasNav {
        if (!allApps) return AtlasNav(neighbour(step))
        val target = selected + step
        // Turning back past the first row closes the full list; the far end just stops.
        return if (target < 0) AtlasNav(tab) else copy(selected = target.coerceAtMost((entryCount - 1).coerceAtLeast(0)))
    }

    /** A horizontal swipe: +1 next tab, -1 previous. Always lands on a plain tab. */
    fun onSwipe(step: Int): AtlasNav = AtlasNav(neighbour(step))

    /** A tap on the rail. */
    fun select(tab: AtlasTab): AtlasNav = AtlasNav(tab)

    /** Opens the full list with the first app selected (the back row when there are no apps). */
    fun openAllApps(entryCount: Int): AtlasNav = AtlasNav(AtlasTab.APPS, allApps = true, selected = if (entryCount > 2) 1 else 0)

    /** Keeps [selected] valid after the app list changed. */
    fun clamped(entryCount: Int): AtlasNav {
        val last = (entryCount - 1).coerceAtLeast(0)
        return if (selected > last) copy(selected = last) else this
    }

    private fun neighbour(step: Int): AtlasTab {
        val tabs = AtlasTab.entries
        return tabs[Math.floorMod(tab.ordinal + step, tabs.size)]
    }
}

// ---------------------------------------------------------------- Hoy

/** "Viernes 11 de diciembre". */
fun dateLine(date: LocalDate): String = Es.longDate(date).replaceFirstChar { it.uppercase() }

/** The line under the clock. */
sealed interface NextUp {
    /** No permission or no calendar provider: nothing is known. */
    data object NoCalendar : NextUp
    /** The calendar answered and no timed event is left in the next 24 h. */
    data object Free : NextUp
    data class Event(val time: String, val title: String, val until: String) : NextUp
}

fun nextUp(events: List<CalendarEvent>?, now: ZonedDateTime): NextUp {
    if (events == null) return NextUp.NoCalendar
    val next = events.nextTimed(now) ?: return NextUp.Free
    return NextUp.Event(Es.time(next.start.toLocalTime()), next.title, Es.until(now, next.start))
}

enum class BatteryTone { NORMAL, CHARGING, LOW }

/** The three figures under the hairline; a null text is drawn as a dash, never as a number. */
data class HoyStats(
    val battery: String?,
    val batteryLevel: Int?,
    val batteryTone: BatteryTone,
    val steps: String?,
    val temperature: String?,
    /** True when the forecast says it is night: the weather mark is a moon. */
    val night: Boolean,
)

const val LOW_BATTERY_PERCENT = 15

fun hoyStats(state: LauncherState): HoyStats {
    val battery = state.battery
    return HoyStats(
        battery = battery?.let { Es.percent(it.level) },
        batteryLevel = battery?.level,
        batteryTone = when {
            battery == null -> BatteryTone.NORMAL
            battery.charging -> BatteryTone.CHARGING
            battery.level <= LOW_BATTERY_PERCENT -> BatteryTone.LOW
            else -> BatteryTone.NORMAL
        },
        steps = state.steps?.let { Es.thousands(it) },
        temperature = state.weather?.let { Es.temperature(it.temperatureC) },
        night = state.weather?.isDay == false,
    )
}

// ---------------------------------------------------------------- Agenda

/**
 * One event row. [time] is null for an all-day event. [detail] is "en 50 min" / "ahora" for the
 * [next] event and the location otherwise. [magnitude] sizes its star: 0 all-day (a ring), 1..3 by length.
 */
data class AgendaRow(val time: String?, val title: String, val detail: String?, val next: Boolean, val magnitude: Int)

/** Null when the calendar is unknown; empty when the next 24 h are free. */
fun agendaRows(events: List<CalendarEvent>?, now: ZonedDateTime): List<AgendaRow>? {
    if (events == null) return null
    val next = events.nextTimed(now)
    return events.map { event ->
        val isNext = event === next
        AgendaRow(
            time = if (event.allDay) null else Es.time(event.start.toLocalTime()),
            title = event.title,
            detail = if (isNext) Es.until(now, event.start) else event.location,
            next = isNext,
            magnitude = magnitude(event),
        )
    }
}

/** Longer events are brighter stars: under 45 min, under 2 h, longer. All-day events get 0. */
fun magnitude(event: CalendarEvent): Int {
    if (event.allDay) return 0
    val minutes = Duration.between(event.start, event.end).toMinutes()
    return when {
        minutes < 45 -> 1
        minutes < 120 -> 2
        else -> 3
    }
}

// ---------------------------------------------------------------- Salud

/** Steps on a ruler. The ruler is a plain scale ([scaleMax] steps long), not a goal nobody set. */
data class StepsMetric(val value: String, val fraction: Float, val scaleMax: Int)

const val STEPS_RULER_UNIT = 10_000

fun stepsMetric(steps: Int?): StepsMetric? {
    if (steps == null) return null
    val count = steps.coerceAtLeast(0)
    val scaleMax = ((count + STEPS_RULER_UNIT - 1) / STEPS_RULER_UNIT).coerceAtLeast(1) * STEPS_RULER_UNIT
    return StepsMetric(Es.thousands(count), count.toFloat() / scaleMax, scaleMax)
}

sealed interface LightMetric {
    /** By day: light [left] until [sunset]. */
    data class Day(val left: String, val sunset: String) : LightMetric
    /** Before dawn: [until] the sun rises at [sunrise]. */
    data class BeforeSunrise(val until: String, val sunrise: String) : LightMetric
    /** After [sunset]. */
    data class Night(val sunset: String) : LightMetric
}

fun lightMetric(now: LocalTime, daylight: Daylight?): LightMetric? {
    if (daylight == null) return null
    val left = daylight.remaining(now)
    return when {
        left != null -> LightMetric.Day(Es.duration(left), Es.time(daylight.sunset))
        now.isBefore(daylight.sunrise) ->
            LightMetric.BeforeSunrise(Es.duration(Duration.between(now, daylight.sunrise)), Es.time(daylight.sunrise))
        else -> LightMetric.Night(Es.time(daylight.sunset))
    }
}

/** "3° / 14°", or null unless both ends of the day are known. */
fun temperatureRange(weather: Weather?): String? {
    val min = weather?.minC ?: return null
    val max = weather.maxC ?: return null
    return "${Es.temperature(min)} / ${Es.temperature(max)}"
}

// ---------------------------------------------------------------- Apps

const val FREQUENT_APPS = 4

/** True once any app was opened from the launcher: only then is the short list called "frecuentes". */
fun hasUsage(apps: List<AppInfo>): Boolean = apps.any { it.launchCount > 0 }

/** The short list of the Apps leaf: most launched first, alphabetical among ties. */
fun frequentApps(apps: List<AppInfo>, count: Int = FREQUENT_APPS): List<AppInfo> = apps.mostUsed().take(count)

/** A row of "Todas las apps": the way back, every app in the state's order, the style switcher. */
sealed interface AllEntry {
    val key: String

    data object Back : AllEntry { override val key = "atlas:back" }
    data class App(val app: AppInfo) : AllEntry { override val key get() = app.key }
    data object Switcher : AllEntry { override val key = "atlas:switcher" }
}

fun allEntries(apps: List<AppInfo>): List<AllEntry> = buildList(apps.size + 2) {
    add(AllEntry.Back)
    apps.forEach { add(AllEntry.App(it)) }
    add(AllEntry.Switcher)
}

/** The letter drawn while an icon loads or when the app has none. */
fun appInitial(label: String): String =
    label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·"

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
