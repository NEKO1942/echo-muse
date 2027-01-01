package jp.nuits.echomuse.ui

internal data class LyricWord(val startMs: Long, val lengthMs: Long, val text: String)
internal data class LyricLine(val timeMs: Long?, val text: String, val words: List<LyricWord> = emptyList())

/** Convert LyricsDB timing to the display model, optionally retaining word timing. */
internal fun lyricsDbLinesForDisplay(
    result: jp.nuits.echomuse.service.LyricsDbResult.Found,
    wordSync: Boolean,
): List<LyricLine> {
    if (result.lines.isEmpty()) {
        return result.plain.orEmpty().lineSequence().filter { it.isNotBlank() }
            .map { LyricLine(null, it.trim()) }.toList()
    }
    return result.lines.mapNotNull { line ->
        val words = line.words.map { LyricWord(it.startMs, it.lengthMs, it.text) }
        if (words.isEmpty()) null else LyricLine(
            words.minOf { it.startMs }, words.joinToString("") { it.text },
            if (wordSync) words else emptyList(),
        )
    }
}

internal fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var low = 0
    var high = lines.lastIndex
    var result = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        val time = lines[mid].timeMs ?: return -1
        if (time <= positionMs) {
            result = mid
            low = mid + 1
        } else high = mid - 1
    }
    return result
}
