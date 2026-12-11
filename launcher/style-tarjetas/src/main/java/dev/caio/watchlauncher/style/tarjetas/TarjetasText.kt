package dev.caio.watchlauncher.style.tarjetas

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Astro
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.WeatherCondition
import dev.caio.watchlauncher.core.nextTimed
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.roundToInt

// Pure text decisions: what each card says for a given LauncherState. A missing datum always
// becomes a Spanish empty state from [Labels], never a number.

/** The module's Spanish words (strings.xml), passed in so these functions stay free of Android. */
data class Labels(
    val noCalendar: String,
    val grantPermission: String,
    val noProviderTitle: String,
    val retry: String,
    val nothingPending: String,
    val freeDay: String,
    val allDay: String,
    val nowWord: String,
    val until: String,
    val inTime: String,
    val noWeather: String,
    val minimum: String,
    val wind: String,
    val rainChance: String,
    val sunset: String,
    val sunrise: String,
    val hour: String,
    val battery: String,
    val charging: String,
    val charged: String,
    val batteryLowNote: String,
    val noBattery: String,
    val noBatteryShort: String,
    val stepsGoal: String,
    val noSteps: String,
    val noStepsShort: String,
    val noStepsSensor: String,
    val noBody: String,
    val noBodyShort: String,
    val root: String,
    val rootLocked: String,
    val rootOpen: String,
    val rootUnknown: String,
    val tailscale: String,
    val tailscaleDown: String,
    val wifi: String,
    val wifiDown: String,
    val rain: String,
    val rainAt: String,
    val rainNone: String,
    val rainUnknown: String,
    val claude: String,
    val noticesNone: String,
    val noticesMany: String,
    val noticesUnknown: String,
    val warnRoot: String,
    val warnRain: String,
    val warnBattery: String,
    val appsTitle: String,
    val appsSummary: String,
    val appsSummaryEmpty: String,
    val switcher: String,
    val switcherLabel: String,
    val noApps: String,
    val position: String,
    val condition: (WeatherCondition) -> String,
    /** A shorter word for the skies whose name does not fit the home chip; null when the name is short already. */
    val conditionShort: (WeatherCondition) -> String?,
)

private fun String.fill(vararg args: Any): String = String.format(Locale.ROOT, this, *args)

private const val SEP = " · "

private fun String.capitalised(): String = replaceFirstChar { it.titlecase(Locale.ROOT) }

/**
 * A length of time, the one way this style writes it: "50 min", "2 h", "1 h 08 min".
 * Whole minutes; negative counts as zero.
 */
fun span(duration: Duration): String {
    val minutes = duration.toMinutes().coerceAtLeast(0)
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0L -> "$m min"
        m == 0L -> "$h h"
        else -> "%d h %02d min".format(Locale.ROOT, h, m)
    }
}

/** "en 50 min", "en 3 h 10 min"; the word for "now" under a minute. */
private fun inSpan(duration: Duration, labels: Labels): String =
    if (duration.toMinutes() < 1) labels.nowWord else labels.inTime.fill(span(duration))

/** The same, followed by the bare length for a place too narrow for the sentence. */
private fun inSpans(duration: Duration, labels: Labels): List<String> =
    if (duration.toMinutes() < 1) listOf(labels.nowWord) else listOf(labels.inTime.fill(span(duration)), span(duration))

// --- now --------------------------------------------------------------------------------------

/** What a tap on the open "now" card does. */
enum class NowAction { NONE, REQUEST_PERMISSIONS, REFRESH }

data class NowModel(
    /** "vie 11 dic". */
    val date: String,
    /** "16:40". */
    val clock: String,
    /** "62 %", or the empty state when the battery did not answer ([batteryKnown] false). */
    val battery: String,
    val batteryKnown: Boolean,
    /** About to die and not charging: drawn as a warning. */
    val batteryLow: Boolean,
    /** The event title, or the empty state. */
    val title: String,
    /** False when [title] is an empty state: it is then drawn dimmer. */
    val hasEvent: Boolean,
    /** The part of the last line that answers "when": "17:30", "hasta 17:15". Null without one. */
    val strong: String?,
    /** "en 50 min", "35 min", "todo el día", or the second line of the empty state. */
    val detail: String,
    /** The event is on now or starts within [SOON_MINUTES]: its line is drawn in the accent. */
    val soon: Boolean,
    val action: NowAction,
)

