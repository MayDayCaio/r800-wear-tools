package dev.caio.watchlauncher.style.atlas

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.SampleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class AtlasGeometryTest {
    private val g = AtlasGeometry

    @Test fun railStartsAt22DegreesAndLeavesAGapBetweenTabs() {
        val arcs = g.arcs
        assertEquals(AtlasTab.entries.size, arcs.size)
        assertEquals(22f, arcs.first().start, 0.001f)
        assertEquals(62f, arcs.first().end, 0.001f)
        assertEquals(66f, arcs[1].start, 0.001f)
        // 22 + (40 + 34 + 30 + 28 + 34) + 4 gaps of 4 degrees.
        assertEquals(204f, arcs.last().end, 0.001f)
    }

    private fun onRail(clockDegrees: Double, radius: Double = 168.0, size: Float = 360f): AtlasTab? {
        val rad = Math.toRadians(clockDegrees)
        val scale = size / 360.0
        return g.tabAt(((180 + radius * Math.sin(rad)) * scale).toFloat(), ((180 - radius * Math.cos(rad)) * scale).toFloat(), size)
    }

    @Test fun tapOnTheRailFindsItsTab() {
        assertEquals(AtlasTab.HOY, onRail(40.0))
        assertEquals(AtlasTab.AGENDA, onRail(80.0))
        assertEquals(AtlasTab.SALUD, onRail(115.0))
        assertEquals(AtlasTab.APPS, onRail(150.0))
        assertEquals(AtlasTab.CLAUDE, onRail(190.0))
    }

    @Test fun tapInAGapGoesToTheNearestTabSoNoDeadStrip() {
        assertEquals(AtlasTab.HOY, onRail(63.0))
        assertEquals(AtlasTab.AGENDA, onRail(65.0))
    }

    @Test fun tapOutsideTheRailIsNotATab() {
        assertNull(onRail(300.0))          // left side of the screen: no tabs there
        assertNull(onRail(10.0))           // before the first tab
        assertNull(onRail(80.0, radius = 100.0)) // inside the leaf
        assertNull(g.tabAt(180f, 180f, 360f))
    }

    @Test fun hitTestScalesWithTheScreen() {
        assertEquals(AtlasTab.SALUD, onRail(115.0, size = 192f))
        assertEquals(AtlasTab.SALUD, onRail(115.0, size = 454f))
        assertNull(g.tabAt(0f, 0f, 0f))
    }

    @Test fun hoyLeafHasTwoTouchZonesSplitAtTheHairline() {
        val split = g.LEAF_TOP + g.HOY_SPLIT * g.LEAF_HEIGHT
        assertEquals(HoyZone.DAY, g.hoyZoneAt(150f, 120f, 360f))
        assertEquals(HoyZone.DAY, g.hoyZoneAt(150f, split - 1f, 360f))
        assertEquals(HoyZone.STATS, g.hoyZoneAt(150f, split + 1f, 360f))
        // The stats zone runs to the bottom of the screen so it is tall enough for a finger.
        assertEquals(HoyZone.STATS, g.hoyZoneAt(150f, 330f, 360f))
        assertNull(g.hoyZoneAt(300f, 180f, 360f))
        assertEquals(HoyZone.STATS, g.hoyZoneAt(75f, 165f, 180f))
    }

    @Test fun starFieldIsDeterministicAndKeepsTheLeafClear() {
        val stars = g.starField()
        assertEquals(stars, g.starField())
        assertTrue("some stars survive", stars.size in 10..89)
        for (s in stars) {
            assertFalse("star under the leaf: $s", s.x > 30f && s.x < 270f && s.y > 56f && s.y < 304f)
            val dx = s.x - 180f
            val dy = s.y - 180f
            assertTrue("star off screen: $s", dx * dx + dy * dy <= 172f * 172f + 1f)
            assertTrue(s.alpha > 0f && s.alpha <= 0.5f)
        }
    }

    @Test fun railLabelShrinksOnlyWhenItDoesNotFit() {
        assertEquals(17f, fitTextSize(17f, measuredWidth = 60f, available = 80f), 0.001f)
        assertEquals(8.5f, fitTextSize(17f, measuredWidth = 160f, available = 80f), 0.001f)
        assertEquals(17f, fitTextSize(17f, measuredWidth = 0f, available = 80f), 0.001f)
    }
}

class AtlasNavTest {
    @Test fun bezelWalksTheTabsAndWrapsLikeTheMockup() {
        var nav = AtlasNav()
        assertEquals(AtlasTab.HOY, nav.tab)
        nav = nav.onDetent(+1, entryCount = 7)
        assertEquals(AtlasTab.AGENDA, nav.tab)
        nav = nav.onDetent(-1, 7).onDetent(-1, 7)
        assertEquals(AtlasTab.CLAUDE, nav.tab)
        nav = nav.onDetent(+1, 7)
        assertEquals(AtlasTab.HOY, nav.tab)
    }

