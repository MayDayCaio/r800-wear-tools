package dev.caio.watchlauncher.style.constelacion

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.LauncherState
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import dev.caio.watchlauncher.core.TechState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import kotlin.math.abs

class DayTest {
    private val words = testWords()
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now

    private fun star(label: String, pkg: String, count: Int = 0, activity: String = "Main"): Star =
        buildSky(listOf(AppInfo(label, pkg, activity, count)), "Estilos").stars.first()

    private fun rows(state: LauncherState, scale: Float = 1f): HomeRows = layoutHome(homeText(state, words), scale, width = fakeType)

    private fun event(title: String, startMinutes: Long, minutes: Long = 30) =
        CalendarEvent(title, now.plusMinutes(startMinutes), now.plusMinutes(startMinutes + minutes))

    // ---- ring ----

    @Test fun theRingHasNoonOnTop() {
        assertEquals(0f, noonTopAngle(LocalTime.NOON), 0.001f)
        assertEquals(180f, noonTopAngle(LocalTime.MIDNIGHT), 0.001f)
        assertEquals(90f, noonTopAngle(LocalTime.of(18, 0)), 0.001f)
        assertEquals(270f, noonTopAngle(LocalTime.of(6, 0)), 0.001f)
        assertEquals(70f, noonTopAngle(LocalTime.of(16, 40)), 0.001f)   // where the mockup draws the sun
    }

    @Test fun theDayArcIsSplitAtTheSunIntoLightGoneAndLightLeft() {
        val ring = dayRing(full)
        assertEquals(noonTopAngle(LocalTime.of(8, 28)), ring.sunriseAngle!!, 0.001f)
        assertEquals(140f, ring.daySweep!!, 0.001f)                     // 9 h 20 of light = 140 degrees
        assertEquals(70f, ring.nowAngle, 0.001f)
        assertEquals(true, ring.sunUp)
        // 8 h 12 gone, 1 h 08 left: the bright stub is 17 degrees, exactly what the lead says.
        assertEquals(123f, ring.elapsedSweep!!, 0.001f)
        assertEquals(17f, ring.daySweep!! - ring.elapsedSweep!!, 0.001f)
    }

    @Test fun atNightTheArcHasNoBrightPart() {
        val ring = dayRing(full.copy(now = now.withHour(22).withMinute(15)))
        assertEquals(false, ring.sunUp)
        assertNotNull(ring.daySweep)
        assertNull(ring.elapsedSweep)
    }

    @Test fun withoutDaylightThereIsNoArcButNowIsStillMarked() {
        val ring = dayRing(empty)
        assertNull(ring.sunriseAngle)
        assertNull(ring.daySweep)
        assertNull(ring.elapsedSweep)
        assertNull(ring.sunUp)
        assertEquals(70f, ring.nowAngle, 0.001f)
        assertTrue(ring.events.isEmpty())
    }

    @Test fun eventsAreStarsAtTheirHourAndTheNextOneIsMarked() {
        val ring = dayRing(full)
        assertEquals(2, ring.events.size)
        assertEquals(82.5f, ring.events[0].angle, 0.001f)               // 17:30
        assertTrue(ring.events[0].next)
        assertEquals(0f, ring.events[0].sweep, 0.001f)
        assertEquals(127.5f, ring.events[1].angle, 0.001f)              // 20:30
        assertFalse(ring.events[1].next)
        assertFalse(ring.events[1].tomorrow)
    }

    @Test fun anOngoingEventIsAnArcFromItsStartToItsEnd() {
        val ring = dayRing(full.copy(events = listOf(event("Daily", -10), event("Cena", 120))))
        assertTrue(ring.events[0].next)
        assertEquals(noonTopAngle(LocalTime.of(16, 30)), ring.events[0].angle, 0.001f)
        assertEquals(7.5f, ring.events[0].sweep, 0.001f)                // 30 min on a 24 h dial
        assertEquals(0f, ring.events[1].sweep, 0.001f)
    }

    @Test fun allDayEventsAreNotStarsAndTomorrowIsHollow() {
        val ring = dayRing(
            full.copy(
                events = listOf(
                    CalendarEvent("Festivo", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true),
                    CalendarEvent("Dentista", now.plusDays(1).withHour(9).withMinute(0), now.plusDays(1).withHour(10).withMinute(0)),
                ),
            ),
        )
        assertEquals(1, ring.events.size)
        assertTrue(ring.events[0].next)
        assertTrue(ring.events[0].tomorrow)
        val later = dayRing(full.copy(events = full.events!! + CalendarEvent("Dentista", now.plusDays(1).withHour(9), now.plusDays(1).withHour(10))))
        assertTrue(later.events.last().tomorrow)
        assertFalse(later.events.first().tomorrow)
    }

    @Test fun onlyTheNext24HoursAreOnTheDial() {
        // Tomorrow at 17:00 is past the turn of the dial: at its hour it would look like something in 20 minutes.
        val far = CalendarEvent("Pasado", now.plusHours(24).plusMinutes(20), now.plusHours(25))
        assertEquals(2, dayRing(full.copy(events = full.events!! + far)).events.size)
        val near = CalendarEvent("Mañana", now.plusHours(23), now.plusHours(24))
        assertEquals(3, dayRing(full.copy(events = full.events!! + near)).events.size)
    }

