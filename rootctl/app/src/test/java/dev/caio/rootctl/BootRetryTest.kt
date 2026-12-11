package dev.caio.rootctl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BootRetryTest {
    // telnetd may start minutes after boot: the first runs poll at a short fixed interval
    // instead of waiting for WorkManager's growing backoff.
    @Test
    fun firstRunsPollForMinutesAtAShortInterval() {
        for (attempt in 0 until BootRetry.POLLING_RUNS) {
            assertTrue(BootRetry.pollWindowMs(attempt) >= 5 * 60_000L)
        }
        assertTrue(BootRetry.POLL_MS <= 5_000L)
    }

    // A run must end before WorkManager's 10 minute execution limit stops it.
    @Test
    fun aRunStaysUnderTheWorkManagerLimit() {
        assertTrue(BootRetry.pollWindowMs(0) < 10 * 60_000L)
    }

    // Later runs try once and leave the spacing to the backoff, so a watch without telnetd
    // is not kept awake.
    @Test
    fun laterRunsTryOnce() {
        assertEquals(0L, BootRetry.pollWindowMs(BootRetry.POLLING_RUNS))
        assertEquals(0L, BootRetry.pollWindowMs(50))
    }
}
