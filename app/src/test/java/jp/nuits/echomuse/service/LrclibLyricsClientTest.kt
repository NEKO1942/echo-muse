package jp.nuits.echomuse.service

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LrclibLyricsClientTest {
    private val track = SpotifyNowPlaying("Song", "Artist", null, true, 0, 180_000, 0)

    @Test fun prefersSyncedLyricsAndHandlesNulls() {
        val record = JSONObject().put("syncedLyrics", "[00:01.00] Line")
            .put("plainLyrics", JSONObject.NULL)
        assertEquals(LrclibResult.Found("[00:01.00] Line", null), parseLrclibRecord(record))
        assertSame(LrclibResult.NotFound, parseLrclibRecord(JSONObject()))
        assertSame(LrclibResult.Instrumental, parseLrclibRecord(JSONObject().put("instrumental", true)))
    }

    @Test fun searchRejectsDifferentVersionsAndPrefersSync() {
        fun record(title: String, duration: Int, synced: String?) = JSONObject()
            .put("trackName", title).put("artistName", "Artist").put("duration", duration)
            .put("syncedLyrics", synced ?: JSONObject.NULL).put("plainLyrics", "Line")
        val records = JSONArray().put(record("Song Live", 180, "wrong"))
            .put(record("Song", 200, "wrong duration"))
            .put(record("Song", 180, null)).put(record("Song", 181, "timed"))
        assertEquals(LrclibResult.Found("timed", "Line"), selectLrclibSearch(records, track))
    }
}