    @Test fun insideAllAppsTheBezelMovesTheSelectionAndStopsAtTheEnd() {
        var nav = AtlasNav(AtlasTab.APPS).openAllApps(entryCount = 4)
        assertTrue(nav.allApps)
        assertEquals("starts on the first app, after the back row", 1, nav.selected)
        nav = nav.onDetent(+1, 4).onDetent(+1, 4).onDetent(+1, 4).onDetent(+1, 4)
        assertEquals(3, nav.selected)
        assertEquals(AtlasTab.APPS, nav.tab)
    }

    @Test fun turningBackPastTheTopLeavesAllApps() {
        var nav = AtlasNav(AtlasTab.APPS).openAllApps(4)
        nav = nav.onDetent(-1, 4)
        assertEquals(0, nav.selected)
        assertTrue(nav.allApps)
        nav = nav.onDetent(-1, 4)
        assertFalse(nav.allApps)
        assertEquals(AtlasTab.APPS, nav.tab)
        // And from there the bezel is back to switching tabs.
        assertEquals(AtlasTab.SALUD, nav.onDetent(-1, 4).tab)
    }

    @Test fun withoutAppsTheSelectionStartsOnTheBackRow() {
        assertEquals(0, AtlasNav(AtlasTab.APPS).openAllApps(entryCount = 2).selected)
    }

    @Test fun selectionSurvivesAShrinkingAppList() {
        val nav = AtlasNav(AtlasTab.APPS, allApps = true, selected = 20)
        assertEquals(4, nav.clamped(entryCount = 5).selected)
        assertEquals(nav.copy(selected = 3), nav.copy(selected = 3).clamped(5))
    }

    @Test fun swipeAndTabTapAlwaysLeaveAllApps() {
        val nav = AtlasNav(AtlasTab.APPS).openAllApps(9)
        assertEquals(AtlasNav(AtlasTab.CLAUDE), nav.onSwipe(+1))
        assertEquals(AtlasNav(AtlasTab.SALUD), nav.onSwipe(-1))
        assertEquals(AtlasNav(AtlasTab.HOY), nav.select(AtlasTab.HOY))
        assertEquals(AtlasNav(AtlasTab.HOY), AtlasNav(AtlasTab.CLAUDE).onSwipe(+1))
    }
}

class AtlasContentTest {
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now

    @Test fun dateLineIsTheLongSpanishDateCapitalised() {
        assertEquals("Viernes 11 de diciembre", dateLine(LocalDate.of(2026, 12, 11)))
    }

    @Test fun nextUpShowsTheNextEvent() {
        assertEquals(NextUp.Event("17:30", "Revisión de sprint", "en 50 min"), nextUp(full.events, now))
    }

    @Test fun nextUpSaysNowForAnOngoingEvent() {
        val ongoing = CalendarEvent("Standup", now.minusMinutes(10), now.plusMinutes(20))
        assertEquals(NextUp.Event("16:30", "Standup", "ahora"), nextUp(listOf(ongoing), now))
    }

    @Test fun nextUpHasHonestEmptyStates() {
        assertEquals(NextUp.NoCalendar, nextUp(null, now))
        assertEquals(NextUp.Free, nextUp(emptyList(), now))
        val allDay = CalendarEvent("Festivo", now.toLocalDate().atStartOfDay(now.zone), now.toLocalDate().plusDays(1).atStartOfDay(now.zone), allDay = true)
        assertEquals(NextUp.Free, nextUp(listOf(allDay), now))
    }

    @Test fun statsComeFromTheStateAndNothingElse() {
        val stats = hoyStats(full)
        assertEquals("62 %", stats.battery)
        assertEquals(62, stats.batteryLevel)
        assertEquals(BatteryTone.NORMAL, stats.batteryTone)
        assertEquals("4.812", stats.steps)
        assertEquals("9°", stats.temperature)
        assertFalse(stats.night)
    }

    @Test fun statsAreNullWhenTheSourceIsMissing() {
        val stats = hoyStats(empty)
        assertNull(stats.battery)
        assertNull(stats.batteryLevel)
        assertNull(stats.steps)
        assertNull(stats.temperature)
    }

    @Test fun batteryToneWarnsWhenLowUnlessCharging() {
        assertEquals(BatteryTone.LOW, hoyStats(empty.copy(battery = Battery(15, false))).batteryTone)
        assertEquals(BatteryTone.NORMAL, hoyStats(empty.copy(battery = Battery(16, false))).batteryTone)
        assertEquals(BatteryTone.CHARGING, hoyStats(empty.copy(battery = Battery(5, true))).batteryTone)
    }

    @Test fun agendaRowsMarkTheNextEventAndCarryLocation() {
        val rows = agendaRows(full.events, now)!!
        assertEquals(2, rows.size)
        assertEquals(AgendaRow("17:30", "Revisión de sprint", "en 50 min", next = true, magnitude = 1), rows[0])
        assertEquals(AgendaRow("20:30", "Cena con Lucía", "Casa Dani", next = false, magnitude = 2), rows[1])
    }

