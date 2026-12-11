package dev.caio.watchlauncher.style.tarjetas

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.ClaudeSession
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
import java.time.Duration
import java.time.LocalTime

class TarjetasTextTest {
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now
    private val labels = testLabels
    /** The day before and after have these sun times in the tests. */
    private val nextDay = Daylight(LocalTime.of(8, 29), LocalTime.of(17, 48))
    private val adjacent = { _: java.time.LocalDate -> nextDay }

    // --- durations ------------------------------------------------------------------------

    @Test fun durationsAreWrittenOneWay() {
        assertEquals("50 min", span(Duration.ofMinutes(50)))
        assertEquals("2 h", span(Duration.ofHours(2)))
        assertEquals("1 h 08 min", span(Duration.ofMinutes(68)))
        assertEquals("3 h 10 min", span(Duration.ofMinutes(190)))
        assertEquals("0 min", span(Duration.ofMinutes(-5)))
    }

    // --- now ------------------------------------------------------------------------------

    @Test fun nowShowsDateBatteryAndTheNextEvent() {
        val model = nowModel(full, labels)
        assertEquals("vie 11 dic", model.date)
        assertEquals("16:40", model.clock)
        assertEquals("62 %", model.battery)
        assertTrue(model.batteryKnown)
        assertFalse(model.batteryLow)
        assertEquals("Revisión de sprint", model.title)
        assertEquals("17:30", model.strong)
        assertEquals("en 50 min", model.detail)
        assertFalse(model.soon)
        assertEquals(NowAction.NONE, model.action)
    }

    @Test fun eventWithinFifteenMinutesIsSoon() {
        val event = CalendarEvent("Llamada", now.plusMinutes(14), now.plusMinutes(40))
        assertTrue(nowModel(full.copy(events = listOf(event)), labels).soon)
        assertFalse(nowModel(full.copy(events = listOf(event.copy(start = now.plusMinutes(15)))), labels).soon)
    }

    @Test fun ongoingEventSaysUntilWhenAndHowLongWithoutRepeatingNow() {
        val event = CalendarEvent("Comida", now.minusMinutes(40), now.plusMinutes(35))
        val model = nowModel(full.copy(events = listOf(event)), labels)
        assertEquals("hasta 17:15", model.strong)
        assertEquals("35 min", model.detail)
        assertTrue(model.soon)
    }

    @Test fun longWaitIsWrittenWithHoursAndMinutes() {
        val event = CalendarEvent("Cena", now.plusMinutes(190), now.plusMinutes(250))
        assertEquals("en 3 h 10 min", nowModel(full.copy(events = listOf(event)), labels).detail)
    }

    @Test fun allDayEventHasNoTime() {
        val event = CalendarEvent("Cumpleaños", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true)
        val model = nowModel(full.copy(events = listOf(event)), labels)
        assertEquals("Cumpleaños", model.title)
        assertNull(model.strong)
        assertEquals("todo el día", model.detail)
    }

    @Test fun freeDayAndMissingCalendarAreDifferentEmptyStates() {
        val free = nowModel(full.copy(events = emptyList()), labels)
        assertEquals("Nada pendiente", free.title)
        assertFalse(free.hasEvent)
        assertEquals(NowAction.NONE, free.action)

        val denied = nowModel(empty, labels)
        assertEquals("Agenda sin acceso", denied.title)
        assertEquals("toca para dar permiso", denied.detail)
        assertEquals(NowAction.REQUEST_PERMISSIONS, denied.action)

        val noProvider = nowModel(full.copy(events = null), labels)
        assertEquals("Sin calendario", noProvider.title)
        assertEquals("toca para reintentar", noProvider.detail)
        assertEquals(NowAction.REFRESH, noProvider.action)
    }

    @Test fun batteryInTheFirstCardIsNeverAMadeUpNumber() {
        val unknown = nowModel(empty, labels)
        assertEquals("sin batería", unknown.battery)
        assertFalse(unknown.batteryKnown)
        assertTrue(nowModel(full.copy(battery = Battery(15, charging = false)), labels).batteryLow)
        assertFalse(nowModel(full.copy(battery = Battery(16, charging = false)), labels).batteryLow)
        assertFalse(nowModel(full.copy(battery = Battery(5, charging = true)), labels).batteryLow)
    }

    // --- always-on ------------------------------------------------------------------------

    @Test fun alwaysOnIsTimeNextEventAndDateWithBattery() {
        val model = ambientModel(full, labels)
        assertEquals("16:40", model.clock)
        assertEquals("17:30 Revisión de sprint", model.event)
        assertFalse(model.soon)
        assertEquals("vie 11 dic · 62 %", model.footer)
    }