    @Test fun starsAreOnlyJoinedWhenTheLineStaysOffTheText() {
        // 17:30 and 20:30 are 45 degrees apart: the chord between them stays outside the text circle.
        val near = dayRing(full)
        assertFalse(near.events[0].linked)                              // nothing before the first one
        assertTrue(near.events[1].linked)
        // 17:30 and 23:30 are 90 degrees apart: that chord would run through the figures row.
        val apart = dayRing(full.copy(events = listOf(event("A", 50), event("B", 410))))
        assertFalse(apart.events[1].linked)
        // The limit keeps every drawn line clear of the text circle.
        val nearest = HomeLayout.EVENT_RADIUS * kotlin.math.cos(Math.toRadians(EVENT_LINK_MAX_DEGREES / 2.0)).toFloat()
        assertTrue(nearest > HomeLayout.TEXT_RADIUS + 4f)
    }

    @Test fun aLabelYieldsToTheSunAStarOrALine() {
        assertTrue(dayRing(full).showNoonLabel)
        assertTrue(dayRing(full).showMidnightLabel)
        // An event at noon.
        val noon = dayRing(full.copy(events = listOf(CalendarEvent("Comida", now.plusDays(1).withHour(12).withMinute(0), now.plusDays(1).withHour(13)))))
        assertFalse(noon.showNoonLabel)
        assertTrue(noon.showMidnightLabel)
        // The sun itself: at 00:00 it used to sit on the "00".
        assertFalse(dayRing(full.copy(now = now.withHour(0).withMinute(0))).showMidnightLabel)
        assertFalse(dayRing(full.copy(now = now.withHour(0).withMinute(40))).showMidnightLabel)
        assertTrue(dayRing(full.copy(now = now.withHour(1).withMinute(0), events = emptyList())).showMidnightLabel)
        assertFalse(dayRing(full.copy(now = now.withHour(12).withMinute(0))).showNoonLabel)
        // A line between 23:00 and 01:00 passes over the "00".
        val across = dayRing(
            full.copy(
                events = listOf(
                    CalendarEvent("A", now.withHour(23).withMinute(0), now.withHour(23).withMinute(30)),
                    CalendarEvent("B", now.plusDays(1).withHour(1).withMinute(0), now.plusDays(1).withHour(1).withMinute(30)),
                ),
            ),
        )
        assertTrue(across.events[1].linked)
        assertFalse(across.showMidnightLabel)
    }

    @Test fun aBusyDayIsCappedSoTheRingStaysReadable() {
        val many = (0 until 40).map { CalendarEvent("E$it", now.plusMinutes(20L * it + 5), now.plusMinutes(20L * it + 15)) }
        assertEquals(DAY_RING_MAX_EVENTS, dayRing(full.copy(events = many)).events.size)
    }

    // ---- home text ----

    @Test fun homeTextWithEverySource() {
        val t = homeText(full, words)
        assertEquals("VIE 11 DIC", t.kicker)
        assertEquals("16:40", t.time)
        assertEquals(Line("queda 1 h 08 de luz", Tone.ACCENT), t.light)
        assertEquals(Line("Revisión de sprint", Tone.PLAIN), t.eventTitle)
        assertEquals(listOf("17:30 · en 50 min", "17:30"), t.eventDetail)
        // The hour of the next thing is the second most important fact of the screen: not grey.
        assertEquals(Tone.PLAIN, t.detailTone)
        assertEquals("9°  62 %  4.812 pasos", t.stats.first().text)
        assertFalse(t.asksCalendar)
        assertFalse(t.asksSteps)
    }

    @Test fun homeTextWithNothingAnsweredIsHonestAndOffersThePermission() {
        val t = homeText(empty, words)
        assertEquals("16:40", t.time)
        // The missing arc is explained instead of leaving a hole under the clock.
        assertEquals(Line("sin datos de luz", Tone.MUTED), t.light)
        assertEquals(Line("agenda sin permiso", Tone.MUTED), t.eventTitle)
        assertEquals(listOf("toca para permitir"), t.eventDetail)
        assertEquals(Tone.ACCENT, t.detailTone)
        assertTrue(t.stats.isEmpty())
        assertTrue(t.asksCalendar)
        // The agenda block already asks for everything that is missing.
        assertFalse(t.asksSteps)
        assertFalse((t.light.text + t.eventTitle.text + t.eventDetail.joinToString()).any { it.isDigit() })
    }

    @Test fun withPermissionsButNoDataNothingIsAskedAndNothingIsInvented() {
        val t = homeText(empty.copy(permissions = Permissions(calendar = true, activity = true)), words)
        assertEquals(Line("sin calendario", Tone.MUTED), t.eventTitle)
        assertEquals(listOf("añade uno al reloj"), t.eventDetail)
        assertTrue(t.stats.isEmpty())
        assertFalse(t.asksCalendar)
        assertFalse(t.asksSteps)
    }

    @Test fun aFreeDaySaysSo() {
        val t = homeText(full.copy(events = emptyList()), words)
        assertEquals(Line("nada pendiente", Tone.SOFT), t.eventTitle)
        assertEquals(listOf("en las próximas 24 h"), t.eventDetail)
        assertEquals(Tone.MUTED, t.detailTone)
    }

