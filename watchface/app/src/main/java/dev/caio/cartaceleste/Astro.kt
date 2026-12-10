package dev.caio.cartaceleste

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Small, dependency-free astronomy for the face: sun times and moon phase. */
object Astro {

    data class Moon(val age: Double, val illum: Double, val waning: Boolean)

    private const val SYNODIC = 29.530588853
    private const val NEW_MOON_REF = 947_182_440_000L // 2000-01-06T18:14Z

    fun moon(epochMillis: Long): Moon {
        val age = (((epochMillis - NEW_MOON_REF) / 86_400_000.0) % SYNODIC + SYNODIC) % SYNODIC
        return Moon(age, (1 - cos(2 * PI * age / SYNODIC)) / 2, age > SYNODIC / 2)
    }

    fun moonName(m: Moon): String = when {
        m.age < 1.85 || m.age > 27.68 -> "LUNA NUEVA"
        m.age < 7.38 -> "CRECIENTE"
        m.age < 9.2 -> "CUARTO CREC."
        m.age < 14.0 -> "GIBOSA CREC."
        m.age < 15.7 -> "LUNA LLENA"
        m.age < 22.0 -> "GIBOSA MENG."
        m.age < 23.9 -> "CUARTO MENG."
        else -> "MENGUANTE"
    }

    /**
     * Sunrise and sunset in local decimal hours (NOAA approximation, about a minute off).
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
}