    @Test fun alwaysOnNeverPromptsAndNeverInventsABattery() {
        val model = ambientModel(empty, labels)
        assertNull("no permission prompt in always-on", model.event)
        assertEquals("vie 11 dic", model.footer)
        assertNull(ambientModel(full.copy(events = emptyList()), labels).event)
    }

    @Test fun alwaysOnMarksOnlyAnEventAboutToStart() {
        val soon = CalendarEvent("Llamada", now.plusMinutes(8), now.plusMinutes(40))
        assertTrue(ambientModel(full.copy(events = listOf(soon)), labels).soon)
        val ongoing = CalendarEvent("Comida", now.minusMinutes(10), now.plusMinutes(30))
        val model = ambientModel(full.copy(events = listOf(ongoing)), labels)
        assertEquals("ahora · Comida", model.event)
        assertFalse(model.soon)
    }

    // --- weather --------------------------------------------------------------------------

    @Test fun weatherByDay() {
        val model = weatherModel(full, labels, adjacent)
        assertEquals("9", model.degrees)
        assertEquals("clear", model.condition)
        assertEquals(Glyph.SUN, model.glyph)
        val sun = model.sun!!
        assertEquals("ocaso 17:48", sun.label)
        assertEquals(listOf("en 1 h 08 min", "1 h 08 min"), sun.inTexts)
        assertEquals("17:48", sun.mark)
        assertFalse(sun.rising)
        assertFalse(sun.night)
        assertEquals(492f / 560f, sun.progress, 1e-3f)
        assertEquals(4, model.hours.size)
        assertEquals("17h 5°", model.hours.first())
    }

    @Test fun likelyRainReplacesTheWind() {
        // The sample has 70 % at 18 h.
        assertEquals(listOf("mín 3° · lluvia 70 %", "lluvia 70 %"), weatherModel(full, labels, adjacent).detail)
        val dry = full.copy(weather = full.weather!!.copy(hourly = full.weather!!.hourly.map { it.copy(precipitationProbability = 29) }))
        assertEquals(listOf("mín 3° · 8 km/h", "8 km/h"), weatherModel(dry, labels, adjacent).detail)
        val late = full.copy(now = now.withHour(19))
        assertEquals("rain already past does not count", "mín 3° · 8 km/h", weatherModel(late, labels, adjacent).detail.first())
        val bare = full.copy(weather = full.weather!!.copy(minC = null, windKmh = null, hourly = emptyList()))
        assertTrue(weatherModel(bare, labels, adjacent).detail.isEmpty())
    }

    @Test fun afterSunsetTheSunModuleIsTheNightUntilTomorrowsSunrise() {
        val night = full.copy(now = now.withHour(23).withMinute(12))
        val sun = weatherModel(night, labels, adjacent).sun!!
        assertTrue(sun.night)
        assertEquals("amanecer 08:29", sun.label)
        assertEquals("en 9 h 17 min", sun.inTexts.first())
        assertEquals("08:29", sun.mark)
        assertTrue(sun.rising)
        // 17:48 -> 08:29 is 881 min; 23:12 is 324 min in.
        assertEquals(324f / 881f, sun.progress, 1e-3f)
    }

    @Test fun beforeSunriseTheNightStartedAtYesterdaysSunset() {
        val dawn = full.copy(now = now.withHour(6).withMinute(5))
        val sun = weatherModel(dawn, labels, adjacent).sun!!
        assertTrue(sun.night)
        assertEquals("amanecer 08:28", sun.label)
        assertEquals("en 2 h 23 min", sun.inTexts.first())
        // 17:48 yesterday -> 08:28 is 880 min; 06:05 is 737 min in.
        assertEquals(737f / 880f, sun.progress, 1e-3f)
    }

    @Test fun defaultNeighbouringDaysComeFromTheSunMaths() {
        val sun = weatherModel(full.copy(now = now.withHour(23)), labels).sun!!
        assertTrue(sun.label, sun.label.matches(Regex("amanecer 08:2\\d")))
    }

    @Test fun negativeTemperaturesUseARealMinusEverywhere() {
        val cold = full.copy(weather = full.weather!!.copy(temperatureC = -3.4, minC = -11.0, hourly = full.weather!!.hourly.map { it.copy(temperatureC = -5.0) }))
        val model = weatherModel(cold, labels, adjacent)
        assertEquals("−3", model.degrees)
        assertTrue(model.detail.first().startsWith("mín −11°"))
        assertTrue(model.hours.all { it.endsWith("−5°") })
        assertEquals("four of these would not fit the row", 3, model.hours.size)
        assertFalse((model.detail + model.hours).any { '-' in it })
    }