    @Test fun anOngoingEventSaysUntilWhen() {
        val t = homeText(full.copy(events = listOf(event("Daily", -10))), words)
        assertEquals("Daily", t.eventTitle.text)
        assertEquals(listOf("ahora, hasta las 17:00", "hasta las 17:00"), t.eventDetail)
    }

    @Test fun anEventTomorrowSaysTomorrowAndItsHourNotACountdown() {
        val t = homeText(full.copy(events = listOf(CalendarEvent("Dentista", now.plusDays(1).withHour(9).withMinute(0), now.plusDays(1).withHour(10)))), words)
        assertEquals(listOf("mañana 09:00"), t.eventDetail)
    }

    @Test fun onlyAnAllDayEventIsShownAsAllDay() {
        val t = homeText(full.copy(events = listOf(CalendarEvent("Festivo", now.withHour(0).withMinute(0), now.plusDays(1).withHour(0).withMinute(0), allDay = true))), words)
        assertEquals(Line("Festivo", Tone.PLAIN), t.eventTitle)
        assertEquals(listOf("todo el día"), t.eventDetail)
    }

    @Test fun theLeadSaysHowMuchLightIsLeftOrWhenTheSunRises() {
        assertEquals("queda 1 h 08 de luz", lightLine(full, words).text)
        // Before sunrise the hour is today's and exact.
        assertEquals("amanece a las 08:28", lightLine(full.copy(now = now.withHour(1).withMinute(37)), words).text)
        assertEquals("amanece a las 08:28", lightLine(full.copy(now = now.withHour(7).withMinute(0)), words).text)
        // After sunset only today's sunrise is known: tomorrow's is said to the nearest five minutes.
        assertEquals("amanece hacia las 08:30", lightLine(full.copy(now = now.withHour(22).withMinute(15)), words).text)
        assertEquals("amanece hacia las 08:30", lightLine(full.copy(now = now.withHour(17).withMinute(48)), words).text)
        assertEquals(LocalTime.of(8, 30), roundToFiveMinutes(LocalTime.of(8, 28)))
        assertEquals(LocalTime.of(8, 25), roundToFiveMinutes(LocalTime.of(8, 27)))
        assertEquals(LocalTime.of(0, 0), roundToFiveMinutes(LocalTime.of(23, 58)))
    }

    // ---- day figures ----

    @Test fun theFiguresLoseTheStepsThenTheTemperatureAndNeverShrink() {
        val all = homeText(full, words).stats.map { it.text }
        assertEquals(listOf("9°  62 %  4.812 pasos", "9°  62 %  4.812", "9°  62 %", "batería 62 %"), all)
        // The row holds seventeen narrow characters: the unit goes, the steps of a good day stay.
        assertEquals("9°  62 %  4.812", rows(full).stats!!.text)
        assertEquals("9°  62 %  12.480", rows(full.copy(steps = 12480)).stats!!.text)
        assertEquals("−3°  62 %  12.480", rows(full.copy(steps = 12480, weather = full.weather!!.copy(temperatureC = -3.0))).stats!!.text)
        // Too long even without the unit: the steps go, the rest stays at full size.
        val cold = rows(full.copy(steps = 12480, battery = Battery(100, true), weather = full.weather!!.copy(temperatureC = -11.0)))
        assertEquals("−11°  100 %", cold.stats!!.text)
        assertEquals(HomeLayout.STATS_SIZE, cold.statsSize, 0.001f)
        assertEquals(HomeLayout.STATS_SIZE, rows(full).statsSize, 0.001f)
    }

    @Test fun theFiguresKeepOnlyWhatIsKnown() {
        fun first(state: LauncherState) = rows(state).stats?.text
        assertEquals("62 %  4.812 pasos", first(full.copy(weather = null)))
        assertEquals("9°  4.812 pasos", first(full.copy(battery = null)))
        assertEquals("4.812 pasos", first(full.copy(battery = null, weather = null)))
        // Steps missing with the permission granted: nothing to offer, so the slot just disappears.
        assertEquals("9°  62 %", first(full.copy(steps = null)))
        // A percentage alone says what it measures.
        assertEquals("batería 62 %", first(full.copy(weather = null, steps = null)))
        assertNull(first(empty.copy(permissions = Permissions(calendar = true, activity = true))))
    }

    @Test fun withoutTheStepsPermissionTheRowOffersItInsteadOfANumber() {
        val state = full.copy(steps = null, permissions = Permissions(calendar = true, activity = false))
        val t = homeText(state, words)
        assertTrue(t.asksSteps)
        assertFalse(t.asksCalendar)
        val row = rows(state).stats!!
        assertEquals("9°  62 %", row.figures)
        assertEquals("+ pasos", row.action)
        assertEquals("9°  62 %  + pasos", row.text)
        // When the row is full the temperature makes room for the offer.
        val wide = rows(state.copy(battery = Battery(100, true), weather = full.weather!!.copy(temperatureC = -11.0))).stats!!
        assertEquals("100 %  + pasos", wide.text)
    }

    // ---- ambient ----