/** An event this close is the thing that matters now. */
const val SOON_MINUTES = 15L

/** At or below this level, off the charger, the battery is a warning. */
const val LOW_BATTERY = 15

private fun LauncherState.batteryIsLow(): Boolean =
    battery.let { it != null && !it.charging && it.level <= LOW_BATTERY }

fun nowModel(state: LauncherState, labels: Labels): NowModel {
    val now = state.now
    fun model(title: String, hasEvent: Boolean, strong: String?, detail: String, soon: Boolean, action: NowAction) = NowModel(
        date = Es.shortDate(now.toLocalDate()),
        clock = Es.time(now.toLocalTime()),
        battery = state.battery?.let { Es.percent(it.level) } ?: labels.noBatteryShort,
        batteryKnown = state.battery != null,
        batteryLow = state.batteryIsLow(),
        title = title, hasEvent = hasEvent, strong = strong, detail = detail, soon = soon, action = action,
    )
    val events = state.events
        ?: return if (state.permissions.calendar) {
            model(labels.noProviderTitle, false, null, labels.retry, false, NowAction.REFRESH)
        } else {
            model(labels.noCalendar, false, null, labels.grantPermission, false, NowAction.REQUEST_PERMISSIONS)
        }
    val next = events.nextTimed(now)
    if (next != null) {
        return if (next.isOngoing(now)) {
            model(next.title, true, labels.until.fill(Es.time(next.end.toLocalTime())), span(Duration.between(now, next.end)), true, NowAction.NONE)
        } else {
            val wait = Duration.between(now, next.start)
            model(next.title, true, Es.time(next.start.toLocalTime()), inSpan(wait, labels), wait.toMinutes() < SOON_MINUTES, NowAction.NONE)
        }
    }
    val allDay = events.firstOrNull { it.allDay && it.isOngoing(now) } ?: events.firstOrNull { it.allDay }
    if (allDay != null) return model(allDay.title, true, null, labels.allDay, false, NowAction.NONE)
    return model(labels.nothingPending, false, null, labels.freeDay, false, NowAction.NONE)
}

// --- always-on --------------------------------------------------------------------------------

/** The whole always-on screen: three runs of text at most, whatever card was open. */
data class AmbientModel(
    /** "16:40". */
    val clock: String,
    /** "17:30 Revisión de sprint"; null with nothing ahead or no calendar (no prompts here). */
    val event: String?,
    /** The event starts within [SOON_MINUTES]: the only amber of the always-on screen, a dot. */
    val soon: Boolean,
    /** "vie 11 dic · 62 %", or the date alone when the battery did not answer. */
    val footer: String,
)

fun ambientModel(state: LauncherState, labels: Labels): AmbientModel {
    val now = state.now
    val events = state.events.orEmpty()
    val next = events.nextTimed(now)
    val allDay = events.firstOrNull { it.allDay && it.isOngoing(now) } ?: events.firstOrNull { it.allDay }
    return AmbientModel(
        clock = Es.time(now.toLocalTime()),
        event = when {
            next == null -> allDay?.title
            next.isOngoing(now) -> labels.nowWord + SEP + next.title
            else -> Es.time(next.start.toLocalTime()) + " " + next.title
        },
        soon = next != null && !next.isOngoing(now) && Duration.between(now, next.start).toMinutes() < SOON_MINUTES,
        footer = listOfNotNull(Es.shortDate(now.toLocalDate()), state.battery?.let { Es.percent(it.level) }).joinToString(SEP),
    )
}

// --- weather ----------------------------------------------------------------------------------

/** The line drawings of the weather row. */
enum class Glyph {
    SUN, MOON, CLOUD, FOG, RAIN, SNOW, STORM,
    /** No forecast: a struck-through cloud. Never the result of [glyphOf]. */
    OFFLINE,
}

