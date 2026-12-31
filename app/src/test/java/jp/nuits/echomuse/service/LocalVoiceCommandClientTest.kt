package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalVoiceCommandClientTest {
    @Test
    fun parsesMatchedReply() {
        val r = parseLocalVoiceCommandResponse(
            """{"matched": true, "command": "wol_pc", "transcript": "パソコン つけ て", "reply": "パソコンの電源を入れました。", "elapsed_ms": 1100}"""
        )
        assertTrue(r.matched)
        assertEquals("wol_pc", r.command)
        assertEquals("パソコン つけ て", r.transcript)
        assertEquals("パソコンの電源を入れました。", r.reply)
    }

    @Test
    fun matchedWithoutReplyUsesDefaultReply() {
        val r = parseLocalVoiceCommandResponse("""{"matched": true, "command": "wol_pc"}""")
        assertTrue(r.matched)
        assertEquals(DEFAULT_WOL_REPLY, r.reply)
    }

    @Test
    fun parsesNonMatch() {
        val r = parseLocalVoiceCommandResponse("""{"matched": false, "transcript": "明日 の 天気 は", "elapsed_ms": 1200}""")
        assertFalse(r.matched)
        assertEquals("明日 の 天気 は", r.transcript)
    }

    @Test
    fun malformedOrEmptyIsNoMatch() {
        assertFalse(parseLocalVoiceCommandResponse("").matched)
        assertFalse(parseLocalVoiceCommandResponse(null).matched)
        assertFalse(parseLocalVoiceCommandResponse("not json").matched)
        assertFalse(parseLocalVoiceCommandResponse("""{"matched": """).matched)
        assertFalse(parseLocalVoiceCommandResponse("[]").matched)
        assertFalse(parseLocalVoiceCommandResponse("{}").matched)
    }

    @Test
    fun unreachableServerFailsOpen() {
        // Port 9 on localhost refuses quickly; any error must return no match.
        val client = LocalVoiceCommandClient("http://127.0.0.1:9/api/voice-command", 500, 500)
        assertFalse(client.check(ByteArray(3200)).matched)
        assertFalse(client.check(ByteArray(0)).matched)
    }
}
