package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyNowPlayingParserTest {
    @Test
    fun readsItemIdForLocalLyrics() {
        val body = """{"currently_playing_type":"track","item":{"id":"abc123","name":"Song"}}"""
        assertEquals("abc123", parseCurrentlyPlayingJson(body, 0L)?.itemId)
    }

    @Test
    fun playingTrackJoinsArtistsAndPicksImageClosestTo300() {
        val body = """
            {
              "is_playing": true,
              "progress_ms": 42000,
              "currently_playing_type": "track",
              "item": {
                "type": "track",
                "name": "Blue Archive",
                "duration_ms": 200000,
                "artists": [{"name": "Mitsukiyo"}, {"name": "Guest"}],
                "album": {
                  "images": [
                    {"url": "https://img/640", "width": 640, "height": 640},
                    {"url": "https://img/300", "width": 300, "height": 300},
                    {"url": "https://img/64", "width": 64, "height": 64}
                  ]
                }
              }
            }
        """.trimIndent()
        val track = parseCurrentlyPlayingJson(body, 1234L)!!
        assertEquals("Blue Archive", track.trackName)
        assertEquals("Mitsukiyo, Guest", track.artistName)
        assertEquals("https://img/300", track.artworkUrl)
        assertTrue(track.isPlaying)
        assertEquals(42000L, track.progressMs)
        assertEquals(200000L, track.durationMs)
        assertEquals(1234L, track.updatedAtMs)
    }

    @Test
    fun trackFallsBackToFirstImageWhenWidthsMissing() {
        val body = """
            {"is_playing": true, "currently_playing_type": "track",
             "item": {"name": "Song", "artists": [{"name": "A"}],
                      "album": {"images": [{"url": "https://img/first"}, {"url": "https://img/second"}]}}}
        """.trimIndent()
        assertEquals("https://img/first", parseCurrentlyPlayingJson(body, 0L)!!.artworkUrl)
    }

    @Test
    fun pausedTrackIsReturnedWithIsPlayingFalse() {
        val body = """
            {"is_playing": false, "progress_ms": 1000, "currently_playing_type": "track",
             "item": {"name": "Song", "duration_ms": 10000, "artists": [{"name": "A"}], "album": {"images": []}}}
        """.trimIndent()
        val track = parseCurrentlyPlayingJson(body, 5L)!!
        assertEquals(false, track.isPlaying)
        assertEquals("Song", track.trackName)
        assertEquals("A", track.artistName)
        assertEquals(1000L, track.progressMs)
        assertEquals(10000L, track.durationMs)
    }

    @Test
    fun blankOrEmptyReturnsNull() {
        assertNull(parseCurrentlyPlayingJson("", 0L))
        assertNull(parseCurrentlyPlayingJson("   ", 0L))
        assertNull(parseCurrentlyPlayingJson("{}", 0L))
        assertNull(parseCurrentlyPlayingJson("not json", 0L))
        assertNull(parseCurrentlyPlayingJson("""{"is_playing": true, "item": null}""", 0L))
    }

    @Test
    fun episodeUsesShowNameAndImages() {
        val body = """
            {
              "is_playing": true,
              "progress_ms": 5000,
              "currently_playing_type": "episode",
              "item": {
                "type": "episode",
                "name": "Episode 1",
                "duration_ms": 600000,
                "images": [],
                "show": {
                  "name": "My Show",
                  "images": [
                    {"url": "https://img/show640", "width": 640},
                    {"url": "https://img/show300", "width": 300}
                  ]
                }
              }
            }
        """.trimIndent()
        val ep = parseCurrentlyPlayingJson(body, 7L)!!
        assertEquals("Episode 1", ep.trackName)
        assertEquals("My Show", ep.artistName)
        assertEquals("https://img/show300", ep.artworkUrl)
        assertEquals(5000L, ep.progressMs)
        assertEquals(600000L, ep.durationMs)
    }
}
