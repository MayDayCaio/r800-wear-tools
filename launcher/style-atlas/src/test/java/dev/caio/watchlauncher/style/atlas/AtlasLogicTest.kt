package dev.caio.watchlauncher.style.atlas

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Battery
import dev.caio.watchlauncher.core.CalendarEvent
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.RootLock
import dev.caio.watchlauncher.core.SampleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.hypot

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

    @Test fun railStaysInsideTheGlassWhereTheBezelLipDoesNotShadeIt() {
        assertTrue(g.RAIL_OUTER_RADIUS <= g.DESIGN / 2f - 4f)
    }

    @Test fun everyCornerOfTheLeafIsWellInsideTheGlassAndClearOfAnActiveTab() {
        val r = g.LEAF_CORNER
        val activeInner = g.RAIL_OUTER_RADIUS - g.ACTIVE_WIDTH
        for (right in listOf(false, true)) for (bottom in listOf(false, true)) {
            // The corner's arc is farthest from the centre along the line through its own centre.
            val cx = if (right) g.LEAF_LEFT + g.LEAF_WIDTH - r else g.LEAF_LEFT + r
            val cy = if (bottom) g.LEAF_TOP + g.LEAF_HEIGHT - r else g.LEAF_TOP + r
            val reach = hypot(cx - 180f, cy - 180f) + r
            assertTrue("corner at $reach px from the centre", reach <= 180f - 10f)
            if (right) assertTrue("corner under the rail: $reach", reach <= activeInner - 5f)
        }
    }

    @Test fun lowerTabsAreLabelledTheOtherWayRoundSoNoneReadsUpsideDown() {
        assertEquals(
            listOf(false, false, false, true, true),
            AtlasTab.entries.map { g.labelFlipped(it) },
        )
    }

    private fun onRail(clockDegrees: Double, radius: Double = 168.0, size: Float = 360f): AtlasTab? {
        val rad = Math.toRadians(clockDegrees)
        val scale = size / 360.0
        return g.tabAt(((180 + radius * Math.sin(rad)) * scale).toFloat(), ((180 - radius * Math.cos(rad)) * scale).toFloat(), size)
    }

    @Test fun tapOnTheRailFindsItsTab() {
        assertEquals(AtlasTab.HOY, onRail(40.0))
        assertEquals(AtlasTab.AGENDA, onRail(80.0))
        assertEquals(AtlasTab.DIA, onRail(115.0))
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
        assertNull(onRail(80.0, radius = 60.0))  // inside the leaf
        assertNull(onRail(40.0, radius = 110.0)) // HOY's angle, but still on the leaf's corner
        assertNull(g.tabAt(180f, 180f, 360f))
    }

    @Test fun aTabsTargetRunsFromTheLeafToTheRim() {
        val edge = g.LEAF_LEFT + g.LEAF_WIDTH
        // Right of the leaf at mid height: over the 64 px touch floor.
        assertTrue(360f - edge >= 64f)
        assertEquals(AtlasTab.AGENDA, g.tabAt(edge + 2f, 180f, 360f))
        assertEquals(AtlasTab.AGENDA, g.tabAt(359f, 180f, 360f))
        assertNull(g.tabAt(edge - 1f, 180f, 360f))
        // Under the leaf: CLAUDE takes everything down to the rim.
        val foot = g.LEAF_TOP + g.LEAF_HEIGHT
        assertTrue(360f - foot >= 64f)
        assertEquals(AtlasTab.CLAUDE, g.tabAt(170f, foot + 2f, 360f))
        assertEquals(AtlasTab.CLAUDE, g.tabAt(170f, 358f, 360f))
    }

    @Test fun hitTestScalesWithTheScreen() {
        assertEquals(AtlasTab.DIA, onRail(115.0, size = 192f))
        assertEquals(AtlasTab.DIA, onRail(115.0, size = 454f))
        assertNull(g.tabAt(0f, 0f, 0f))
    }

    @Test fun hoyLeafHasTwoTouchZonesSplitAtTheHairline() {
        val split = g.LEAF_TOP + g.HOY_SPLIT * g.LEAF_HEIGHT
        assertEquals(HoyZone.DAY, g.hoyZoneAt(150f, 120f, 360f))
        assertEquals(HoyZone.DAY, g.hoyZoneAt(150f, split - 1f, 360f))
        assertEquals(HoyZone.STATS, g.hoyZoneAt(150f, split + 1f, 360f))
        // The stats zone runs to the bottom of the screen so it is tall enough for a finger.
        assertEquals(HoyZone.STATS, g.hoyZoneAt(150f, 330f, 360f))
        assertTrue(360f - split >= 64f)
        assertNull(g.hoyZoneAt(300f, 180f, 360f))
        assertEquals(HoyZone.STATS, g.hoyZoneAt(75f, 165f, 180f))
    }

    @Test fun insideLeafFollowsTheLeafAtAnyScreenSize() {
        assertTrue(g.insideLeaf(160f, 180f, 360f))
        assertFalse(g.insideLeaf(20f, 180f, 360f))
        assertFalse(g.insideLeaf(160f, 60f, 360f))
        assertTrue(g.insideLeaf(80f, 90f, 180f))
        assertFalse(g.insideLeaf(1f, 1f, 0f))
    }

    @Test fun leafCornersAreRoundSoATapOnTheTabsInnerEdgeSelectsTheTab() {
        val right = g.LEAF_LEFT + g.LEAF_WIDTH
        val bottom = g.LEAF_TOP + g.LEAF_HEIGHT
        // The square corners of the leaf's box are not leaf...
        assertFalse(g.insideLeaf(right - 1f, g.LEAF_TOP + 1f, 360f))
        assertFalse(g.insideLeaf(right - 1f, bottom - 1f, 360f))
        assertFalse(g.insideLeaf(g.LEAF_LEFT + 1f, g.LEAF_TOP + 1f, 360f))
        assertFalse(g.insideLeaf(g.LEAF_LEFT + 1f, bottom - 1f, 360f))
        // ...the rounded corner itself and the straight sides are.
        assertTrue(g.insideLeaf(right - 10f, g.LEAF_TOP + 10f, 360f))
        assertTrue(g.insideLeaf(right - 1f, 180f, 360f))
        assertTrue(g.insideLeaf(160f, g.LEAF_TOP + 1f, 360f))
        // The box's top right corner lies under the inner edge of the active "Hoy" band: the tab wins there.
        val dx = right - 1f - 180f
        val dy = g.LEAF_TOP + 1f - 180f
        assertTrue(kotlin.math.sqrt(dx * dx + dy * dy) > g.RAIL_OUTER_RADIUS - g.ACTIVE_WIDTH)
        assertEquals(AtlasTab.HOY, g.tabAt(right - 1f, g.LEAF_TOP + 1f, 360f))
        assertEquals(AtlasTab.HOY, g.tabAt((right - 1f) / 2f, (g.LEAF_TOP + 1f) / 2f, 180f))
    }

    @Test fun starFieldIsDeterministicAndKeepsTheLeafClear() {
        val stars = g.starField()
        assertEquals(stars, g.starField())
        assertTrue("some stars survive: ${stars.size}", stars.size in 10..89)
        for (s in stars) {
            assertFalse("star under the leaf: $s", g.starHidden(s.x, s.y))
            assertFalse(
                "star crowding the leaf: $s",
                s.x > g.LEAF_LEFT - 6f && s.x < g.LEAF_LEFT + g.LEAF_WIDTH + 6f && s.y > g.LEAF_TOP - 6f && s.y < g.LEAF_TOP + g.LEAF_HEIGHT + 6f,
            )
            val dx = s.x - 180f
            val dy = s.y - 180f
            assertTrue("star off screen: $s", dx * dx + dy * dy <= 172f * 172f + 1f)
            // None shows through a tab: on the right half they keep inside the rail.
            if (dx > 20f) assertTrue("star under the rail: $s", hypot(dx, dy) < g.RAIL_OUTER_RADIUS - g.ACTIVE_WIDTH)
            assertTrue(s.alpha > 0f && s.alpha <= 0.5f)
        }
    }

    @Test fun textShrinksOnlyWhenItDoesNotFitAndNeverUnderItsFloor() {
        assertEquals(17f, fitTextSize(17f, measuredWidth = 60f, available = 80f), 0.001f)
        assertEquals(8.5f, fitTextSize(17f, measuredWidth = 160f, available = 80f), 0.001f)
        assertEquals(17f, fitTextSize(17f, measuredWidth = 0f, available = 80f), 0.001f)
        assertEquals(22f, fitTextSize(26f, measuredWidth = 400f, available = 200f, floor = 22f), 0.001f)
        assertEquals(24f, fitTextSize(26f, measuredWidth = 260f, available = 240f, floor = 22f), 0.001f)
        // A floor above the wanted size cannot make the text larger than wanted.
        assertEquals(20f, fitTextSize(20f, measuredWidth = 400f, available = 200f, floor = 22f), 0.001f)
    }

    @Test fun aRowThatDoesNotFitDropsItsLastItemsRatherThanShrinkTooFar() {
        assertEquals(3, fitCount(listOf(70f, 80f, 50f), spacing = 10f, room = 220f, minScale = 0.9f))
        // 244 wide: squeezed to 0.9 it is 219.6, which fits 220.
        assertEquals(3, fitCount(listOf(80f, 90f, 54f), 10f, 220f, 0.9f))
        assertEquals(2, fitCount(listOf(90f, 100f, 60f), 10f, 220f, 0.9f))
        assertEquals(1, fitCount(listOf(300f, 100f), 10f, 220f, 0.9f))
        assertEquals(0, fitCount(emptyList(), 10f, 220f, 0.9f))
    }

    @Test fun railIsDimmedAtNight() {
        assertEquals(1f, railDim(LocalTime.of(16, 40)), 0f)
        assertEquals(1f, railDim(LocalTime.of(7, 0)), 0f)
        assertEquals(1f, railDim(LocalTime.of(21, 59)), 0f)
        assertEquals(0.6f, railDim(LocalTime.of(22, 0)), 0f)
        assertEquals(0.6f, railDim(LocalTime.of(23, 48)), 0f)
        assertEquals(0.6f, railDim(LocalTime.of(6, 59)), 0f)
    }

    @Test fun clockGivesWayAsTheSystemFontGrows() {
        assertEquals(64f, clockSize(1f), 0.001f)
        assertEquals(64f, clockSize(0.85f), 0.001f)
        assertEquals(58f, clockSize(1.15f), 0.001f)
        assertEquals(52f, clockSize(1.3f), 0.001f)
        assertEquals(52f, clockSize(2f), 0.001f)
    }

    @Test fun wheelShowsTheSelectionAndOneNeighbourEachWay() {
        assertEquals(0f, AppWheel.offset(0f), 0f)
        assertEquals(1f, AppWheel.scale(0f), 0f)
        assertEquals(1f, AppWheel.alpha(0f), 0f)
        assertEquals(-AppWheel.offset(1f), AppWheel.offset(-1f), 0f)
        assertEquals(0.85f, AppWheel.scale(1f), 0.001f)
        assertEquals(0.7f, AppWheel.alpha(-1f), 0.001f)
        // Two rows away a row would be cut by the round glass: it is gone before that.
        assertEquals(0f, AppWheel.alpha(2f), 0.001f)
        assertEquals(0f, AppWheel.alpha(-3.5f), 0.001f)
        // Neighbours do not overlap the selected row.
        val gap = AppWheel.offset(1f) - AppWheel.ROW_HEIGHT * (1f + AppWheel.scale(1f)) / 2f
        assertTrue("rows overlap by ${-gap}", gap >= 0f)
        // A neighbour's far edge is inside the glass.
        assertTrue(180f - AppWheel.offset(1f) - AppWheel.ROW_HEIGHT * AppWheel.scale(1f) / 2f > 20f)
    }
}

