package jp.nuits.echomuse.service

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Weather icon shown beside the date. */
enum class WeatherIcon { SUN, MOON, PARTLY_CLOUDY, CLOUD, FOG, RAIN, SNOW, THUNDER }

/** Chooses the icon for a WMO weather code; clear skies use the sun by day and the moon by night. */
fun weatherIconFor(code: Int, isDay: Boolean): WeatherIcon = when (code) {
    0, 1 -> if (isDay) WeatherIcon.SUN else WeatherIcon.MOON
    2 -> WeatherIcon.PARTLY_CLOUDY
    3 -> WeatherIcon.CLOUD
    45, 48 -> WeatherIcon.FOG
    in 51..67, in 80..82 -> WeatherIcon.RAIN
    in 71..77, in 85..86 -> WeatherIcon.SNOW
    in 95..99 -> WeatherIcon.THUNDER
    else -> WeatherIcon.CLOUD
}

/** Current weather for the fixed location (Tokyo). */
data class WeatherInfo(
    val temperatureC: Int,
    val weatherCode: Int,
    val isDay: Boolean,
    val labelJa: String,
    val updatedAtMs: Long,
) {
    /** Short text shown beside the date, e.g. "晴れ 8°C". */
    fun formatCompact(): String = labelJa + " " + temperatureC + "°C"
}

/**
 * Polls Open-Meteo (free, no API key) for Tokyo's current temperature and weather code.
 * Every 15 minutes on success, retry after 2 minutes on failure. The last valid value is kept
 * when a transient fetch fails (null only if nothing has been fetched yet).
 */
class WeatherClient {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    private val _weather = MutableStateFlow<WeatherInfo?>(null)
    val weather: StateFlow<WeatherInfo?> = _weather.asStateFlow()

    @Synchronized
    fun start() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch { loop() }
    }

    @Synchronized
    fun stop() {
        loopJob?.cancel()
        loopJob = null
        scope.cancel()
    }

    private suspend fun loop() {
        while (scope.isActive) {
            val ok = try {
                fetchOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "fetch failed: " + e.javaClass.simpleName)
                false
            }
            delay(if (ok) POLL_INTERVAL_MS else RETRY_INTERVAL_MS)
        }
    }

    private fun fetchOnce(): Boolean {
        val conn = (URL(FORECAST_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            if (code != 200) {
                Log.w(TAG, "forecast HTTP " + code)
                return false
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val info = parseOpenMeteoJson(body, System.currentTimeMillis())
            if (info == null) {
                Log.w(TAG, "forecast response could not be parsed")
                return false
            }
            _weather.value = info
            Log.i(TAG, "Tokyo weather: " + info.formatCompact() + " (code " + info.weatherCode + ", day=" + info.isDay + ")")
            return true
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "EchoMuseWeather"
        const val FORECAST_URL =
            "https://api.open-meteo.com/v1/forecast?latitude=35.6762&longitude=139.6503" +
                "&current=temperature_2m,weather_code,is_day&timezone=Asia%2FTokyo"
        private const val POLL_INTERVAL_MS = 15 * 60_000L
        private const val RETRY_INTERVAL_MS = 2 * 60_000L
        private const val TIMEOUT_MS = 10_000
    }
}

/** Parses the Open-Meteo forecast response. Returns null for blank, invalid or incomplete JSON. */
internal fun parseOpenMeteoJson(body: String, nowMs: Long): WeatherInfo? {
    if (body.isBlank()) return null
    val root = try {
        JSONObject(body)
    } catch (e: Exception) {
        return null
    }
    val current = root.optJSONObject("current") ?: return null
    if (!current.has("temperature_2m") || current.isNull("temperature_2m")) return null
    val temp = current.optDouble("temperature_2m", Double.NaN)
    if (temp.isNaN() || temp.isInfinite()) return null
    if (!current.has("weather_code") || current.isNull("weather_code")) return null
    val code = current.optInt("weather_code", Int.MIN_VALUE)
    if (code == Int.MIN_VALUE) return null
    val isDay = current.optInt("is_day", 1) != 0
    return WeatherInfo(
        temperatureC = temp.roundToInt(),
        weatherCode = code,
        isDay = isDay,
        labelJa = describeWmoCode(code),
        updatedAtMs = nowMs,
    )
}

/** Maps WMO weather interpretation codes to short Japanese labels that fit beside the date. */
internal fun describeWmoCode(code: Int): String = when (code) {
    0 -> "快晴"
    1 -> "晴れ"
    2 -> "晴れ"
    3 -> "くもり"
    45, 48 -> "霧"
    51, 53, 55, 56, 57 -> "霧雨"
    61, 63, 65, 66, 67, 80, 81, 82 -> "雨"
    71, 73, 75, 77, 85, 86 -> "雪"
    95, 96, 99 -> "雷雨"
    else -> "不明"
}
