package jp.nuits.echomuse.service

import android.content.Context
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class SpotifyNowPlaying(
    val trackName: String,
    val artistName: String,
    val artworkUrl: String?,
    val isPlaying: Boolean,
    val progressMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long,
    val itemId: String? = null,
    val primaryArtist: String? = null,
    val albumName: String? = null,
)

/**
 * Polls the Spotify Web API for the account's currently playing track, wherever it is playing
 * (Windows, phone, ...). Credentials come from files/spotify_config.json ({client_id, refresh_token}),
 * which may be pushed over ADB while the app is running. Tokens are never logged.
 */
class SpotifyNowPlayingClient(
    context: Context,
    private val shouldPoll: () -> Boolean = { true },
) {
    private val configFile = File(context.applicationContext.filesDir, CONFIG_NAME)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    private val _nowPlaying = MutableStateFlow<SpotifyNowPlaying?>(null)
    val nowPlaying: StateFlow<SpotifyNowPlaying?> = _nowPlaying.asStateFlow()

    private var accessToken: String? = null
    private var accessTokenExpiresAtMs = 0L
    private var configStamp = Long.MIN_VALUE
    private var configLength = -1L
    private val wakeups = Channel<Unit>(Channel.CONFLATED)
    private val tokenMutex = Mutex()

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
        _nowPlaying.value = null
    }

    private suspend fun loop() {
        while (scope.isActive) {
            val waitMs = try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "poll failed: " + e.javaClass.simpleName)
                IDLE_INTERVAL_MS
            }
            withTimeoutOrNull(waitMs) { wakeups.receive() }
        }
    }

    private fun step(): Long {
        val config = readConfig() ?: run {
            _nowPlaying.value = null
            return CONFIG_RECHECK_MS
        }
        if (!shouldPoll()) return ACTIVE_INTERVAL_MS

        var token = validAccessToken(config) ?: return AUTH_RETRY_MS
        var result = fetchCurrentlyPlaying(token)
        if (result.code == 401) {
            accessToken = null
            token = validAccessToken(config) ?: return AUTH_RETRY_MS
            result = fetchCurrentlyPlaying(token)
        }
        return when {
            result.code == 200 -> {
                val track = parseCurrentlyPlayingJson(result.body ?: "", System.currentTimeMillis())
                _nowPlaying.value = track
                if (track?.isPlaying == true) ACTIVE_INTERVAL_MS else IDLE_INTERVAL_MS
            }
            result.code == 204 -> {
                _nowPlaying.value = null
                IDLE_INTERVAL_MS
            }
            result.code == 429 -> {
                Log.w(TAG, "rate limited, retry after " + result.retryAfterSec + "s")
                (result.retryAfterSec.coerceAtLeast(1L) * 1000L).coerceAtMost(MAX_BACKOFF_MS)
            }
            result.code == 401 || result.code == 403 -> {
                Log.w(TAG, "authorization rejected: HTTP " + result.code)
                _nowPlaying.value = null
                AUTH_RETRY_MS
            }
            else -> {
                Log.w(TAG, "currently-playing HTTP " + result.code)
                IDLE_INTERVAL_MS
            }
        }
    }

    /** Previous / play-pause / next. Runs on Dispatchers.IO; never blocks the caller. */
    fun togglePlayPause() {
        val pause = _nowPlaying.value?.isPlaying == true
        control(if (pause) "PUT" else "PUT", if (pause) PAUSE_URL else PLAY_URL, optimisticPlaying = !pause)
    }

    fun skipNext() = control("POST", NEXT_URL, optimisticPlaying = null)

    fun skipPrevious() = control("POST", PREVIOUS_URL, optimisticPlaying = null)

    private fun control(method: String, url: String, optimisticPlaying: Boolean?) {
        scope.launch {
            try {
                val config = readConfig() ?: return@launch
                var token = tokenMutex.withLock { validAccessToken(config) } ?: return@launch
                var code = sendControl(method, url, token)
                if (code == 401) {
                    token = tokenMutex.withLock {
                        accessToken = null
                        validAccessToken(config)
                    } ?: return@launch
                    code = sendControl(method, url, token)
                }
                if (code == 200 || code == 202 || code == 204) {
                    if (optimisticPlaying != null) {
                        val now = System.currentTimeMillis()
                        _nowPlaying.update { cur ->
                            if (cur == null) cur else {
                                val elapsed = if (cur.isPlaying) (now - cur.updatedAtMs).coerceAtLeast(0L) else 0L
                                val pos = cur.progressMs + elapsed
                                cur.copy(
                                    isPlaying = optimisticPlaying,
                                    progressMs = if (cur.durationMs > 0L) pos.coerceIn(0L, cur.durationMs) else pos,
                                    updatedAtMs = now,
                                )
                            }
                        }
                    }
                    delay(CONTROL_REFRESH_DELAY_MS)
                    wakeups.trySend(Unit)
                } else {
                    Log.w(TAG, "control " + method + " failed: HTTP " + code)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "control failed: " + e.javaClass.simpleName)
            }
        }
    }

    private fun sendControl(method: String, url: String, token: String): Int {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setFixedLengthStreamingMode(0)
            setRequestProperty("Authorization", "Bearer " + token)
            setRequestProperty("Content-Length", "0")
        }
        try {
            return conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    private data class Config(val clientId: String, val refreshToken: String)

    private fun readConfig(): Config? {
        val stamp = if (configFile.isFile) configFile.lastModified() else -1L
        val length = if (configFile.isFile) configFile.length() else -1L
        if (stamp != configStamp || length != configLength) {
            // A new spotify_config.json was pushed (e.g. re-authorization): drop the cached token.
            if (configStamp != Long.MIN_VALUE) {
                accessToken = null
                accessTokenExpiresAtMs = 0L
            }
            configStamp = stamp
            configLength = length
        }
        if (!configFile.isFile) return null
        return try {
            val json = JSONObject(configFile.readText())
            val id = json.optString("client_id").trim()
            val refresh = json.optString("refresh_token").trim()
            if (id.isEmpty() || refresh.isEmpty()) null else Config(id, refresh)
        } catch (e: Exception) {
            Log.w(TAG, "spotify_config.json unreadable: " + e.javaClass.simpleName)
            null
        }
    }

    private fun validAccessToken(config: Config): String? {
        val cached = accessToken
        if (cached != null && System.currentTimeMillis() < accessTokenExpiresAtMs - REFRESH_MARGIN_MS) return cached
        return refreshAccessToken(config)
    }

    private fun refreshAccessToken(config: Config): String? {
        val body = "grant_type=refresh_token" +
            "&refresh_token=" + URLEncoder.encode(config.refreshToken, "UTF-8") +
            "&client_id=" + URLEncoder.encode(config.clientId, "UTF-8")
        val conn = (URL(TOKEN_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code != 200) {
                Log.w(TAG, "token refresh failed: HTTP " + code)
                accessToken = null
                return null
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val token = json.optString("access_token").takeIf { it.isNotEmpty() } ?: return null
            val expiresIn = json.optLong("expires_in", 3600L)
            accessToken = token
            accessTokenExpiresAtMs = System.currentTimeMillis() + expiresIn * 1000L
            val rotated = json.optString("refresh_token").trim()
            if (rotated.isNotEmpty() && rotated != config.refreshToken) {
                persistRefreshToken(config.clientId, rotated)
            }
            return token
        } finally {
            conn.disconnect()
        }
    }

    @Synchronized
    private fun persistRefreshToken(clientId: String, refreshToken: String) {
        try {
            val json = if (configFile.isFile) JSONObject(configFile.readText()) else JSONObject()
            json.put("client_id", clientId)
            json.put("refresh_token", refreshToken)
            val tmp = File(configFile.parentFile, CONFIG_NAME + ".tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(configFile)) {
                configFile.writeText(json.toString())
                tmp.delete()
            }
            // Our own rotation is not an external re-authorization; keep the fresh access token.
            configStamp = configFile.lastModified()
            configLength = configFile.length()
        } catch (e: Exception) {
            Log.w(TAG, "could not store rotated refresh token: " + e.javaClass.simpleName)
        }
    }

    private data class HttpResult(val code: Int, val body: String?, val retryAfterSec: Long = 0L)

    private fun fetchCurrentlyPlaying(token: String): HttpResult {
        val conn = (URL(NOW_PLAYING_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer " + token)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = conn.responseCode
            val body = if (code == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
            val retry = conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull() ?: 5L
            return HttpResult(code, body, retry)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "SpotifyNowPlaying"
        const val CONFIG_NAME = "spotify_config.json"
        private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        private const val NOW_PLAYING_URL = "https://api.spotify.com/v1/me/player/currently-playing"
        private const val ACTIVE_INTERVAL_MS = 3_000L
        private const val IDLE_INTERVAL_MS = 5_000L
        private const val CONFIG_RECHECK_MS = 10_000L
        private const val AUTH_RETRY_MS = 30_000L
        private const val MAX_BACKOFF_MS = 10 * 60_000L
        private const val REFRESH_MARGIN_MS = 60_000L
        private const val TIMEOUT_MS = 10_000
        private const val CONTROL_REFRESH_DELAY_MS = 350L
        private const val PLAYER_URL = "https://api.spotify.com/v1/me/player"
        private const val PLAY_URL = PLAYER_URL + "/play"
        private const val PAUSE_URL = PLAYER_URL + "/pause"
        private const val NEXT_URL = PLAYER_URL + "/next"
        private const val PREVIOUS_URL = PLAYER_URL + "/previous"
    }
}

/** Parses GET /v1/me/player/currently-playing. Paused tracks are returned with isPlaying = false. */
internal fun parseCurrentlyPlayingJson(body: String, nowMs: Long): SpotifyNowPlaying? {
    if (body.isBlank()) return null
    val root = try {
        JSONObject(body)
    } catch (e: Exception) {
        return null
    }
    val playing = root.optBoolean("is_playing", false)
    val item = root.optJSONObject("item") ?: return null
    val type = root.optString("currently_playing_type", item.optString("type", "track"))
    val name = item.optString("name").trim()
    if (name.isEmpty()) return null
    val duration = item.optLong("duration_ms", 0L)
    val progress = root.optLong("progress_ms", 0L).coerceAtLeast(0L)

    val artist: String
    val artwork: String?
    when (type) {
        "episode" -> {
            val show = item.optJSONObject("show")
            artist = show?.optString("name").orEmpty()
            artwork = pickImage(item.optJSONArray("images")) ?: pickImage(show?.optJSONArray("images"))
        }
        "track" -> {
            val artists = item.optJSONArray("artists")
            artist = if (artists == null) "" else (0 until artists.length())
                .mapNotNull { artists.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                .joinToString(", ")
            artwork = pickImage(item.optJSONObject("album")?.optJSONArray("images"))
        }
        else -> return null
    }
    return SpotifyNowPlaying(
        trackName = name,
        artistName = artist,
        artworkUrl = artwork,
        isPlaying = playing,
        progressMs = if (duration > 0L) progress.coerceAtMost(duration) else progress,
        durationMs = duration,
        updatedAtMs = nowMs,
        itemId = item.optString("id").takeIf { it.isNotBlank() },
        primaryArtist = if (type == "track") item.optJSONArray("artists")?.optJSONObject(0)
            ?.optString("name")?.takeIf { it.isNotBlank() } else null,
        albumName = item.optJSONObject("album")?.optString("name")?.takeIf { it.isNotBlank() },
    )
}

private fun pickImage(images: JSONArray?): String? {
    if (images == null || images.length() == 0) return null
    var best: String? = null
    var bestDiff = Int.MAX_VALUE
    for (i in 0 until images.length()) {
        val img = images.optJSONObject(i) ?: continue
        val url = img.optString("url").takeIf { it.isNotBlank() } ?: continue
        val width = img.optInt("width", 0)
        val diff = if (width > 0) abs(width - 300) else Int.MAX_VALUE - 1
        if (best == null || diff < bestDiff) {
            best = url
            bestDiff = diff
        }
    }
    return best
}