class AtlasNavTest {
    private val pagesOfDia = AtlasTab.DIA.pages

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

    @Test fun aTabWithTwoPagesTakesTwoClicksEachWay() {
        assertEquals(2, pagesOfDia)
        var nav = AtlasNav(AtlasTab.AGENDA).onDetent(+1, 7)
        assertEquals(AtlasNav(AtlasTab.DIA, page = 0), nav)
        nav = nav.onDetent(+1, 7)
        assertEquals(AtlasNav(AtlasTab.DIA, page = 1), nav)
        nav = nav.onDetent(+1, 7)
        assertEquals(AtlasNav(AtlasTab.APPS), nav)
        // Backwards the tab is entered on its last page, so the way back retraces the way in.
        nav = nav.onDetent(-1, 7)
        assertEquals(AtlasNav(AtlasTab.DIA, page = 1), nav)
        nav = nav.onDetent(-1, 7)
        assertEquals(AtlasNav(AtlasTab.DIA, page = 0), nav)
        assertEquals(AtlasNav(AtlasTab.AGENDA), nav.onDetent(-1, 7))
    }

    @Test fun tappingTheOpenTabTurnsItsPageAndTappingAnotherJumpsToItsFirst() {
        val dia = AtlasNav().select(AtlasTab.DIA)
        assertEquals(AtlasNav(AtlasTab.DIA, page = 0), dia)
        assertEquals(AtlasNav(AtlasTab.DIA, page = 1), dia.select(AtlasTab.DIA))
        assertEquals(dia, dia.select(AtlasTab.DIA).select(AtlasTab.DIA))
        assertEquals(AtlasNav(AtlasTab.HOY), dia.select(AtlasTab.DIA).select(AtlasTab.HOY))
        // A tab with one page stays where it is.
        assertEquals(AtlasNav(AtlasTab.AGENDA), AtlasNav(AtlasTab.AGENDA).select(AtlasTab.AGENDA))
    }

