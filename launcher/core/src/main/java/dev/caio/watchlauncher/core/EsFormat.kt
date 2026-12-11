package dev.caio.watchlauncher.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.Temporal
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Spanish as written in Spain; the launcher's only language. */
val SPANISH: Locale = Locale.forLanguageTag("es-ES")

/**
 * How the launcher writes dates, times and quantities in Spanish (Spain). Pure and fixed on
 * purpose: no locale data involved, so the output is the same on every Android build.
 * Durations are cut to whole minutes.
 */
object Es {
    private val DAYS = arrayOf("lun", "mar", "mié", "jue", "vie", "sáb", "dom")
    private val DAYS_LONG = arrayOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
    private val MONTHS = arrayOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
    private val MONTHS_LONG = arrayOf(
        "enero", "febrero", "marzo", "abril", "mayo", "junio",
        "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre",
    )

    /** "vie 11 dic". Upper-case it for mono labels. */
    fun shortDate(date: LocalDate): String =
        "${DAYS[date.dayOfWeek.value - 1]} ${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"

    /** "viernes 11 de diciembre". */
    fun longDate(date: LocalDate): String =
        "${DAYS_LONG[date.dayOfWeek.value - 1]} ${date.dayOfMonth} de ${MONTHS_LONG[date.monthValue - 1]}"

    /** "16:40", "09:05": 24 h, always two digits. */
    fun time(time: LocalTime): String = "%02d:%02d".format(Locale.ROOT, time.hour, time.minute)

    /** "50 min", "1 h 08", "2 h". Negative durations count as zero. */
    fun duration(duration: Duration): String {
        val minutes = duration.toMinutes().coerceAtLeast(0)
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> "$h h"
            else -> "%d h %02d".format(Locale.ROOT, h, m)
        }
    }

    /** "en 50 min", "en 1 h 08"; "ahora" when [target] is less than a minute away or already past. */
    fun until(now: Temporal, target: Temporal): String {
        val d = Duration.between(now, target)
        return if (d.toMinutes() < 1) "ahora" else "en ${duration(d)}"
    }

    /** "hace 22 min", "hace 3 h 10"; "ahora" when [past] is less than a minute ago. */
    fun ago(now: Temporal, past: Temporal): String {
        val d = Duration.between(past, now)
        return if (d.toMinutes() < 1) "ahora" else "hace ${duration(d)}"
    }

    /**
     * The light sentence: "queda 1 h 08 de luz", "quedan 50 min de luz" by day,
     * "amanece en 1 h 08" before sunrise, "de noche" after sunset.
     */
    fun daylightLeft(now: LocalTime, daylight: Daylight): String {
        val left = daylight.remaining(now)
        return when {
            left != null -> {
                val minutes = left.toMinutes()
                // "queda 1 h", "queda 1 min", but "quedan 2 h", "quedan 50 min".
                val one = if (minutes >= 60) minutes / 60 == 1L else minutes == 1L
                "${if (one) "queda" else "quedan"} ${duration(left)} de luz"
            }
            now.isBefore(daylight.sunrise) -> "amanece ${until(now, daylight.sunrise)}"
            else -> "de noche"
        }
    }

    /** "9°", "−2°": rounded to whole degrees, with a true minus sign (U+2212), never "−0°". */
    fun temperature(celsius: Double): String {
        val rounded = celsius.roundToInt()
        return if (rounded < 0) "−${-rounded}°" else "$rounded°"
    }

    /**
     * A Claude session's state in two words at most: "pide permiso" while a permission request
     * is open ([asking]), "te espera", "trabajando", "en reposo", and "sin datos" for a state
     * this version does not know.
     */
    fun claudeStatus(status: ClaudeStatus, asking: Boolean = false): String = when (status) {
        ClaudeStatus.WAITING -> if (asking) "pide permiso" else "te espera"
        ClaudeStatus.WORKING -> "trabajando"
        ClaudeStatus.IDLE -> "en reposo"
        ClaudeStatus.UNKNOWN -> "sin datos"
    }

    /** "62 %" (Spanish puts a space before the sign). */
    fun percent(value: Int): String = "$value %"

    /** "4.812", "950", "12.004": thousands with a dot. */
    fun thousands(value: Int): String {
        val digits = abs(value.toLong()).toString().reversed().chunked(3).joinToString(".").reversed()
        return if (value < 0) "-$digits" else digits
    }

    /** "4.812 pasos", "1 paso". */
    fun steps(count: Int): String = "${thousands(count)} ${if (count == 1) "paso" else "pasos"}"
}
