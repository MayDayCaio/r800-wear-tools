package dev.caio.watchlauncher.style.dial

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.Daylight
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.SampleData
import org.junit.Assert.assertEquals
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

    @Test fun aLongRingShowsTheNearestSlotsAndFadesTheRestOut() {
        assertEquals(1f, g.slotAlpha(0f, 32), 0f)
        assertEquals(1f, g.slotAlpha(-4.5f, 32), 0f)
        assertEquals(0.5f, g.slotAlpha(5f, 32), 1e-4f)
        assertEquals(0f, g.slotAlpha(5.5f, 32), 0f)
        assertEquals(0f, g.slotAlpha(-16f, 32), 0f)
        val visible = (0 until 32).count { g.slotAlpha(g.slotOffset(it, 0f, 32), 32) > 0f }
        assertEquals(11, visible)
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
        // A long ring fades out towards 6 o'clock.
        val bottom = ringPoint(180f)
        assertEquals(DialTap.None, g.tapAt(bottom.x, bottom.y, 360f, 32))
        val low = ringPoint(120f)
        assertEquals(DialTap.Turn(4), g.tapAt(low.x, low.y, 360f, 32))
    }

    @Test fun ringHitTestIgnoresTheCentreAndDegenerateSizes() {
        assertNull(g.ringStepsAt(180f, 180f, 360f, 12))
        assertNull(g.ringStepsAt(10f, 10f, 0f, 12))
        assertEquals(DialTap.None, g.tapAt(10f, 10f, 0f, 12))
    }

    // --- pips ---

    @Test fun pipsShowEverySlotWhileTheyFit() {
        assertEquals(0, g.pipWindowStart(11, 12))
        assertEquals(0, g.pipWindowStart(0, 2))
    }

    @Test fun pipsSlideToKeepTheSelectionInViewOnLongRings() {
        assertEquals(0, g.pipWindowStart(0, 32))
        assertEquals(0, g.pipWindowStart(6, 32))
        assertEquals(4, g.pipWindowStart(10, 32))
        assertEquals(20, g.pipWindowStart(31, 32))
        for (i in 0 until 32) {
            val first = g.pipWindowStart(i, 32)
            assertTrue(i in first until first + g.MAX_PIPS)
        }
    }

    // --- layout ---

    @Test fun textRowsNarrowTowardsTheEdgeOfTheCircle() {
        val middle = g.centerWidth(184f, 120f, 52f)
        val low = g.centerWidth(265f, 124f)
        val lowest = g.centerWidth(288f, 124f)
        assertTrue(middle > 220f && middle <= 240f)
        // "12° · lluvia a las 18" is 21 monospace characters of 7.8 units.
        assertTrue(low >= 21 * 7.8f)
        assertTrue(lowest < low)
        assertEquals(0f, g.centerWidth(330f, 124f), 0f)
    }

    // --- daylight arc ---

    private val winter = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))

    @Test fun lightArcRunsFromNowToSunsetOnATwelveHourDial() {
        val arc = lightArc(LocalTime.of(16, 40), winter)!!
        assertEquals(140f, arc.startDegrees, 1e-3f) // 4:40
        assertEquals(34f, arc.sweepDegrees, 1e-3f) // 68 minutes of light
    }

    @Test fun noLightArcAtNightOrWithoutSunTimes() {
        assertNull(lightArc(LocalTime.of(22, 0), winter))
        assertNull(lightArc(LocalTime.of(7, 0), winter))
        assertNull(lightArc(LocalTime.of(17, 48), winter))
        assertNull(lightArc(LocalTime.of(12, 0), null))
    }

    @Test fun aSummerMorningNeverDrawsMoreThanOneTurn() {
        val arc = lightArc(LocalTime.of(6, 50), Daylight(LocalTime.of(6, 45), LocalTime.of(21, 48)))!!
        assertTrue(arc.sweepDegrees < 360f)
    }

    // --- type ---

    @Test fun fontScaleAppliesWithinTheCapOfEachRow() {
        assertEquals(1f, DialType.fontMultiplier(1f, 1.25f), 0f)
        assertEquals(1.15f, DialType.fontMultiplier(1.15f, 1.25f), 0f)
        assertEquals(1.25f, DialType.fontMultiplier(2f, 1.25f), 0f)
        assertEquals(1.1f, DialType.fontMultiplier(1.3f, 1.1f), 0f)
        assertEquals(0.85f, DialType.fontMultiplier(0.5f, 1.25f), 0f)
        assertEquals(1f, DialType.fontMultiplier(Float.NaN, 1.25f), 0f)
    }

    @Test fun longAppNamesStepDownInSize() {
        assertEquals(52f, DialType.nameSize("Tiempo"), 0f)
        assertEquals(42f, DialType.nameSize("Cronómetro"), 0f)
        assertEquals(34f, DialType.nameSize("Google Play Store"), 0f)
    }
}