/** [isDay] comes from the forecast; when it is unknown the computed [daylight] decides. */
fun glyphOf(condition: WeatherCondition, isDay: Boolean?, daylight: Daylight?, time: LocalTime): Glyph = when (condition) {
    WeatherCondition.CLEAR, WeatherCondition.MOSTLY_CLEAR ->
        if (isDay ?: daylight?.isDay(time) ?: true) Glyph.SUN else Glyph.MOON
    WeatherCondition.PARTLY_CLOUDY, WeatherCondition.OVERCAST -> Glyph.CLOUD
    WeatherCondition.FOG -> Glyph.FOG
    WeatherCondition.DRIZZLE, WeatherCondition.RAIN, WeatherCondition.SHOWERS -> Glyph.RAIN
    WeatherCondition.SNOW -> Glyph.SNOW
    WeatherCondition.THUNDERSTORM -> Glyph.STORM
}

/** The sun module of the weather card: the next sunset by day, the next sunrise by night. */
data class SunModel(
    /** "ocaso 17:48" by day, "amanecer 08:28" by night. */
    val label: String,
    /** How long until [label] happens, longest first: "en 1 h 08 min", "1 h 08 min". The first that fits is shown. */
    val inTexts: List<String>,
    /** "17:48" / "08:28": the same fact for the home row, where an arrow is drawn before it ([rising]). */
    val mark: String,
    /** 0..1 of the day (sunrise to sunset) or of the night (sunset to sunrise) already spent. */
    val progress: Float,
    val night: Boolean,
) {
    /** The direction of the arrow of [mark]: by night the next thing the sun does is rise. */
    val rising: Boolean get() = night
}

/**
 * [today] is the daylight of [now]'s date. The night reaches into the day before or after, whose
 * sun times come from [adjacent]; when it cannot tell, today's are used (a minute or two off).
 */
fun sunModel(now: ZonedDateTime, today: Daylight, labels: Labels, adjacent: (LocalDate) -> Daylight?): SunModel {
    val date = now.toLocalDate()
    val local = now.toLocalDateTime()
    val time = now.toLocalTime()
    fun fraction(start: java.time.LocalDateTime, end: java.time.LocalDateTime): Float {
        val whole = Duration.between(start, end).toMillis()
        return if (whole <= 0) 0f else (Duration.between(start, local).toMillis().toFloat() / whole).coerceIn(0f, 1f)
    }
    return when {
        today.isDay(time) -> SunModel(
            label = labels.sunset.fill(Es.time(today.sunset)),
            inTexts = inSpans(Duration.between(time, today.sunset), labels),
            mark = Es.time(today.sunset),
            progress = fraction(date.atTime(today.sunrise), date.atTime(today.sunset)),
            night = false,
        )
        time.isBefore(today.sunrise) -> {
            val dusk = date.minusDays(1).atTime((adjacent(date.minusDays(1)) ?: today).sunset)
            SunModel(
                label = labels.sunrise.fill(Es.time(today.sunrise)),
                inTexts = inSpans(Duration.between(time, today.sunrise), labels),
                mark = Es.time(today.sunrise),
                progress = fraction(dusk, date.atTime(today.sunrise)),
                night = true,
            )
        }
        else -> {
            val sunrise = (adjacent(date.plusDays(1)) ?: today).sunrise
            val dawn = date.plusDays(1).atTime(sunrise)
            SunModel(
                label = labels.sunrise.fill(Es.time(sunrise)),
                inTexts = inSpans(Duration.between(local, dawn), labels),
                mark = Es.time(sunrise),
                progress = fraction(date.atTime(today.sunset), dawn),
                night = true,
            )
        }
    }
}

