package dev.caio.watchlauncher.style.tarjetas

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Es
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.WeatherCondition
import dev.caio.watchlauncher.core.nextTimed
import java.time.Duration
import java.time.LocalTime
import java.util.Locale
import kotlin.math.roundToInt

// Pure text decisions: what each card says for a given LauncherState. A missing datum always
// becomes a Spanish empty state from [Labels], never a number.

/** The module's Spanish words (strings.xml), passed in so these functions stay free of Android. */
data class Labels(
    val noCalendar: String,
    val noCalendarShort: String,
    val grantPermission: String,
    val noProvider: String,
    val nothingPending: String,
    val nothingPendingShort: String,
    val freeDay: String,
    val allDay: String,
    val nowWord: String,
    val ongoingUntil: String,
    val noWeather: String,
    val noWeatherShort: String,
    val minimum: String,
    val wind: String,
    val sunset: String,
    val sunrise: String,
    val hour: String,
    val battery: String,
    val charging: String,
    val batteryLow: String,
    val noBattery: String,
    val noBatteryShort: String,
    val noStepsShort: String,
    val noBody: String,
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
    val warnRoot: String,
    val warnRain: String,
    val warnBattery: String,
    val appsTitle: String,
    val appsSummary: String,
    val appsSummaryEmpty: String,
    val switcher: String,
    val switcherLabel: String,
    val position: String,
    val condition: (WeatherCondition) -> String,
)

private fun String.fill(vararg args: Any): String = String.format(Locale.ROOT, this, *args)

private const val SEP = " · "

// --- now --------------------------------------------------------------------------------------

/** What a tap on the open "now" card does. */
enum class NowAction { NONE, REQUEST_PERMISSIONS, REFRESH }

data class NowModel(
    /** "vie 11 dic". */
    val date: String,
    /** "16:40". */
    val clock: String,
    /** The event title, or the empty state. */
    val title: String,
    /** "17:00 · en 20 min", or the second line of the empty state. */
    val detail: String,
    /** False when [title] is an empty state: it is then drawn dimmer. */
    val hasEvent: Boolean,
    val action: NowAction,
    /** One line for the folded card: "17:00 · Revisión de sprint". */
    val summary: String,
)

fun nowModel(state: LauncherState, labels: Labels): NowModel {
    val now = state.now
    val date = Es.shortDate(now.toLocalDate())
    val clock = Es.time(now.toLocalTime())
    val events = state.events
        ?: return if (state.permissions.calendar) {
            NowModel(date, clock, labels.noCalendar, labels.noProvider, false, NowAction.REFRESH, clock + SEP + labels.noCalendarShort)
        } else {
            NowModel(date, clock, labels.noCalendar, labels.grantPermission, false, NowAction.REQUEST_PERMISSIONS, clock + SEP + labels.noCalendarShort)
        }
    val next = events.nextTimed(now)
    if (next != null) {
        return if (next.isOngoing(now)) {
            val detail = labels.ongoingUntil.fill(Es.time(next.end.toLocalTime()))
            NowModel(date, clock, next.title, detail, true, NowAction.NONE, labels.nowWord + SEP + next.title)
        } else {
            val start = Es.time(next.start.toLocalTime())
            NowModel(date, clock, next.title, start + SEP + Es.until(now, next.start), true, NowAction.NONE, start + SEP + next.title)
        }
    }
    val allDay = events.firstOrNull { it.allDay && it.isOngoing(now) } ?: events.firstOrNull { it.allDay }
    if (allDay != null) {
        return NowModel(date, clock, allDay.title, labels.allDay, true, NowAction.NONE, labels.allDay + SEP + allDay.title)
    }
    return NowModel(date, clock, labels.nothingPending, labels.freeDay, false, NowAction.NONE, clock + SEP + labels.nothingPendingShort)
}

// --- weather ----------------------------------------------------------------------------------

/** The line drawings of the weather row. */
enum class Glyph { SUN, MOON, CLOUD, FOG, RAIN, SNOW, STORM }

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

