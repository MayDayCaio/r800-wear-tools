package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

class EsFormatTest {
    private val now = SampleData.now // Friday 11 December 2026, 16:40
    private val light = Daylight(LocalTime.of(8, 28), LocalTime.of(17, 48))

    @Test fun shortDate() {
        assertEquals("vie 11 dic", Es.shortDate(LocalDate.of(2026, 12, 11)))
        assertEquals("mié 2 sep", Es.shortDate(LocalDate.of(2026, 9, 2)))
        assertEquals("sáb 1 ago", Es.shortDate(LocalDate.of(2026, 8, 1)))
    }

    @Test fun longDate() {
        assertEquals("viernes 11 de diciembre", Es.longDate(LocalDate.of(2026, 12, 11)))
    }

    @Test fun timeIs24HoursWithTwoDigits() {
        assertEquals("16:40", Es.time(LocalTime.of(16, 40)))
        assertEquals("09:05", Es.time(LocalTime.of(9, 5)))
        assertEquals("00:00", Es.time(LocalTime.MIDNIGHT))
    }

    @Test fun durations() {
        assertEquals("50 min", Es.duration(Duration.ofMinutes(50)))
        assertEquals("1 h 08", Es.duration(Duration.ofMinutes(68)))
        assertEquals("2 h", Es.duration(Duration.ofHours(2)))
        assertEquals("0 min", Es.duration(Duration.ofSeconds(59)))
        assertEquals("0 min", Es.duration(Duration.ofMinutes(-5)))
        assertEquals("26 h 30", Es.duration(Duration.ofMinutes(1590)))
    }

    @Test fun untilAnEvent() {
        assertEquals("en 50 min", Es.until(now, now.withHour(17).withMinute(30)))
        assertEquals("en 3 h 50", Es.until(now, now.withHour(20).withMinute(30)))
        assertEquals("ahora", Es.until(now, now.plusSeconds(40)))
        assertEquals("ahora", Es.until(now, now.minusMinutes(10)))
    }

    @Test fun agoSinceSomething() {
        assertEquals("hace 22 min", Es.ago(now, now.minusMinutes(22)))
        assertEquals("hace 3 h 10", Es.ago(now, now.minusMinutes(190)))
        assertEquals("ahora", Es.ago(now, now.minusSeconds(30)))
    }

    @Test fun daylightLeftByDay() {
        assertEquals("queda 1 h 08 de luz", Es.daylightLeft(LocalTime.of(16, 40), light))
        assertEquals("quedan 50 min de luz", Es.daylightLeft(LocalTime.of(16, 58), light))
        assertEquals("quedan 2 h 08 de luz", Es.daylightLeft(LocalTime.of(15, 40), light))
        assertEquals("queda 1 min de luz", Es.daylightLeft(LocalTime.of(17, 47), light))
        assertEquals("queda 1 h de luz", Es.daylightLeft(LocalTime.of(16, 48), light))
    }

    @Test fun daylightLeftAtNight() {
        assertEquals("amanece en 1 h 08", Es.daylightLeft(LocalTime.of(7, 20), light))
        assertEquals("de noche", Es.daylightLeft(LocalTime.of(17, 48), light))
        assertEquals("de noche", Es.daylightLeft(LocalTime.of(23, 0), light))
    }

    @Test fun temperatures() {
        assertEquals("9°", Es.temperature(9.4))
        assertEquals("10°", Es.temperature(9.5))
        assertEquals("−2°", Es.temperature(-2.3))
        assertEquals("−11°", Es.temperature(-10.6))
        assertEquals("0°", Es.temperature(-0.4))
    }

    @Test fun quantities() {
        assertEquals("62 %", Es.percent(62))
        assertEquals("4.812", Es.thousands(4812))
        assertEquals("950", Es.thousands(950))
        assertEquals("1.234.567", Es.thousands(1_234_567))
        assertEquals("4.812 pasos", Es.steps(4812))
        assertEquals("1 paso", Es.steps(1))
        assertEquals("0 pasos", Es.steps(0))
    }
}
