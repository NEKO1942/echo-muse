package jp.nuits.echomuse.service

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.LinkedHashMap
import java.util.Locale

internal sealed class LrclibResult {
    data class Found(val synced: String?, val plain: String?) : LrclibResult()
    object Instrumental : LrclibResult()
    object NotFound : LrclibResult()
    object RateLimited : LrclibResult()
    object NetworkError : LrclibResult()
}

/** Call on Dispatchers.IO. Results are cached in memory only. */
internal object LrclibLyricsClient {
    private const val BASE = "https://lrclib.net/api"
    private const val AGENT = "EchoMuse/0.1.0 (https://echo-muse.dev/)"
    private val cache = object : LinkedHashMap<String, LrclibResult>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LrclibResult>?) = size > 32
    }
    private var nextRequestMs = 0L
    private var blockedUntilMs = 0L

    @Synchronized
    fun find(track: SpotifyNowPlaying): LrclibResult {
        val artist = track.primaryArtist ?: track.artistName
        if (track.trackName.isBlank() || artist.isBlank()) return LrclibResult.NotFound
        val params = linkedMapOf("track_name" to track.trackName, "artist_name" to artist)
        track.albumName?.takeIf { it.isNotBlank() }?.let { params["album_name"] = it }
        val seconds = (track.durationMs / 1000.0).toInt()
        if (seconds in 1..3600) params["duration"] = seconds.toString()
        val query = params.entries.joinToString("&") { (k, v) ->
            "${encode(k)}=${encode(v)}"
        }
        cache[query]?.let { return it }
        val now = android.os.SystemClock.elapsedRealtime()
        if (now < blockedUntilMs) return LrclibResult.RateLimited
        val exact = request("$BASE/get?$query")
        val result = if (exact == LrclibResult.NotFound) {
            // Search can find a matching version when the album name differs.
            val search = "track_name=${encode(track.trackName)}&artist_name=${encode(artist)}"
            request("$BASE/search?$search", track)
        } else exact
        if (result is LrclibResult.Found || result == LrclibResult.Instrumental) cache[query] = result
        return result
    }

    private fun request(url: String, searchTrack: SpotifyNowPlaying? = null): LrclibResult {
        // Space the fallback search from the preceding request as well.
        val wait = (nextRequestMs - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0)
        if (wait > 0) Thread.sleep(wait)
        nextRequestMs = android.os.SystemClock.elapsedRealtime() + 350
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", AGENT)
                setRequestProperty("Accept", "application/json")
            }
            when (conn.responseCode) {
                404 -> return LrclibResult.NotFound
                429, 503 -> {
                    val seconds = conn.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 300) ?: 30
                    blockedUntilMs = android.os.SystemClock.elapsedRealtime() + seconds * 1000
                    return LrclibResult.RateLimited
                }
                200 -> Unit
                else -> return LrclibResult.NetworkError
            }
            if (conn.contentType?.contains("json", ignoreCase = true) != true) return LrclibResult.NetworkError
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(1_000_001)
                var count = 0
                while (count < buffer.size) {
                    val n = reader.read(buffer, count, buffer.size - count)
                    if (n < 0) break
                    count += n
                }
                if (count > 1_000_000) return LrclibResult.NetworkError
                String(buffer, 0, count)
            }
            if (searchTrack == null) parseLrclibRecord(JSONObject(body))
            else selectLrclibSearch(JSONArray(body), searchTrack)
        } catch (_: Exception) {
            LrclibResult.NetworkError
        } finally {
            conn?.disconnect()
        }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
}

internal fun parseLrclibRecord(record: JSONObject): LrclibResult {
    if (record.optBoolean("instrumental")) return LrclibResult.Instrumental
    fun text(key: String) = if (record.isNull(key)) null else record.optString(key).takeIf { it.isNotBlank() }
    val synced = text("syncedLyrics")
    val plain = text("plainLyrics")
    return if (synced != null || plain != null) LrclibResult.Found(synced, plain) else LrclibResult.NotFound
}

internal fun selectLrclibSearch(records: JSONArray, track: SpotifyNowPlaying): LrclibResult {
    fun normalize(s: String) = s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    val title = normalize(track.trackName)
    val artist = normalize(track.primaryArtist ?: track.artistName)
    val duration = track.durationMs / 1000.0
    val matches = (0 until records.length()).mapNotNull { i ->
        records.optJSONObject(i)?.takeIf {
            normalize(it.optString("trackName")) == title &&
                normalize(it.optString("artistName")) == artist &&
                duration > 0 && kotlin.math.abs(it.optDouble("duration", Double.NaN) - duration) <= 2
        }
    }
    return matches.map(::parseLrclibRecord).firstOrNull { it is LrclibResult.Found && it.synced != null }
        ?: matches.map(::parseLrclibRecord).firstOrNull { it is LrclibResult.Found }
        ?: matches.map(::parseLrclibRecord).firstOrNull { it == LrclibResult.Instrumental }
        ?: LrclibResult.NotFound
}