data class WeatherModel(
    /** "9°"; null without a forecast. */
    val temperature: String?,
    /** "despejado" (lower case); null when unknown. */
    val condition: String?,
    val glyph: Glyph?,
    /** "↓ 17:48" by day and after sunset, "↑ 08:28" before sunrise; null without daylight. */
    val sunMark: String?,
    /** "mín 3° · 8 km/h", only the parts that are known; null when none is. */
    val minWind: String?,
    /** "ocaso 17:48" or "amanecer 08:28". */
    val sunLabel: String?,
    /** "queda 1 h 08", "amanece en 1 h 08", "de noche". */
    val lightLeft: String?,
    /** 0..1 of today's daylight already spent; null at night or without daylight. */
    val dayProgress: Float?,
    /** Up to four coming hours: "17h 8°". */
    val hours: List<String>,
    val summary: String,
)

fun weatherModel(state: LauncherState, labels: Labels): WeatherModel {
    val time = state.now.toLocalTime()
    val weather = state.weather
    val daylight = state.daylight
    val beforeSunrise = daylight != null && time.isBefore(daylight.sunrise)

    val temperature = weather?.let { Es.temperature(it.temperatureC) }
    val condition = weather?.condition?.let(labels.condition)
    val minWind = weather?.let {
        listOfNotNull(
            it.minC?.let { min -> labels.minimum.fill(Es.temperature(min)) },
            it.windKmh?.let { wind -> labels.wind.fill(wind.roundToInt()) },
        ).joinToString(SEP).ifEmpty { null }
    }
    val hours = weather?.upcoming(state.now.toLocalDateTime(), 4).orEmpty().mapNotNull { hour ->
        hour.temperatureC?.let { labels.hour.fill(hour.time.hour, Es.temperature(it)) }
    }
    return WeatherModel(
        temperature = temperature,
        condition = condition,
        glyph = weather?.condition?.let { glyphOf(it, weather.isDay, daylight, time) },
        sunMark = daylight?.let { if (beforeSunrise) "↑ " + Es.time(it.sunrise) else "↓ " + Es.time(it.sunset) },
        minWind = minWind,
        sunLabel = daylight?.let {
            if (beforeSunrise) labels.sunrise.fill(Es.time(it.sunrise)) else labels.sunset.fill(Es.time(it.sunset))
        },
        // The core sentence ends in "de luz"; the bar above already says it is about light.
        lightLeft = daylight?.let { Es.daylightLeft(time, it).removeSuffix(" de luz") },
        dayProgress = daylight?.takeIf { it.isDay(time) && !it.length.isZero }?.let {
            Duration.between(it.sunrise, time).toMillis().toFloat() / it.length.toMillis()
        },
        hours = hours,
        summary = if (temperature == null) labels.noWeatherShort else listOfNotNull(temperature, condition).joinToString(SEP),
    )
}

// --- body -------------------------------------------------------------------------------------

/** At or below this level, off the charger, the battery is a warning. */
const val LOW_BATTERY = 15

data class BodyModel(
    /** "78 %"; null when the battery did not answer. */
    val batteryText: String?,
    /** 0..1 for the bar; null when unknown. */
    val batteryLevel: Float?,
    /** "Batería", "Cargando", or the empty state. */
    val batteryCaption: String,
    val batteryNote: String?,
    val low: Boolean,
    /** "6.412"; null when unknown. */
    val stepsText: String?,
    /** True when steps are missing for lack of the activity permission: a tap asks for it. */
    val needsPermission: Boolean,
    val summary: String,
)

fun bodyModel(state: LauncherState, labels: Labels): BodyModel {
    val battery = state.battery
    val steps = state.steps
    val low = battery != null && !battery.charging && battery.level <= LOW_BATTERY
    return BodyModel(
        batteryText = battery?.let { Es.percent(it.level) },
        batteryLevel = battery?.let { it.level.coerceIn(0, 100) / 100f },
        batteryCaption = when {
            battery == null -> labels.noBattery
            battery.charging -> labels.charging
            else -> labels.battery
        },
        batteryNote = if (low) labels.batteryLow else null,
        low = low,
        stepsText = steps?.let { Es.thousands(it) },
        needsPermission = steps == null && !state.permissions.activity,
        summary = if (battery == null && steps == null) {
            labels.noBody
        } else {
            (battery?.let { Es.percent(it.level) } ?: labels.noBatteryShort) + SEP + (steps?.let { Es.steps(it) } ?: labels.noStepsShort)
        },
    )
}

