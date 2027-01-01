package jp.nuits.echomuse.service

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.ArrayDeque
import java.util.LinkedHashMap

internal data class LyricsDbWord(val startMs: Long, val lengthMs: Long, val text: String)
internal data class LyricsDbLine(val words: List<LyricsDbWord>)

internal sealed class LyricsDbResult {
    data class Found(val lines: List<LyricsDbLine>, val plain: String? = null) : LyricsDbResult()
    object NotFound : LyricsDbResult()
    object RateLimited : LyricsDbResult()
    object NetworkError : LyricsDbResult()
}

/** Public LyricsDB API. Call on Dispatchers.IO. */
internal object LyricsDbClient {
    private const val BASE = "https://lyricsdb.kollod.dev/api/lyrics"
    private val spotifyId = Regex("[A-Za-z0-9]{22}")
    private val requests = ArrayDeque<Long>()
    private var blockedUntil = 0L
    private val cache = object : LinkedHashMap<String, LyricsDbResult>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsDbResult>?) = size > 32
    }

    @Synchronized
    fun find(track: SpotifyNowPlaying): LyricsDbResult {
        val id = track.itemId?.takeIf { spotifyId.matches(it) } ?: return LyricsDbResult.NotFound
        cache[id]?.let { return it }
        val now = SystemClock.elapsedRealtime()
        while (requests.peekFirst()?.let { now - it >= 60_000 } == true) requests.removeFirst()
        // Live resolutions have a six-per-minute limit. Be conservative for all lookups.
        if (now < blockedUntil || requests.size >= 6) return LyricsDbResult.RateLimited
        requests.addLast(now)
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$BASE?platform=spotify&id=$id&format=json&translation=none&pronunciation=none")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 25000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "EchoMuse/0.1.0 (https://echo-muse.dev/)")
                setRequestProperty("Accept", "application/json")
            }
            when (conn.responseCode) {
                404, 204 -> return LyricsDbResult.NotFound
                429, 503 -> {
                    val seconds = (conn.getHeaderField("Retry-After")
                        ?: conn.getHeaderField("Retry-After-medium")
                        ?: conn.getHeaderField("Retry-After-short"))
                        ?.toLongOrNull()?.coerceIn(1, 300) ?: 60
                    blockedUntil = SystemClock.elapsedRealtime() + seconds * 1000
                    return LyricsDbResult.RateLimited
                }
                200 -> Unit
                else -> return LyricsDbResult.NetworkError
            }
            if (conn.contentType?.contains("json", ignoreCase = true) != true) {
                return LyricsDbResult.NetworkError
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(1_000_001)
                var count = 0
                while (count < buffer.size) {
                    val n = reader.read(buffer, count, buffer.size - count)
                    if (n < 0) break
                    count += n
                }
                if (count > 1_000_000) return LyricsDbResult.NetworkError
                String(buffer, 0, count)
            }
            parseLyricsDbJson(body).also { if (it is LyricsDbResult.Found) cache[id] = it }
        } catch (_: Exception) {
            LyricsDbResult.NetworkError
        } finally {
            conn?.disconnect()
        }
    }
}

/** LyricsDB compact JSON contains [vocal type, start ms, length ms, text] tuples. */
internal fun parseLyricsDbJson(body: String): LyricsDbResult {
    return try {
        val text = body.removePrefix("\uFEFF").trim()
        if (text.startsWith("{")) {
            val plain = JSONObject(text).optString("plain").takeIf { it.isNotBlank() }
                ?: return LyricsDbResult.NotFound
            return LyricsDbResult.Found(emptyList(), plain)
        }
        val rows = JSONArray(text)
        val lines = (0 until rows.length()).mapNotNull { i ->
            val row = rows.optJSONArray(i) ?: return@mapNotNull null
            val words = (0 until row.length()).mapNotNull { j ->
                val word = row.optJSONArray(j) ?: return@mapNotNull null
                val vocal = word.optInt(0, 0)
                val start = word.optLong(1, -1)
                val length = word.optLong(2, 0)
                val value = word.optString(3)
                if (vocal !in 1..4 || start < 0 || value.isEmpty()) null
                else vocal to LyricsDbWord(start, length.coerceAtLeast(0), value)
            }
            // Prefer lead vocals. Keep a background-only line when no lead is present.
            val lead = words.filter { it.first == 1 || it.first == 3 }
            (lead.ifEmpty { words }).map { it.second }.takeIf { it.isNotEmpty() }?.let(::LyricsDbLine)
        }.sortedBy { it.words.minOf { word -> word.startMs } }
        if (lines.isEmpty()) LyricsDbResult.NotFound else LyricsDbResult.Found(lines)
    } catch (_: Exception) { LyricsDbResult.NetworkError }
}
