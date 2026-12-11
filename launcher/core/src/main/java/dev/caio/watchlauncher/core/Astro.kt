package dev.caio.watchlauncher.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Small, dependency-free sun maths (same NOAA approximation as the Carta celeste watch face). */
object Astro {
    /** Puerta del Sol, Madrid: the one place this launcher is built for. */
    const val MADRID_LAT = 40.4168
    const val MADRID_LON = -3.7038

    /**
     * Sunrise and sunset in local decimal hours, about a minute off.
     * Returns null when the sun does not rise or set that day.
     */
    fun sunTimes(date: LocalDate, lat: Double, lon: Double, zone: ZoneId): Pair<Double, Double>? {
        val g = 2 * PI / 365 * (date.dayOfYear - 1)
        val eqTime = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) -
            0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) +
            0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val latR = Math.toRadians(lat)
        val c = cos(Math.toRadians(90.833)) / (cos(latR) * cos(decl)) - tan(latR) * tan(decl)
        if (c < -1 || c > 1) return null
        val ha = Math.toDegrees(acos(c))
        val offset = zone.rules.getOffset(date.atTime(12, 0).atZone(zone).toInstant()).totalSeconds / 3600.0
        val rise = (720 - 4 * (lon + ha) - eqTime) / 60 + offset
        val set = (720 - 4 * (lon - ha) - eqTime) / 60 + offset
        return rise to set
    }

    /** [sunTimes] as wall-clock times, by default for Madrid. */
    fun daylight(date: LocalDate, zone: ZoneId, lat: Double = MADRID_LAT, lon: Double = MADRID_LON): Daylight? {
        val (rise, set) = sunTimes(date, lat, lon, zone) ?: return null
        return Daylight(toLocalTime(rise), toLocalTime(set))
    }

    private fun toLocalTime(decimalHours: Double): LocalTime {
        val seconds = (decimalHours * 3600).toLong().coerceIn(0, 24 * 3600 - 1L)
        return LocalTime.ofSecondOfDay(seconds).withSecond(0)
    }
}
