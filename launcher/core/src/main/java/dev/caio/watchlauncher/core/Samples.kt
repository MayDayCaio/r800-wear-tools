package dev.caio.watchlauncher.core

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Invented data for unit tests and `@Preview` ONLY. Never feed it to a screen the user sees:
 * the product rule is an honest empty state over a made-up number.
 */
object SampleData {
    val zone: ZoneId = ZoneId.of("Europe/Madrid")

    /** Friday 11 December 2026, 16:40 in Madrid: the moment the mock-ups show. */
    val now: ZonedDateTime = ZonedDateTime.of(2026, 12, 11, 16, 40, 0, 0, zone)

    val apps: List<AppInfo> = listOf(
        AppInfo("Ajustes", "com.android.settings", "Settings", launchCount = 3),
        AppInfo("Alarma", "com.google.android.deskclock", "Alarm"),
        AppInfo("Cronómetro", "com.google.android.deskclock", "Stopwatch", launchCount = 1),
        AppInfo("Mapas", "com.google.android.apps.maps", "Maps"),
        AppInfo("Tailscale", "com.tailscale.ipn", "Main", launchCount = 9),
    )

    /** Every source answered. */
    val full: LauncherState = LauncherState(
        now = now,
        daylight = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48)),
        battery = Battery(level = 62, charging = false),
        steps = 4812,
        events = listOf(
            CalendarEvent("Revisión de sprint", now.withHour(17).withMinute(30), now.withHour(18).withMinute(0), location = "Meet"),
            CalendarEvent("Cena con Lucía", now.withHour(20).withMinute(30), now.withHour(22).withMinute(0), location = "Casa Dani"),
        ),
        weather = Weather(
            temperatureC = 9.2, condition = WeatherCondition.CLEAR, isDay = true, windKmh = 8.0, minC = 3.0, maxC = 14.0,
            hourly = (0..47).map {
                HourForecast(now.toLocalDate().atStartOfDay().plusHours(it.toLong()), 9.0 - it % 24 / 4.0, if (it == 18) 70 else 5, WeatherCondition.CLEAR)
            },
            fetchedAt = Instant.from(now.minusMinutes(12)),
        ),
        tech = TechState(wlanIp = "192.168.1.42", tailscaleIp = "100.84.12.7", rootLock = RootLock.LOCKED),
        claude = ClaudeSession("launcher", "hace 22 min"),
        apps = apps,
        permissions = Permissions(calendar = true, activity = true),
    )

    /** Nothing answered: what a style must survive on first boot, offline, with permissions denied. */
    val empty: LauncherState = LauncherState(now = now)
}
