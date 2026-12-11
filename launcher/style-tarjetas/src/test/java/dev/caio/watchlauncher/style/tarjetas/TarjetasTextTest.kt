package dev.caio.watchlauncher.style.tarjetas

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class TarjetasTextTest {
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val l = testLabels

    // --- now ------------------------------------------------------------------------------

    @Test fun nowShowsDateClockAndTheNextEvent() {
        val now = nowModel(full, l)
        assertEquals("vie 11 dic", now.date)
        assertEquals("16:40", now.clock)
        assertEquals("Revisión de sprint", now.title)
        assertEquals("17:30 · en 50 min", now.detail)
        assertEquals("17:30 · Revisión de sprint", now.summary)
        assertEquals(NowAction.NONE, now.action)
        assertTrue(now.hasEvent)
    }

    @Test fun ongoingEventSaysUntilWhen() {
        val state = full.copy(events = listOf(
            CalendarEvent("Daily", full.now.minusMinutes(10), full.now.withHour(17).withMinute(0)),
        ))
        val now = nowModel(state, l)
        assertEquals("ahora · hasta 17:00", now.detail)
        assertEquals("ahora · Daily", now.summary)
    }

    @Test fun freeDayIsSaidNotInvented() {
        val now = nowModel(full.copy(events = emptyList()), l)
        assertEquals("Nada pendiente", now.title)
        assertEquals("agenda libre 24 h", now.detail)
        assertEquals("16:40 · nada pendiente", now.summary)
        assertFalse(now.hasEvent)
    }

    @Test fun allDayEventIsShownWhenNothingIsTimed() {
        val day = full.now.toLocalDate().atStartOfDay(full.now.zone)
        val now = nowModel(full.copy(events = listOf(CalendarEvent("Festivo", day, day.plusDays(1), allDay = true))), l)
        assertEquals("Festivo", now.title)
        assertEquals("todo el día", now.detail)
        assertEquals("todo el día · Festivo", now.summary)
    }

    @Test fun withoutCalendarPermissionTheCardOffersIt() {
        val now = nowModel(empty, l)
        assertEquals("Agenda sin acceso", now.title)
        assertEquals("toca para dar permiso", now.detail)
        assertEquals(NowAction.REQUEST_PERMISSIONS, now.action)
        assertEquals("16:40 · sin agenda", now.summary)
    }

    @Test fun withPermissionButNoProviderTheCardOffersARetry() {
        val now = nowModel(empty.copy(permissions = Permissions(calendar = true, activity = true)), l)
        assertEquals("sin calendario · toca para reintentar", now.detail)
        assertEquals(NowAction.REFRESH, now.action)
    }

    // --- weather --------------------------------------------------------------------------

    @Test fun weatherCardMatchesTheMockupWording() {
        val w = weatherModel(full, l)
        assertEquals("9°", w.temperature)
        assertEquals("clear", w.condition)
        assertEquals(Glyph.SUN, w.glyph)
        assertEquals("↓ 17:48", w.sunMark)
        assertEquals("mín 3° · 8 km/h", w.minWind)
        assertEquals("ocaso 17:48", w.sunLabel)
        assertEquals("queda 1 h 08", w.lightLeft)
        assertEquals(listOf("17h 5°", "18h 5°", "19h 4°", "20h 4°"), w.hours)
        assertEquals("9° · clear", w.summary)
        // 08:28 -> 17:48 is 560 min, 16:40 is 492 min in.
        assertEquals(492f / 560f, w.dayProgress!!, 0.001f)
    }

    @Test fun missingWeatherIsAnEmptyStateButTheSunStillShows() {
        val w = weatherModel(empty.copy(daylight = full.daylight), l)
        assertNull(w.temperature)
        assertNull(w.glyph)
        assertNull(w.minWind)
        assertTrue(w.hours.isEmpty())
        assertEquals("tiempo sin datos", w.summary)
        assertEquals("↓ 17:48", w.sunMark)
    }

    @Test fun nothingAboutTheSunWhenDaylightIsUnknown() {
        val w = weatherModel(empty, l)
        assertNull(w.sunMark)
        assertNull(w.sunLabel)
        assertNull(w.lightLeft)
        assertNull(w.dayProgress)
    }

    @Test fun beforeSunriseTheCardPointsAtSunrise() {
        val state = full.copy(now = full.now.withHour(7).withMinute(20))
        val w = weatherModel(state, l)
        assertEquals("↑ 08:28", w.sunMark)
        assertEquals("amanecer 08:28", w.sunLabel)
        assertEquals("amanece en 1 h 08", w.lightLeft)
        assertNull(w.dayProgress)
    }

    @Test fun afterSunsetItIsNight() {
        val w = weatherModel(full.copy(now = full.now.withHour(21)), l)
        assertEquals("ocaso 17:48", w.sunLabel)
        assertEquals("de noche", w.lightLeft)
        assertNull(w.dayProgress)
    }

    @Test fun partialWeatherOnlyListsWhatIsKnown() {
        val weather = full.weather!!.copy(condition = null, minC = null, windKmh = 12.4, hourly = emptyList())
        val w = weatherModel(full.copy(weather = weather), l)
        assertNull(w.condition)
        assertNull(w.glyph)
        assertEquals("12 km/h", w.minWind)
        assertEquals("9°", w.summary)
    }

    @Test fun glyphFollowsConditionAndNight() {
        val day = Daylight(LocalTime.of(8, 0), LocalTime.of(18, 0))
        assertEquals(Glyph.MOON, glyphOf(WeatherCondition.CLEAR, isDay = false, daylight = day, time = LocalTime.NOON))
        assertEquals(Glyph.MOON, glyphOf(WeatherCondition.MOSTLY_CLEAR, null, day, LocalTime.of(23, 0)))
        assertEquals(Glyph.SUN, glyphOf(WeatherCondition.CLEAR, null, null, LocalTime.of(23, 0)))
        assertEquals(Glyph.CLOUD, glyphOf(WeatherCondition.OVERCAST, true, day, LocalTime.NOON))
        assertEquals(Glyph.RAIN, glyphOf(WeatherCondition.SHOWERS, true, day, LocalTime.NOON))
        assertEquals(Glyph.SNOW, glyphOf(WeatherCondition.SNOW, true, day, LocalTime.NOON))
        assertEquals(Glyph.STORM, glyphOf(WeatherCondition.THUNDERSTORM, true, day, LocalTime.NOON))
        assertEquals(Glyph.FOG, glyphOf(WeatherCondition.FOG, true, day, LocalTime.NOON))
    }

    // --- body -----------------------------------------------------------------------------

    @Test fun bodyShowsBatteryAndSteps() {
        val b = bodyModel(full, l)
        assertEquals("62 %", b.batteryText)
        assertEquals(0.62f, b.batteryLevel!!, 0.001f)
        assertEquals("Batería", b.batteryCaption)
        assertNull(b.batteryNote)
        assertEquals("4.812", b.stepsText)
        assertEquals("62 % · 4.812 pasos", b.summary)
        assertFalse(b.low)
        assertFalse(b.needsPermission)
    }

    @Test fun bodyNeverInventsAMissingReading() {
        val b = bodyModel(empty, l)
        assertNull(b.batteryText)
        assertNull(b.batteryLevel)
        assertEquals("Sin lectura de batería", b.batteryCaption)
        assertNull(b.stepsText)
        assertEquals("sin datos del cuerpo", b.summary)
        assertTrue("activity permission is missing in the empty state", b.needsPermission)
    }

    @Test fun bodySummaryNamesTheMissingHalf() {
        assertEquals("62 % · sin pasos", bodyModel(full.copy(steps = null), l).summary)
        assertEquals("sin batería · 4.812 pasos", bodyModel(full.copy(battery = null), l).summary)
        assertFalse("permission granted: nothing to ask for", bodyModel(full.copy(steps = null), l).needsPermission)
    }

    @Test fun lowAndChargingBattery() {
        val low = bodyModel(full.copy(battery = Battery(12, charging = false)), l)
        assertTrue(low.low)
        assertEquals("baja · conviene cargar", low.batteryNote)
        val charging = bodyModel(full.copy(battery = Battery(12, charging = true)), l)
        assertFalse(charging.low)
        assertEquals("Cargando", charging.batteryCaption)
    }

    // --- notices --------------------------------------------------------------------------

    @Test fun noticesListTheTechStateAndTheRain() {
        val n = noticesModel(full, l)
        assertEquals(
            listOf(
                NoticeRow("lluvia", "18 h · 70 %", Tone.ACCENT),
                NoticeRow("root", "cerrado", Tone.OK),
                NoticeRow("tailscale", "100.84.12.7", Tone.OK),
                NoticeRow("wifi", "192.168.1.42", Tone.PLAIN),
                NoticeRow("claude", "launcher · hace 22 min", Tone.PLAIN),
            ),
            n.rows,
        )
        assertEquals("lluvia a las 18 h", n.summary)
        assertEquals(1, n.warnings)
    }

    @Test fun openRootIsTheFirstWarning() {
        val n = noticesModel(full.copy(tech = full.tech.copy(rootLock = RootLock.OPEN), battery = Battery(9, false)), l)
        assertEquals(NoticeRow("root", "ABIERTO", Tone.WARN), n.rows.first())
        assertEquals("3 avisos", n.summary)
        assertEquals(3, n.warnings)
    }

    @Test fun unknownSourcesAreSaidAsUnknown() {
        val n = noticesModel(empty, l)
        assertEquals(
            listOf(
                NoticeRow("root", "sin respuesta", Tone.MUTED),
                NoticeRow("tailscale", "sin túnel", Tone.MUTED),
                NoticeRow("wifi", "sin conexión", Tone.MUTED),
                NoticeRow("lluvia", "sin datos", Tone.MUTED),
            ),
            n.rows,
        )
        assertEquals("sin avisos", n.summary)
        assertEquals(0, n.warnings)
    }

    @Test fun noRainTodayIsKnownAndCalm() {
        val dry = full.weather!!.copy(hourly = full.weather!!.hourly.map { it.copy(precipitationProbability = 0) })
        val n = noticesModel(full.copy(weather = dry, tech = TechState(rootLock = RootLock.LOCKED)), l)
        assertTrue(NoticeRow("lluvia", "no se espera hoy", Tone.MUTED) in n.rows)
        assertEquals("sin avisos", n.summary)
    }

    // --- apps -----------------------------------------------------------------------------

    @Test fun appsHeaderCountsAppsAndNamesTheFocusedOne() {
        val apps = SampleData.apps
        assertEquals(AppsHeader("APPS · 2 / 5", "Alarma"), appsHeader(apps, 1, l))
        assertEquals(AppsHeader("ESTILO", "Cambiar estilo"), appsHeader(apps, 5, l))
        assertEquals(AppsHeader("ESTILO", "Cambiar estilo"), appsHeader(emptyList(), 0, l))
    }

    @Test fun appsSummaryCountsOnlyRealApps() {
        assertEquals("apps · 5", appsSummary(5, l))
        assertEquals("apps", appsSummary(0, l))
    }

    @Test fun tileInitialIsTheFirstLetterOrDigit() {
        assertEquals("T", tileInitial(AppInfo("tailscale", "a", "b")))
        assertEquals("Á", tileInitial(AppInfo("ábaco", "a", "b")))
        assertEquals("1", tileInitial(AppInfo("  1Password", "a", "b")))
        assertEquals("·", tileInitial(AppInfo("—", "a", "b")))
    }

    @Test fun tailscaleTileIsLiveOnlyWhileTheTunnelIsUp() {
        val tailscale = SampleData.apps.first { it.label == "Tailscale" }
        assertTrue(isLive(tailscale, full.tech))
        assertFalse(isLive(tailscale, TechState()))
        assertFalse(isLive(SampleData.apps.first(), full.tech))
    }
}
