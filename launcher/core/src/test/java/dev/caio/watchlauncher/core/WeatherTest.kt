package dev.caio.watchlauncher.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

class WeatherTest {
    private val at = Instant.parse("2026-12-11T15:30:00Z")

    // Shape of a real Open-Meteo answer, shortened to four hours around midnight.
    private val body = """
        {"latitude":40.4375,"longitude":-3.6875,"timezone":"Europe/Madrid",
         "current":{"time":"2026-12-11T16:30","interval":900,"temperature_2m":9.4,"weather_code":61,"is_day":1,"wind_speed_10m":8.3},
         "hourly":{"time":["2026-12-11T16:00","2026-12-11T17:00","2026-12-11T18:00","2026-12-12T00:00"],
                   "temperature_2m":[9.6,8.1,6.4,null],
                   "precipitation_probability":[10,35,70,90],
                   "weather_code":[2,3,61,1234]},
         "daily":{"time":["2026-12-11","2026-12-12"],"temperature_2m_max":[14.2,11.0],"temperature_2m_min":[3.1,2.0]}}
    """.trimIndent()

    @Test fun parsesCurrentConditions() {
        val w = parseOpenMeteo(body, at)!!
        assertEquals(9.4, w.temperatureC, 0.001)
        assertEquals(WeatherCondition.RAIN, w.condition)
        assertEquals(true, w.isDay)
        assertEquals(8.3, w.windKmh!!, 0.001)
        assertEquals(3.1, w.minC!!, 0.001)
        assertEquals(14.2, w.maxC!!, 0.001)
        assertEquals(at, w.fetchedAt)
    }

    @Test fun parsesHourlyValuesAndKeepsGapsAsNull() {
        val hours = parseOpenMeteo(body, at)!!.hourly
        assertEquals(4, hours.size)
        assertEquals(HourForecast(LocalDateTime.of(2026, 12, 11, 18, 0), 6.4, 70, WeatherCondition.RAIN), hours[2])
        assertNull(hours[3].temperatureC)
        assertNull(hours[3].condition)
    }

    @Test fun bodyWithoutCurrentTemperatureIsNoForecast() {
        assertNull(parseOpenMeteo("""{"current":{"weather_code":1}}""", at))
        assertNull(parseOpenMeteo("""{"error":true,"reason":"bad request"}""", at))
        assertNull(parseOpenMeteo("<html>captive portal</html>", at))
    }

    @Test fun currentOnlyBodyStillParsesWithEmptyHours() {
        val w = parseOpenMeteo("""{"current":{"temperature_2m":-1.5,"weather_code":777}}""", at)!!
        assertEquals(-1.5, w.temperatureC, 0.001)
        assertNull(w.condition)
        assertNull(w.minC)
        assertEquals(emptyList<HourForecast>(), w.hourly)
    }

    @Test fun nextRainIsTheFirstLikelyHourLeftToday() {
        val w = parseOpenMeteo(body, at)!!
        assertEquals(18, w.nextRain(LocalDateTime.of(2026, 12, 11, 16, 40))?.time?.hour)
        assertEquals(17, w.nextRain(LocalDateTime.of(2026, 12, 11, 16, 40), threshold = 30)?.time?.hour)
        // After 18h only tomorrow's midnight is rainy, and that is not "today".
        assertNull(w.nextRain(LocalDateTime.of(2026, 12, 11, 19, 5)))
    }

    @Test fun upcomingStartsAfterTheCurrentHour() {
        val w = parseOpenMeteo(body, at)!!
        assertEquals(listOf(17, 18), w.upcoming(LocalDateTime.of(2026, 12, 11, 16, 40), 2).map { it.time.hour })
    }

    @Test fun wmoCodesMapToConditions() {
        assertEquals(WeatherCondition.CLEAR, WeatherCondition.fromWmo(0))
        assertEquals(WeatherCondition.FOG, WeatherCondition.fromWmo(48))
        assertEquals(WeatherCondition.DRIZZLE, WeatherCondition.fromWmo(55))
        assertEquals(WeatherCondition.SNOW, WeatherCondition.fromWmo(86))
        assertEquals(WeatherCondition.SHOWERS, WeatherCondition.fromWmo(81))
        assertEquals(WeatherCondition.THUNDERSTORM, WeatherCondition.fromWmo(96))
        assertNull(WeatherCondition.fromWmo(4))
        assertTrue(WeatherCondition.SHOWERS.isWet)
        assertFalse(WeatherCondition.FOG.isWet)
    }

    @Test fun fetchesAtMostEveryThirtyMinutes() {
        val t = 1_000_000_000L
        assertTrue(WeatherPolicy.shouldFetch(lastSuccess = null, lastAttempt = null, now = t))
        assertFalse(WeatherPolicy.shouldFetch(lastSuccess = t - 29 * 60_000, lastAttempt = null, now = t))
        assertTrue(WeatherPolicy.shouldFetch(lastSuccess = t - 30 * 60_000, lastAttempt = t - 30 * 60_000, now = t))
    }

    @Test fun afterAFailedAttemptWaitsFiveMinutes() {
        val t = 1_000_000_000L
        assertFalse(WeatherPolicy.shouldFetch(lastSuccess = null, lastAttempt = t - 4 * 60_000, now = t))
        assertTrue(WeatherPolicy.shouldFetch(lastSuccess = t - 3_600_000, lastAttempt = t - 5 * 60_000, now = t))
    }

    @Test fun forecastOlderThanThreeHoursIsNotShown() {
        val t = 1_000_000_000L
        assertTrue(WeatherPolicy.isShowable(fetchedAt = t - 179 * 60_000, now = t))
        assertFalse(WeatherPolicy.isShowable(fetchedAt = t - 180 * 60_000, now = t))
    }

    @Test fun requestAsksForMadridWithoutAnyKey() {
        assertTrue(OPEN_METEO_URL.startsWith("https://api.open-meteo.com/v1/forecast?latitude=40.4168&longitude=-3.7038&"))
        assertTrue("precipitation_probability" in OPEN_METEO_URL)
        assertFalse("key" in OPEN_METEO_URL)
    }
}
