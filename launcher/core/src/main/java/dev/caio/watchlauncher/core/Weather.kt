package dev.caio.watchlauncher.core

import android.content.Context
import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Sky condition, reduced from the WMO weather codes Open-Meteo sends. */
enum class WeatherCondition(@param:StringRes val labelRes: Int) {
    CLEAR(R.string.core_weather_clear),
    MOSTLY_CLEAR(R.string.core_weather_mostly_clear),
    PARTLY_CLOUDY(R.string.core_weather_partly_cloudy),
    OVERCAST(R.string.core_weather_overcast),
    FOG(R.string.core_weather_fog),
    DRIZZLE(R.string.core_weather_drizzle),
    RAIN(R.string.core_weather_rain),
    SNOW(R.string.core_weather_snow),
    SHOWERS(R.string.core_weather_showers),
    THUNDERSTORM(R.string.core_weather_thunderstorm);

    /** True for the conditions where water falls from the sky. */
    val isWet: Boolean get() = this == DRIZZLE || this == RAIN || this == SHOWERS || this == THUNDERSTORM

    companion object {
        /** Null for a code outside the WMO table. */
        fun fromWmo(code: Int): WeatherCondition? = when (code) {
            0 -> CLEAR
            1 -> MOSTLY_CLEAR
            2 -> PARTLY_CLOUDY
            3 -> OVERCAST
            45, 48 -> FOG
            in 51..57 -> DRIZZLE
            in 61..67 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 80..82 -> SHOWERS
            in 95..99 -> THUNDERSTORM
            else -> null
        }
    }
}

/** When to hit the network and how long a forecast may be shown. */
object WeatherPolicy {
    const val REFRESH_MILLIS = 30 * 60_000L
    /** After a failed attempt (offline), wait this long before trying again. */
    const val RETRY_MILLIS = 5 * 60_000L
    /** A "current temperature" older than this is no longer shown. */
    const val MAX_AGE_MILLIS = 3 * 60 * 60_000L

    /** [lastSuccess] and [lastAttempt] are epoch millis, or null when there was none. */
    fun shouldFetch(lastSuccess: Long?, lastAttempt: Long?, now: Long): Boolean {
        if (lastSuccess != null && now - lastSuccess in 0 until REFRESH_MILLIS) return false
        if (lastAttempt != null && now - lastAttempt in 0 until RETRY_MILLIS) return false
        return true
    }

    fun isShowable(fetchedAt: Long, now: Long): Boolean = now - fetchedAt < MAX_AGE_MILLIS
}

/** The Open-Meteo request for Madrid: current conditions, two days hour by hour, today's extremes. */
const val OPEN_METEO_URL: String = "https://api.open-meteo.com/v1/forecast" +
    "?latitude=${Astro.MADRID_LAT}&longitude=${Astro.MADRID_LON}" +
    "&current=temperature_2m,weather_code,is_day,wind_speed_10m" +
    "&hourly=temperature_2m,precipitation_probability,weather_code" +
    "&daily=temperature_2m_max,temperature_2m_min" +
    "&timezone=Europe%2FMadrid&forecast_days=2"

/** Parses an Open-Meteo forecast body; null when it is not one or lacks the current temperature. */
fun parseOpenMeteo(json: String, fetchedAt: Instant): Weather? = try {
    readOpenMeteo(JSONObject(json), fetchedAt)
} catch (e: Exception) {
    // JSONException, DateTimeParseException: a body we cannot read is the same as no forecast.
    null
}

private fun readOpenMeteo(root: JSONObject, fetchedAt: Instant): Weather? {
    val current = root.getJSONObject("current")
    val daily = root.optJSONObject("daily")
    val hourly = root.optJSONObject("hourly")
    val times = hourly?.optJSONArray("time")
    val hours = (0 until (times?.length() ?: 0)).map { i ->
        HourForecast(
            time = LocalDateTime.parse(times!!.getString(i)),
            temperatureC = hourly.optJSONArray("temperature_2m").doubleAt(i),
            precipitationProbability = hourly.optJSONArray("precipitation_probability").doubleAt(i)
                ?.roundToInt()?.coerceIn(0, 100),
            condition = hourly.optJSONArray("weather_code").doubleAt(i)?.let { WeatherCondition.fromWmo(it.toInt()) },
        )
    }.sortedBy { it.time }
    return Weather(
        temperatureC = current.double("temperature_2m") ?: return null,
        condition = current.double("weather_code")?.let { WeatherCondition.fromWmo(it.toInt()) },
        isDay = current.double("is_day")?.let { it != 0.0 },
        windKmh = current.double("wind_speed_10m"),
        minC = daily?.optJSONArray("temperature_2m_min").doubleAt(0),
        maxC = daily?.optJSONArray("temperature_2m_max").doubleAt(0),
        hourly = hours,
        fetchedAt = fetchedAt,
    )
}

private fun JSONObject.double(key: String): Double? =
    if (isNull(key)) null else optDouble(key).takeUnless { it.isNaN() }

private fun JSONArray?.doubleAt(i: Int): Double? =
    if (this == null || i >= length() || isNull(i)) null else optDouble(i).takeUnless { it.isNaN() }

/**
 * Forecast with a memory cache and a disk cache (SharedPreferences), so the home has weather
 * right after boot and offline, and the network is used at most every 30 minutes.
 * All functions block: call them off the main thread.
 */
internal class WeatherSource(context: Context, private val url: String = OPEN_METEO_URL) {
    private val prefs = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
    private var memory: Weather? = null
    private var lastAttempt: Long? = null

    /** The last forecast if it is still recent enough to show. */
    @Synchronized
    fun cached(now: Long): Weather? {
        val weather = memory ?: readDisk().also { memory = it }
        return weather?.takeIf { WeatherPolicy.isShowable(it.fetchedAt.toEpochMilli(), now) }
    }

    /** Fetches when the policy allows it. Returns what should be shown afterwards. */
    @Synchronized
    fun refresh(now: Long): Weather? {
        val lastSuccess = (memory ?: readDisk().also { memory = it })?.fetchedAt?.toEpochMilli()
        if (WeatherPolicy.shouldFetch(lastSuccess, lastAttempt, now)) {
            lastAttempt = now
            val body = download()
            val parsed = body?.let { parseOpenMeteo(it, Instant.ofEpochMilli(now)) }
            if (parsed != null) {
                memory = parsed
                prefs.edit().putString(KEY_BODY, body).putLong(KEY_AT, now).apply()
            }
        }
        return cached(now)
    }

    private fun readDisk(): Weather? {
        val body = prefs.getString(KEY_BODY, null) ?: return null
        return parseOpenMeteo(body, Instant.ofEpochMilli(prefs.getLong(KEY_AT, 0)))
    }

    private fun download(): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            if (connection.responseCode != 200) null
            else connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            // IOException when offline, SecurityException without network permission.
            null
        } finally {
            connection?.disconnect()
        }
    }

    private companion object {
        const val KEY_BODY = "body"
        const val KEY_AT = "fetched_at"
    }
}