    @Test fun insideAllAppsTheBezelMovesTheSelectionAndStopsAtTheEnd() {
        var nav = AtlasNav(AtlasTab.APPS).openAllApps()
        assertTrue(nav.allApps)
        assertEquals("starts on the first app", 0, nav.selected)
        nav = nav.onDetent(+1, 4).onDetent(+1, 4).onDetent(+1, 4).onDetent(+1, 4)
        assertEquals(3, nav.selected)
        assertEquals(AtlasTab.APPS, nav.tab)
    }

    @Test fun turningBackPastTheTopLeavesAllApps() {
        var nav = AtlasNav(AtlasTab.APPS).openAllApps().onDetent(+1, 4)
        nav = nav.onDetent(-1, 4)
        assertEquals(0, nav.selected)
        assertTrue(nav.allApps)
        nav = nav.onDetent(-1, 4)
        assertFalse(nav.allApps)
        assertEquals(AtlasTab.APPS, nav.tab)
        // And from there the bezel is back to switching tabs.
        assertEquals(AtlasTab.DIA, nav.onDetent(-1, 4).tab)
    }

    @Test fun selectionSurvivesAShrinkingAppList() {
        val nav = AtlasNav(AtlasTab.APPS, allApps = true, selected = 20)
        assertEquals(4, nav.clamped(entryCount = 5).selected)
        assertEquals(nav.copy(selected = 3), nav.copy(selected = 3).clamped(5))
    }

