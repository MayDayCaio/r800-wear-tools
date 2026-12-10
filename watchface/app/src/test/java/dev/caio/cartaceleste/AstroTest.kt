package dev.caio.cartaceleste

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AstroTest {
    private val madrid = ZoneId.of("Europe/Madrid")

    @Test
    fun sunTimesForMadridInDecember() {
        val (rise, set) = Astro.sunTimes(LocalDate.of(2026, 12, 9), 40.4168, -3.7038, madrid)!!
        assertEquals(8 + 27 / 60.0, rise, 6 / 60.0)
        assertEquals(17 + 50 / 60.0, set, 6 / 60.0)
    }

    @Test
    fun sunTimesFollowSummerTime() {
        val (rise, set) = Astro.sunTimes(LocalDate.of(2026, 6, 21), 40.4168, -3.7038, madrid)!!
        assertEquals(6 + 45 / 60.0, rise, 8 / 60.0)
        assertEquals(21 + 48 / 60.0, set, 8 / 60.0)
    }

    @Test
    fun polarNightHasNoSunrise() {
        assertNull(Astro.sunTimes(LocalDate.of(2026, 12, 21), 78.22, 15.65, ZoneId.of("Arctic/Longyearbyen")))
    }

    @Test
    fun moonIsNewDuringTheApril2024Eclipse() {
        val m = Astro.moon(Instant.parse("2024-04-08T18:18:00Z").toEpochMilli())
        assertTrue("age was ${m.age}", m.age < 1.0 || m.age > 28.5)
        assertTrue(m.illum < 0.02)
    }

    @Test
    fun moonIsFullAndNamedOnAKnownFullMoon() {
        val m = Astro.moon(Instant.parse("2024-04-23T23:49:00Z").toEpochMilli())
        assertTrue(m.illum > 0.97)
        assertEquals("LUNA LLENA", Astro.moonName(m))
    }

    @Test
    fun waningAfterFullMoon() {
        val m = Astro.moon(Instant.parse("2024-04-28T12:00:00Z").toEpochMilli())
        assertTrue(m.waning)
    }
}