data class WeatherModel(
    /** "9", "−3": the figure alone, the degree ring is drawn. Null without a forecast. */
    val degrees: String?,
    /** "despejado" (lower case); null when unknown. */
    val condition: String?,
    /** "variable" for "nubes y claros": what the home chip says when the full name does not fit. Null when there is none. */
    val conditionShort: String?,
    val glyph: Glyph?,
    /**
     * "mín 3° · lluvia 70 %" (the wind when no rain is likely), then the shorter "lluvia 70 %" for
     * when the figure next to it is wide. Only what is known; empty when nothing is.
     */
    val detail: List<String>,
    /** Null only when the sun does not rise or set today. */
    val sun: SunModel?,
    /** The coming hours, "17h 8°": four, or three when four would not fit the row. */
    val hours: List<String>,
)

/** "9°" with a real minus sign: the hyphen of the core format is too short next to figures. */
internal fun temperature(celsius: Double): String = Es.temperature(celsius).replace('-', '−')

/** Characters the hours of the weather card may add up to: what its 240 px hold at the note size, less the gaps. */
const val HOURS_ROW_CHARS = 25

/** From this probability on, rain today matters more than the wind. */
const val RAIN_LIKELY = 30

fun weatherModel(
    state: LauncherState,
    labels: Labels,
    adjacent: (LocalDate) -> Daylight? = { Astro.daylight(it, state.now.zone) },
): WeatherModel {
    val now = state.now
    val weather = state.weather
    val daylight = state.daylight
    val thisHour = now.toLocalDateTime().withMinute(0).withSecond(0).withNano(0)
    val rainToday = weather?.hourly
        ?.filter { !it.time.isBefore(thisHour) && it.time.toLocalDate() == now.toLocalDate() }
        ?.mapNotNull { it.precipitationProbability }
        ?.maxOrNull()
    return WeatherModel(
        degrees = weather?.let { temperature(it.temperatureC).removeSuffix("°") },
        condition = weather?.condition?.let(labels.condition),
        conditionShort = weather?.condition?.let(labels.conditionShort),
        glyph = weather?.condition?.let { glyphOf(it, weather.isDay, daylight, now.toLocalTime()) },
        detail = weather?.let {
            val parts = listOfNotNull(
                it.minC?.let { min -> labels.minimum.fill(temperature(min)) },
                if (rainToday != null && rainToday >= RAIN_LIKELY) {
                    labels.rainChance.fill(Es.percent(rainToday))
                } else {
                    it.windKmh?.let { wind -> labels.wind.fill(wind.roundToInt()) }
                },
            )
            if (parts.size > 1) listOf(parts.joinToString(SEP), parts.last()) else parts
        }.orEmpty(),
        sun = daylight?.let { sunModel(now, it, labels, adjacent) },
        hours = weather?.upcoming(now.toLocalDateTime(), 4).orEmpty().mapNotNull { hour ->
            hour.temperatureC?.let { labels.hour.fill(hour.time.hour, temperature(it)) }
        }.let { all -> if (all.sumOf { it.length } <= HOURS_ROW_CHARS) all else all.take(3) },
    )
}

// --- body -------------------------------------------------------------------------------------

/** The daily steps the bar is drawn against. A fixed yardstick, always shown next to the bar. */
const val STEP_GOAL = 8000

data class BodyModel(
    /** "78", the figure alone; null when the battery did not answer. */
    val batteryNumber: String?,
    /** 0..1 for the bar; null when unknown. */
    val batteryLevel: Float?,
    /** "batería", "cargando", "cargada", "conviene cargar", or the empty state. */
    val batteryNote: String,
    val low: Boolean,
    /** "6.412"; null when unknown. */
    val stepsNumber: String?,
    /** "pasos", "paso". */
    val stepsUnit: String,
    /** "de 8.000". */
    val stepsGoal: String,
    /** 0..1 of [STEP_GOAL]; null when unknown. */
    val stepsProgress: Float?,
    /** True when steps are missing for lack of the activity permission: a tap asks for it. */
    val needsPermission: Boolean,
    /** Why there are no steps, or what to do about it. */
    val stepsNote: String,
    /** Neither battery nor steps: the card is one empty state. */
    val empty: Boolean,
    /** One line while the card peeks under the weather: "78 % · 6.412 pasos". */
    val summary: String,
    /** One line under "now" on the home, where the battery is already in the first card: "6.412 pasos". */
    val homeLine: String,
)