    @Test fun inAmbientTheScreenTellsAbsoluteFactsAndNeverAsks() {
        val known = homeText(full.copy(ambient = true), words)
        assertEquals("16:40", known.time)
        // No countdown: a delayed tick would leave "en 50 min" stale on a screen nobody refreshes.
        assertEquals("luz hasta 17:48", known.light.text)
        assertEquals("Revisión de sprint", known.eventTitle.text)
        assertEquals(listOf("17:30"), known.eventDetail)
        assertTrue(known.stats.isEmpty())
        val ongoing = homeText(full.copy(ambient = true, events = listOf(event("Daily", -10))), words)
        assertEquals(listOf("hasta las 17:00"), ongoing.eventDetail)

        val unknown = homeText(empty.copy(ambient = true), words)
        assertEquals("", unknown.light.text)
        assertEquals("", unknown.eventTitle.text)
        assertTrue(unknown.eventDetail.isEmpty())
        assertTrue(unknown.stats.isEmpty())
        assertFalse(unknown.asksCalendar)
        assertFalse(unknown.asksSteps)
    }

    @Test fun inAmbientWithNoAgendaTheClockMovesToTheOpticalCentre() {
        val bare = rows(empty.copy(ambient = true))
        assertEquals(196f, bare.timeY, 0.001f)
        assertEquals(HomeLayout.KICKER_Y + HomeLayout.AMBIENT_DROP, bare.kickerY, 0.001f)
        assertTrue(bare.titleLines.isEmpty())
        assertFalse(bare.showLabels)
        val known = rows(full.copy(ambient = true))
        assertEquals(HomeLayout.TIME_Y, known.timeY, 0.001f)
        assertNull(known.ruleY)
    }

    @Test fun theAmbientPictureWalksAFewPixelsAMinuteAndNeverFar() {
        val shifts = (0 until 1440).map { burnInShift(it) }
        assertTrue(shifts.all { abs(it.first) <= 4 && abs(it.second) <= 4 })
        assertTrue(shifts.zipWithNext().all { (a, b) -> a != b })
        assertTrue(shifts.zipWithNext().all { (a, b) -> abs(a.first - b.first) <= 1 && abs(a.second - b.second) <= 2 })
        assertTrue("covers the square, not a line: ${shifts.toSet().size}", shifts.toSet().size >= 20)
        assertEquals(-4, shifts.minOf { it.first })
        assertEquals(4, shifts.maxOf { it.first })
        assertEquals(-4, shifts.minOf { it.second })
        assertEquals(4, shifts.maxOf { it.second })
        // The ambient ring is drawn smaller by more than the shift, so the sun never leaves the screen.
        val reach = HomeLayout.RING_RADIUS * HomeLayout.AMBIENT_RING_SCALE + 6.75f + 4f * 1.415f
        assertTrue(reach < HomeLayout.CENTER)
    }

    // ---- home layout ----

    @Test fun theBaseLayoutIsTheOneTheDesignGives() {
        val r = rows(full)
        assertEquals(72f, r.kickerY, 0.001f)
        // The date is as large as the narrow top of the circle lets it be.
        assertTrue(r.kickerSize in HomeLayout.KICKER_MIN_SIZE..HomeLayout.KICKER_SIZE)
        assertEquals(150f, r.timeY, 0.001f)
        assertEquals(80f, r.timeSize, 0.001f)
        assertEquals(181f, r.lightY, 0.2f)
        assertEquals(24f, r.lightSize, 0.001f)
        assertEquals(Face.LEAD, r.lightFace)
        assertEquals(198f, r.ruleY!!, 0.2f)
        assertEquals(listOf("Revisión de sprint"), r.titleLines)
        assertEquals(228f, r.titleY, 0.2f)
        assertEquals(26f, r.titleSize, 0.001f)
        assertEquals(Face.TITLE, r.titleFace)
        assertEquals("17:30 · en 50 min", r.detail)
        // 1.4 px lower than with the old faces: the new figures are taller and may not touch the title.
        assertEquals(252.4f, r.detailY, 0.2f)
        assertEquals(22.5f, r.detailSize, 0.001f)
        assertEquals(Face.DATA, r.detailFace)
        assertEquals(22.5f, r.statsSize, 0.001f)
        assertEquals(286f, r.statsY, 0.001f)
        assertTrue(r.showLabels)
    }

    @Test fun nothingThatInformsIsSetUnderTwelveSpButTheDate() {
        val long = full.copy(
            steps = 12480,
            events = listOf(event("Reunión trimestral de planificación con todo el equipo", 50)),
        )
        // 12 sp is 22.5 px on the watch. Only the date, on the narrow top of the circle, may be smaller.
        for (state in listOf(full, empty, long, full.copy(ambient = true), full.copy(events = emptyList()))) {
            for (scale in listOf(0.85f, 1f, 1.15f, 1.3f)) {
                val r = rows(state, scale)
                assertTrue(minOf(r.lightSize, r.titleSize, r.detailSize, r.statsSize) >= 22.5f)
                assertTrue(r.kickerSize >= 20f)
                assertTrue(HomeLayout.LABEL_SIZE >= 22.5f)
            }
        }
        // Nothing but the ambient clock is lighter than semibold: small text needs the weight.
        assertTrue(Face.entries.all { it.weight >= 600 || it == Face.CLOCK_AMBIENT })
        // The names beside the stars are the smallest letters of the style: bold.
        assertEquals(700, Face.STAR_NAME.weight)
        assertTrue(Face.entries.all { it.width in 75f..100f })
    }