    @Test fun onlyTheLongSkiesHaveAShortWordForTheChip() {
        fun sky(condition: WeatherCondition) = weatherModel(full.copy(weather = full.weather!!.copy(condition = condition)), labels, adjacent)
        assertNull(sky(WeatherCondition.CLEAR).conditionShort)
        assertEquals("variable", sky(WeatherCondition.PARTLY_CLOUDY).conditionShort)
        assertEquals("the open card keeps the full name", "partly_cloudy", sky(WeatherCondition.PARTLY_CLOUDY).condition)
        assertEquals("claro", sky(WeatherCondition.MOSTLY_CLEAR).conditionShort)
        assertNull(weatherModel(full.copy(weather = null), labels, adjacent).conditionShort)
    }

    @Test fun noForecastIsAnEmptyStateButTheSunIsStillKnown() {
        val model = weatherModel(full.copy(weather = null), labels, adjacent)
        assertNull(model.degrees)
        assertNull(model.glyph)
        assertTrue(model.detail.isEmpty())
        assertTrue(model.hours.isEmpty())
        assertEquals("ocaso 17:48", model.sun?.label)
        assertNull(weatherModel(empty, labels, adjacent).sun)
    }

    @Test fun glyphFollowsConditionAndDaylight() {
        val daylight = full.daylight
        assertEquals(Glyph.MOON, glyphOf(WeatherCondition.CLEAR, false, daylight, LocalTime.NOON))
        assertEquals(Glyph.MOON, glyphOf(WeatherCondition.CLEAR, null, daylight, LocalTime.of(23, 0)))
        assertEquals(Glyph.SUN, glyphOf(WeatherCondition.MOSTLY_CLEAR, null, null, LocalTime.of(23, 0)))
        assertEquals(Glyph.RAIN, glyphOf(WeatherCondition.SHOWERS, true, daylight, LocalTime.NOON))
        assertEquals(Glyph.STORM, glyphOf(WeatherCondition.THUNDERSTORM, true, daylight, LocalTime.NOON))
    }

    // --- body -----------------------------------------------------------------------------

    @Test fun bodyHasTheSameShapeForBatteryAndSteps() {
        val model = bodyModel(full, labels)
        assertEquals("62", model.batteryNumber)
        assertEquals(0.62f, model.batteryLevel!!, 1e-6f)
        assertEquals("batería", model.batteryNote)
        assertEquals("4.812", model.stepsNumber)
        assertEquals("pasos", model.stepsUnit)
        assertEquals("de 8.000", model.stepsGoal)
        assertEquals(4812f / STEP_GOAL, model.stepsProgress!!, 1e-6f)
        assertEquals("62 % · 4.812 pasos", model.summary)
        assertEquals("on the home the battery is already in the first card", "4.812 pasos", model.homeLine)
        assertFalse(model.empty)
    }

    @Test fun batteryNotesAreTrue() {
        assertEquals("cargando", bodyModel(full.copy(battery = Battery(47, true)), labels).batteryNote)
        assertEquals("cargada", bodyModel(full.copy(battery = Battery(100, true)), labels).batteryNote)
        val low = bodyModel(full.copy(battery = Battery(9, false)), labels)
        assertTrue(low.low)
        assertEquals("conviene cargar", low.batteryNote)
        assertFalse(bodyModel(full.copy(battery = Battery(9, true)), labels).low)
    }

    @Test fun stepsBarIsFullPastTheGoalAndOneStepIsSingular() {
        assertEquals(1f, bodyModel(full.copy(steps = 23781), labels).stepsProgress!!, 0f)
        assertEquals("paso", bodyModel(full.copy(steps = 1), labels).stepsUnit)
    }

    @Test fun missingStepsSayWhyAndNeverShowANumber() {
        val denied = bodyModel(full.copy(steps = null, permissions = Permissions(calendar = true, activity = false)), labels)
        assertNull(denied.stepsNumber)
        assertNull(denied.stepsProgress)
        assertTrue(denied.needsPermission)
        assertEquals("toca para dar permiso", denied.stepsNote)
        assertEquals("62 % · sin pasos", denied.summary)
        assertEquals("sin pasos", denied.homeLine)

        val noSensor = bodyModel(full.copy(steps = null), labels)
        assertFalse(noSensor.needsPermission)
        assertEquals("el sensor no responde", noSensor.stepsNote)
    }

    @Test fun nothingAtAllIsOneEmptyState() {
        val model = bodyModel(empty, labels)
        assertTrue(model.empty)
        assertNull(model.batteryNumber)
        assertNull(model.batteryLevel)
        assertEquals("sin datos", model.summary)
    }

