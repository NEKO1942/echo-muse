package jp.nuits.echomuse.service

import android.content.Context
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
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

/** Instantaneous power draw (watts) for the four devices shown on the standby screen. */
data class HomePowerInfo(
    val windowsW: Double?,
    val steamMachineW: Double?,
    val ubuntuW: Double?,
    val ps5W: Double?,
    val updatedAtMs: Long,
) {
    /** True when at least one sensor reported a value. */
    val hasAny: Boolean
        get() = windowsW != null || steamMachineW != null || ubuntuW != null || ps5W != null
}

/** Formats watts for the standby card: whole watts, or "--" when unavailable. */
internal fun formatWatts(watts: Double?): String =
    if (watts == null || watts.isNaN() || watts.isInfinite()) "--" else watts.roundToInt().toString()

internal data class HomeAssistantPowerConfig(
    val baseUrl: String,
    val token: String,
    val windowsEntity: String,
    val steamMachineEntity: String,
    val ubuntuEntity: String,
    val ps5Entity: String,
)

/**
 * Polls Home Assistant on the home server (default http://192.168.1.5:8123) for the
 * instantaneous power sensors of the Windows PC, Steam Machine, Ubuntu server and PS5.
 *
 * Credentials and entity ids come from files/home_assistant_config.json in the app-private
 * directory (never committed to the repository), e.g.:
 * {
 *   "base_url": "http://192.168.1.5:8123",
 *   "token": "<long-lived access token>",
 *   "entities": {
 *     "windows": "sensor.xxx_power",
 *     "steam_machine": "sensor.yyy_power",
 *     "ubuntu": "sensor.zzz_power",
 *     "ps5": "sensor.www_power"
 *   }
 * }
 * The file may be pushed over ADB while the app is running; changes are picked up
 * automatically. Without the file the client stays idle and the card stays hidden.
 * The token is never logged.
 */
class HomeAssistantPowerClient(
    context: Context,
    private val shouldPoll: () -> Boolean = { true },
) {
    private val configFile = File(context.applicationContext.filesDir, CONFIG_NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    private val _power = MutableStateFlow<HomePowerInfo?>(null)
    val power: StateFlow<HomePowerInfo?> = _power.asStateFlow()

    private var configStamp = Long.MIN_VALUE
    private var configLength = -1L
    private var cachedConfig: HomeAssistantPowerConfig? = null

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
        _power.value = null
    }

    private suspend fun loop() {
        while (scope.isActive) {
            val waitMs = try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "poll failed: " + e.javaClass.simpleName)
                RETRY_INTERVAL_MS
            }
            delay(waitMs)
        }
    }

    private fun step(): Long {
        val config = readConfig() ?: run {
            _power.value = null
            return CONFIG_RECHECK_MS
        }
        if (!shouldPoll()) return CALL_RECHECK_MS
        val info = HomePowerInfo(
            windowsW = fetchPowerWatts(config, config.windowsEntity),
            steamMachineW = fetchPowerWatts(config, config.steamMachineEntity),
            ubuntuW = fetchPowerWatts(config, config.ubuntuEntity),
            ps5W = fetchPowerWatts(config, config.ps5Entity),
            updatedAtMs = System.currentTimeMillis(),
        )
        return if (info.hasAny) {
            _power.value = info
            Log.i(
                TAG,
                "power W: windows=" + formatWatts(info.windowsW) +
                    " steam=" + formatWatts(info.steamMachineW) +
                    " ubuntu=" + formatWatts(info.ubuntuW) +
                    " ps5=" + formatWatts(info.ps5W),
            )
            POLL_INTERVAL_MS
        } else {
            // Keep the last valid values on a transient failure; hide only if never fetched.
            Log.w(TAG, "no power sensor could be read")
            RETRY_INTERVAL_MS
        }
    }

    private fun fetchPowerWatts(config: HomeAssistantPowerConfig, entityId: String): Double? {
        if (entityId.isBlank()) return null
        val encoded = URLEncoder.encode(entityId, "UTF-8")
        val conn = (URL(config.baseUrl + "/api/states/" + encoded).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer " + config.token)
        }
        return try {
            val code = conn.responseCode
            if (code != 200) {
                Log.w(TAG, "states HTTP " + code + " for " + entityId)
                return null
            }
            parsePowerStateJson(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            Log.w(TAG, "states fetch failed for " + entityId + ": " + e.javaClass.simpleName)
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun readConfig(): HomeAssistantPowerConfig? {
        if (!configFile.isFile) {
            cachedConfig = null
            configStamp = Long.MIN_VALUE
            configLength = -1L
            return null
        }
        val stamp = configFile.lastModified()
        val length = configFile.length()
        if (stamp == configStamp && length == configLength) return cachedConfig
        configStamp = stamp
        configLength = length
        cachedConfig = try {
            parseHomeAssistantPowerConfig(configFile.readText())
        } catch (e: Exception) {
            Log.w(TAG, "config could not be read: " + e.javaClass.simpleName)
            null
        }
        if (cachedConfig == null) Log.w(TAG, "config is incomplete; power card stays hidden")
        return cachedConfig
    }

    companion object {
        private const val TAG = "EchoMusePower"
        const val CONFIG_NAME = "home_assistant_config.json"
        const val DEFAULT_BASE_URL = "http://192.168.1.5:8123"
        private const val POLL_INTERVAL_MS = 3_000L
        private const val RETRY_INTERVAL_MS = 5_000L
        private const val CONFIG_RECHECK_MS = 5_000L
        private const val CALL_RECHECK_MS = 1_000L
        private const val TIMEOUT_MS = 5_000
    }
}

/** Parses files/home_assistant_config.json. Returns null when token or all entities are missing. */
internal fun parseHomeAssistantPowerConfig(body: String): HomeAssistantPowerConfig? {
    if (body.isBlank()) return null
    val root = try {
        JSONObject(body)
    } catch (e: Exception) {
        return null
    }
    val token = root.optString("token").trim()
    if (token.isEmpty()) return null
    val entities = root.optJSONObject("entities") ?: return null
    val config = HomeAssistantPowerConfig(
        baseUrl = root.optString("base_url").trim().trimEnd('/')
            .ifEmpty { HomeAssistantPowerClient.DEFAULT_BASE_URL },
        token = token,
        windowsEntity = entities.optString("windows").trim(),
        steamMachineEntity = entities.optString("steam_machine").trim(),
        ubuntuEntity = entities.optString("ubuntu").trim(),
        ps5Entity = entities.optString("ps5").trim(),
    )
    val anyEntity = listOf(
        config.windowsEntity, config.steamMachineEntity, config.ubuntuEntity, config.ps5Entity,
    ).any { it.isNotEmpty() }
    return if (anyEntity) config else null
}

/**
 * Parses one Home Assistant /api/states/<entity_id> response into watts.
 * Handles unit_of_measurement "W" and "kW"; "unavailable" / "unknown" / non-numeric
 * states return null.
 */
internal fun parsePowerStateJson(body: String): Double? {
    if (body.isBlank()) return null
    val root = try {
        JSONObject(body)
    } catch (e: Exception) {
        return null
    }
    val state = root.optString("state").trim()
    val value = state.toDoubleOrNull() ?: return null
    if (value.isNaN() || value.isInfinite()) return null
    val unit = root.optJSONObject("attributes")?.optString("unit_of_measurement")?.trim().orEmpty()
    return if (unit.equals("kW", ignoreCase = true)) value * 1000.0 else value
}
