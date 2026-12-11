package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

class AstroTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    private fun assertNear(expected: LocalTime, actual: LocalTime, minutes: Long = 4) {
        val off = abs(Duration.between(expected, actual).toMinutes())
        assertTrue("expected about $expected but was $actual", off <= minutes)
    }

    @Test fun madridInDecemberHasAShortDay() {
        val d = Astro.daylight(LocalDate.of(2026, 12, 11), madrid)!!
        assertNear(LocalTime.of(8, 28), d.sunrise)
        assertNear(LocalTime.of(17, 48), d.sunset)
    }

    @Test fun madridInJuneUsesSummerTime() {
        val d = Astro.daylight(LocalDate.of(2026, 6, 21), madrid)!!
        assertNear(LocalTime.of(6, 45), d.sunrise)
        assertNear(LocalTime.of(21, 48), d.sunset)
    }

    @Test fun polarNightHasNoDaylight() {
        assertNull(Astro.daylight(LocalDate.of(2026, 12, 21), ZoneId.of("UTC"), lat = 80.0, lon = 0.0))
    }

    @Test fun remainingLightCountsDownToSunsetAndIsNullAtNight() {
        val d = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))
        assertEquals(Duration.ofMinutes(68), d.remaining(LocalTime.of(16, 40)))
        assertNull(d.remaining(LocalTime.of(17, 48)))
        assertNull(d.remaining(LocalTime.of(7, 0)))
        assertTrue(d.isDay(LocalTime.of(8, 28)))
        assertFalse(d.isDay(LocalTime.of(23, 0)))
        assertEquals(Duration.ofMinutes(560), d.length)
    }
}
