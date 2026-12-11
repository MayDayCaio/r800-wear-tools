package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RotaryTest {
    @Test fun smallEventsAddUpToOneStep() {
        val acc = DetentAccumulator(pixelsPerDetent = 48f)
        assertEquals(listOf(0, 0, 1), listOf(20f, 20f, 20f).mapIndexed { i, px -> acc.add(px, i * 10L) })
    }

    @Test fun counterClockwiseGivesNegativeSteps() {
        val acc = DetentAccumulator(48f)
        assertEquals(0, acc.add(-30f, 0))
        assertEquals(-1, acc.add(-30f, 10))
    }

    @Test fun keepsTheRemainderAfterAStep() {
        val acc = DetentAccumulator(48f)
        assertEquals(1, acc.add(60f, 0)) // 12 px left over
        assertEquals(1, acc.add(36f, 10))
    }

    @Test fun oneBigBezelClickIsExactlyOneStep() {
        val acc = DetentAccumulator(48f)
        assertEquals(1, acc.add(200f, 0))
        // The overshoot is dropped: the next small nudge does not fire.
        assertEquals(0, acc.add(10f, 10))
    }

    @Test fun consecutiveBezelClicksGiveOneStepEach() {
        val acc = DetentAccumulator(48f)
        assertEquals(listOf(1, 1, 1), listOf(0L, 120L, 240L).map { acc.add(96f, it) })
    }

    @Test fun canAllowSeveralStepsPerEvent() {
        val acc = DetentAccumulator(48f, maxStepsPerEvent = 3)
        assertEquals(2, acc.add(100f, 0))
        assertEquals(3, acc.add(500f, 10))
    }

    @Test fun reversingDirectionForgetsThePartialStep() {
        val acc = DetentAccumulator(48f)
        assertEquals(0, acc.add(40f, 0))
        assertEquals(0, acc.add(-40f, 10))
        assertEquals(-1, acc.add(-10f, 20))
    }

    @Test fun aPauseForgetsThePartialStep() {
        val acc = DetentAccumulator(48f, idleResetMillis = 400)
        assertEquals(0, acc.add(40f, 0))
        assertEquals(0, acc.add(40f, 401))
        assertEquals(1, acc.add(40f, 500))
    }

    @Test fun zeroAndNaNAreIgnored() {
        val acc = DetentAccumulator(48f)
        assertEquals(0, acc.add(0f, 0))
        assertEquals(0, acc.add(Float.NaN, 5))
        assertEquals(1, acc.add(48f, 10))
    }

    @Test fun resetDropsWhatWasAccumulated() {
        val acc = DetentAccumulator(48f)
        acc.add(40f, 0)
        acc.reset()
        assertEquals(0, acc.add(40f, 10))
    }
}
