package jp.nuits.echomuse.ui

import org.json.JSONObject
import kotlin.random.Random

/** Base URL of the video wallpaper server on neko (echo-muse-wallpapers.service, port 18890). */
internal const val VIDEO_WALLPAPER_BASE_URL = "http://192.168.1.5:18890"

/**
 * Parse the JSON returned by GET /api/videos on the wallpaper server:
 * {"videos": [{"name": "<filename>", "url": "/videos/<url-encoded-rel-path>"}]}.
 * Returns absolute playback URLs. Entries without a usable url fall back to "name".
 * Invalid or empty JSON yields an empty list.
 */
internal fun parseVideoListJson(baseUrl: String, json: String): List<String> {
    val base = baseUrl.trim().trimEnd('/')
    return try {
        val videos = JSONObject(json).optJSONArray("videos") ?: return emptyList()
        val out = ArrayList<String>(videos.length())
        for (i in 0 until videos.length()) {
            val item = videos.optJSONObject(i) ?: continue
            var ref = item.optString("url", "").trim()
            if (ref.isEmpty()) {
                val name = item.optString("name", "").trim()
                if (name.isEmpty()) continue
                ref = "/videos/" + encodePathSegment(name)
            }
            val full = when {
                ref.startsWith("http://", ignoreCase = true) || ref.startsWith("https://", ignoreCase = true) -> ref
                ref.startsWith("/") -> base + ref
                else -> "$base/$ref"
            }
            if (full !in out) out.add(full)
        }
        out
    } catch (_: Exception) {
        emptyList()
    }
}

/** Percent-encode one path segment (UTF-8), keeping RFC 3986 unreserved characters. */
internal fun encodePathSegment(segment: String): String {
    val sb = StringBuilder()
    for (b in segment.toByteArray(Charsets.UTF_8)) {
        val c = b.toInt() and 0xFF
        val ch = c.toChar()
        if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '~') {
            sb.append(ch)
        } else {
            sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0x0F])
        }
    }
    return sb.toString()
}

/**
 * How long one wallpaper clip should stay on screen before advancing.
 * - Unknown duration (<= 0): play up to [LONG_CLIP_MS].
 * - Short clips (<= 15 s): loop until about [SHORT_CLIP_TARGET_MS].
 * - Medium clips (15-60 s): play to completion.
 * - Long clips (> 60 s): advance after [LONG_CLIP_MS] (or on completion if shorter).
 */
internal object VideoWallpaperTiming {
    const val SHORT_CLIP_MAX_MS = 15_000
    const val SHORT_CLIP_TARGET_MS = 20_000L
    const val LONG_CLIP_MIN_MS = 60_000
    const val LONG_CLIP_MS = 45_000L

    fun shouldLoop(durationMs: Int): Boolean = durationMs in 1..SHORT_CLIP_MAX_MS

    /** Milliseconds to keep the clip, or null to wait for completion. */
    fun advanceAfterMs(durationMs: Int): Long? = when {
        durationMs <= 0 -> LONG_CLIP_MS
        durationMs <= SHORT_CLIP_MAX_MS -> SHORT_CLIP_TARGET_MS
        durationMs <= LONG_CLIP_MIN_MS -> null
        else -> LONG_CLIP_MS
    }
}

/**
 * Shuffle-without-immediate-repeat deck of video URLs, mirroring [SlideshowDeck].
 * Each cycle plays every video once; the same video is never played twice in a row
 * across cycle boundaries when more than one video exists.
 */
internal const val VIDEO_WALLPAPER_MAX_HISTORY = 50

internal class VideoWallpaperDeck(private val random: Random = Random.Default) {
    private var order: MutableList<String> = mutableListOf()
    private var index = 0
    private var lastShown: String? = null
    private val history = ArrayList<String>()
    private var historyIndex = -1

    val size: Int get() = order.size

    /**
     * Replace the video list. Keeps the current cycle and swipe history if the set of URLs is unchanged;
     * otherwise starts a fresh shuffled cycle and clears the history.
     */
    fun setVideos(urls: List<String>) {
        val distinct = urls.distinct()
        if (distinct.toSet() == order.toSet() && order.isNotEmpty()) return
        order = distinct.toMutableList()
        shuffleCycle(avoidFirst = lastShown)
        index = 0
        history.clear()
        historyIndex = -1
    }

    /** Video currently shown (the history cursor), or null before the first video. */
    fun current(): String? = history.getOrNull(historyIndex)

    /**
     * Next video. If the user went back with [previous], walks forward through the history first;
     * otherwise draws the next video of the shuffled cycle (never the same video twice in a row)
     * and appends it to the history (keeping at most [VIDEO_WALLPAPER_MAX_HISTORY] entries).
     */
    fun next(): String? {
        if (historyIndex >= 0 && historyIndex < history.lastIndex) {
            historyIndex++
            val url = history[historyIndex]
            lastShown = url
            return url
        }
        val url = drawNext() ?: return null
        history.add(url)
        while (history.size > VIDEO_WALLPAPER_MAX_HISTORY) history.removeAt(0)
            historyIndex = history.lastIndex
        historyIndex = history.lastIndex
        lastShown = url
        return url
    }

    /** Previous video in the history, or null when already at the oldest remembered video. */
    fun previous(): String? {
        if (historyIndex <= 0) return null
        historyIndex--
        val url = history[historyIndex]
        lastShown = url
        return url
    }

    private fun drawNext(): String? {
        if (order.isEmpty()) return null
        if (index >= order.size) {
            shuffleCycle(avoidFirst = lastShown)
            index = 0
        }
        return order[index++]
    }

    private fun shuffleCycle(avoidFirst: String?) {
        if (order.size <= 1) return
        order.shuffle(random)
        if (avoidFirst != null && order[0] == avoidFirst) {
            val swapWith = 1 + random.nextInt(order.size - 1)
            val tmp = order[0]
            order[0] = order[swapWith]
            order[swapWith] = tmp
        }
    }
}