    @Test fun agendaRowsKeepAllDayEventsWithoutATime() {
        val allDay = CalendarEvent("Festivo", now.toLocalDate().atStartOfDay(now.zone), now.toLocalDate().plusDays(1).atStartOfDay(now.zone), allDay = true)
        val rows = agendaRows(listOf(allDay) + full.events!!, now)!!
        assertEquals(AgendaRow(null, "Festivo", null, next = false, magnitude = 0), rows[0])
        assertTrue(rows[1].next)
    }

    @Test fun agendaIsNullWithoutCalendarAndEmptyWhenFree() {
        assertNull(agendaRows(null, now))
        assertEquals(emptyList<AgendaRow>(), agendaRows(emptyList(), now))
    }

    @Test fun magnitudeGrowsWithDuration() {
        fun event(minutes: Long) = CalendarEvent("x", now, now.plusMinutes(minutes))
        assertEquals(1, magnitude(event(30)))
        assertEquals(2, magnitude(event(45)))
        assertEquals(2, magnitude(event(90)))
        assertEquals(3, magnitude(event(120)))
    }

    @Test fun stepsMetricUsesARulerScaleNotAnInventedGoal() {
        assertNull(stepsMetric(null))
        assertEquals(StepsMetric("4.812", 0.4812f, 10_000), stepsMetric(4812))
        assertEquals(StepsMetric("0", 0f, 10_000), stepsMetric(0))
        assertEquals(StepsMetric("10.000", 1f, 10_000), stepsMetric(10_000))
        val long = stepsMetric(12_500)!!
        assertEquals(20_000, long.scaleMax)
        assertEquals(0.625f, long.fraction, 0.0001f)
    }

    @Test fun lightMetricCoversDayDawnAndNight() {
        val daylight = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))
        assertNull(lightMetric(LocalTime.of(12, 0), null))
        assertEquals(LightMetric.Day("1 h 08", "17:48"), lightMetric(LocalTime.of(16, 40), daylight))
        assertEquals(LightMetric.BeforeSunrise("1 h 28", "08:28"), lightMetric(LocalTime.of(7, 0), daylight))
        assertEquals(LightMetric.Night("17:48"), lightMetric(LocalTime.of(21, 0), daylight))
    }

    @Test fun temperatureRangeNeedsBothEnds() {
        assertEquals("3° / 14°", temperatureRange(full.weather))
        assertNull(temperatureRange(full.weather!!.copy(minC = null)))
        assertNull(temperatureRange(null))
    }

    private fun apps(n: Int, launched: Map<Int, Int> = emptyMap()) = (1..n).map {
        AppInfo("App %02d".format(it), "pkg$it", "Main", launchCount = launched[it] ?: 0)
    }

    @Test fun frequentAppsAreTheMostLaunchedAndNeverMoreThanFour() {
        val list = apps(30, mapOf(7 to 5, 3 to 9, 20 to 1))
        assertEquals(listOf("App 03", "App 07", "App 20", "App 01"), frequentApps(list).map { it.label })
        assertTrue(hasUsage(list))
    }

    @Test fun withoutLaunchesTheFirstAppsAreShownAndNotCalledFrequent() {
        val list = apps(30)
        assertEquals(listOf("App 01", "App 02", "App 03", "App 04"), frequentApps(list).map { it.label })
        assertFalse(hasUsage(list))
        assertEquals(emptyList<AppInfo>(), frequentApps(emptyList()))
        assertEquals(2, frequentApps(apps(2)).size)
    }

    @Test fun allEntriesListEveryAppBetweenBackAndTheStyleSwitcher() {
        val list = apps(30)
        val entries = allEntries(list)
        assertEquals(32, entries.size)
        assertEquals(AllEntry.Back, entries.first())
        assertEquals(AllEntry.Switcher, entries.last())
        assertEquals(list, entries.filterIsInstance<AllEntry.App>().map { it.app })
        assertEquals("keys are unique", entries.size, entries.map { it.key }.toSet().size)
        assertEquals(listOf(AllEntry.Back, AllEntry.Switcher), allEntries(emptyList()))
    }

    @Test fun appInitialIsTheFirstLetterOrDigit() {
        assertEquals("T", appInitial("Tailscale"))
        assertEquals("Á", appInitial("ágora"))
        assertEquals("1", appInitial("  1Password"))
        assertEquals("M", appInitial("(Mapas)"))
        assertEquals("·", appInitial("***"))
    }

    @Test fun rootLineDistinguishesTheThreeStates() {
        assertEquals(TechTone.OK, techLines(full.tech).root)
        assertEquals("100.84.12.7", techLines(full.tech).tailscale)
        assertEquals("192.168.1.42", techLines(full.tech).wifi)
        val none = techLines(empty.tech)
        assertNull(none.tailscale)
        assertNull(none.wifi)
        assertEquals(TechTone.UNKNOWN, none.root)
        assertEquals(TechTone.WARNING, techLines(full.tech.copy(rootLock = dev.caio.watchlauncher.core.RootLock.OPEN)).root)
    }
}