    @Test fun aDragSelectsAnyRowOfTheFullListAndOnlyThere() {
        val nav = AtlasNav(AtlasTab.APPS).openAllApps()
        assertEquals(7, nav.selecting(7, entryCount = 31).selected)
        assertEquals(30, nav.selecting(99, 31).selected)
        assertEquals(0, nav.selecting(-3, 31).selected)
        assertEquals(AtlasNav(AtlasTab.HOY), AtlasNav(AtlasTab.HOY).selecting(4, 31))
    }

    @Test fun overTheFullListASwipeBackClosesItAndASwipeForwardDoesNothing() {
        val nav = AtlasNav(AtlasTab.APPS).openAllApps().onDetent(+1, 9)
        assertEquals(AtlasNav(AtlasTab.APPS), nav.onSwipe(-1))
        assertEquals(nav, nav.onSwipe(+1))
        assertEquals(AtlasNav(AtlasTab.HOY), nav.select(AtlasTab.HOY))
    }

    @Test fun swipeWalksLeavesLikeTheBezel() {
        assertEquals(AtlasNav(AtlasTab.HOY), AtlasNav(AtlasTab.CLAUDE).onSwipe(+1))
        assertEquals(AtlasNav(AtlasTab.DIA, page = 1), AtlasNav(AtlasTab.DIA).onSwipe(+1))
        assertEquals(AtlasNav(AtlasTab.DIA, page = 1), AtlasNav(AtlasTab.APPS).onSwipe(-1))
    }

    @Test fun viewIgnoresTheSelectionSoMovingItIsNotATurn() {
        val nav = AtlasNav(AtlasTab.APPS).openAllApps()
        assertEquals(nav.view, nav.onDetent(+1, 9).view)
        assertNotEquals(nav.view, nav.closeAllApps().view)
        assertNotEquals(AtlasNav(AtlasTab.DIA).view, AtlasNav(AtlasTab.DIA, page = 1).view)
    }