fun bodyModel(state: LauncherState, labels: Labels): BodyModel {
    val battery = state.battery
    val steps = state.steps
    val low = state.batteryIsLow()
    val needsPermission = steps == null && !state.permissions.activity
    return BodyModel(
        batteryNumber = battery?.level?.toString(),
        batteryLevel = battery?.let { it.level.coerceIn(0, 100) / 100f },
        batteryNote = when {
            battery == null -> labels.noBattery
            battery.charging && battery.level >= 100 -> labels.charged
            battery.charging -> labels.charging
            low -> labels.batteryLowNote
            else -> labels.battery
        },
        low = low,
        stepsNumber = steps?.let { Es.thousands(it) },
        stepsUnit = Es.steps(steps ?: 0).substringAfterLast(' '),
        stepsGoal = labels.stepsGoal.fill(Es.thousands(STEP_GOAL)),
        stepsProgress = steps?.let { (it.toFloat() / STEP_GOAL).coerceIn(0f, 1f) },
        needsPermission = needsPermission,
        stepsNote = if (needsPermission) labels.grantPermission else labels.noStepsSensor,
        empty = battery == null && steps == null,
        summary = if (battery == null && steps == null) {
            labels.noBodyShort
        } else {
            (battery?.let { Es.percent(it.level) } ?: labels.noBatteryShort) + SEP + (steps?.let { Es.steps(it) } ?: labels.noStepsShort)
        },
        homeLine = steps?.let { Es.steps(it) } ?: labels.noStepsShort,
    )
}

// --- notices ----------------------------------------------------------------------------------

/** In order of severity: the notices are sorted by it and the first one is the headline. */
enum class Tone {
    /** Needs attention now: root reachable from the network, battery about to die. */
    WARN,
    /** Worth knowing: rain on the way. */
    ACCENT,
    /** Healthy: tunnel up, root locked. */
    OK,
    /** Plain information with no state to it: an address, a session. */
    PLAIN,
    /** Unknown or nothing to say. */
    MUTED,
}

/**
 * One line of the notices card. When the row is too narrow [key] is what gets shortened;
 * [value] and [tail] ("22 min") stay whole.
 */
data class NoticeRow(val key: String, val value: String, val tone: Tone, val tail: String? = null)

data class NoticesModel(
    /** The most severe notice in words: "Root abierto", "Lluvia 18 h · 70 %", "Root cerrado". */
    val headline: String,
    val headlineTone: Tone,
    /** Everything else, most severe first. */
    val rows: List<NoticeRow>,
    /** "sin avisos", the single warning, or "3 avisos". */
    val summary: String,
    val warnings: Int,
    /** A warning that should not wait: root reachable from the network, or the battery about to die. */
    val urgent: Boolean,
)

