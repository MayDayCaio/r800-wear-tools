package dev.caio.claudewatch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundTest {
    private val d = 360f

    @Test
    fun chordIsTheDiameterAcrossTheMiddleAndNothingOutside() {
        assertEquals(360f, chordAt(d, 180f), 0.01f)
        assertEquals(0f, chordAt(d, 0f), 0.01f)
        assertEquals(0f, chordAt(d, 360f), 0.01f)
        assertEquals(0f, chordAt(d, -5f), 0.01f)
        // 3-4-5 triangle: 108 above the middle, the half chord is 144.
        assertEquals(288f, chordAt(d, 72f), 0.01f)
        assertEquals(chordAt(d, 72f), chordAt(d, 288f), 0.01f)
    }

    @Test
    fun whatFitsKeepsItsSize() {
        assertEquals(1f, fitScale(d, centerY = 180f, width = 290f, height = 40f, margin = 13f), 0f)
        // A short word fits even near the top.
        assertEquals(1f, fitScale(d, centerY = 50f, width = 120f, height = 26f, margin = 13f), 0f)
    }

    @Test
    fun aWideItemShrinksJustEnoughToStayInsideTheRim() {
        val width = 290f
        val height = 40f
        val margin = 13f
        val center = 60f
        val scale = fitScale(d, center, width, height, margin)
        assertTrue("shrinks", scale < 1f)
        // Its far corner, margin included, is on the circle or just inside it.
        val far = (180f - center) + scale * height / 2f
        val half = scale * width / 2f + margin
        val reach = kotlin.math.sqrt(half * half + far * far)
        assertTrue("inside", reach <= 180f)
        assertTrue("not smaller than needed", reach > 178f)
    }

    @Test
    fun shrinkingIsTheSameAboveAndBelowTheMiddleAndGrowsTowardsTheEdge() {
        val above = fitScale(d, 70f, 290f, 40f, 13f)
        val below = fitScale(d, 290f, 290f, 40f, 13f)
        assertEquals(above, below, 0.001f)
        assertTrue(fitScale(d, 50f, 290f, 40f, 13f) < above)
    }

    @Test
    fun neverBelowTheFloorEvenOffScreen() {
        assertEquals(0.7f, fitScale(d, centerY = 5f, width = 290f, height = 40f, margin = 13f), 0f)
        assertEquals(0.7f, fitScale(d, centerY = -100f, width = 290f, height = 40f, margin = 13f), 0f)
        assertEquals(0.5f, fitScale(d, centerY = 400f, width = 290f, height = 40f, margin = 13f, floor = 0.5f), 0f)
    }

    @Test
    fun readableColoursKeepContrastOnBlack() {
        for (color in Ink.Readable) {
            val ratio = contrastRatio(color, Ink.Black)
            assertTrue("$color is $ratio:1", ratio >= 4.5f)
        }
        // The drawing-only greys are the ones that do not: nobody should set text in them.
        assertTrue(contrastRatio(Ink.Faint, Ink.Black) < 4.5f)
        assertEquals(21f, contrastRatio(androidx.compose.ui.graphics.Color.White, Ink.Black), 0.01f)
    }
}
