package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VideoWallpaperDeckTest {
    private val base = "http://192.168.1.5:18890"

    @Test fun parsesRelativeUrlsIntoAbsoluteUrls() {
        val json = """{"videos": [
            {"name": "kokonae.mp4", "url": "/videos/kokonae.mp4"},
            {"name": "hifumi (swimsuit).mp4", "url": "/videos/hifumi%20%28swimsuit%29.mp4"}
        ]}"""
        assertEquals(
            listOf(
                "http://192.168.1.5:18890/videos/kokonae.mp4",
                "http://192.168.1.5:18890/videos/hifumi%20%28swimsuit%29.mp4",
            ),
            parseVideoListJson(base, json),
        )
    }

    @Test fun joinsRelativeUrlsAndKeepsAbsoluteUrls() {
        val json = """{"videos": [
            {"name": "a.mp4", "url": "videos/a.mp4"},
            {"name": "b.mp4", "url": "http://example.local:18890/videos/b.mp4"},
            {"name": "c.mp4", "url": "/videos/sub/c.mp4"}
        ]}"""
        assertEquals(
            listOf(
                "http://192.168.1.5:18890/videos/a.mp4",
                "http://example.local:18890/videos/b.mp4",
                "http://192.168.1.5:18890/videos/sub/c.mp4",
            ),
            parseVideoListJson("$base/", json),
        )
    }

    @Test fun fallsBackToNameWhenUrlMissingAndEncodesIt() {
        val json = """{"videos": [{"name": "nodoka hot spring.mp4"}, {"name": "日本語.mp4"}]}"""
        assertEquals(
            listOf(
                "http://192.168.1.5:18890/videos/nodoka%20hot%20spring.mp4",
                "http://192.168.1.5:18890/videos/%E6%97%A5%E6%9C%AC%E8%AA%9E.mp4",
            ),
            parseVideoListJson(base, json),
        )
    }

    @Test fun emptyOrInvalidJsonYieldsEmptyList() {
        assertTrue(parseVideoListJson(base, "").isEmpty())
        assertTrue(parseVideoListJson(base, "not json").isEmpty())
        assertTrue(parseVideoListJson(base, "[]").isEmpty())
        assertTrue(parseVideoListJson(base, "{}").isEmpty())
        assertTrue(parseVideoListJson(base, """{"videos": []}""").isEmpty())
        assertTrue(parseVideoListJson(base, """{"videos": "x"}""").isEmpty())
        assertTrue(parseVideoListJson(base, """{"videos": [1, "a", {}]}""").isEmpty())
    }

    @Test fun duplicateUrlsAreListedOnce() {
        val json = """{"videos": [
            {"name": "a.mp4", "url": "/videos/a.mp4"},
            {"name": "a.mp4", "url": "/videos/a.mp4"}
        ]}"""
        assertEquals(1, parseVideoListJson(base, json).size)
    }

    @Test fun emptyDeckReturnsNull() {
        val deck = VideoWallpaperDeck(Random(1))
        assertEquals(0, deck.size)
        assertNull(deck.next())
    }

    @Test fun eachCyclePlaysEveryVideoExactlyOnce() {
        val urls = (1..7).map { "$base/videos/v$it.mp4" }
        val deck = VideoWallpaperDeck(Random(42))
        deck.setVideos(urls)
        repeat(5) {
            val cycle = (1..7).map { deck.next()!! }
            assertEquals(urls.toSet(), cycle.toSet())
            assertEquals(7, cycle.size)
        }
    }

    @Test fun neverRepeatsSameVideoBackToBackAcrossCycles() {
        val urls = (1..4).map { "$base/videos/v$it.mp4" }
        for (seed in 0 until 50) {
            val deck = VideoWallpaperDeck(Random(seed))
            deck.setVideos(urls)
            var prev: String? = null
            repeat(200) {
                val cur = deck.next()!!
                assertTrue("seed=$seed repeated $cur", cur != prev)
                prev = cur
            }
        }
    }

    @Test fun singleVideoIsPlayedRepeatedly() {
        val deck = VideoWallpaperDeck(Random(3))
        deck.setVideos(listOf("$base/videos/only.mp4"))
        repeat(3) { assertEquals("$base/videos/only.mp4", deck.next()) }
    }

    @Test fun unchangedListKeepsCycleWhileChangedListReloads() {
        val deck = VideoWallpaperDeck(Random(9))
        val urls = (1..5).map { "$base/videos/v$it.mp4" }
        deck.setVideos(urls)
        deck.next()
        deck.setVideos(urls.reversed())
        assertEquals(5, deck.size)
        val rest = (1..4).map { deck.next()!! }
        assertEquals(4, rest.toSet().size)
        deck.setVideos(urls + "$base/videos/new.mp4")
        assertEquals(6, deck.size)
        deck.setVideos(emptyList())
        assertEquals(0, deck.size)
        assertNull(deck.next())
    }

    @Test fun timingLoopsShortClipsAndCapsLongClips() {
        assertTrue(VideoWallpaperTiming.shouldLoop(3_350))
        assertFalse(VideoWallpaperTiming.shouldLoop(30_000))
        assertEquals(20_000L, VideoWallpaperTiming.advanceAfterMs(3_350))
        assertNull(VideoWallpaperTiming.advanceAfterMs(53_400))
        assertEquals(45_000L, VideoWallpaperTiming.advanceAfterMs(120_000))
        assertEquals(45_000L, VideoWallpaperTiming.advanceAfterMs(0))
    }

    @Test fun previousWalksBackThroughHistoryAndNextReplaysIt() {
        val urls = (1..6).map { "$base/videos/h$it.mp4" }
        val deck = VideoWallpaperDeck(Random(11))
        deck.setVideos(urls)
        assertNull(deck.previous())
        val first = deck.next()!!
        assertEquals(first, deck.current())
        val second = deck.next()!!
        assertEquals(first, deck.previous())
        assertEquals(first, deck.current())
        assertEquals(second, deck.next())
        assertEquals(second, deck.current())
        deck.next()
        deck.previous()
        assertEquals(first, deck.previous())
        assertNull(deck.previous())
        assertEquals(first, deck.current())
        assertEquals(second, deck.next())
    }

    @Test fun previousAtBeginningReturnsNull() {
        val deck = VideoWallpaperDeck(Random(2))
        assertNull(deck.previous())
        assertNull(deck.current())
        deck.setVideos(listOf("$base/videos/a.mp4", "$base/videos/b.mp4"))
        deck.next()
        assertNull(deck.previous())
    }

    @Test fun changingVideoListClearsHistoryButSameListKeepsIt() {
        val urls = (1..4).map { "$base/videos/r$it.mp4" }
        val deck = VideoWallpaperDeck(Random(4))
        deck.setVideos(urls)
        val first = deck.next()!!
        deck.next()
        deck.setVideos(urls.reversed())
        assertEquals(first, deck.previous())
        deck.setVideos(urls + "$base/videos/new.mp4")
        assertNull(deck.current())
        assertNull(deck.previous())
        deck.next()
        assertNull(deck.previous())
    }

    @Test fun historyIsCappedAtFifty() {
        val urls = (1..5).map { "$base/videos/c$it.mp4" }
        val deck = VideoWallpaperDeck(Random(8))
        deck.setVideos(urls)
        var prev = deck.next()!!
        repeat(120) {
            val cur = deck.next()!!
            assertTrue(cur != prev)
            prev = cur
        }
        var steps = 0
        while (deck.previous() != null) steps++
        assertEquals(VIDEO_WALLPAPER_MAX_HISTORY - 1, steps)
    }
}
