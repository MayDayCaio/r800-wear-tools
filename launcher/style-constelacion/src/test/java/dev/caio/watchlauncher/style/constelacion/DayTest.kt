package dev.caio.watchlauncher.style.constelacion

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class DayTest {
    private val words = testWords()
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now

    private fun star(label: String, pkg: String, count: Int = 0): Star =
        buildSky(listOf(AppInfo(label, pkg, "Main", count)), "Estilos").stars.first()

    // ---- ring ----

    @Test fun theRingHasNoonOnTop() {
        assertEquals(0f, noonTopAngle(LocalTime.NOON), 0.001f)
        assertEquals(180f, noonTopAngle(LocalTime.MIDNIGHT), 0.001f)
        assertEquals(90f, noonTopAngle(LocalTime.of(18, 0)), 0.001f)
        assertEquals(270f, noonTopAngle(LocalTime.of(6, 0)), 0.001f)
        assertEquals(70f, noonTopAngle(LocalTime.of(16, 40)), 0.001f)   // where the mockup draws the sun
    }

    @Test fun theDayArcRunsFromSunriseToSunsetAndTheSunIsAtNow() {
        val ring = dayRing(full)
        assertEquals(noonTopAngle(LocalTime.of(8, 28)), ring.sunriseAngle!!, 0.001f)
        assertEquals(140f, ring.daySweep!!, 0.001f)                     // 9 h 20 of light = 140 degrees
        assertEquals(70f, ring.nowAngle, 0.001f)
        assertEquals(true, ring.sunUp)
    }

    @Test fun withoutDaylightThereIsNoArcButNowIsStillMarked() {
        val ring = dayRing(empty)
        assertNull(ring.sunriseAngle)
        assertNull(ring.daySweep)
        assertNull(ring.sunUp)
        assertEquals(70f, ring.nowAngle, 0.001f)
        assertTrue(ring.events.isEmpty())
    }

    @Test fun eventsAreStarsAtTheirHourAndTheNextOneIsMarked() {
        val ring = dayRing(full)
        assertEquals(2, ring.events.size)
        assertEquals(82.5f, ring.events[0].angle, 0.001f)               // 17:30
        assertEquals(EventKind.NEXT, ring.events[0].kind)
        assertEquals(127.5f, ring.events[1].angle, 0.001f)              // 20:30
        assertEquals(EventKind.TODAY, ring.events[1].kind)
    }

    @Test fun allDayEventsAreNotStarsAndTomorrowIsDimmer() {
        val ring = dayRing(
            full.copy(
                events = listOf(
                    CalendarEvent("Festivo", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true),
                    CalendarEvent("Dentista", now.plusDays(1).withHour(9).withMinute(0), now.plusDays(1).withHour(10).withMinute(0)),
                ),
            ),
        )
        assertEquals(1, ring.events.size)
        assertEquals(EventKind.NEXT, ring.events[0].kind)
        val later = dayRing(full.copy(events = full.events!! + CalendarEvent("Dentista", now.plusDays(1).withHour(9), now.plusDays(1).withHour(10))))
        assertEquals(EventKind.TOMORROW, later.events.last().kind)
    }

    @Test fun anEventAtNoonHidesTheNoonLabelItWouldCover() {
        assertTrue(dayRing(full).showNoonLabel)
        assertTrue(dayRing(full).showMidnightLabel)
        val noon = dayRing(full.copy(events = listOf(CalendarEvent("Comida", now.plusDays(1).withHour(12).withMinute(0), now.plusDays(1).withHour(13)))))
        assertFalse(noon.showNoonLabel)
        assertTrue(noon.showMidnightLabel)
    }

    @Test fun aBusyDayIsCappedSoTheRingStaysReadable() {
        val many = (0 until 40).map { CalendarEvent("E$it", now.plusMinutes(20L * it + 5), now.plusMinutes(20L * it + 15)) }
        assertEquals(DAY_RING_MAX_EVENTS, dayRing(full.copy(events = many)).events.size)
    }

    // ---- home text ----

    @Test fun homeTextWithEverySourceMatchesTheMockup() {
        val t = homeText(full, words)
        assertEquals("VIE 11 DIC", t.kicker)
        assertEquals("16:40", t.time)
        assertEquals(Line("queda 1 h 08 de luz", Tone.ACCENT), t.light)
        assertEquals(Line("Revisión de sprint", Tone.PLAIN), t.eventTitle)
        assertEquals(Line("17:30 · en 50 min", Tone.SOFT), t.eventDetail)
        assertEquals(Line("9° · 62 % · 4.812 pasos", Tone.MUTED), t.stats)
        assertFalse(t.asksPermission)
    }

    @Test fun homeTextWithNothingAnsweredIsHonestAndOffersThePermission() {
        val t = homeText(empty, words)
        assertEquals("16:40", t.time)
        assertEquals(Line("sin datos de luz", Tone.MUTED), t.light)
        assertEquals(Line("sin agenda", Tone.MUTED), t.eventTitle)
        assertEquals(Line("toca para dar permiso", Tone.SOFT), t.eventDetail)
        assertEquals(Line("sin pasos", Tone.MUTED), t.stats)
        assertTrue(t.asksPermission)
        assertFalse((t.light.text + t.eventTitle.text + t.eventDetail.text + t.stats.text).any { it.isDigit() })
    }

    @Test fun withPermissionsButNoDataNothingIsAskedAndNothingIsInvented() {
        val t = homeText(empty.copy(permissions = Permissions(calendar = true, activity = true)), words)
        assertEquals(Line("calendario no disponible", Tone.SOFT), t.eventDetail)
        assertEquals(Line("sin datos del día", Tone.MUTED), t.stats)
        assertFalse(t.asksPermission)
    }

    @Test fun aFreeDaySaysSo() {
        val t = homeText(full.copy(events = emptyList()), words)
        assertEquals(Line("nada pendiente", Tone.MUTED), t.eventTitle)
        assertEquals(Line("en las próximas 24 h", Tone.SOFT), t.eventDetail)
    }

    @Test fun anOngoingEventSaysUntilWhen() {
        val t = homeText(full.copy(events = listOf(CalendarEvent("Daily", now.minusMinutes(10), now.plusMinutes(20)))), words)
        assertEquals("Daily", t.eventTitle.text)
        assertEquals("ahora · hasta las 17:00", t.eventDetail.text)
    }

    @Test fun anEventTomorrowSaysTomorrow() {
        val t = homeText(full.copy(events = listOf(CalendarEvent("Dentista", now.plusDays(1).withHour(9).withMinute(0), now.plusDays(1).withHour(10)))), words)
        assertEquals("mañana 09:00 · en 16 h 20", t.eventDetail.text)
    }

    @Test fun onlyAnAllDayEventIsShownAsAllDay() {
        val t = homeText(full.copy(events = listOf(CalendarEvent("Festivo", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true))), words)
        assertEquals(Line("Festivo", Tone.PLAIN), t.eventTitle)
        assertEquals("todo el día", t.eventDetail.text)
    }

    @Test fun statsKeepOnlyWhatIsKnown() {
        assertEquals("62 % · 4.812 pasos", homeText(full.copy(weather = null), words).stats.text)
        assertEquals("9° · 4.812 pasos", homeText(full.copy(battery = null), words).stats.text)
        // Steps missing with the permission granted: nothing to offer, so the slot just disappears.
        assertEquals("9° · 62 %", homeText(full.copy(steps = null), words).stats.text)
        val noPermission = homeText(full.copy(steps = null, permissions = Permissions(calendar = true, activity = false)), words)
        assertEquals("9° · 62 % · sin pasos", noPermission.stats.text)
        assertTrue(noPermission.asksPermission)
    }

    @Test fun nightAndDawnUseTheCoreSentence() {
        assertEquals("de noche", homeText(full.copy(now = now.withHour(22)), words).light.text)
        assertEquals("amanece en 1 h 28", homeText(full.copy(now = now.withHour(7).withMinute(0)), words).light.text)
    }

    // ---- the star under the horizon ----

    @Test fun theCalendarStarShowsTheNextEventLikeTheMockup() {
        val info = starInfo(star("Agenda", "com.google.android.calendar"), full, words)
        assertEquals("DÍA · 16:40", info.kicker)
        assertEquals("Agenda", info.name)
        assertEquals(Line("17:30 Revisión · en 50 min", Tone.ACCENT), info.datum)
    }

    @Test fun theCalendarStarIsHonestWithoutAgenda() {
        val agenda = star("Agenda", "com.google.android.calendar")
        assertEquals(Line("sin agenda", Tone.MUTED), liveDatum(agenda, empty, words))
        assertEquals(Line("nada pendiente", Tone.MUTED), liveDatum(agenda, full.copy(events = emptyList()), words))
    }

    @Test fun tailscaleAndRootShowTheirState() {
        val tailscale = star("Tailscale", "com.tailscale.ipn")
        assertEquals("TALLER · 16:40", starInfo(tailscale, full, words).kicker)
        assertEquals(Line("conectado · 100.84.12.7", Tone.ACCENT), liveDatum(tailscale, full, words))
        assertEquals(Line("sin túnel", Tone.MUTED), liveDatum(tailscale, empty, words))
        val root = star("Root", "dev.caio.rootctl")
        assertEquals(Line("root cerrado", Tone.ACCENT), liveDatum(root, full, words))
        assertEquals(Line("root abierto en la red", Tone.WARNING), liveDatum(root, full.copy(tech = TechState(rootLock = RootLock.OPEN)), words))
        assertEquals(Line("root no responde", Tone.MUTED), liveDatum(root, empty, words))
    }

    @Test fun weatherClockSettingsFitnessAndClaudeStars() {
        assertEquals(Line("9° · clear", Tone.ACCENT), liveDatum(star("Tiempo", "com.google.android.apps.weather"), full, words))
        assertEquals(Line("sin datos del tiempo", Tone.MUTED), liveDatum(star("Tiempo", "com.google.android.apps.weather"), empty, words))
        assertEquals(Line("queda 1 h 08 de luz", Tone.ACCENT), liveDatum(star("Alarma", "com.google.android.deskclock"), full, words))
        assertEquals(Line("sin datos de luz", Tone.MUTED), liveDatum(star("Alarma", "com.google.android.deskclock"), empty, words))
        assertEquals(Line("batería 62 %", Tone.ACCENT), liveDatum(star("Ajustes", "com.android.settings"), full, words))
        assertEquals(
            Line("batería 80 % · cargando", Tone.ACCENT),
            liveDatum(star("Ajustes", "com.android.settings"), full.copy(battery = Battery(80, true)), words),
        )
        assertEquals(Line("batería sin datos", Tone.MUTED), liveDatum(star("Ajustes", "com.android.settings"), empty, words))
        assertEquals(Line("4.812 pasos", Tone.ACCENT), liveDatum(star("Fit", "com.google.android.apps.fitness"), full, words))
        assertEquals(Line("sin pasos", Tone.MUTED), liveDatum(star("Fit", "com.google.android.apps.fitness"), empty, words))
        assertEquals(Line("launcher · hace 22 min", Tone.ACCENT), liveDatum(star("Claude", "com.anthropic.claude"), full, words))
        assertEquals(Line("sin sesión", Tone.MUTED), liveDatum(star("Claude", "com.anthropic.claude"), empty, words))
    }

    @Test fun anyOtherAppSaysHowOftenItWasOpened() {
        assertEquals(Line("sin abrir aún", Tone.MUTED), liveDatum(star("Play Store", "com.android.vending"), full, words))
        assertEquals(Line("abierta 1 vez", Tone.ACCENT), liveDatum(star("Play Store", "com.android.vending", 1), full, words))
        assertEquals(Line("abierta 9 veces", Tone.ACCENT), liveDatum(star("Play Store", "com.android.vending", 9), full, words))
    }

    @Test fun theSwitcherStarSaysWhatItDoes() {
        val switcher = buildSky(emptyList(), "Estilos").stars.single()
        val info = starInfo(switcher, full, words)
        assertEquals("SISTEMA · 16:40", info.kicker)
        assertEquals("Estilos", info.name)
        assertEquals(Line("cambiar de estilo", Tone.ACCENT), info.datum)
    }

    // ---- fitting ----

    @Test fun titlesAreCutAtAWordToFitTheLine() {
        assertEquals("Revisión", fitTitle("Revisión de sprint", 9))
        assertEquals("Revisión de", fitTitle("Revisión de sprint", 12))
        assertEquals("Revisión de sprint", fitTitle("Revisión de sprint", 18))
        assertEquals("Otorrin…", fitTitle("Otorrinolaringólogo", 8))
        assertEquals("", fitTitle("Revisión", 0))
    }

    @Test fun aVeryLongEventStillFitsTheDatumLine() {
        val long = full.copy(events = listOf(CalendarEvent("Otorrinolaringólogo con la abuela", now.plusHours(13), now.plusHours(14))))
        val datum = liveDatum(star("Agenda", "com.google.android.calendar"), long, words)
        assertTrue(datum.text, datum.text.length <= DATUM_MAX_CHARS)
        assertTrue(datum.text.startsWith("05:40 "))
    }

    @Test fun monoLinesShrinkToTheirWidthButNotBelowTheMinimum() {
        assertEquals(13f, fitMonoSize(chars = 23, base = 13f, maxWidth = 200f), 0.001f)
        assertEquals(200f / (30 * MONO_ADVANCE), fitMonoSize(chars = 30, base = 13f, maxWidth = 200f), 0.001f)
        assertEquals(MONO_MIN_SIZE, fitMonoSize(chars = 80, base = 13f, maxWidth = 200f), 0.001f)
        assertEquals(13f, fitMonoSize(chars = 0, base = 13f, maxWidth = 200f), 0.001f)
    }

    @Test fun theFontScaleIsRespectedWithinWhatTheRoundScreenHolds() {
        assertEquals(1f, effectiveFontScale(1f), 0.001f)
        assertEquals(1.1f, effectiveFontScale(1.1f), 0.001f)
        assertEquals(FONT_SCALE_MAX, effectiveFontScale(2f), 0.001f)
        assertEquals(FONT_SCALE_MIN, effectiveFontScale(0.5f), 0.001f)
    }

    @Test fun textRowsStayInsideTheRing() {
        assertEquals(272f, rowWidth(180f), 0.001f)                      // the widest row, at the centre
        assertTrue(rowWidth(120f) < rowWidth(180f))
        assertEquals(rowWidth(120f), rowWidth(240f), 0.001f)
        assertEquals(0f, rowWidth(20f), 0.001f)
    }
}