    @Test fun duringATurnTheTwoTabsTradeWeight() {
        val from = AtlasView(AtlasTab.HOY)
        val to = AtlasView(AtlasTab.AGENDA)
        assertEquals(1f, tabWeight(AtlasTab.HOY, from, to, 0f), 0f)
        assertEquals(0f, tabWeight(AtlasTab.AGENDA, from, to, 0f), 0f)
        assertEquals(0.5f, tabWeight(AtlasTab.HOY, from, to, 0.5f), 0f)
        assertEquals(0.5f, tabWeight(AtlasTab.AGENDA, from, to, 0.5f), 0f)
        assertEquals(0f, tabWeight(AtlasTab.HOY, from, to, 1f), 0f)
        assertEquals(1f, tabWeight(AtlasTab.AGENDA, from, to, 1f), 0f)
        assertEquals(0f, tabWeight(AtlasTab.CLAUDE, from, to, 0.5f), 0f)
        // Turning a page inside a tab leaves the tab active throughout.
        assertEquals(1f, tabWeight(AtlasTab.DIA, AtlasView(AtlasTab.DIA), AtlasView(AtlasTab.DIA, 1), 0.3f), 0f)
    }

    @Test fun aTurnFadesTheOldLeafOutBeforeTheNewOneIsHalfThere() {
        assertEquals(1f, turnOutAlpha(0f), 0f)
        assertEquals(0f, turnInAlpha(0f), 0f)
        assertEquals(0f, turnOutAlpha(1f), 0f)
        assertEquals(1f, turnInAlpha(1f), 0f)
        for (i in 0..20) {
            val p = i / 20f
            assertTrue("two texts at once at $p", turnOutAlpha(p) + turnInAlpha(p) <= 1f)
            assertTrue("old leaf still strong while the new one shows at $p", turnOutAlpha(p) < 0.3f || turnInAlpha(p) == 0f)
        }
    }

    @Test fun aFastSpinIsThreeQuickClicksInARow() {
        val spin = FastTurn(maxGapMillis = 170, needed = 3)
        assertFalse(spin.onDetent(1_000))
        assertFalse(spin.onDetent(1_100))
        assertTrue(spin.onDetent(1_200))
        assertTrue(spin.onDetent(1_300))
        // A pause starts the count again.
        assertFalse(spin.onDetent(2_000))
        assertFalse(spin.onDetent(2_170))
        assertTrue(spin.onDetent(2_340))
        assertFalse(spin.onDetent(2_511))
    }
}

class AtlasContentTest {
    private val full = SampleData.full
    private val empty = SampleData.empty
    private val now = SampleData.now

    @Test fun dateLineIsTheSpanishDateCapitalisedLongOrShort() {
        assertEquals("Viernes 11 de diciembre", dateLine(LocalDate.of(2026, 12, 11)))
        assertEquals("Vie 11 dic", dateLine(LocalDate.of(2026, 12, 11), short = true))
    }

    @Test fun durationsAlwaysCarryTheirUnitsSoTheyNeverReadAsAClockTime() {
        assertEquals("50 min", spelledDuration(Duration.ofMinutes(50)))
        assertEquals("1 h 08 min", spelledDuration(Duration.ofMinutes(68)))
        assertEquals("2 h 18 min", spelledDuration(Duration.ofMinutes(138)))
        assertEquals("2 h", spelledDuration(Duration.ofMinutes(120)))
        assertEquals("5 h 59 min", spelledDuration(Duration.ofMinutes(359)))
        // From six hours on the minutes are noise.
        assertEquals("6 h", spelledDuration(Duration.ofMinutes(360)))
        assertEquals("7 h", spelledDuration(Duration.ofMinutes(437)))
        assertEquals("0 min", spelledDuration(Duration.ofMinutes(-5)))
    }

    @Test fun countdownSaysInHowLongOrNow() {
        assertEquals("en 50 min", countdown(now, now.plusMinutes(50)))
        assertEquals("en 2 h 18 min", countdown(now, now.plusMinutes(138)))
        assertEquals("en 7 h", countdown(now, now.plusMinutes(437)))
        assertEquals("ahora", countdown(now, now.plusSeconds(40)))
        assertEquals("ahora", countdown(now, now.minusMinutes(10)))
    }

    @Test fun trueMinusReplacesTheHyphen() {
        assertEquals("−2°", trueMinus("-2°"))
        assertEquals("−4° / 11°", trueMinus("-4° / 11°"))
        assertEquals("9°", trueMinus("9°"))
    }

