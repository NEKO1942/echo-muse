package jp.nuits.echomuse.ui

internal data class LyricWord(val startMs: Long, val lengthMs: Long, val text: String)
internal data class LyricLine(val timeMs: Long?, val text: String, val words: List<LyricWord> = emptyList())

/** Supports standard LRC timestamps, repeated timestamps and the offset tag. */
internal fun parseSpotifyLyrics(source: String): List<LyricLine> {
    val timestamp = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    val offsetTag = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)
    val offset = offsetTag.find(source)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val timed = mutableListOf<LyricLine>()
    val plain = mutableListOf<LyricLine>()
    for (raw in source.removePrefix("\uFEFF").lineSequence()) {
        val matches = timestamp.findAll(raw).toList()
        val text = timestamp.replace(raw, "").trim()
        if (matches.isNotEmpty()) {
            for (match in matches) {
                val minutes = match.groupValues[1].toLong()
                val seconds = match.groupValues[2].toLong()
                if (seconds >= 60) continue
                val millis = match.groupValues[3].padEnd(3, '0').toLongOrNull() ?: 0L
                timed.add(LyricLine((minutes * 60_000 + seconds * 1000 + millis - offset).coerceAtLeast(0), text))
            }
        } else if (text.isNotEmpty() && !text.startsWith("[")) {
            plain.add(LyricLine(null, text))
        }
    }
    return if (timed.isNotEmpty()) timed.sortedBy { it.timeMs } else plain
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