    @Test fun everyRowStaysInsideTheTextCircle() {
        val states = listOf(
            full, empty, full.copy(events = emptyList()),
            full.copy(steps = 12480, battery = Battery(100, true)),
            full.copy(events = listOf(event("Daily", -10))),
            full.copy(events = listOf(event("Reunión trimestral de planificación con todo el equipo", 50))),
            full.copy(events = null),
            full.copy(steps = null, permissions = Permissions(calendar = true, activity = false)),
            full.copy(now = now.withHour(22).withMinute(15)),
        )
        for (state in states) {
            for (scale in listOf(1f, 1.1f, 1.3f)) {
                val t = homeText(state, words)
                val r = rows(state, scale)
                val where = "${t.eventTitle.text} at $scale"
                assertTrue("kicker of $where", fakeType(t.kicker, Face.KICKER, r.kickerSize) <= HomeLayout.chord(r.kickerY - 0.69f * r.kickerSize))
                assertTrue("lead of $where", fakeType(t.light.text, r.lightFace, r.lightSize) <= HomeLayout.chord(r.lightY + 0.21f * r.lightSize) + 0.5f)
                r.titleLines.forEachIndexed { i, line ->
                    assertTrue("title of $where", fakeType(line, r.titleFace, r.titleSize) <= HomeLayout.chord(r.titleY + i * r.titleSize + 0.1f * r.titleSize) + 0.5f)
                }
                assertTrue("detail of $where", fakeType(r.detail, r.detailFace, r.detailSize) <= HomeLayout.chord(r.detailY))
                r.stats?.let { assertTrue("figures of $where", fakeType(it.text, r.statsFace, r.statsSize) <= HomeLayout.chord(r.statsY)) }
                // And the rows do not run into each other: ascenders .73 em, figures .69 em, descenders .21 em.
                if (r.titleLines.isNotEmpty()) {
                    val lastTitle = r.titleY + (r.titleLines.size - 1) * r.titleSize
                    assertTrue("title under lead of $where", r.titleY - 0.73f * r.titleSize >= r.lightY + 0.21f * r.lightSize)
                    assertTrue("detail under title of $where", r.detailY - 0.73f * r.detailSize >= lastTitle + 0.21f * r.titleSize)
                    if (r.stats != null) assertTrue("figures under detail of $where", r.statsY - 0.69f * r.statsSize >= r.detailY + 0.21f * r.detailSize)
                }
            }
        }
    }

    @Test fun aLongTitleTakesTwoLinesAtFullSizeAndIsCutAtAWord() {
        val state = full.copy(events = listOf(event("Reunión trimestral de planificación con todo el equipo", 50)))
        val r = rows(state)
        // Two lines are set at 22.5, never smaller, and never both small and cut mid-word.
        assertEquals(HomeLayout.EVENT_SIZE_TWO_LINES, r.titleSize, 0.001f)
        assertEquals(2, r.titleLines.size)
        assertEquals("Reunión trimestral", r.titleLines[0])
        assertTrue(r.titleLines[1], r.titleLines[1].startsWith("de planificación"))
        assertTrue(r.titleLines[1].endsWith("…"))
        assertFalse(r.titleLines[1].contains("..."))
        // The rule gives its room to the second line; the figures stay where they are, at their size.
        assertNull(r.ruleY)
        assertTrue(r.titleY < HomeLayout.EVENT_Y)
        assertEquals(HomeLayout.STATS_Y, r.statsY, 0.001f)
        assertEquals(HomeLayout.DETAIL_SIZE, r.detailSize, 0.001f)
        // A title just over the line is set at 22.5, in the narrow cut, where it is; the rule stays.
        val nearly = rows(full.copy(events = listOf(event("Revisión médica del abuelo", 95))))
        assertEquals(listOf("Revisión médica del abuelo"), nearly.titleLines)
        assertEquals(Face.TITLE_NARROW, nearly.titleFace)
        assertEquals(HomeLayout.EVENT_SIZE_TWO_LINES, nearly.titleSize, 0.001f)
        assertEquals(228f, nearly.titleY, 0.2f)
        assertNotNull(nearly.ruleY)
        // A title of two lines that fits is shown whole.
        val medium = rows(full.copy(events = listOf(event("Revisión médica de la abuela Carmen", 95))))
        assertEquals(listOf("Revisión médica", "de la abuela Carmen"), medium.titleLines)   // balanced, not "… abuela / Carmen"
    }

    @Test fun aDetailTooLongForItsRowTakesTheNarrowCutAndThenLosesWords() {
        val state = full.copy(events = listOf(event("Reunión trimestral de planificación con todo el equipo", -10)))
        val r = rows(state)
        assertEquals(2, r.titleLines.size)
        assertEquals("ahora, hasta las 17:00", r.detail)
        // On the narrower row under two lines a detail a character longer still fits whole, in the narrow cut.
        val longer = layoutHome(homeText(state, words).copy(eventDetail = listOf("mañana, de 9:00 a 10:30", "mañana 9:00")), width = fakeType)
        assertEquals("mañana, de 9:00 a 10:30", longer.detail)
        assertEquals(Face.DATA_NARROW, longer.detailFace)
        val daily = rows(full.copy(events = listOf(event("Daily", -10))))
        assertEquals("ahora, hasta las 17:00", daily.detail)
        assertEquals(Face.DATA, daily.detailFace)
        // What fits in no cut at the base size gives way to the next candidate; nothing is set smaller.
        val wordy = layoutHome(homeText(state, words).copy(eventDetail = listOf("ahora mismo, hasta las 17:00 h", "hasta las 17:00")), width = fakeType)
        assertEquals("hasta las 17:00", wordy.detail)
        assertEquals(HomeLayout.DETAIL_SIZE, wordy.detailSize, 0.001f)
    }