    @Test fun nextUpShowsTheNextEvent() {
        assertEquals(NextUp.Event("17:30", "Revisión de sprint", "en 50 min", imminent = false), nextUp(full.events, now, true))
    }

    @Test fun nextUpIsImminentUnderAQuarterOfAnHourAndWhileRunning() {
        fun at(minutes: Long) = nextUp(listOf(CalendarEvent("Standup", now.plusMinutes(minutes), now.plusMinutes(minutes + 30))), now, true) as NextUp.Event
        assertFalse(at(15).imminent)
        assertTrue(at(14).imminent)
        assertEquals("en 14 min", at(14).until)
        val running = at(-10)
        assertTrue(running.imminent)
        assertEquals(NextUp.Event("16:30", "Standup", "ahora", imminent = true), running)
    }

    @Test fun nextUpTellsItsThreeEmptyStatesApart() {
        assertEquals(NextUp.NoAccess, nextUp(null, now, calendarPermission = false))
        assertEquals(NextUp.NoData, nextUp(null, now, calendarPermission = true))
        assertEquals(NextUp.Free, nextUp(emptyList(), now, true))
        val allDay = CalendarEvent("Festivo", now.toLocalDate().atStartOfDay(now.zone), now.toLocalDate().plusDays(1).atStartOfDay(now.zone), allDay = true)
        assertEquals(NextUp.Free, nextUp(listOf(allDay), now, true))
    }

    @Test fun statsComeFromTheStateAndNothingElse() {
        val stats = hoyStats(full)
        assertEquals("62 %", stats.battery)
        assertEquals(62, stats.batteryLevel)
        assertEquals(BatteryTone.NORMAL, stats.batteryTone)
        assertEquals("4.812", stats.steps)
        assertEquals("9°", stats.temperature)
        assertFalse(stats.night)
        assertTrue(stats.any)
    }

    @Test fun aFrostIsWrittenWithATrueMinus() {
        assertEquals("−3°", hoyStats(full.copy(weather = full.weather!!.copy(temperatureC = -3.4))).temperature)
    }

