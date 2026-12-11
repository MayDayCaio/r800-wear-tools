package dev.caio.watchlauncher.core

import androidx.compose.runtime.Immutable
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Everything a home style may draw, as one immutable snapshot.
 *
 * The rule for every field: `null` means "the watch does not know" (no permission, no sensor,
 * offline, source unavailable). A style must then draw an empty state, never a placeholder number.
 * An empty list means "known, and there is nothing".
 */
@Immutable
data class LauncherState(
    /** Current time in the watch's zone; refreshed on every minute boundary while visible. */
    val now: ZonedDateTime,
    /** True while the screen is in ambient (always-on) mode: draw outlines on true black, no fills. */
    val ambient: Boolean = false,
    /**
     * Grows by one each time Home is pressed while the launcher is already showing.
     * Styles go back to their main view with `LaunchedEffect(state.homePresses)`.
     */
    val homePresses: Int = 0,
    /** Today's sunrise and sunset in Madrid; null only if the sun does not rise or set. */
    val daylight: Daylight? = null,
    val battery: Battery? = null,
    /** Steps walked today; null without sensor, without permission, or while the day's start is unknown. */
    val steps: Int? = null,
    /** Events of the next 24 h sorted by start; empty = free day, null = no permission or no calendar. */
    val events: List<CalendarEvent>? = null,
    /** Null when offline with no recent forecast. */
    val weather: Weather? = null,
    /** Always present; each of its fields is nullable on its own. */
    val tech: TechState = TechState(),
    /** Reserved for the Claude Code session bridge. Always null for now; render it when non-null. */
    val claude: ClaudeSession? = null,
    /** Launchable apps in alphabetical order. See [alphabetical] and [mostUsed]. */
    val apps: List<AppInfo> = emptyList(),
    val permissions: Permissions = Permissions(),
)

/** Sunrise and sunset as local wall-clock times of the same day. */
@Immutable
data class Daylight(val sunrise: LocalTime, val sunset: LocalTime) {
    fun isDay(time: LocalTime): Boolean = !time.isBefore(sunrise) && time.isBefore(sunset)

    /** Light left until sunset; null at night. */
    fun remaining(time: LocalTime): Duration? = if (isDay(time)) Duration.between(time, sunset) else null

    /** Total length of the day. */
    val length: Duration get() = Duration.between(sunrise, sunset)
}

/** [level] is 0..100. [charging] is true while on the charger, full or not. */
@Immutable
data class Battery(val level: Int, val charging: Boolean)

/**
 * One calendar instance. For [allDay] events [start] and [end] are local midnights.
 * [title] is never blank (untitled events get a Spanish placeholder title).
 */
@Immutable
data class CalendarEvent(
    val title: String,
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val allDay: Boolean = false,
    val location: String? = null,
) {
    fun isOngoing(now: ZonedDateTime): Boolean = !now.isBefore(start) && now.isBefore(end)
}

/** Open-Meteo forecast for Madrid. Temperatures in °C, wind in km/h. */
@Immutable
data class Weather(
    val temperatureC: Double,
    /** Null when the service sent a weather code this app does not know. */
    val condition: WeatherCondition?,
    val isDay: Boolean?,
    val windKmh: Double?,
    val minC: Double?,
    val maxC: Double?,
    /** Hour by hour for today and tomorrow, in local time, sorted. */
    val hourly: List<HourForecast>,
    val fetchedAt: Instant,
) {
    /** The next [count] forecast hours strictly after [now]'s current hour. */
    fun upcoming(now: LocalDateTime, count: Int): List<HourForecast> {
        val thisHour = now.withMinute(0).withSecond(0).withNano(0)
        return hourly.filter { it.time.isAfter(thisHour) }.take(count)
    }

    /**
     * First hour from now until the end of today whose rain probability reaches [threshold] percent;
     * null when none does (or the probabilities are unknown).
     */
    fun nextRain(now: LocalDateTime, threshold: Int = 50): HourForecast? {
        val thisHour = now.withMinute(0).withSecond(0).withNano(0)
        return hourly.firstOrNull {
            !it.time.isBefore(thisHour) && it.time.toLocalDate() == now.toLocalDate() &&
                (it.precipitationProbability ?: -1) >= threshold
        }
    }
}

@Immutable
data class HourForecast(
    val time: LocalDateTime,
    val temperatureC: Double?,
    /** 0..100. */
    val precipitationProbability: Int?,
    val condition: WeatherCondition?,
)

/** Network and root state for the developer rows. */
@Immutable
data class TechState(
    /** IPv4 of wlan0; null when Wi-Fi is down. */
    val wlanIp: String? = null,
    /** Tailscale IPv4 (100.64.0.0/10 on a tun interface); null when the tunnel is down. */
    val tailscaleIp: String? = null,
    /** Null when the local root shell did not answer. */
    val rootLock: RootLock? = null,
)

/** Whether the root telnet (port 23) is firewalled off from the network. */
enum class RootLock {
    /** The DROP rule is in place: root is reachable only from the watch itself. */
    LOCKED,
    /** No DROP rule: anyone on the network can reach the root shell. */
    OPEN,
}

/** Reserved: last Claude Code session, e.g. title "launcher", status "hace 22 min". */
@Immutable
data class ClaudeSession(val title: String, val status: String)

/** Runtime permissions as of the last refresh. Call [LauncherActions.requestPermissions] to ask again. */
@Immutable
data class Permissions(val calendar: Boolean = false, val activity: Boolean = false) {
    val allGranted: Boolean get() = calendar && activity
}