    @Test fun theFontScaleGrowsTheTextAroundTheClockButNotTheClock() {
        val r = rows(full, 1.3f)
        assertEquals(80f, r.timeSize, 0.001f)
        assertEquals(150f, r.timeY, 0.001f)
        // The lead follows the scale as far as 1.2, the rows under it as far as 1.15.
        assertEquals(24f * 1.2f, r.lightSize, 0.01f)
        // The lead hangs from the clock by its ascenders: 13.5 px under the figures at any size.
        assertEquals(13.5f, r.lightY - 0.73f * r.lightSize - r.timeY, 0.01f)
        assertEquals(13.5f, rows(full).lightY - 0.73f * 24f - 150f, 0.01f)
        // The rule and the ring labels give their room to the text.
        assertNull(r.ruleY)
        assertFalse(r.showLabels)
        assertEquals(HomeLayout.DETAIL_SIZE * 1.15f, r.detailSize, 0.01f)
        // Content first: what a row says does not get shorter to be set bigger. The figures row is
        // the narrowest: it grows as far as its fifteen characters fit, and no further.
        assertEquals("17:30 · en 50 min", r.detail)
        assertEquals("9°  62 %  4.812", r.stats!!.text)
        assertTrue("figures ${r.statsSize}", r.statsSize > HomeLayout.STATS_SIZE && r.statsSize < HomeLayout.STATS_SIZE * 1.15f)
        assertTrue(fakeType(r.stats!!.text, r.statsFace, r.statsSize) <= HomeLayout.chord(HomeLayout.STATS_Y))
        // A pause stays between the detail and the figures, whatever grows.
        for (scale in listOf(1f, 1.15f, 1.3f)) {
            val grown = rows(full, scale)
            assertTrue("pause at $scale", grown.statsY - 0.69f * grown.statsSize - grown.detailY >= 13.9f)
        }
        assertEquals(HomeLayout.STATS_SIZE * 1.15f, rows(full.copy(steps = null), 1.3f).statsSize, 0.01f)
        // A scale under 1 is not followed: the base sizes are the floor.
        assertEquals(rows(full), rows(full, 0.85f))
    }

    @Test fun theFontScaleIsFollowedAsFarAsTheRoundScreenCan() {
        assertEquals(1f, effectiveFontScale(1f), 0.001f)
        assertEquals(1.1f, effectiveFontScale(1.1f), 0.001f)
        assertEquals(1.3f, effectiveFontScale(1.3f), 0.001f)
        assertEquals(FONT_SCALE_MAX, effectiveFontScale(2f), 0.001f)
        assertEquals(FONT_SCALE_MIN, effectiveFontScale(0.5f), 0.001f)
    }

    // ---- the star under the horizon ----

    @Test fun theCalendarStarShowsTheNextEvent() {
        val info = starInfo(star("Agenda", "com.google.android.calendar"), full, words)
        assertEquals("DÍA", info.group)
        assertEquals("16:40", info.clock)
        assertEquals("Agenda", info.name)
        // The title only when its first words fit whole.
        assertEquals(Line("17:30 · en 50 min", Tone.ACCENT), info.datum)
        val short = full.copy(events = listOf(event("Cine", 50)))
        assertEquals(Line("17:30 Cine · en 50 min", Tone.ACCENT), liveDatum(star("Agenda", "com.google.android.calendar"), short, words))
    }

    @Test fun theCalendarStarIsHonestWithoutAgenda() {
        val agenda = star("Agenda", "com.google.android.calendar")
        assertEquals(Line("sin permiso", Tone.MUTED), liveDatum(agenda, empty, words))
        assertEquals(Line("sin calendario", Tone.MUTED), liveDatum(agenda, empty.copy(permissions = Permissions(calendar = true)), words))
        assertEquals(Line("nada pendiente", Tone.MUTED), liveDatum(agenda, full.copy(events = emptyList()), words))
    }

    @Test fun tailscaleAndRootShowTheirStateWithoutRepeatingTheirName() {
        val tailscale = star("Tailscale", "com.tailscale.ipn")
        assertEquals("TALLER", starInfo(tailscale, full, words).group)
        // "conectado · 100.84.12.7" is one character too long for the row: the word is the glance.
        assertEquals(Line("conectado", Tone.ACCENT), liveDatum(tailscale, full, words))
        assertEquals(
            Line("conectado · 100.84.1.7", Tone.ACCENT),
            liveDatum(tailscale, full.copy(tech = TechState(tailscaleIp = "100.84.1.7")), words),
        )
        assertEquals(Line("desconectado", Tone.MUTED), liveDatum(tailscale, empty, words))
        val root = star("Root", "dev.caio.rootctl")
        assertEquals(Line("cerrado", Tone.ACCENT), liveDatum(root, full, words))
        assertEquals(Line("abierto en la red", Tone.WARNING), liveDatum(root, full.copy(tech = TechState(rootLock = RootLock.OPEN)), words))
        assertEquals(Line("no responde", Tone.MUTED), liveDatum(root, empty, words))
    }