    @Test fun withoutForecastTheWeatherMarkFollowsTheSun() {
        val daylight = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))
        assertFalse(hoyStats(empty.copy(daylight = daylight)).night)
        assertTrue(hoyStats(empty.copy(daylight = daylight, now = now.withHour(1))).night)
        assertFalse("unknown sun and forecast: no claim of night", hoyStats(empty).night)
        // A forecast, when there is one, wins.
        assertFalse(hoyStats(full.copy(now = now.withHour(1))).night)
    }

    @Test fun statsAreNullWhenTheSourceIsMissingAndThenThereIsNoRow() {
        val stats = hoyStats(empty)
        assertNull(stats.battery)
        assertNull(stats.batteryLevel)
        assertNull(stats.steps)
        assertNull(stats.temperature)
        assertFalse(stats.any)
        assertTrue(hoyStats(empty.copy(battery = Battery(80, false))).any)
    }

    @Test fun batteryWarnsOnlyUnderFifteenPercentAndNeverOnTheCharger() {
        assertEquals(BatteryTone.LOW, hoyStats(empty.copy(battery = Battery(14, false))).batteryTone)
        assertEquals(BatteryTone.NORMAL, hoyStats(empty.copy(battery = Battery(15, false))).batteryTone)
        assertEquals(BatteryTone.CHARGING, hoyStats(empty.copy(battery = Battery(5, true))).batteryTone)
        assertEquals(BatteryTone.CHARGING, hoyStats(empty.copy(battery = Battery(100, true))).batteryTone)
    }

    @Test fun ambientShowsTheTimeTheDateAndTheNextEventInOneLine() {
        val face = ambientFace(full.copy(ambient = true))
        assertEquals(AmbientFace("16:40", LocalDate.of(2026, 12, 11), "17:30 Revisión de sprint", batteryLevel = null), face)
    }

    @Test fun ambientHasNoPlaceholdersWhenNothingIsKnown() {
        assertEquals(AmbientFace("16:40", LocalDate.of(2026, 12, 11), event = null, batteryLevel = null), ambientFace(empty))
        assertNull(ambientFace(full.copy(events = emptyList())).event)
    }

    @Test fun ambientMentionsTheBatteryOnlyWhenItRunsOut() {
        assertEquals("19 %", ambientFace(full.copy(battery = Battery(19, false))).batteryLevel)
        assertNull(ambientFace(full.copy(battery = Battery(20, false))).batteryLevel)
        assertNull(ambientFace(full.copy(battery = Battery(5, true))).batteryLevel)
    }

    @Test fun ambientBlockDriftsAPixelAMinuteWithinTwoPixels() {
        val day = (0 until 24 * 60).map { ambientShift(it) }
        assertTrue(day.all { abs(it.first) <= 2 && abs(it.second) <= 2 })
        // Never still from one minute to the next, and never a jump.
        for (i in 1 until day.size) {
            assertEquals("minute $i", 1, abs(day[i].first - day[i - 1].first))
            assertTrue(abs(day[i].second - day[i - 1].second) <= 1)
        }
        assertTrue("uses both axes", day.map { it.second }.toSet().size == 5)
    }

    @Test fun agendaRowsFlagEventsThatStartTomorrow() {
        val tomorrow = CalendarEvent("Dentista", now.plusDays(1).withHour(9).withMinute(0), now.plusDays(1).withHour(10))
        val rows = agendaRows(full.events!! + tomorrow, now)!!
        assertFalse(rows[0].tomorrow)
        assertTrue(rows[2].tomorrow)
        assertEquals("09:00", rows[2].time)
    }

    @Test fun agendaRowsMarkTheNextEventAndCarryThePlace() {
        val rows = agendaRows(full.events, now)!!
        assertEquals(2, rows.size)
        assertEquals(AgendaRow("17:30", "Revisión de sprint", until = "en 50 min", place = "Meet", next = true), rows[0])
        assertEquals(AgendaRow("20:30", "Cena con Lucía", until = null, place = "Casa Dani", next = false), rows[1])
    }

    @Test fun agendaNextEventIsImminentWhenItIs() {
        val soon = CalendarEvent("Standup", now.plusMinutes(5), now.plusMinutes(20), location = " ")
        val row = agendaRows(listOf(soon), now)!!.single()
        assertTrue(row.imminent)
        assertEquals("en 5 min", row.until)
        assertNull("a blank place is no place", row.place)
    }

    @Test fun agendaRowsKeepAllDayEventsWithoutATime() {
        val allDay = CalendarEvent("Festivo", now.toLocalDate().atStartOfDay(now.zone), now.toLocalDate().plusDays(1).atStartOfDay(now.zone), allDay = true)
        val rows = agendaRows(listOf(allDay) + full.events!!, now)!!
        assertEquals(AgendaRow(null, "Festivo", until = null, place = null, next = false), rows[0])
        assertTrue(rows[1].next)
    }

    @Test fun agendaIsNullWithoutCalendarAndEmptyWhenFree() {
        assertNull(agendaRows(null, now))
        assertEquals(emptyList<AgendaRow>(), agendaRows(emptyList(), now))
    }

    @Test fun stepsAreMeasuredAgainstAFixedGoalSoDaysCompare() {
        assertNull(stepsMetric(null))
        assertEquals(StepsMetric("4.812", 0.4812f, reached = false, remaining = "5.188"), stepsMetric(4812))
        assertEquals(StepsMetric("0", 0f, reached = false, remaining = "10.000"), stepsMetric(0))
        assertEquals(StepsMetric("10.000", 1f, reached = true, remaining = null), stepsMetric(10_000))
        assertEquals(StepsMetric("23.456", 1f, reached = true, remaining = null), stepsMetric(23_456))
        assertEquals(StepsMetric("0", 0f, reached = false, remaining = "10.000"), stepsMetric(-4))
    }

    @Test fun lightMetricCoversDayDawnAndNight() {
        val daylight = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))
        assertNull(lightMetric(LocalTime.of(12, 0), null))
        assertEquals(LightMetric.Day("1 h 08 min", "17:48"), lightMetric(LocalTime.of(16, 40), daylight))
        assertEquals(LightMetric.Day("7 h", "17:48"), lightMetric(LocalTime.of(10, 30), daylight))
        assertEquals(LightMetric.BeforeSunrise("1 h 28 min", "08:28"), lightMetric(LocalTime.of(7, 0), daylight))
        // At night the useful fact is the next sunrise, not a sunset already gone.
        assertEquals(LightMetric.Night("08:28"), lightMetric(LocalTime.of(21, 0), daylight))
    }

    @Test fun temperatureRangeNeedsBothEnds() {
        assertEquals("3° / 14°", temperatureRange(full.weather))
        assertEquals("−4° / 11°", temperatureRange(full.weather!!.copy(minC = -4.0, maxC = 11.0)))
        assertNull(temperatureRange(full.weather!!.copy(minC = null)))
        assertNull(temperatureRange(null))
    }

    private fun apps(n: Int, launched: Map<Int, Int> = emptyMap()) = (1..n).map {
        AppInfo("App %02d".format(it), "pkg$it", "Main", launchCount = launched[it] ?: 0)
    }

    @Test fun frequentAppsAreTheMostLaunchedAndNeverMoreThanThree() {
        val list = apps(30, mapOf(7 to 5, 3 to 9, 20 to 1))
        assertEquals(listOf("App 03", "App 07", "App 20"), frequentApps(list).map { it.label })
    }

    @Test fun withoutLaunchesTheFirstAppsAreShown() {
        val list = apps(30)
        assertEquals(listOf("App 01", "App 02", "App 03"), frequentApps(list).map { it.label })
        assertEquals(emptyList<AppInfo>(), frequentApps(emptyList()))
        assertEquals(2, frequentApps(apps(2)).size)
    }

    @Test fun allEntriesListEveryAppAndThenTheStyleSwitcher() {
        val list = apps(30)
        val entries = allEntries(list)
        assertEquals(31, entries.size)
        assertEquals(AllEntry.Switcher, entries.last())
        assertEquals(list, entries.filterIsInstance<AllEntry.App>().map { it.app })
        assertEquals("keys are unique", entries.size, entries.map { it.key }.toSet().size)
        assertEquals(listOf(AllEntry.Switcher), allEntries(emptyList()))
    }

    @Test fun appInitialIsTheFirstLetterOrDigit() {
        assertEquals("T", appInitial("Tailscale"))
        assertEquals("Á", appInitial("ágora"))
        assertEquals("1", appInitial("  1Password"))
        assertEquals("M", appInitial("(Mapas)"))
        assertEquals("·", appInitial("***"))
    }

    @Test fun fastSpinLetterIsOnlyForApps() {
        assertEquals("T", entryLetter(AllEntry.App(AppInfo("Tailscale", "p", "a"))))
        assertNull(entryLetter(AllEntry.Switcher))
        assertNull(entryLetter(null))
    }

    @Test fun monogramTakesTwoLettersSoAppsThatShareAnInitialStillDiffer() {
        assertEquals("Aj", appMonogram("Ajustes"))
        assertEquals("Al", appMonogram("Alarma"))
        assertEquals("Ma", appMonogram("(Mapas)"))
        assertEquals("Yo", appMonogram("YOUTUBE Music"))
        assertEquals("Ág", appMonogram("ágora"))
        assertEquals("X", appMonogram("X"))
        assertEquals("1p", appMonogram("1Password"))
        assertEquals("·", appMonogram("***"))
    }

    @Test fun monogramTintIsStablePerPackageAndAValidHue() {
        assertEquals(monogramHue("com.tailscale.ipn"), monogramHue("com.tailscale.ipn"), 0f)
        val hues = (0 until 200).map { monogramHue("pkg.$it") }
        assertTrue(hues.all { it >= 0f && it < 360f })
        assertTrue("spread over the wheel", hues.toSet().size > 100)
        assertTrue(monogramHue("") in 0f..359f)
        // Packages that differ by one character still get colours that are told apart.
        val neighbours = (0 until 30).map { monogramHue("pkg.$it") }
        assertTrue(neighbours.zipWithNext().count { (a, b) -> kotlin.math.abs(a - b) >= 20f } >= 24)
    }

    @Test fun rootLineDistinguishesTheThreeStates() {
        assertEquals(TechTone.OK, techLines(full.tech).root)
        assertEquals("100.84.12.7", techLines(full.tech).tailscale)
        assertEquals("192.168.1.42", techLines(full.tech).wifi)
        val none = techLines(empty.tech)
        assertNull(none.tailscale)
        assertNull(none.wifi)
        assertEquals(TechTone.UNKNOWN, none.root)
        assertEquals(TechTone.WARNING, techLines(full.tech.copy(rootLock = RootLock.OPEN)).root)
    }
}
