package dev.caio.watchlauncher.core

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class GeometryTest {
    private val c = Offset(180f, 180f)

    private fun assertPoint(x: Float, y: Float, actual: Offset) {
        assertEquals(x, actual.x, 0.01f)
        assertEquals(y, actual.y, 0.01f)
    }

    @Test fun zeroDegreesIsTwelveOClockAndAnglesGrowClockwise() {
        assertPoint(180f, 80f, RoundScreen.polar(c, 100f, 0f))
        assertPoint(280f, 180f, RoundScreen.polar(c, 100f, 90f))
        assertPoint(180f, 280f, RoundScreen.polar(c, 100f, 180f))
        assertPoint(80f, 180f, RoundScreen.polar(c, 100f, 270f))
    }

    @Test fun dialAngles() {
        assertEquals(0f, RoundScreen.angleOf24h(0), 0.001f)
        assertEquals(180f, RoundScreen.angleOf24h(12), 0.001f)
        assertEquals(250f, RoundScreen.angleOf24h(16, 40), 0.001f)
        assertEquals(90f, RoundScreen.angleOf12h(15), 0.001f)
        assertEquals(195f, RoundScreen.angleOf12h(6, 30), 0.001f)
    }

    @Test fun chordIsFullWidthAtTheMiddleAndZeroAtTheEdges() {
        assertEquals(360f, RoundScreen.chordWidth(360f, 180f), 0.01f)
        assertEquals(0f, RoundScreen.chordWidth(360f, 0f), 0.01f)
        assertEquals(0f, RoundScreen.chordWidth(360f, 400f), 0.01f)
        // 3-4-5 triangle: 108 px above centre, radius 180, half chord 144.
        assertEquals(288f, RoundScreen.chordWidth(360f, 72f), 0.01f)
    }

    @Test fun safeInsetIsTheGapToTheCirclePlusMargin() {
        assertEquals(36f, RoundScreen.safeInset(360f, 72f), 0.01f)
        assertEquals(44f, RoundScreen.safeInset(360f, 72f, margin = 8f), 0.01f)
        assertEquals(0f, RoundScreen.safeInset(360f, 180f), 0.01f)
    }

    @Test fun inscribedSquareInsetOnThe360Screen() {
        assertEquals(52.72f, RoundScreen.inscribedSquareInset(360f), 0.01f)
    }
}