    // --- notices --------------------------------------------------------------------------

    @Test fun mostSevereNoticeIsTheHeadlineAndTheRestFollowBySeverity() {
        val model = noticesModel(full, labels)
        assertEquals("Lluvia 18 h · 70 %", model.headline)
        assertEquals(Tone.ACCENT, model.headlineTone)
        assertEquals(listOf("root", "tailscale", "wifi", "claude"), model.rows.map { it.key })
        assertEquals(listOf(Tone.OK, Tone.OK, Tone.PLAIN, Tone.PLAIN), model.rows.map { it.tone })
        assertEquals("lluvia a las 18 h", model.summary)
        assertEquals(1, model.warnings)
        assertFalse(model.urgent)
    }

    @Test fun openRootLeadsAndALowBatteryIsANoticeToo() {
        val state = full.copy(tech = TechState("192.168.1.42", "100.84.12.7", RootLock.OPEN), battery = Battery(9, false))
        val model = noticesModel(state, labels)
        assertEquals("Root abierto", model.headline)
        assertEquals(Tone.WARN, model.headlineTone)
        assertEquals(NoticeRow("batería", "9 %", Tone.WARN), model.rows.first())
        assertEquals(Tone.ACCENT, model.rows[1].tone)
        assertEquals("3 avisos", model.summary)
        assertTrue(model.urgent)
    }

    @Test fun calmDayLeadsWithTheLockedRoot() {
        val model = noticesModel(full.copy(now = now.withHour(19), claude = null), labels)
        assertEquals("Root cerrado", model.headline)
        assertEquals(Tone.OK, model.headlineTone)
        assertEquals("sin avisos", model.summary)
        assertEquals(NoticeRow("lluvia", "no se espera hoy", Tone.MUTED), model.rows.last())
    }

    @Test fun nothingKnownSaysSoAndListsEverySource() {
        val model = noticesModel(empty, labels)
        assertEquals("Sin datos", model.headline)
        assertEquals(Tone.MUTED, model.headlineTone)
        assertEquals(4, model.rows.size)
        assertTrue(model.rows.all { it.tone == Tone.MUTED })
        assertEquals(0, model.warnings)
    }

    @Test fun claudeRowKeepsTheSessionAndDropsTheFillerWord() {
        val model = noticesModel(full.copy(claude = ClaudeSession("launcher", "hace 22 min")), labels)
        assertEquals(NoticeRow("claude", "launcher", Tone.PLAIN, tail = "22 min"), model.rows.last())
    }

    // --- apps -----------------------------------------------------------------------------

    @Test fun appsHeaderStartsWithTheTime() {
        val apps = SampleData.apps
        assertEquals(AppsHeader("16:40 · APPS 2/5", "Alarma"), appsHeader(apps, 1, "16:40", labels))
        assertEquals(AppsHeader("16:40 · ESTILO", "Cambiar estilo"), appsHeader(apps, 5, "16:40", labels))
        assertEquals(AppsHeader("16:40 · ESTILO", "Cambiar estilo"), appsHeader(emptyList(), 0, "16:40", labels))
    }

    @Test fun appsSummaryAndTiles() {
        assertEquals("apps · 5", appsSummary(5, labels))
        assertEquals("apps", appsSummary(0, labels))
        assertEquals("T", tileInitial(AppInfo("tailscale", "p", "a")))
        assertEquals("·", tileInitial(AppInfo("…", "p", "a")))
        assertTrue(isLive(AppInfo("Tailscale", "com.tailscale.ipn", "Main"), full.tech))
        assertFalse(isLive(AppInfo("Tailscale", "com.tailscale.ipn", "Main"), TechState()))
        assertFalse(isLive(AppInfo("Mapas", "maps", "Main"), full.tech))
    }

    // --- fitting --------------------------------------------------------------------------

    @Test fun longTextIsCutAtAWordWithARealEllipsis() {
        fun fit(max: Int) = { s: String -> s.length <= max }
        assertEquals("Reunión", ellipsizeWords("Reunión", fit(10)))
        assertEquals("Reunión trimestral…", ellipsizeWords("Reunión trimestral de planificación", fit(22)))
        assertEquals("never ends on a preposition", "Comida con el equipo…", ellipsizeWords("Comida con el equipo de plataforma", fit(25)))
        assertEquals("Autenticador…", ellipsizeWords("Autenticador de Google", fit(15)))
        assertEquals("a single long word is cut by letters", "Supercali…", ellipsizeWords("Supercalifragilístico", fit(10)))
        assertEquals("…", ellipsizeWords("Hola", fit(0)))
    }
}
