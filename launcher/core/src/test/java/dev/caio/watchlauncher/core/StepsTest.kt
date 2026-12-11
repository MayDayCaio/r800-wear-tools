package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StepsTest {
    private val today = 20_000L

    @Test fun counterIsTodaysStepsWhenTheWatchBootedToday() {
        val r = stepsToday(prev = null, counter = 1234, today = today, bootedToday = true, bootId = 7)
        assertEquals(1234, r.steps)
        assertEquals(StepMemory(today, total = 1234, lastCounter = 1234, bootId = 7), r.memory)
    }

    @Test fun firstReadingEverIsUnknownRatherThanAGuess() {
        val r = stepsToday(prev = null, counter = 9000, today = today, bootedToday = false, bootId = 7)
        assertNull(r.steps)
        assertEquals(StepMemory(today, total = null, lastCounter = 9000, bootId = 7), r.memory)
    }

    @Test fun staysUnknownForTheRestOfThatFirstDay() {
        val first = stepsToday(null, 9000, today, bootedToday = false, bootId = 7).memory
        val r = stepsToday(first, 9500, today, bootedToday = false, bootId = 7)
        assertNull(r.steps)
        assertEquals(9500, r.memory.lastCounter)
    }

    @Test fun nextDayStartsFromYesterdaysLastReading() {
        val yesterday = StepMemory(today - 1, total = null, lastCounter = 9500, bootId = 7)
        val r = stepsToday(yesterday, 9800, today, bootedToday = false, bootId = 7)
        assertEquals(300, r.steps)
        assertEquals(StepMemory(today, total = 300, lastCounter = 9800, bootId = 7), r.memory)
    }

    @Test fun keepsCountingDuringTheDay() {
        val morning = StepMemory(today, total = 300, lastCounter = 9800, bootId = 7)
        val r = stepsToday(morning, 12_000, today, bootedToday = false, bootId = 7)
        assertEquals(2500, r.steps)
        assertEquals(StepMemory(today, total = 2500, lastCounter = 12_000, bootId = 7), r.memory)
    }

    @Test fun aGapOfSeveralDaysIsUnknown() {
        val old = StepMemory(today - 3, total = 500, lastCounter = 500, bootId = 7)
        assertNull(stepsToday(old, 20_000, today, bootedToday = false, bootId = 7).steps)
    }

    @Test fun counterBelowYesterdaysReadingWithoutABootTodayIsUnknown() {
        val yesterday = StepMemory(today - 1, total = 5000, lastCounter = 5000, bootId = 7)
        assertNull(stepsToday(yesterday, 40, today, bootedToday = false, bootId = 7).steps)
    }

    @Test fun aRebootLateYesterdayLeavesTodayUnknownEvenIfTheCounterAlreadyPassedTheOldReading() {
        // Booted at 23:00 and walked a lot: the counter alone looks like a continuation, the boot id does not.
        val yesterday = StepMemory(today - 1, total = 100, lastCounter = 100, bootId = 7)
        assertNull(stepsToday(yesterday, 900, today, bootedToday = false, bootId = 8).steps)
    }

    @Test fun rebootDuringTheDayCarriesTheStepsAlreadyCounted() {
        val beforeReboot = StepMemory(today, total = 3000, lastCounter = 12_500, bootId = 7)
        val r = stepsToday(beforeReboot, 40, today, bootedToday = true, bootId = 8)
        assertEquals(3040, r.steps)
        assertEquals(StepMemory(today, total = 3040, lastCounter = 40, bootId = 8), r.memory)
        assertEquals(3100, stepsToday(r.memory, 100, today, bootedToday = true, bootId = 8).steps)
    }

    @Test fun rebootDuringTheDayStartsAtTheRunningTotalNotAtZero() {
        // The counter restarts at 0: the watch must keep showing what was already walked today.
        val beforeReboot = StepMemory(today, total = 4812, lastCounter = 30_000, bootId = 7)
        assertEquals(4812, stepsToday(beforeReboot, 0, today, bootedToday = true, bootId = 8).steps)
    }

    @Test fun rebootIsSeenByTheBootIdEvenWhenTheCounterAlreadyPassedTheOldReading() {
        // Read 40 steps early, rebooted, walked 500 before the launcher looked again.
        val beforeReboot = StepMemory(today, total = 40, lastCounter = 40, bootId = 7)
        assertEquals(540, stepsToday(beforeReboot, 500, today, bootedToday = true, bootId = 8).steps)
    }

    @Test fun rebootIsStillSeenByTheCounterWhenThereIsNoBootId() {
        val beforeReboot = StepMemory(today, total = 3000, lastCounter = 12_500, bootId = 0)
        assertEquals(3040, stepsToday(beforeReboot, 40, today, bootedToday = true, bootId = 0).steps)
    }

    @Test fun aRebootOnADayThatWasUnknownStaysUnknownInsteadOfShowingOnlyTheStepsSinceBoot() {
        val unknownDay = StepMemory(today, total = null, lastCounter = 9500, bootId = 7)
        val afterReboot = stepsToday(unknownDay, 0, today, bootedToday = true, bootId = 8)
        assertNull(afterReboot.steps)
        assertNull(stepsToday(afterReboot.memory, 120, today, bootedToday = true, bootId = 8).steps)
    }

    @Test fun aNewDayAfterAnUnknownOneIsKnownAgain() {
        val unknownDay = StepMemory(today - 1, total = null, lastCounter = 120, bootId = 8)
        assertEquals(80, stepsToday(unknownDay, 200, today, bootedToday = false, bootId = 8).steps)
    }

    @Test fun theOldSavedShapeBecomesARunningTotal() {
        assertEquals(3000L, legacyStepTotal(baseline = 9500, lastCounter = 12_500, known = true))
        assertEquals(3040L, legacyStepTotal(baseline = -3000, lastCounter = 40, known = true))
        assertNull(legacyStepTotal(baseline = 9000, lastCounter = 9500, known = false))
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
