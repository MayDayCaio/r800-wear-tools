package dev.caio.watchlauncher.style.dial

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.SampleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class DialLogicTest {
    private val g = DialGeometry

    private fun apps(n: Int) = (1..n).map { AppInfo("App %02d".format(it), "pkg.app$it", "Main") }

    // --- slots ---

    @Test fun ringStartsWithTodayThenAppsByUseAndEndsWithTheStyleSwitcher() {
        val slots = buildSlots(SampleData.apps)
        assertEquals(DialSlot.Today, slots.first())
        assertEquals(DialSlot.Styles, slots.last())
        assertEquals(
            listOf("Tailscale", "Ajustes", "Cronómetro", "Alarma", "Mapas"),
            slots.filterIsInstance<DialSlot.App>().map { it.app.label },
        )
    }

    @Test fun ringListsEveryInstalledApp() {
        assertEquals(32, buildSlots(apps(30)).size)
        assertEquals(30, buildSlots(apps(30)).filterIsInstance<DialSlot.App>().map { it.key }.toSet().size)
    }

    @Test fun ringWithoutAppsStillHasTodayAndTheStyleSwitcher() {
        assertEquals(listOf(DialSlot.Today, DialSlot.Styles), buildSlots(emptyList()))
    }

    // --- activation ---

    @Test fun activatingAnAppLaunchesItAndTheLastSlotOpensTheSwitcher() {
        val app = SampleData.apps[0]
        assertEquals(DialActivation.Launch(app), activation(DialSlot.App(app), SampleData.full))
        assertEquals(DialActivation.OpenStyleSwitcher, activation(DialSlot.Styles, SampleData.full))
    }

    @Test fun activatingTodayAsksForTheCalendarPermissionOnlyWhileItIsMissing() {
        assertEquals(DialActivation.RequestPermissions, activation(DialSlot.Today, SampleData.empty))
        assertEquals(DialActivation.Refresh, activation(DialSlot.Today, SampleData.full))
        val activityOnly = SampleData.empty.copy(permissions = Permissions(calendar = false, activity = true))
        assertEquals(DialActivation.RequestPermissions, activation(DialSlot.Today, activityOnly))
    }

    // --- index maths ---

    @Test fun positionWrapsBothWays() {
        assertEquals(0, g.wrapIndex(0, 7))
        assertEquals(6, g.wrapIndex(-1, 7))
        assertEquals(1, g.wrapIndex(8, 7))
        assertEquals(0, g.wrapIndex(-14, 7))
        assertEquals(0, g.wrapIndex(3, 0))
    }

    @Test fun slotOffsetIsTheShortWayRound() {
        assertEquals(0f, g.slotOffset(0, 0f, 12), 0f)
        assertEquals(1f, g.slotOffset(1, 0f, 12), 0f)
        assertEquals(-1f, g.slotOffset(11, 0f, 12), 0f)
        assertEquals(-6f, g.slotOffset(6, 0f, 12), 0f)
        assertEquals(-1f, g.slotOffset(31, 0f, 32), 0f)
        // Mid-turn, and after many turns in either direction.
        assertEquals(0.5f, g.slotOffset(1, 0.5f, 12), 1e-4f)
        assertEquals(0f, g.slotOffset(2, 26f, 12), 0f)
        assertEquals(1f, g.slotOffset(0, -25f, 12), 0f)
    }

    @Test fun aRingOfUpToTwelveShowsEverySlot() {
        for (count in 2..12) for (i in 0 until count) {
            assertEquals(1f, g.slotAlpha(g.slotOffset(i, 0f, count), count), 0f)
        }
    }

    @Test fun aLongRingShowsTheNearestElevenAtFullStrengthAndCountsTheRest() {
        assertEquals(1f, g.slotAlpha(0f, 32), 0f)
        assertEquals(1f, g.slotAlpha(5f, 32), 0f)
        assertEquals(1f, g.slotAlpha(-5f, 32), 0f)
        // Mid-turn a slot fades in or out between the fifth spot and the counter at 6 o'clock.
        assertEquals(1f, g.slotAlpha(5.25f, 32), 0f)
        assertEquals(0.5f, g.slotAlpha(5.375f, 32), 1e-4f)
        assertEquals(0f, g.slotAlpha(5.5f, 32), 0f)
        assertEquals(0f, g.slotAlpha(-16f, 32), 0f)
        val visible = (0 until 32).count { g.slotAlpha(g.slotOffset(it, 0f, 32), 32) == 1f }
        assertEquals(11, visible)
        assertEquals(21, g.hiddenSlots(32))
        assertEquals(2, g.hiddenSlots(13))
        assertEquals(0, g.hiddenSlots(12))
        assertEquals(0, g.hiddenSlots(5))
    }

    @Test fun aShortRingMarksItsEmptySpotsSoTheDialStaysWhole() {
        // Five slots sit at -2..2; the other seven spots carry a dot.
        val spots = (-6..5).map { g.emptySpotAlpha(it.toFloat(), 5) }
        assertEquals(listOf(1f, 1f, 1f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f), spots)
        // Slot or dot: every spot of the dial always carries exactly one of the two.
        for (count in 2..11) for (spot in -6..5) {
            assertEquals(1f, g.emptySpotAlpha(spot.toFloat(), count) + g.slotAlpha(spot.toFloat(), count), 1e-4f)
        }
        assertEquals(0f, g.emptySpotAlpha(4f, 12), 0f)
        assertEquals(0f, g.emptySpotAlpha(6f, 32), 0f)
    }

    @Test fun targetTurnsTheShortWayAndKeepsCountingTurns() {
        assertEquals(0, g.targetFor(0, 0, 12))
        assertEquals(0, g.targetFor(3, 0, 12))
        assertEquals(12, g.targetFor(9, 0, 12))
        assertEquals(24, g.targetFor(26, 0, 12))
        assertEquals(-12, g.targetFor(-10, 0, 12))
        assertEquals(-1, g.targetFor(0, 31, 32))
        assertEquals(5, g.targetFor(3, 5, 12))
    }

    // --- touch ---

    private fun ringPoint(clockDegrees: Float, size: Float = 360f) =
        dev.caio.watchlauncher.core.RoundScreen.polar(
            androidx.compose.ui.geometry.Offset(size / 2f, size / 2f), g.RING_RADIUS * size / 360f, clockDegrees,
        )

    @Test fun tapInTheCentreActivatesTheSelection() {
        assertEquals(DialTap.Activate, g.tapAt(180f, 180f, 360f, 12))
        assertEquals(DialTap.Activate, g.tapAt(180f, 278f, 360f, 12)) // the "Abrir" pill
        assertEquals(DialTap.Activate, g.tapAt(225f, 139f, 450f, 12)) // same, on a larger screen
    }

    @Test fun tapOnARingIconTurnsToItAndOnTheOneUnderTheIndexActivates() {
        val top = ringPoint(0f)
        assertEquals(DialTap.Activate, g.tapAt(top.x, top.y, 360f, 12))
        val next = ringPoint(30f)
        assertEquals(DialTap.Turn(1), g.tapAt(next.x, next.y, 360f, 12))
        val before = ringPoint(-62f)
        assertEquals(DialTap.Turn(-2), g.tapAt(before.x, before.y, 360f, 12))
        val bottom = ringPoint(180f)
        assertEquals(DialTap.Turn(-6), g.tapAt(bottom.x, bottom.y, 360f, 12))
    }

    @Test fun tapOnAnEmptyStretchOfTheRingDoesNothing() {
        // Five slots sit at -60..60 degrees: nothing at 3 o'clock or at the bottom.
        val right = ringPoint(90f)
        assertEquals(DialTap.None, g.tapAt(right.x, right.y, 360f, 5))
        assertNull(g.ringStepsAt(right.x, right.y, 360f, 5))
        // A long ring shows five slots a side, and its counter at 6 o'clock moves half a turn on.
        val bottom = ringPoint(180f)
        assertEquals(DialTap.Turn(6), g.tapAt(bottom.x, bottom.y, 360f, 32))
        val low = ringPoint(150f)
        assertEquals(DialTap.Turn(5), g.tapAt(low.x, low.y, 360f, 32))
        val lowLeft = ringPoint(-150f)
        assertEquals(DialTap.Turn(-5), g.tapAt(lowLeft.x, lowLeft.y, 360f, 32))
    }

    @Test fun aShortRingFadesTheSlotThatCrossesItsSeamInsteadOfJumping() {
        for (count in 2..11) {
            // Sweep one whole click: whenever a slot changes side, it is invisible on both.
            for (i in 0 until count) {
                var last = g.slotOffset(i, 0f, count)
                var t = 0.01f
                while (t <= 1f) {
                    val now = g.slotOffset(i, t, count)
                    if (kotlin.math.abs(now - last) > 1f) {
                        assertEquals("count $count slot $i at $t", 0f, g.slotAlpha(now, count), 0.05f)
                        assertEquals("count $count slot $i before $t", 0f, g.slotAlpha(last, count), 0.05f)
                    }
                    last = now
                    t += 0.01f
                }
            }
        }
    }

    @Test fun anEvenShortRingRestsWithTheExtraSlotOnTheRight() {
        // Hoy, two apps, Estilos: both apps clockwise, Estilos one click counter-clockwise.
        assertEquals(listOf(0f, 1f, 2f, -1f), (0 until 4).map { g.slotOffset(it, 0f, 4) })
        val right = ringPoint(60f)
        assertEquals(DialTap.Turn(2), g.tapAt(right.x, right.y, 360f, 4))
        val left = ringPoint(-60f)
        assertEquals(DialTap.None, g.tapAt(left.x, left.y, 360f, 4))
    }

    @Test fun withNoAppsTheStyleSwitcherIsAtOneOClock() {
        // Where the first clockwise click lands.
        assertEquals(listOf(0f, 1f), (0 until 2).map { g.slotOffset(it, 0f, 2) })
        val one = ringPoint(30f)
        assertEquals(DialTap.Turn(1), g.tapAt(one.x, one.y, 360f, 2))
        val eleven = ringPoint(-30f)
        assertEquals(DialTap.None, g.tapAt(eleven.x, eleven.y, 360f, 2))
    }

    @Test fun theRingBandIsDeepEnoughForAFinger() {
        // 64 physical px is the smallest target that works on this 360 px watch.
        assertTrue(g.MOCK / 2f - g.CENTER_TAP_RADIUS >= 64f)
        val innerEdge = dev.caio.watchlauncher.core.RoundScreen.polar(
            androidx.compose.ui.geometry.Offset(180f, 180f), g.CENTER_TAP_RADIUS + 1f, 90f,
        )
        assertEquals(DialTap.Turn(3), g.tapAt(innerEdge.x, innerEdge.y, 360f, 12))
    }

    @Test fun thePillIsTheBiggestControlAndWinsWhereItsCornersLeaveTheCentre() {
        // Wider than a third of the screen, and at least the 64 px a finger needs in height with its slop.
        assertTrue(g.PILL_WIDTH >= 120f && g.PILL_HEIGHT + 2 * g.PILL_TAP_SLOP >= 64f)
        // Its lower corners are outside the centre disc.
        val x = g.CENTER + g.PILL_WIDTH / 2f - 6f
        val y = g.PILL_CENTER_Y + g.PILL_HEIGHT / 2f - 2f
        assertTrue(kotlin.math.hypot(x - 180f, y - 180f) > g.CENTER_TAP_RADIUS)
        assertEquals(DialTap.Activate, g.tapAt(x, y, 360f, 12, pill = true))
        assertEquals(DialZone.CENTRE, g.zoneAt(x, y, 360f, pill = true))
        assertEquals(DialTap.Turn(5), g.tapAt(x, y, 360f, 12, pill = false))
        // The icon at 6 o'clock keeps its own spot, and the pill stays clear of the ring's icons.
        val bottom = ringPoint(180f)
        assertEquals(DialTap.Turn(-6), g.tapAt(bottom.x, bottom.y, 360f, 12, pill = true))
        assertTrue(g.PILL_CENTER_Y + g.PILL_HEIGHT / 2f + 12f <= g.CENTER + g.RING_RADIUS - 10f)
    }

    @Test fun theWholeCentreIsOneTargetAndTheIconUnderTheIndexIsAnother() {
        assertEquals(DialZone.CENTRE, g.zoneAt(180f, 150f, 360f)) // the name
        assertEquals(DialZone.CENTRE, g.zoneAt(180f, 215f, 360f)) // a data row
        assertEquals(DialZone.CENTRE, g.zoneAt(180f, g.PILL_CENTER_Y, 360f)) // the pill
        val top = ringPoint(0f)
        assertEquals(DialZone.INDEX, g.zoneAt(top.x, top.y, 360f))
    }

    @Test fun theCentreDoesWhatThePillSaysAndTheIconUnderTheIndexAlwaysOpens() {
        val calendar = DialSlot.App(AppInfo("Agenda", "com.google.android.calendar", "Main"))
        val fit = DialSlot.App(AppInfo("Fit", "com.google.android.apps.fitness", "Main"))
        val maps = DialSlot.App(AppInfo("Mapas", "com.google.android.apps.maps", "Main"))
        val empty = SampleData.empty
        // "Permitir": the centre asks; the app still opens from its icon without granting anything.
        assertEquals(DialActivation.RequestPermissions, activation(calendar, empty, DialZone.CENTRE))
        assertEquals(DialActivation.Launch(calendar.app), activation(calendar, empty, DialZone.INDEX))
        assertEquals(DialActivation.RequestPermissions, activation(fit, empty, DialZone.CENTRE))
        assertEquals(DialActivation.Launch(fit.app), activation(fit, empty, DialZone.INDEX))
        // "Abrir": nothing to ask for.
        assertEquals(DialActivation.Launch(maps.app), activation(maps, empty, DialZone.CENTRE))
        assertEquals(DialActivation.Launch(calendar.app), activation(calendar, SampleData.full, DialZone.CENTRE))
        // Granted but still unknown is not a permission problem.
        val granted = empty.copy(permissions = Permissions(calendar = true, activity = true))
        assertEquals(DialActivation.Launch(fit.app), activation(fit, granted, DialZone.CENTRE))
    }

    @Test fun aLineThatDoesNotFitShrinksDownToItsFloorAndNoFurther() {
        assertEquals(52f, DialType.fittingSize(52f, 28f, naturalWidth = 130f, room = 230f), 0f)
        val fitted = DialType.fittingSize(52f, 28f, naturalWidth = 300f, room = 230f)
        assertTrue(fitted < 52f && fitted > 28f && fitted * 300f / 52f <= 230f)
        assertEquals(28f, DialType.fittingSize(52f, 28f, naturalWidth = 900f, room = 230f), 0f)
        assertEquals(13f, DialType.fittingSize(13f, 13f, naturalWidth = 900f, room = 230f), 0f)
    }

    @Test fun aCutDoesNotLeaveTheStubOfAWord() {
        val text = "refactor del launcher del reloj"
        // 27 characters fit: "refactor del launcher del r". The lone "r" says nothing.
        assertEquals("refactor del launcher del", text.take(DialType.clipEnd(text, 27)))
        assertEquals("refactor del launcher del", text.take(DialType.clipEnd(text, 29)))
        assertEquals("refactor del launcher", text.take(DialType.clipEnd(text, 23)))
        // Exactly on a boundary: nothing more to give up.
        assertEquals("refactor del", text.take(DialType.clipEnd(text, 12)))
        // Everything fits: nothing is cut.
        assertEquals(text.length, DialType.clipEnd(text, 40))
    }

    @Test fun aCutKeepsALongPieceOfAWordAndNeverLeavesASeparatorDangling() {
        val event = "17:30 · Reunión trimestral de planificación"
        assertEquals("17:30 · Reunión", event.take(DialType.clipEnd(event, 19)))
        // Four letters or more of a word are worth keeping: the row has the room for them.
        assertEquals("17:30 · Reunión trim", event.take(DialType.clipEnd(event, 20)))
        assertEquals("17:30 · Reunión trimestr", event.take(DialType.clipEnd(event, 24)))
        // The separator goes with what it introduced.
        assertEquals("9°", "9° · lluvia".take(DialType.clipEnd("9° · lluvia", 6)))
        assertEquals("9°", "9° · lluvia".take(DialType.clipEnd("9° · lluvia", 4)))
        assertEquals(0, DialType.clipEnd("palabra", 0))
    }

    @Test fun ringHitTestIgnoresTheCentreAndDegenerateSizes() {
        assertNull(g.ringStepsAt(180f, 180f, 360f, 12))
        assertNull(g.ringStepsAt(10f, 10f, 0f, 12))
        assertEquals(DialTap.None, g.tapAt(10f, 10f, 0f, 12))
    }

    // --- layout ---

    @Test fun textRowsNarrowTowardsTheEdgeOfTheCircle() {
        val middle = g.centerWidth(184f, 120f, 52f)
        val low = g.centerWidth(249f, g.DAY_RADIUS, 20f)
        val lowest = g.centerWidth(272f, g.DAY_RADIUS, 18f)
        assertTrue(middle > 220f && middle <= 240f)
        assertTrue(lowest < low)
        // The second data row of the home screen still gets 140 units clear of the daylight ring.
        assertTrue(lowest - g.DAY_CLEARANCE >= 140f)
        assertEquals(0f, g.centerWidth(330f, g.DAY_RADIUS), 0f)
    }

    // --- daylight arc ---

    private val winter = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))

    @Test fun lightArcRunsFromNowToSunsetOnATwelveHourDial() {
        val arc = lightArc(LocalTime.of(16, 40), winter)!!
        assertEquals(140f, arc.startDegrees, 1e-3f) // 4:40
        assertEquals(34f, arc.sweepDegrees, 1e-3f) // 68 minutes of light
    }

    @Test fun atNightTheArcIsTheDarknessLeftUntilSunrise() {
        // 01:37, sunrise at 08:28: 6 h 51 of night left.
        val early = lightArc(LocalTime.of(1, 37), winter)!!
        assertTrue(early.night)
        assertEquals(48.5f, early.startDegrees, 1e-3f)
        assertEquals(205.5f, early.sweepDegrees, 1e-3f)
        // After sunset the sunrise is tomorrow's, and more than 12 h away: one full turn, no more.
        val evening = lightArc(LocalTime.of(17, 48), winter)!!
        assertTrue(evening.night)
        assertTrue(evening.sweepDegrees > 359f && evening.sweepDegrees < 360f)
        val late = lightArc(LocalTime.of(22, 28), winter)!!
        assertEquals(300f, late.sweepDegrees, 1e-3f) // 10 h
        assertFalse(lightArc(LocalTime.of(12, 0), winter)!!.night)
    }

    @Test fun withoutSunTimesThereIsNoArcAndSoNoMarkEither() {
        assertNull(lightArc(LocalTime.of(12, 0), null))
        assertNull(lightArc(LocalTime.of(1, 37), null))
    }

    @Test fun aSummerMorningNeverDrawsMoreThanOneTurn() {
        val arc = lightArc(LocalTime.of(6, 50), Daylight(LocalTime.of(6, 45), LocalTime.of(21, 48)))!!
        assertTrue(arc.sweepDegrees < 360f)
    }

    @Test fun ambientTextsWalkAFewPixelsAroundTheirPlace() {
        val shifts = (0 until 60).map { burnInShift(it) }
        assertTrue(shifts.all { kotlin.math.abs(it.x) <= 4 && kotlin.math.abs(it.y) <= 4 })
        assertEquals(25, shifts.toSet().size)
        // One small step a minute, never a jump across the grid sideways and down at once.
        assertEquals(androidx.compose.ui.unit.IntOffset(0, 0), burnInShift(12))
        assertEquals(burnInShift(3), burnInShift(63))
    }

    // --- type ---

    @Test fun fontScaleAppliesWithinTheCapOfEachRow() {
        assertEquals(1f, DialType.fontMultiplier(1f, 1.25f), 0f)
        assertEquals(1.15f, DialType.fontMultiplier(1.15f, 1.25f), 0f)
        assertEquals(1.25f, DialType.fontMultiplier(2f, 1.25f), 0f)
        assertEquals(1.1f, DialType.fontMultiplier(1.3f, 1.1f), 0f)
        // A smaller system font never takes the rows under their floor.
        assertEquals(1f, DialType.fontMultiplier(0.85f, 1.25f), 0f)
        assertEquals(1f, DialType.fontMultiplier(0.5f, 1f), 0f)
        assertEquals(1f, DialType.fontMultiplier(Float.NaN, 1.25f), 0f)
    }

    @Test fun anAppNameStepsDownThroughThreeSizesAndThenTakesTwoLines() {
        val room = DialType.NAME_WIDTH
        assertEquals(40f, DialType.nameSize(naturalWidth = 150f, room = room)!!, 0f)
        assertEquals(40f, DialType.nameSize(naturalWidth = room, room = room)!!, 0f)
        assertEquals(34f, DialType.nameSize(naturalWidth = 230f, room = room)!!, 0f)
        assertEquals(30f, DialType.nameSize(naturalWidth = 270f, room = room)!!, 0f)
        assertNull(DialType.nameSize(naturalWidth = 280f, room = room))
        // Even on two lines a name is never under 12 sp (22.5 px), nor under the data rows.
        assertTrue(DialType.NAME_TWO_LINES_MIN >= 24f && DialType.NAME_TWO_LINES < DialType.NAME_SIZES.last())
        // And it never reaches the icons at 9 and 3 o'clock.
        assertTrue(DialType.NAME_WIDTH / 2f + 16f <= g.RING_RADIUS - 10f - 12f)
    }
}
