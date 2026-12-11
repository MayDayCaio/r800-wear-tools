package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StepsTest {
    private val today = 20_000L

    @Test fun counterIsTodaysStepsWhenTheWatchBootedToday() {
        val r = stepsToday(prev = null, counter = 1234, today = today, bootedToday = true)
        assertEquals(1234, r.steps)
        assertEquals(StepMemory(today, baseline = 0, lastCounter = 1234, known = true), r.memory)
    }

    @Test fun firstReadingEverIsUnknownRatherThanAGuess() {
        val r = stepsToday(prev = null, counter = 9000, today = today, bootedToday = false)
        assertNull(r.steps)
        assertEquals(StepMemory(today, baseline = 9000, lastCounter = 9000, known = false), r.memory)
    }

    @Test fun staysUnknownForTheRestOfThatFirstDay() {
        val first = stepsToday(null, 9000, today, bootedToday = false).memory
        val r = stepsToday(first, 9500, today, bootedToday = false)
        assertNull(r.steps)
        assertEquals(9500, r.memory.lastCounter)
    }

    @Test fun nextDayStartsFromYesterdaysLastReading() {
        val yesterday = StepMemory(today - 1, baseline = 9000, lastCounter = 9500, known = false)
        val r = stepsToday(yesterday, 9800, today, bootedToday = false)
        assertEquals(300, r.steps)
        assertEquals(StepMemory(today, baseline = 9500, lastCounter = 9800, known = true), r.memory)
    }

    @Test fun keepsCountingDuringTheDay() {
        val morning = StepMemory(today, baseline = 9500, lastCounter = 9800, known = true)
        assertEquals(2500, stepsToday(morning, 12_000, today, bootedToday = false).steps)
    }

    @Test fun aGapOfSeveralDaysIsUnknown() {
        val old = StepMemory(today - 3, baseline = 0, lastCounter = 500, known = true)
        assertNull(stepsToday(old, 20_000, today, bootedToday = false).steps)
    }

    @Test fun counterBelowYesterdaysReadingWithoutABootTodayIsUnknown() {
        val yesterday = StepMemory(today - 1, baseline = 0, lastCounter = 5000, known = true)
        assertNull(stepsToday(yesterday, 40, today, bootedToday = false).steps)
    }

    @Test fun rebootDuringTheDayCarriesTheStepsAlreadyCounted() {
        val beforeReboot = StepMemory(today, baseline = 9500, lastCounter = 12_500, known = true)
        val r = stepsToday(beforeReboot, 40, today, bootedToday = true)
        assertEquals(3040, r.steps)
        assertEquals(3100, stepsToday(r.memory, 100, today, bootedToday = true).steps)
    }

    @Test fun batteryPercentComesFromLevelAndScale() {
        assertEquals(Battery(62, charging = false), batteryFrom(level = 62, scale = 100, plugged = 0))
        assertEquals(Battery(50, charging = true), batteryFrom(level = 100, scale = 200, plugged = 2))
    }

    @Test fun batteryIsNullWhenTheSystemSentNoLevel() {
        assertNull(batteryFrom(level = -1, scale = 100, plugged = 0))
        assertNull(batteryFrom(level = 50, scale = 0, plugged = 0))
    }
}