    @Test fun theAlarmStarTellsTheNextAlarmAndNeverTheDaylight() {
        val alarm = star("Alarma", "com.google.android.deskclock", activity = "Alarm")
        assertEquals(Line("sin alarmas", Tone.MUTED), liveDatum(alarm, full, words))
        assertEquals(Line("sin alarmas", Tone.MUTED), liveDatum(alarm, empty, words))
        val tomorrow = now.plusDays(1).withHour(7).withMinute(0)
        assertEquals(Line("07:00 · en 14 h 20", Tone.ACCENT), liveDatum(alarm, full, words, tomorrow))
        // Further than a day away, the day matters more than the hours left.
        assertEquals(Line("lun 07:00", Tone.ACCENT), liveDatum(alarm, full, words, now.plusDays(3).withHour(7).withMinute(0)))
        // An alarm that already rang is no alarm.
        assertEquals(Line("sin alarmas", Tone.MUTED), liveDatum(alarm, full, words, now.minusMinutes(5)))
        assertFalse(liveDatum(alarm, full, words, tomorrow).text.contains("luz"))
        // The stopwatch has no alarm to tell: it says how much it is used, like any other app.
        val stopwatch = star("Cronómetro", "com.google.android.deskclock", count = 2, activity = "Stopwatch")
        assertEquals(Line("abierta 2 veces", Tone.ACCENT), liveDatum(stopwatch, full, words, tomorrow))
    }

    @Test fun weatherSettingsFitnessAndClaudeStars() {
        assertEquals(Line("9° · clear", Tone.ACCENT), liveDatum(star("Tiempo", "com.google.android.apps.weather"), full, words))
        assertEquals(Line("sin datos del tiempo", Tone.MUTED), liveDatum(star("Tiempo", "com.google.android.apps.weather"), empty, words))
        assertEquals(Line("batería 62 %", Tone.ACCENT), liveDatum(star("Ajustes", "com.android.settings"), full, words))
        assertEquals(
            Line("80 % · cargando", Tone.ACCENT),
            liveDatum(star("Ajustes", "com.android.settings"), full.copy(battery = Battery(80, true)), words),
        )
        assertEquals(Line("sin datos de batería", Tone.MUTED), liveDatum(star("Ajustes", "com.android.settings"), empty, words))
        assertEquals(Line("4.812 pasos", Tone.ACCENT), liveDatum(star("Fit", "com.google.android.apps.fitness"), full, words))
        assertEquals(Line("sin datos de pasos", Tone.MUTED), liveDatum(star("Fit", "com.google.android.apps.fitness"), empty, words))
        assertEquals(Line("launcher · hace 22 min", Tone.ACCENT), liveDatum(star("Claude", "com.anthropic.claude"), full, words))
        assertEquals(Line("sin sesión", Tone.MUTED), liveDatum(star("Claude", "com.anthropic.claude"), empty, words))
    }

    @Test fun anyOtherAppSaysHowOftenItWasOpened() {
        // Never opened is a fact, not a fault: it is not set in the grey of missing data.
        assertEquals(Line("sin estrenar", Tone.SOFT), liveDatum(star("Play Store", "com.android.vending"), full, words))
        assertEquals(Line("abierta 1 vez", Tone.ACCENT), liveDatum(star("Play Store", "com.android.vending", 1), full, words))
        assertEquals(Line("abierta 9 veces", Tone.ACCENT), liveDatum(star("Play Store", "com.android.vending", 9), full, words))
    }

    @Test fun theSwitcherStarSaysWhichStyleIsOnAndIsNotAmber() {
        val switcher = buildSky(emptyList(), "Estilos").stars.single()
        val info = starInfo(switcher, full, words)
        assertEquals("SISTEMA", info.group)
        assertEquals("Estilos", info.name)
        assertEquals(Line("Constelación · cambiar", Tone.SOFT), info.datum)
    }

    @Test fun everyDatumFitsItsRow() {
        val busy = full.copy(
            battery = Battery(100, true),
            tech = TechState("192.168.100.142", "100.100.100.100", RootLock.OPEN),
            events = listOf(event("Otorrinolaringólogo con la abuela", 13 * 60)),
            weather = full.weather!!.copy(temperatureC = -11.0),
        )
        val apps = ScreenshotData.THIRTY_APPS
        val sky = buildSky(apps, "Estilos")
        for (state in listOf(full, empty, busy)) {
            for (s in sky.stars) {
                val datum = liveDatum(s, state, words, now.plusHours(23).plusMinutes(59))
                assertTrue("${s.label}: ${datum.text}", datum.text.length <= DATUM_MAX_CHARS)
                assertTrue(datum.text.isNotEmpty())
            }
        }
    }

    // ---- fitting ----

    @Test fun titlesAreCutAtAWordToFitTheLine() {
        assertEquals("Revisión", fitTitle("Revisión de sprint", 9))
        assertEquals("Revisión de", fitTitle("Revisión de sprint", 12))
        assertEquals("Revisión de sprint", fitTitle("Revisión de sprint", 18))
        assertEquals("Otorrin…", fitTitle("Otorrinolaringólogo", 8))
        assertEquals("", fitTitle("Revisión", 0))
    }

