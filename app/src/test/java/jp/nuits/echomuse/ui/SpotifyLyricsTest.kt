package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SpotifyLyricsTest {
    @Test fun parsesAndSortsRepeatedTimestampsWithOffset() {
        val lines = parseSpotifyLyrics("[offset:100]\n[00:12.34][00:02.5]Line\n[00:04]Next")
        assertEquals(listOf(2400L, 3900L, 12240L), lines.map { it.timeMs })
        assertEquals(listOf("Line", "Next", "Line"), lines.map { it.text })
        assertEquals(-1, activeLyricIndex(lines, 2399))
        assertEquals(0, activeLyricIndex(lines, 2400))
        assertEquals(1, activeLyricIndex(lines, 6000))
        assertEquals(2, activeLyricIndex(lines, 20000))
    }

    @Test fun supportsUntimedTextAndIgnoresMetadata() {
        val lines = parseSpotifyLyrics("[ar:Artist]\nFirst line\nSecond line")
        assertEquals(listOf(LyricLine(null, "First line"), LyricLine(null, "Second line")), lines)
        assertEquals(-1, activeLyricIndex(lines, 1000))
    }
}
