package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LyricsDbClientTest {
    @Test fun parsesWordTimingAndKeepsSpaces() {
        val result = parseLyricsDbJson("""[[[1,1000,250,"First "],[1,1250,300,"word"],[2,1300,200,"back"]]]""")
        assertEquals(
            LyricsDbResult.Found(listOf(LyricsDbLine(listOf(
                LyricsDbWord(1000, 250, "First "), LyricsDbWord(1250, 300, "word")
            )))),
            result
        )
    }

    @Test fun supportsLineAndPlainLyrics() {
        assertEquals(
            LyricsDbResult.Found(listOf(LyricsDbLine(listOf(LyricsDbWord(1000, 900, "Line"))))),
            parseLyricsDbJson("""[[[1,1000,900,"Line"]]]""")
        )
        assertEquals(LyricsDbResult.Found(emptyList(), "Plain"), parseLyricsDbJson("""{"plain":"Plain"}"""))
        assertSame(LyricsDbResult.NotFound, parseLyricsDbJson("[]"))
        assertSame(LyricsDbResult.NetworkError, parseLyricsDbJson("invalid"))
    }
}