    @Test fun aLineIsCutAtAWordWithARealEllipsis() {
        val chars: (String) -> Float = { it.length.toFloat() }
        assertEquals("Agenda", cutToWidth("Agenda", 10f, chars))
        assertEquals("Administrador de…", cutToWidth("Administrador de dispositivos de Samsung", 20f, chars))
        assertEquals("Administrador…", cutToWidth("Administrador de dispositivos", 15f, chars))
        // Only a word longer than the line is cut inside.
        assertEquals("Supercalif…", cutToWidth("Supercalifragilisticoespialidoso", 11f, chars))
        assertEquals("Lunes…", cutToWidth("Lunes, martes y miércoles", 7f, chars))
        assertEquals("", cutToWidth("  ", 10f, chars))
    }

    @Test fun twoLinesBreakAtWordsAndLeaveNoShortWordHanging() {
        val chars: (String) -> Float = { it.length.toFloat() }
        assertEquals(listOf("Cena"), wrapTwo("Cena", 10f, 10f, chars))
        assertEquals(listOf("Cena", "con Lucía"), wrapTwo("Cena con Lucía", 10f, 10f, chars))
        assertEquals(listOf("Comida", "de la empresa"), wrapTwo("Comida de la empresa", 13f, 13f, chars))
        // "de" would fit on the first line, and would dangle there.
        assertEquals(listOf("Reunión", "de equipo"), wrapTwo("Reunión de equipo", 10f, 10f, chars))
        assertEquals(listOf("Reunión trimestral", "de planificación…"), wrapTwo("Reunión trimestral de planificación con todos", 21f, 18f, chars))
        assertEquals(listOf("Supercalif…"), wrapTwo("Supercalifragilisticoespialidoso", 11f, 11f, chars))
        assertEquals(emptyList<String>(), wrapTwo(" ", 10f, 10f, chars))
    }

    @Test fun aLineGrowsWithTheFontScaleOnlyAsFarAsItFits() {
        val tenWide: (Float) -> Float = { size -> 10 * size }   // a line that is ten times its size wide
        assertEquals(22f, fitSize(base = 22f, floor = 17f) { tenWide(it) <= 220f }, 0.001f)
        // Down in steps of half a unit to the largest size that fits.
        assertEquals(20.5f, fitSize(base = 22f, floor = 17f) { tenWide(it) <= 205f }, 0.001f)
        // Never under the floor, even when the line does not fit there: what it says is chosen to fit.
        assertEquals(17f, fitSize(base = 22f, floor = 17f) { false }, 0.001f)
        assertEquals(17f, fitSize(base = 17f, floor = 17f) { false }, 0.001f)
        // A base under the floor is raised to it.
        assertEquals(17f, fitSize(base = 15f, floor = 17f) { true }, 0.001f)
    }

    @Test fun aLongAppNameIsSetSmallerOrCutButNeverBoth() {
        assertEquals(FittedName("Agenda", NAME_SIZE), fitName("Agenda", 240f, width = fakeName))
        assertEquals(FittedName("Buscar mi móvil", NAME_SIZE), fitName("Buscar mi móvil", 240f, width = fakeName))
        // 23 characters need 27.5 px to fit 240: still above the floor, so the name stays whole.
        val whole = fitName("Grabadora de voz Google", 240f, width = fakeName)
        assertEquals("Grabadora de voz Google", whole.text)
        assertTrue(whole.size < NAME_SIZE && whole.size >= NAME_MIN_SIZE)
        // Too long for the floor: cut at a word, at full size.
        assertEquals(
            FittedName("Administrador de…", NAME_SIZE),
            fitName("Administrador de dispositivos de Samsung Galaxy Wearable", 240f, width = fakeName),
        )
        val oneWord = fitName("Supercalifragilisticoespialidosamente", 240f, width = fakeName)
        assertEquals(NAME_SIZE, oneWord.size, 0.001f)
        assertTrue(oneWord.text.endsWith("…") && fakeName(oneWord.text, NAME_SIZE) <= 240f)
    }

    @Test fun theTextCircleIsWidestAtTheCentre() {
        assertEquals(264f, HomeLayout.chord(180f), 0.001f)
        assertTrue(HomeLayout.chord(120f) < HomeLayout.chord(180f))
        assertEquals(HomeLayout.chord(120f), HomeLayout.chord(240f), 0.001f)
        assertEquals(0f, HomeLayout.chord(20f), 0.001f)
        // Seventeen characters of the figures row at its baseline.
        assertEquals(17, (HomeLayout.chord(HomeLayout.STATS_Y) / 9f).toInt())
    }

    @Test fun aBoxKnowsWhichSegmentsCrossIt() {
        val box = TextBox(100f, 100f, 200f, 120f)
        assertTrue(box.crosses(50f, 110f, 250f, 110f))       // straight through
        assertTrue(box.crosses(150f, 50f, 150f, 105f))       // ends inside
        assertFalse(box.crosses(50f, 50f, 250f, 60f))        // passes above
        assertFalse(box.crosses(210f, 0f, 210f, 300f))       // passes beside
        assertTrue(box.crosses(210f, 0f, 210f, 300f, pad = 12f))
        assertFalse(box.crosses(90f, 130f, 110f, 125f))      // near a corner, outside
        assertTrue(box.overlaps(TextBox(190f, 110f, 260f, 130f)))
        assertFalse(box.overlaps(TextBox(205f, 110f, 260f, 130f)))
        assertTrue(box.overlaps(TextBox(205f, 110f, 260f, 130f), padX = 7f))
    }
}
