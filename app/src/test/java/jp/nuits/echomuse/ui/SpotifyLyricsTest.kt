package jp.nuits.echomuse.ui

import jp.nuits.echomuse.service.LyricsDbLine
import jp.nuits.echomuse.service.LyricsDbResult
import jp.nuits.echomuse.service.LyricsDbWord
import org.junit.Assert.assertEquals
import org.junit.Test

class SpotifyLyricsTest {
    @Test fun keepsLineTimingWhenWordSyncIsOff() {
        val result = LyricsDbResult.Found(listOf(
            LyricsDbLine(listOf(LyricsDbWord(1000, 200, "First "), LyricsDbWord(1200, 300, "word"))),
            LyricsDbLine(listOf(LyricsDbWord(3000, 500, "Next"))),
        ))
        val lines = lyricsDbLinesForDisplay(result, false)
        assertEquals(listOf(LyricLine(1000, "First word"), LyricLine(3000, "Next")), lines)
        assertEquals(-1, activeLyricIndex(lines, 999))
        assertEquals(0, activeLyricIndex(lines, 1000))
        assertEquals(1, activeLyricIndex(lines, 3000))
        assertEquals(2, lyricsDbLinesForDisplay(result, true).first().words.size)
    }

    @Test fun displaysPlainLyricsWithoutTiming() {
        val lines = lyricsDbLinesForDisplay(LyricsDbResult.Found(emptyList(), "First line\nSecond line"), true)
        assertEquals(listOf(LyricLine(null, "First line"), LyricLine(null, "Second line")), lines)
        assertEquals(-1, activeLyricIndex(lines, 1000))
    }
    @Test fun wordSweepProgressIsClampedAndHandlesInstantWords() {
        val word = LyricWord(1000, 400, "word")
        assertEquals(0f, lyricWordProgress(word, 900), 0.001f)
        assertEquals(0.5f, lyricWordProgress(word, 1200), 0.001f)
        assertEquals(1f, lyricWordProgress(word, 1500), 0.001f)
        assertEquals(1f, lyricWordProgress(LyricWord(1000, 0, "word"), 1000), 0.001f)
    }
}
