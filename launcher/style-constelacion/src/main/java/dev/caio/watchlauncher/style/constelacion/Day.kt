package dev.caio.watchlauncher.style.constelacion

import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.SPANISH
import dev.caio.watchlauncher.core.WeatherCondition
import dev.caio.watchlauncher.core.nextTimed
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Pure text, ring and layout decisions of the style: what each line says for a given LauncherState
 * and where it goes. Nothing here invents a value: a missing datum becomes one of the Spanish empty
 * states of [Words], or its slot goes away.
 *
 * Lengths are in mockup units (the 360 x 360 drawing), which are physical pixels on the watch. At
 * 300 dpi a 22.5 px line (12 sp) is the smallest thing read at a glance: the lines of the home
 * screen are set at that or more, and one that does not fit loses its least important part instead
 * of shrinking. The few lines with no room for it (the date, the readout and the names of the apps
 * sky) are set semibold or bold in what room they have.
 */

/** The Spanish words of the style, read from strings.xml by the UI and passed in so this file stays pure. */
class Words(
    /** The agenda is unknown because the calendar permission is missing. */
    val calendarNoPermission: String,
    /** The same under a star already named after the calendar. */
    val noPermission: String,
    val tapToAllow: String,
    /** The permission is granted but the watch has no calendar to read. */
    val noCalendar: String,
    val noCalendarDetail: String,
    val free: String,
    val next24h: String,
    val allDay: String,
    /** Format with the end time: "ahora, hasta las %s". */
    val nowUntil: String,
    /** Format with the end time: "hasta las %s". */
    val until: String,
    val tomorrow: String,
    val noLight: String,
    /** Format with the sunset: "luz hasta %s". */
    val lightUntil: String,
    /** Format with today's sunrise: "amanece a las %s". */
    val sunriseAt: String,
    /** Format with an approximate sunrise: "amanece hacia las %s". */
    val sunriseAround: String,
    /** The action offered among the day figures when only the steps permission is missing. */
    val stepsPrompt: String,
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
    val noAlarm: String,
    /** Format with the name of the style in use: "%s · cambiar". */
    val switchFrom: String,
    val styleName: String,
    val switcherLabel: String,
    val neverOpened: String,
    val openedOnce: String,
    /** Format with the count: "abierta %d veces". */
    val openedMany: String,
    val emptySky: String,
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

/**
 * One event of the next 24 h on the ring. Events are stars (chalk dots on their own lane inside the
 * rim); only the sun is amber and filled.
 */
data class EventStar(
    /** Clock angle of the start. */
    val angle: Float,
    /** The ongoing or next event: a bigger star inside an amber reticle. */
    val next: Boolean,
    /** After midnight: drawn hollow, because its hour on the dial belongs to tomorrow. */
    val tomorrow: Boolean,
    /** Degrees from start to end while the event is going on (an arc along the lane), otherwise 0. */
    val sweep: Float,
    /** Joined to the previous star by a line: only neighbours close enough for it to stay off the text. */
    val linked: Boolean,
)

/** Fixed points of the home screen, in mockup units (the 360 x 360 drawing). */
object HomeLayout {
    const val CENTER = 180f
    /** The rim, the day arc and the sun. */
    const val RING_RADIUS = 170f
    /** The lane of the event stars. */
    const val EVENT_RADIUS = 150f
    /** Every line of text stays inside this circle: 9 px clear of an event star's reticle. */
    const val TEXT_RADIUS = 132f

    const val NOON_Y = 34f
    const val KICKER_Y = 72f
    const val TIME_Y = 150f
    const val LIGHT_Y = 181f
    const val RULE_Y = 198f
    const val EVENT_Y = 228f
    const val DETAIL_Y = 251f
    /** The screen is 157 px wide here inside [TEXT_RADIUS]: the narrow cut holds the steps of a good day. */
    const val STATS_Y = 286f
    const val MIDNIGHT_Y = 338f

    /** The "12" and "00" of the ring: 12 sp on the watch. */
    const val LABEL_SIZE = 22.5f
    /** The date: 12 sp where the circle is wide enough for it, never under [KICKER_MIN_SIZE]. */
    const val KICKER_SIZE = 22.5f
    const val KICKER_MIN_SIZE = 20f
    /** Figures of Radio Canada are .69 em tall: at this size the clock is as tall as it always was. */
    const val TIME_SIZE = 80f
    const val LIGHT_SIZE = 24f
    const val EVENT_SIZE = 26f
    /** A title that needs two lines is set a step smaller, so the block stays apart from the figures. */
    const val EVENT_SIZE_TWO_LINES = 22.5f
    /** 12 sp on the watch, the floor of what is read at a glance. */
    const val DETAIL_SIZE = 22.5f
    const val STATS_SIZE = 22.5f

    /** In ambient, with no agenda to show, the date and the clock move down to the optical centre. */
    const val AMBIENT_DROP = 46f
    /** In ambient the ring is drawn a little smaller, so the burn-in shift never pushes the sun off the screen. */
    const val AMBIENT_RING_SCALE = 0.97f

    /** Width of the text circle at height [y]. */
    fun chord(y: Float, radius: Float = TEXT_RADIUS): Float {
        val dy = y - CENTER
        if (abs(dy) >= radius) return 0f
        return 2f * sqrt(radius * radius - dy * dy)
    }
}

/** Everything the ring draws. Angles are clock degrees on a 24 h dial with noon on top. */
data class DayRing(
    /** Null when sunrise and sunset are unknown: no arc is drawn. */
    val sunriseAngle: Float?,
    /** Length of the day arc, clockwise from [sunriseAngle]. */
    val daySweep: Float?,
    /** Degrees of daylight already gone, from sunrise to now; null unless the sun is up. */
    val elapsedSweep: Float?,
    val nowAngle: Float,
    /** Whether the sun is up; null when unknown. */
    val sunUp: Boolean?,
    val events: List<EventStar>,
    val showNoonLabel: Boolean,
    val showMidnightLabel: Boolean,
)

const val DAY_RING_MAX_EVENTS: Int = 12

/** Two stars further apart than this are not joined: the chord would cut into the text circle. */
const val EVENT_LINK_MAX_DEGREES: Float = 48f

/** The sun or an event star this close (degrees) to the "12" or "00" label hides the label. */
const val LABEL_CLEARANCE_DEGREES: Float = 12f

/** Clock angle of [time] on the 24 h ring of this style: noon on top, 18:00 on the right. */
fun noonTopAngle(time: LocalTime): Float = (RoundScreen.angleOf24h(time.hour, time.minute) + 180f) % 360f

private fun angularDistance(a: Float, b: Float): Float {
    val d = abs(a - b) % 360f
    return min(d, 360f - d)
}

/** True when [angle] lies on the arc of [sweep] degrees that starts at [start] and runs clockwise. */
private fun onArc(angle: Float, start: Float, sweep: Float): Boolean = ((angle - start) % 360f + 360f) % 360f <= sweep

fun dayRing(state: LauncherState): DayRing {
    val now = state.now
    val daylight = state.daylight
    val next = state.events?.nextTimed(now)
    val horizon = now.plusHours(24)
    val stars = ArrayList<EventStar>()
    var previous: Float? = null
    for (event in state.events.orEmpty()) {
        if (event.allDay || !event.end.isAfter(now) || !event.start.isBefore(horizon)) continue
        if (stars.size == DAY_RING_MAX_EVENTS) break
        val angle = noonTopAngle(event.start.toLocalTime())
        val gap = previous?.let { ((angle - it) % 360f + 360f) % 360f }
        stars += EventStar(
            angle = angle,
            next = event === next || event == next,
            tomorrow = event.start.toLocalDate().isAfter(now.toLocalDate()),
            sweep = if (event.isOngoing(now)) min(360f, Duration.between(event.start, event.end).toMinutes() / 4f) else 0f,
            linked = gap != null && gap <= EVENT_LINK_MAX_DEGREES,
        )
        previous = angle
    }
    val nowAngle = noonTopAngle(now.toLocalTime())
    val sunrise = daylight?.let { noonTopAngle(it.sunrise) }
    val sunUp = daylight?.isDay(now.toLocalTime())

    // A label yields to whatever comes near it: the sun, a star, the arc of an ongoing event, a line.
    fun labelIsFree(at: Float): Boolean {
        if (angularDistance(nowAngle, at) < LABEL_CLEARANCE_DEGREES) return false
        for (i in stars.indices) {
            val star = stars[i]
            if (angularDistance(star.angle, at) < LABEL_CLEARANCE_DEGREES) return false
            if (star.sweep > 0f && onArc(at, star.angle, star.sweep)) return false
            if (star.linked && onArc(at, stars[i - 1].angle, ((star.angle - stars[i - 1].angle) % 360f + 360f) % 360f)) return false
        }
        return true
    }

    return DayRing(
        sunriseAngle = sunrise,
        daySweep = daylight?.let { (noonTopAngle(it.sunset) - sunrise!! + 360f) % 360f },
        elapsedSweep = if (sunUp == true) (nowAngle - sunrise!! + 360f) % 360f else null,
        nowAngle = nowAngle,
        sunUp = sunUp,
        events = stars,
        showNoonLabel = labelIsFree(0f),
        showMidnightLabel = labelIsFree(180f),
    )
}

// ---------------------------------------------------------------------------------------------
// Home text
// ---------------------------------------------------------------------------------------------

/** The day figures under the agenda, and the action that may follow them in amber. */
data class StatsRow(val figures: String, val action: String? = null) {
    val text: String
        get() = when {
            action == null -> figures
            figures.isEmpty() -> action
            else -> figures + STATS_SEPARATOR + action
        }
    val length: Int get() = text.length
}

/** Two plain spaces: at this width a middle dot costs two characters the figures need. */
const val STATS_SEPARATOR: String = "  "

/**
 * What the home screen says. Lines that may not fit the round screen come as candidates, richest
 * first: the layout takes the first one that fits (see [layoutHome]).
 */
data class HomeText(
    val kicker: String,
    val time: String,
    val light: Line,
    val eventTitle: Line,
    /** Empty when there is nothing under the title. */
    val eventDetail: List<String>,
    val detailTone: Tone,
    /** Empty when no figure is known. */
    val stats: List<StatsRow>,
    /** The agenda is unknown for lack of the calendar permission: the agenda block asks for it on tap. */
    val asksCalendar: Boolean,
    /** Only the steps permission is missing: the figures row asks for it on tap. */
    val asksSteps: Boolean,
    val ambient: Boolean,
)

/**
 * What the home screen says. A missing datum is never replaced by a number: its slot goes away, says
 * so in grey, or offers the permission that would fill it. In ambient the screen only tells absolute
 * facts (an hour, not a countdown that a delayed tick would leave stale) and never asks.
 */
fun homeText(state: LauncherState, words: Words): HomeText {
    val now = state.now
    val events = state.events
    val next = events?.nextTimed(now)
    val allDay = events?.firstOrNull { it.allDay && it.end.isAfter(now) }
    val ambient = state.ambient
    val asksCalendar = events == null && !state.permissions.calendar && !ambient
    // The agenda block already offers every missing permission; the steps only ask on their own.
    val asksSteps = state.steps == null && !state.permissions.activity && !asksCalendar && !ambient
    val blank = Line("", Tone.MUTED)

    val title: Line
    val detail: List<String>
    val detailTone: Tone
    when {
        events == null && ambient -> {
            title = blank
            detail = emptyList()
            detailTone = Tone.MUTED
        }
        events == null && asksCalendar -> {
            title = Line(words.calendarNoPermission, Tone.MUTED)
            detail = listOf(words.tapToAllow)
            detailTone = Tone.ACCENT
        }
        events == null -> {
            title = Line(words.noCalendar, Tone.MUTED)
            detail = listOf(words.noCalendarDetail)
            detailTone = Tone.MUTED
        }
        next != null -> {
            title = Line(next.title, Tone.PLAIN)
            detail = eventWhen(next, state, words)
            detailTone = Tone.PLAIN
        }
        allDay != null -> {
            title = Line(allDay.title, Tone.PLAIN)
            detail = listOf(words.allDay)
            detailTone = Tone.PLAIN
        }
        else -> {
            title = Line(words.free, Tone.SOFT)
            detail = listOf(words.next24h)
            detailTone = Tone.MUTED
        }
    }

    return HomeText(
        kicker = Es.shortDate(now.toLocalDate()).uppercase(SPANISH),
        time = Es.time(now.toLocalTime()),
        light = lightLine(state, words),
        eventTitle = title,
        eventDetail = detail,
        detailTone = detailTone,
        stats = if (ambient) emptyList() else statsCandidates(state, words, asksSteps),
        asksCalendar = asksCalendar,
        asksSteps = asksSteps,
        ambient = ambient,
    )
}

/**
 * The light of the day in one sentence. By day, how much is left; at night, when the sun rises: the
 * hour itself, which stays put all night. After sunset only today's sunrise is known, and tomorrow's
 * differs by a minute or two, so it is said as an approximate hour.
 */
fun lightLine(state: LauncherState, words: Words): Line {
    val daylight = state.daylight ?: return Line(if (state.ambient) "" else words.noLight, Tone.MUTED)
    val time = state.now.toLocalTime()
    return when {
        daylight.isDay(time) && state.ambient -> Line(words.lightUntil.format(SPANISH, Es.time(daylight.sunset)), Tone.ACCENT)
        daylight.isDay(time) -> Line(Es.daylightLeft(time, daylight), Tone.ACCENT)
        time.isBefore(daylight.sunrise) -> Line(words.sunriseAt.format(SPANISH, Es.time(daylight.sunrise)), Tone.ACCENT)
        else -> Line(words.sunriseAround.format(SPANISH, Es.time(roundToFiveMinutes(daylight.sunrise))), Tone.ACCENT)
    }
}

/** [time] to the nearest five minutes: 08:28 is 08:30. */
fun roundToFiveMinutes(time: LocalTime): LocalTime {
    val minutes = (time.hour * 60 + time.minute + 2) / 5 * 5
    return LocalTime.of(minutes / 60 % 24, minutes % 60)
}

/** "17:30 · en 50 min" or just "17:30"; "mañana 09:00"; "ahora, hasta las 18:00" or "hasta las 18:00". */
private fun eventWhen(event: CalendarEvent, state: LauncherState, words: Words): List<String> {
    val now = state.now
    val start = Es.time(event.start.toLocalTime())
    val until = words.until.format(SPANISH, Es.time(event.end.toLocalTime()))
    return when {
        event.isOngoing(now) && state.ambient -> listOf(until)
        event.isOngoing(now) -> listOf(words.nowUntil.format(SPANISH, Es.time(event.end.toLocalTime())), until)
        // Tomorrow the hour is what matters; "en 16 h 20" is arithmetic nobody does at a glance.
        event.start.toLocalDate().isAfter(now.toLocalDate()) -> listOf("${words.tomorrow} $start")
        state.ambient -> listOf(start)
        else -> listOf("$start · ${Es.until(now, event.start)}", start)
    }
}

/**
 * The day figures, richest first. When the row is too narrow the steps lose their unit, then go
 * away, then the temperature does; the row is never set smaller to make room.
 */
fun statsCandidates(state: LauncherState, words: Words, asksSteps: Boolean): List<StatsRow> {
    val temperature = state.weather?.let { Es.temperature(it.temperatureC) }
    val battery = state.battery?.let { Es.percent(it.level) }
    val steps = state.steps
    val fixed = listOfNotNull(temperature, battery)

    // Alone, a bare percentage does not say what it measures.
    fun join(parts: List<String>): String =
        if (parts.size == 1 && parts[0] == battery) words.battery.format(SPANISH, battery) else parts.joinToString(STATS_SEPARATOR)

    val rows = ArrayList<StatsRow>(4)
    if (steps != null) {
        rows += StatsRow(join(fixed + Es.steps(steps)))
        // Without its unit the number only makes sense after the other figures.
        if (fixed.isNotEmpty()) rows += StatsRow(join(fixed + Es.thousands(steps)))
    }
    if (asksSteps) {
        rows += StatsRow(fixed.joinToString(STATS_SEPARATOR), words.stepsPrompt)
        if (temperature != null && battery != null) rows += StatsRow(battery, words.stepsPrompt)
    }
    if (fixed.isNotEmpty()) rows += StatsRow(join(fixed))
    if (temperature != null && battery != null) rows += StatsRow(join(listOf(battery)))
    return rows.distinct()
}

// ---------------------------------------------------------------------------------------------
// Home layout
// ---------------------------------------------------------------------------------------------

/** Where every row of the home screen goes and how big it is, in mockup units. */
data class HomeRows(
    val kickerY: Float,
    val kickerSize: Float,
    val timeY: Float,
    val timeSize: Float,
    val lightY: Float,
    val lightSize: Float,
    val lightFace: Face,
    /** The short rule between the clock and the agenda; null when the room goes to the text instead. */
    val ruleY: Float?,
    /** One line, or two for a long title; empty when there is no agenda block. */
    val titleLines: List<String>,
    /** Baseline of the first title line; the second one is [titleSize] below (two lines are set solid). */
    val titleY: Float,
    val titleSize: Float,
    /** The narrow cut when that is what shows the title whole, or more of it. */
    val titleFace: Face,
    val detail: String,
    val detailY: Float,
    val detailSize: Float,
    val detailFace: Face,
    val stats: StatsRow?,
    val statsY: Float,
    val statsSize: Float,
    val statsFace: Face,
    /** Whether the "12" and "00" labels of the ring are drawn at all. */
    val showLabels: Boolean,
)

const val FONT_SCALE_MIN: Float = 1f
const val FONT_SCALE_MAX: Float = 1.3f
/** Above this font scale the ring labels and the rule give their room to the text. */
const val FONT_SCALE_LARGE: Float = 1.15f

/**
 * The system font scale as far as this screen can follow it. The base sizes are already the floor
 * of what can be read on the wrist, so a scale under 1 is not followed.
 */
fun effectiveFontScale(system: Float): Float = system.coerceIn(FONT_SCALE_MIN, FONT_SCALE_MAX)

/**
 * The cuts of Radio Canada this style sets its lines in: [width] is the width axis (75 to 100),
 * [weight] the weight axis. A line that does not fit its row in a cut takes the narrow one of the
 * same voice before it is set smaller or loses words.
 */
enum class Face(val width: Float, val weight: Int) {
    CLOCK(88f, 600),
    /** Light, for the ambient clock only: the largest thing on a screen that stays lit. */
    CLOCK_AMBIENT(88f, 300),
    /** The date sits where the circle is narrowest: the narrow cut is what lets it be 11 sp there. */
    KICKER(75f, 600),
    /** The kicker of the apps sky is the smallest line of the style: it is set bold. */
    KICKER_BOLD(84f, 700),
    LEAD(84f, 600),
    LEAD_NARROW(75f, 600),
    TITLE(84f, 600),
    TITLE_NARROW(75f, 600),
    DATA(84f, 600),
    DATA_NARROW(75f, 600),
    /** The hours on the ring. */
    LABEL(84f, 600),
    /** The names beside the stars: narrow, so a name fits the box it always had, and bold, so its stems hold at 8.5 sp. */
    STAR_NAME(75f, 700),
    /** A grey sentence with nothing to compete with. */
    QUIET(84f, 600),
}

/** Measures [text] set in a [Face] at a size, in mockup units. */
typealias TextWidth = (text: String, face: Face, size: Float) -> Float

// Radio Canada: ascenders reach .73 em above the baseline, capitals and figures .69 em, and
// descenders .21 em below it.
internal const val TYPE_ASCENT = 0.73f
internal const val TYPE_CAP = 0.69f
internal const val TYPE_DESCENT = 0.21f

/**
 * Lays the home screen out for [text] at the system [fontScale].
 *
 * The clock never grows (it is display type already). The lines around it follow the font scale;
 * a long title takes the narrow cut, then a second line when there is room for one, and is
 * otherwise cut at a word; a data row shows the richest candidate that fits at its base size, then
 * grows as far as it still fits. [width] measures a string in a [Face] at a size, in mockup units.
 */
fun layoutHome(
    text: HomeText,
    fontScale: Float = 1f,
    width: TextWidth,
): HomeRows {
    val s = effectiveFontScale(fontScale)
    val large = s > FONT_SCALE_LARGE
    val hasAgenda = text.eventTitle.text.isNotEmpty()
    val drop = if (text.ambient && !hasAgenda) HomeLayout.AMBIENT_DROP else 0f

    /** [wide] when [string] fits [room] in it at [size], otherwise [narrow]. */
    fun faceFor(string: String, size: Float, room: Float, wide: Face, narrow: Face): Face =
        if (width(string, wide, size) <= room) wide else narrow

    // The date sits where the circle is narrow: its corners, not its baseline, are what must fit.
    val kickerY = HomeLayout.KICKER_Y + drop
    val kickerSize = fitSize(base = HomeLayout.KICKER_SIZE * s, floor = HomeLayout.KICKER_MIN_SIZE) { size ->
        width(text.kicker, Face.KICKER, size) <= HomeLayout.chord(kickerY - TYPE_CAP * size)
    }
    val timeY = HomeLayout.TIME_Y + drop

    // The lead hangs from the clock by its ascenders, so a larger lead never closes up on the figures.
    // The base sizes are a third larger than the ones the scale was first drawn for, so the lines
    // under the clock follow it a shorter way: at 1.3 nothing is smaller than it used to be there.
    var lightSize = HomeLayout.LIGHT_SIZE * min(s, LEAD_SCALE_MAX)
    var lightFace = Face.LEAD
    if (text.light.text.isNotEmpty()) {
        fun room(size: Float) = HomeLayout.chord(timeY + LEAD_GAP + (TYPE_ASCENT + TYPE_DESCENT) * size)
        lightFace = faceFor(text.light.text, HomeLayout.LIGHT_SIZE, room(HomeLayout.LIGHT_SIZE), Face.LEAD, Face.LEAD_NARROW)
        val wide = width(text.light.text, lightFace, lightSize)
        if (wide > room(lightSize)) lightSize = max(HomeLayout.LIGHT_SIZE, lightSize * room(lightSize) / wide)
    }
    val lightY = timeY + LEAD_GAP + TYPE_ASCENT * lightSize

    // Content first: the richest candidate that fits at the base size, then as large as it still fits.
    val statsSizeMax = HomeLayout.STATS_SIZE * min(s, FONT_SCALE_LARGE)
    val statsRoom = HomeLayout.chord(HomeLayout.STATS_Y)
    val stats = text.stats.firstOrNull { width(it.text, Face.DATA_NARROW, HomeLayout.STATS_SIZE) <= statsRoom } ?: text.stats.lastOrNull()
    val statsFace = if (stats == null) Face.DATA else faceFor(stats.text, HomeLayout.STATS_SIZE, statsRoom, Face.DATA, Face.DATA_NARROW)
    var statsSize = if (stats == null) statsSizeMax else fitSize(statsSizeMax, HomeLayout.STATS_SIZE) { width(stats.text, statsFace, it) <= statsRoom }

    val titleScale = min(s, FONT_SCALE_LARGE)
    var titleSize = HomeLayout.EVENT_SIZE * titleScale
    var titleFace = Face.TITLE
    val detailSizeMax = HomeLayout.DETAIL_SIZE * min(s, FONT_SCALE_LARGE)
    fun detailBaseline(lastTitleY: Float, size: Float) = lastTitleY + TYPE_DESCENT * titleSize + DETAIL_GAP + TYPE_ASCENT * size
    fun titleRoom(baseline: Float, size: Float) = HomeLayout.chord(baseline + 0.1f * size)
    /** The cut in which [title] fits one line at [size] with its baseline at [baseline], or null. */
    fun oneLineFace(title: String, size: Float, baseline: Float): Face? = when {
        width(title, Face.TITLE, size) <= titleRoom(baseline, size) -> Face.TITLE
        width(title, Face.TITLE_NARROW, size) <= titleRoom(baseline, size) -> Face.TITLE_NARROW
        else -> null
    }

    var ruleY: Float? = null
    var titleLines = emptyList<String>()
    var titleY = lightY
    if (hasAgenda) {
        val title = text.eventTitle.text.trim()
        // With the rule the title keeps its place; without it the title moves up under the lead.
        val withRule = !large && !text.ambient
        val oneLineY = if (large) lightY + TITLE_GAP + TYPE_ASCENT * titleSize else lightY + (HomeLayout.EVENT_Y - HomeLayout.LIGHT_Y)
        // Two lines are set a step smaller and solid, so the agenda still reads as title, hour, and
        // then, after a pause, the figures.
        val smallSize = HomeLayout.EVENT_SIZE_TWO_LINES * titleScale
        val raisedY = lightY + TITLE_GAP + TYPE_ASCENT * smallSize
        val secondY = raisedY + smallSize
        val floor = if (stats != null) HomeLayout.STATS_Y - TYPE_CAP * statsSize - 6f else HomeLayout.STATS_Y
        val detailUnderTwo = secondY + TYPE_DESCENT * smallSize + DETAIL_GAP + (TYPE_ASCENT + TYPE_DESCENT) * HomeLayout.DETAIL_SIZE
        val whole = oneLineFace(title, titleSize, oneLineY)
        val wholeSmall = whole ?: oneLineFace(title, smallSize, oneLineY)
        when {
            whole != null -> {
                titleFace = whole
                titleLines = listOf(title)
                titleY = oneLineY
                if (withRule) ruleY = lightY + (HomeLayout.RULE_Y - HomeLayout.LIGHT_Y)
            }
            // A title just over the line fits it a step smaller: nothing else has to move.
            wholeSmall != null -> {
                titleFace = wholeSmall
                titleSize = smallSize
                titleLines = listOf(title)
                titleY = oneLineY
                if (withRule) ruleY = lightY + (HomeLayout.RULE_Y - HomeLayout.LIGHT_Y)
            }
            detailUnderTwo <= floor -> {
                titleSize = smallSize
                // The first line is held to the width it has just failed to fit, so there are always two.
                val first = min(titleRoom(raisedY, smallSize), titleRoom(oneLineY, smallSize))
                fun wrap(face: Face) = wrapTwo(title, first, titleRoom(secondY, smallSize)) { width(it, face, smallSize) }
                titleLines = wrap(Face.TITLE)
                // Two lines that still lose words say more in the narrow cut.
                if (titleLines.last().endsWith(ELLIPSIS)) {
                    titleFace = Face.TITLE_NARROW
                    titleLines = wrap(Face.TITLE_NARROW)
                }
                titleY = raisedY
            }
            else -> {
                titleFace = Face.TITLE_NARROW
                titleLines = listOf(cutToWidth(title, titleRoom(oneLineY, titleSize)) { width(it, Face.TITLE_NARROW, titleSize) })
                titleY = oneLineY
                if (withRule) ruleY = lightY + (HomeLayout.RULE_Y - HomeLayout.LIGHT_Y)
            }
        }
    }

    val lastTitleY = titleY + (titleLines.size - 1).coerceAtLeast(0) * titleSize
    val detailRoom = HomeLayout.chord(detailBaseline(lastTitleY, detailSizeMax))
    val detail = text.eventDetail.firstOrNull { width(it, Face.DATA_NARROW, HomeLayout.DETAIL_SIZE) <= detailRoom }
        ?: text.eventDetail.lastOrNull().orEmpty()
    val detailFace = faceFor(detail, HomeLayout.DETAIL_SIZE, detailRoom, Face.DATA, Face.DATA_NARROW)
    var detailSize = if (detail.isEmpty()) detailSizeMax else fitSize(detailSizeMax, HomeLayout.DETAIL_SIZE) { width(detail, detailFace, it) <= detailRoom }
    // Neither the figures nor the detail may grow into the pause that sets the figures apart.
    if (stats != null) {
        val statsTop = detailBaseline(lastTitleY, HomeLayout.DETAIL_SIZE) + FIGURES_PAUSE
        statsSize = max(HomeLayout.STATS_SIZE, min(statsSize, (HomeLayout.STATS_Y - statsTop) / TYPE_CAP))
        val ceiling = (HomeLayout.STATS_Y - TYPE_CAP * statsSize - FIGURES_PAUSE - lastTitleY - TYPE_DESCENT * titleSize - DETAIL_GAP) / TYPE_ASCENT
        detailSize = max(HomeLayout.DETAIL_SIZE, min(detailSize, ceiling))
    }

    return HomeRows(
        kickerY = kickerY,
        kickerSize = kickerSize,
        timeY = timeY,
        timeSize = HomeLayout.TIME_SIZE,
        lightY = lightY,
        lightSize = lightSize,
        lightFace = lightFace,
        ruleY = ruleY,
        titleLines = titleLines,
        titleY = titleY,
        titleSize = titleSize,
        titleFace = titleFace,
        detail = detail,
        detailY = detailBaseline(lastTitleY, detailSize),
        detailSize = detailSize,
        detailFace = detailFace,
        stats = stats,
        statsY = HomeLayout.STATS_Y,
        statsSize = statsSize,
        statsFace = statsFace,
        showLabels = !large && !text.ambient,
    )
}

/** From the clock's baseline to the top of the lead's ascenders. */
private const val LEAD_GAP = 13.5f
/** From the title's descenders to the top of the detail's ascenders. */
private const val DETAIL_GAP = 2.5f
/** From the detail's baseline to the top of the figures, when both have grown with the font scale. */
private const val FIGURES_PAUSE = 14f
/** How far the lead follows the font scale. */
private const val LEAD_SCALE_MAX = 1.2f
/** From the lead's baseline to the top of the title's ascenders when no rule sits between them. */
private const val TITLE_GAP = 12f

/**
 * Where the whole screen sits in ambient at [minuteOfDay]: a slow walk over a 9 x 9 px square, one
 * step a minute, so no pixel stays lit for hours. X and Y cycle with different periods (16 and 12
 * minutes) to cover the square instead of a diagonal.
 */
fun burnInShift(minuteOfDay: Int): Pair<Int, Int> {
    fun wave(position: Int, amplitude: Int): Int {
        val period = amplitude * 4
        val p = Math.floorMod(position, period)
        return if (p <= amplitude * 2) p - amplitude else amplitude * 3 - p
    }
    return Pair(wave(minuteOfDay, 4), wave(minuteOfDay, 3) * 4 / 3)
}

// ---------------------------------------------------------------------------------------------
// The selected star, under the horizon
// ---------------------------------------------------------------------------------------------

/** [group] is the constellation in upper case, [clock] the time: the two halves of the kicker. */
data class StarInfo(val group: String, val clock: String, val name: String, val datum: Line)

/** The longest datum the row under the name holds at its base size. */
const val DATUM_MAX_CHARS: Int = 22

fun starInfo(star: Star, state: LauncherState, words: Words, nextAlarm: ZonedDateTime? = null): StarInfo = StarInfo(
    group = (words.constellations[star.constellation] ?: star.constellation.name).uppercase(SPANISH),
    clock = Es.time(state.now.toLocalTime()),
    name = star.label,
    datum = liveDatum(star, state, words, nextAlarm),
)

/** The first of [candidates] that fits the datum row; the last one when none does. */
private fun fit(tone: Tone, vararg candidates: String): Line =
    Line(candidates.firstOrNull { it.length <= DATUM_MAX_CHARS } ?: candidates.last(), tone)

/**
 * The live datum a star tells when it crosses the meridian, or the honest lack of it. Each app tells
 * what is its own: the alarm app the next alarm ([nextAlarm], null when none is set), never the
 * daylight of the home screen.
 */
fun liveDatum(star: Star, state: LauncherState, words: Words, nextAlarm: ZonedDateTime? = null): Line {
    // Not a live datum but what a tap does, so it is not amber: the style in use, and that it changes.
    val app = star.app ?: return Line(words.switchFrom.format(SPANISH, words.styleName), Tone.SOFT)
    val now = state.now
    return when (roleOf(app)) {
        AppRole.CALENDAR -> {
            val events = state.events
            val next = events?.nextTimed(now)
            when {
                events == null -> Line(if (state.permissions.calendar) words.noCalendar else words.noPermission, Tone.MUTED)
                next == null -> Line(words.free, Tone.MUTED)
                next.isOngoing(now) -> fit(Tone.ACCENT, words.nowUntil.format(SPANISH, Es.time(next.end.toLocalTime())))
                next.start.toLocalDate().isAfter(now.toLocalDate()) -> fit(Tone.ACCENT, "${words.tomorrow} ${Es.time(next.start.toLocalTime())}")
                else -> {
                    val head = Es.time(next.start.toLocalTime())
                    val tail = " · ${Es.until(now, next.start)}"
                    // The first words of the title when there is room for them: "17:30 Daily · en 50 min".
                    val title = fitTitle(next.title, DATUM_MAX_CHARS - head.length - 1 - tail.length)
                    Line(if (title.isEmpty() || title.endsWith("…")) head + tail else "$head $title$tail", Tone.ACCENT)
                }
            }
        }
        AppRole.ALARM -> when {
            nextAlarm == null || !nextAlarm.isAfter(now) -> Line(words.noAlarm, Tone.MUTED)
            Duration.between(now, nextAlarm).toHours() < 24 ->
                fit(Tone.ACCENT, "${Es.time(nextAlarm.toLocalTime())} · ${Es.until(now, nextAlarm)}", Es.time(nextAlarm.toLocalTime()))
            else -> Line("${Es.shortDate(nextAlarm.toLocalDate()).substringBefore(' ')} ${Es.time(nextAlarm.toLocalTime())}", Tone.ACCENT)
        }
        AppRole.WEATHER -> state.weather?.let { w ->
            val degrees = Es.temperature(w.temperatureC)
            fit(Tone.ACCENT, degrees + w.condition?.let { " · ${words.condition(it)}" }.orEmpty(), degrees)
        } ?: Line(words.noWeather, Tone.MUTED)
        AppRole.FITNESS -> state.steps?.let { Line(Es.steps(it), Tone.ACCENT) } ?: Line(words.noSteps, Tone.MUTED)
        AppRole.TAILSCALE -> state.tech.tailscaleIp?.let { fit(Tone.ACCENT, "${words.tunnelUp} · $it", words.tunnelUp) }
            ?: Line(words.tunnelDown, Tone.MUTED)
        AppRole.ROOT -> when (state.tech.rootLock) {
            RootLock.LOCKED -> Line(words.rootLocked, Tone.ACCENT)
            RootLock.OPEN -> Line(words.rootOpen, Tone.WARNING)
            null -> Line(words.rootUnknown, Tone.MUTED)
        }
        AppRole.CLAUDE -> state.claude?.let { c ->
            val tail = " · ${c.status}"
            val title = fitTitle(c.title, DATUM_MAX_CHARS - tail.length)
            Line(if (title.isEmpty()) c.status else title + tail, Tone.ACCENT)
        } ?: Line(words.noClaude, Tone.MUTED)
        AppRole.SETTINGS -> state.battery?.let { b ->
            val level = Es.percent(b.level)
            if (b.charging) {
                fit(Tone.ACCENT, "${words.battery.format(SPANISH, level)} · ${words.charging}", "$level · ${words.charging}")
            } else {
                Line(words.battery.format(SPANISH, level), Tone.ACCENT)
            }
        } ?: Line(words.noBattery, Tone.MUTED)
        AppRole.OTHER -> when (app.launchCount) {
            // A fact about the app, not a missing datum: it is not set in the grey of the empty states.
            0 -> Line(words.neverOpened, Tone.SOFT)
            1 -> Line(words.openedOnce, Tone.ACCENT)
            else -> Line(words.openedMany.format(SPANISH, app.launchCount), Tone.ACCENT)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Fitting text to a round screen
// ---------------------------------------------------------------------------------------------

/** A rectangle a label covers, in mockup units. */
data class TextBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float, pad: Float = 0f): Boolean =
        x > left - pad && x < right + pad && y > top - pad && y < bottom + pad

    fun overlaps(other: TextBox, padX: Float = 0f, padY: Float = 0f): Boolean =
        left < other.right + padX && right > other.left - padX && top < other.bottom + padY && bottom > other.top - padY

    /** True when the segment from ([ax], [ay]) to ([bx], [by]) crosses this box grown by [pad] (Liang-Barsky). */
    fun crosses(ax: Float, ay: Float, bx: Float, by: Float, pad: Float = 0f): Boolean {
        var t0 = 0f
        var t1 = 1f
        val dx = bx - ax
        val dy = by - ay
        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(ax - (left - pad), (right + pad) - ax, ay - (top - pad), (bottom + pad) - ay)
        for (i in 0 until 4) {
            if (p[i] == 0f) {
                if (q[i] < 0f) return false
            } else {
                val t = q[i] / p[i]
                if (p[i] < 0f) t0 = max(t0, t) else t1 = min(t1, t)
                if (t0 > t1) return false
            }
        }
        return true
    }
}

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

const val ELLIPSIS: String = "…"

/**
 * [text] whole when it fits [maxWidth]; otherwise as many whole words as fit, followed by a real
 * ellipsis. Only a single word too long for the line is cut inside. [width] measures a string.
 */
fun cutToWidth(text: String, maxWidth: Float, width: (String) -> Float): String {
    val clean = text.trim()
    if (clean.isEmpty() || width(clean) <= maxWidth) return clean
    val words = clean.split(' ').filter { it.isNotEmpty() }
    var out = ""
    for (word in words) {
        val longer = if (out.isEmpty()) word else "$out $word"
        if (width(longer + ELLIPSIS) > maxWidth) break
        out = longer
    }
    if (out.isNotEmpty()) return out.trimEnd(',', ';', ':', '.', '-') + ELLIPSIS
    var cut = words.first()
    while (cut.length > 1 && width(cut + ELLIPSIS) > maxWidth) cut = cut.dropLast(1)
    return cut + ELLIPSIS
}

/**
 * [text] on one line when it fits [firstWidth], otherwise on two. When both lines can hold it whole,
 * the break is the one that leaves them most alike in width; otherwise the first line takes all the
 * words it can and the second is cut with an ellipsis at [secondWidth]. A short word ("de", "con")
 * is not left hanging at the end of the first line when there is another place to break.
 */
fun wrapTwo(text: String, firstWidth: Float, secondWidth: Float, width: (String) -> Float): List<String> {
    val clean = text.trim()
    if (clean.isEmpty()) return emptyList()
    if (width(clean) <= firstWidth) return listOf(clean)
    val words = clean.split(' ').filter { it.isNotEmpty() }
    fun head(count: Int) = words.take(count).joinToString(" ")
    fun tail(count: Int) = words.drop(count).joinToString(" ")
    fun hangs(count: Int) = words[count - 1].length <= 3

    // The most words the first line holds.
    var most = 0
    while (most < words.size && width(head(most + 1)) <= firstWidth) most++
    // Not even the first word fits: one line, cut.
    if (most == 0) return listOf(cutToWidth(clean, firstWidth, width))

    val whole = (1..minOf(most, words.size - 1)).filter { width(tail(it)) <= secondWidth }
    if (whole.isNotEmpty()) {
        val best = (whole.filterNot { hangs(it) }.ifEmpty { whole }).minByOrNull { abs(width(head(it)) - width(tail(it))) }!!
        return listOf(head(best), tail(best))
    }
    var taken = minOf(most, words.size - 1)
    while (taken >= 2 && hangs(taken)) taken--
    return listOf(head(taken), cutToWidth(tail(taken), secondWidth, width))
}

/** Extra room after each character of an upper-case kicker, in em. */
const val KICKER_TRACKING: Float = 0.02f

/**
 * The largest size from [floor] to [base], in steps of half a unit, at which [fits] holds. [floor]
 * is returned even when the line does not fit at it: the caller chooses what the line says so that
 * it does, and a line is never set smaller than what can be read.
 */
fun fitSize(base: Float, floor: Float, fits: (size: Float) -> Boolean): Float {
    if (base <= floor) return max(base, floor)
    var size = base
    while (size > floor) {
        if (fits(size)) return size
        size -= 0.5f
    }
    return floor
}

const val NAME_SIZE: Float = 30f
/** A name that needs less than this to fit whole is cut at a word instead: never both small and cut. */
const val NAME_MIN_SIZE: Float = 26f

/** The selected star's name and the size it is set at. */
data class FittedName(val text: String, val size: Float)

/**
 * The selected star's name: at [base] when it fits [maxWidth], a little smaller (down to [floor])
 * when that is enough to show it whole, otherwise cut at a word at [base]. [width] measures a string
 * at a size.
 */
fun fitName(label: String, maxWidth: Float, base: Float = NAME_SIZE, floor: Float = NAME_MIN_SIZE, width: (String, Float) -> Float): FittedName {
    val clean = label.trim()
    val wide = width(clean, base)
    if (wide <= maxWidth) return FittedName(clean, base)
    val needed = base * maxWidth / wide
    if (needed >= floor) return FittedName(clean, needed)
    return FittedName(cutToWidth(clean, maxWidth) { width(it, base) }, base)
}