fun noticesModel(state: LauncherState, labels: Labels): NoticesModel {
    val tech = state.tech
    val rain = state.weather?.nextRain(state.now.toLocalDateTime())
    val battery = state.battery
    val low = state.batteryIsLow()
    val rows = ArrayList<NoticeRow>(6)
    rows += when (tech.rootLock) {
        RootLock.OPEN -> NoticeRow(labels.root, labels.rootOpen, Tone.WARN)
        RootLock.LOCKED -> NoticeRow(labels.root, labels.rootLocked, Tone.OK)
        null -> NoticeRow(labels.root, labels.rootUnknown, Tone.MUTED)
    }
    if (low && battery != null) rows += NoticeRow(labels.battery, Es.percent(battery.level), Tone.WARN)
    rows += when {
        state.weather == null -> NoticeRow(labels.rain, labels.rainUnknown, Tone.MUTED)
        rain == null -> NoticeRow(labels.rain, labels.rainNone, Tone.MUTED)
        else -> NoticeRow(
            labels.rain,
            labels.rainAt.fill(rain.time.hour, Es.percent(rain.precipitationProbability ?: 0)),
            Tone.ACCENT,
        )
    }
    rows += tech.tailscaleIp?.let { NoticeRow(labels.tailscale, it, Tone.OK) }
        ?: NoticeRow(labels.tailscale, labels.tailscaleDown, Tone.MUTED)
    rows += tech.wlanIp?.let { NoticeRow(labels.wifi, it, Tone.PLAIN) }
        ?: NoticeRow(labels.wifi, labels.wifiDown, Tone.MUTED)
    // "hace 22 min" loses its filler word: in a narrow row the session name is what must stay.
    state.claude?.let { rows += NoticeRow(labels.claude, it.title, Tone.PLAIN, tail = it.status.removePrefix("hace ")) }

    val warnings = ArrayList<String>(3)
    if (tech.rootLock == RootLock.OPEN) warnings += labels.warnRoot
    if (rain != null) warnings += labels.warnRain.fill(rain.time.hour)
    if (low) warnings += labels.warnBattery

    // sortedBy is stable: within a tone the rows keep the order above.
    val sorted = rows.sortedBy { it.tone.ordinal }
    val first = sorted.first()
    val nothingKnown = first.tone == Tone.MUTED
    return NoticesModel(
        headline = if (nothingKnown) labels.noticesUnknown else first.key.capitalised() + " " + first.value,
        headlineTone = first.tone,
        rows = if (nothingKnown) sorted else sorted.drop(1),
        summary = when (warnings.size) {
            0 -> labels.noticesNone
            1 -> warnings[0]
            else -> labels.noticesMany.fill(warnings.size)
        },
        warnings = warnings.size,
        urgent = tech.rootLock == RootLock.OPEN || low,
    )
}

// --- apps -------------------------------------------------------------------------------------

/** The two lines above the grid: "16:40 · APPS 5/10" (the time is always first) and the focused name. */
data class AppsHeader(val label: String, val name: String)

/** [focus] past the last app is the style switcher. */
fun appsHeader(apps: List<AppInfo>, focus: Int, clock: String, labels: Labels): AppsHeader {
    val app = apps.getOrNull(focus) ?: return AppsHeader(clock + SEP + labels.switcherLabel, labels.switcher)
    return AppsHeader(clock + SEP + labels.appsTitle + " " + labels.position.fill(focus + 1, apps.size), app.label)
}

/** The one line of the apps card while it peeks under the notices. */
fun appsSummary(appCount: Int, labels: Labels): String =
    if (appCount > 0) labels.appsSummary.fill(appCount) else labels.appsSummaryEmpty

/** What a tile shows while its icon loads or when the app has none. */
fun tileInitial(app: AppInfo): String =
    app.label.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "·"

private const val TAILSCALE_PACKAGE = "com.tailscale.ipn"

/** The green dot of the mock-up: the Tailscale tile while its tunnel is up. */
fun isLive(app: AppInfo, tech: TechState): Boolean =
    app.packageName == TAILSCALE_PACKAGE && tech.tailscaleIp != null

// --- fitting long strings ---------------------------------------------------------------------

/** Words a shortened title must not end on: "Comida con el equipo de…" reads as a mistake. */
private val DANGLING = setOf("a", "al", "con", "de", "del", "el", "en", "la", "las", "los", "o", "para", "por", "un", "una", "y")

/**
 * Shortens [text] until [fits] says it does, cutting at a word boundary and ending in a real
 * ellipsis, never mid-word unless a single word is already too long.
 */
fun ellipsizeWords(text: String, fits: (String) -> Boolean): String {
    if (fits(text)) return text
    val words = text.trim().split(Regex("\\s+"))
    var count = words.size - 1
    while (count >= 1) {
        while (count > 1 && words[count - 1].lowercase(Locale.ROOT) in DANGLING) count--
        val candidate = words.take(count).joinToString(" ").trimEnd(',', ';', ':', '.', '·', '-', '–') + "…"
        if (fits(candidate)) return candidate
        count--
    }
    var cut = words.first()
    while (cut.length > 1) {
        cut = cut.dropLast(1)
        if (fits("$cut…")) return "$cut…"
    }
    return "…"
}