// --- notices ----------------------------------------------------------------------------------

enum class Tone {
    /** Needs attention now: root reachable from the network. */
    WARN,
    /** Worth knowing: rain on the way. */
    ACCENT,
    /** Healthy: tunnel up, root locked. */
    OK,
    PLAIN,
    /** Unknown or nothing to say. */
    MUTED,
}

data class NoticeRow(val key: String, val value: String, val tone: Tone)

data class NoticesModel(
    /** Warnings first, then root, tailscale, wifi, rain and the Claude session when there is one. */
    val rows: List<NoticeRow>,
    /** "sin avisos", the single warning, or "3 avisos". */
    val summary: String,
    val warnings: Int,
)

fun noticesModel(state: LauncherState, labels: Labels): NoticesModel {
    val tech = state.tech
    val rain = state.weather?.nextRain(state.now.toLocalDateTime())
    val rows = ArrayList<NoticeRow>(5)
    rows += when (tech.rootLock) {
        RootLock.OPEN -> NoticeRow(labels.root, labels.rootOpen, Tone.WARN)
        RootLock.LOCKED -> NoticeRow(labels.root, labels.rootLocked, Tone.OK)
        null -> NoticeRow(labels.root, labels.rootUnknown, Tone.MUTED)
    }
    rows += tech.tailscaleIp?.let { NoticeRow(labels.tailscale, it, Tone.OK) }
        ?: NoticeRow(labels.tailscale, labels.tailscaleDown, Tone.MUTED)
    rows += tech.wlanIp?.let { NoticeRow(labels.wifi, it, Tone.PLAIN) }
        ?: NoticeRow(labels.wifi, labels.wifiDown, Tone.MUTED)
    rows += when {
        state.weather == null -> NoticeRow(labels.rain, labels.rainUnknown, Tone.MUTED)
        rain == null -> NoticeRow(labels.rain, labels.rainNone, Tone.MUTED)
        else -> NoticeRow(
            labels.rain,
            labels.rainAt.fill(rain.time.hour, Es.percent(rain.precipitationProbability ?: 0)),
            Tone.ACCENT,
        )
    }
    state.claude?.let { rows += NoticeRow(labels.claude, it.title + SEP + it.status, Tone.PLAIN) }

    val warnings = ArrayList<String>(3)
    if (tech.rootLock == RootLock.OPEN) warnings += labels.warnRoot
    if (rain != null) warnings += labels.warnRain.fill(rain.time.hour)
    val battery = state.battery
    if (battery != null && !battery.charging && battery.level <= LOW_BATTERY) warnings += labels.warnBattery
    return NoticesModel(
        // sortedBy is stable: within a tone the rows keep the order above.
        rows = rows.sortedBy { if (it.tone == Tone.WARN) 0 else if (it.tone == Tone.ACCENT) 1 else 2 },
        summary = when (warnings.size) {
            0 -> labels.noticesNone
            1 -> warnings[0]
            else -> labels.noticesMany.fill(warnings.size)
        },
        warnings = warnings.size,
    )
}

// --- apps -------------------------------------------------------------------------------------

/** The two lines above the grid: "APPS · 5 / 10" and the focused name. */
data class AppsHeader(val label: String, val name: String)

/** [focus] past the last app is the style switcher entry. */
fun appsHeader(apps: List<AppInfo>, focus: Int, labels: Labels): AppsHeader {
    val app = apps.getOrNull(focus) ?: return AppsHeader(labels.switcherLabel, labels.switcher)
    return AppsHeader(labels.appsTitle + SEP + labels.position.fill(focus + 1, apps.size), app.label)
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
