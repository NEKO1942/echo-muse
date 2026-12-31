package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class StandbyUtteranceDetectorTest {
    private val frameSamples = 960 // 40 ms at 24 kHz

    private fun tone(amplitude: Int): ByteArray {
        val out = ByteArray(frameSamples * 2)
        for (i in 0 until frameSamples) {
            val v = (sin(i * 0.3) * amplitude).toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun silence() = tone(20)
    private fun speech() = tone(6000)

    private fun feed(d: StandbyUtteranceDetector, frame: ByteArray, count: Int): ByteArray? {
        var out: ByteArray? = null
        repeat(count) {
            val r = d.offer(frame)
            if (r != null) out = r
        }
        return out
    }

    private fun durationMs16k(pcm: ByteArray) = (pcm.size / 2).toLong() * 1000L / 16_000L

    @Test
    fun preSpeechRingBufferKeepsAudioBeforeSpeechStart() {
        val d = StandbyUtteranceDetector()
        feed(d, silence(), 25) // 1 s of leading silence, ring keeps ~300 ms
        feed(d, speech(), 25) // 1 s speech
        val out = feed(d, silence(), 13) // ~520 ms trailing silence
        assertNotNull(out)
        val ms = durationMs16k(out!!)
        // ~300 ms pre-roll + 1000 ms speech + ~480 ms trailing silence
        assertTrue("duration=$ms", ms in 1_700L..1_860L)
    }

    @Test
    fun shortNoiseBurstIsDiscarded() {
        val d = StandbyUtteranceDetector()
        feed(d, silence(), 10)
        feed(d, speech(), 8) // 320 ms noise
        val out = feed(d, silence(), 13)
        assertNull(out)
        assertEquals(320L, d.lastActiveSpeechMs)
        assertFalse(d.isRecording)
    }

    @Test
    fun trailingSilenceEndsUtterance() {
        val d = StandbyUtteranceDetector()
        feed(d, speech(), 25)
        assertTrue(d.isRecording)
        assertNull(feed(d, silence(), 10)) // 400 ms silence: not yet
        assertTrue(d.isRecording)
        val out = feed(d, silence(), 2) // 480 ms
        assertNotNull(out)
        assertFalse(d.isRecording)
    }

    @Test
    fun continuousSpeechStopsAtMaxLength() {
        val d = StandbyUtteranceDetector()
        val out = feed(d, speech(), 95) // 3.8 s
        assertNotNull(out)
        val ms = durationMs16k(out!!)
        assertTrue("duration=$ms", ms in 3_800L..3_840L)
        assertFalse(d.isRecording)
    }

    @Test
    fun resetDropsPartialUtterance() {
        val d = StandbyUtteranceDetector()
        feed(d, speech(), 25)
        d.reset()
        assertFalse(d.isRecording)
        assertNull(feed(d, silence(), 13))
    }

    @Test
    fun gateDropsWhileInFlightAndDuringCooldown() {
        val gate = StandbyCommandGate(4_000L)
        assertTrue(gate.tryStartRequest(0L))
        assertFalse(gate.tryStartRequest(100L))
        gate.finishRequest(1_000L, matched = true)
        assertFalse(gate.tryStartRequest(4_999L))
        assertTrue(gate.tryStartRequest(5_000L))
        gate.finishRequest(6_000L, matched = false)
        assertTrue(gate.tryStartRequest(6_100L))
    }

    @Test
    fun speaksOnlyWhenMatchedAndStillInStandby() {
        val gate = StandbyCommandGate()
        assertTrue(gate.shouldSpeak(true, "wol_pc", callActive = false, standby = true, replyActive = false))
        assertFalse(gate.shouldSpeak(true, "wol_pc", callActive = true, standby = false, replyActive = false))
        assertFalse(gate.shouldSpeak(true, "wol_pc", callActive = false, standby = false, replyActive = false))
        assertFalse(gate.shouldSpeak(true, "wol_pc", callActive = false, standby = true, replyActive = true))
        assertFalse(gate.shouldSpeak(false, "", callActive = false, standby = true, replyActive = false))
        assertFalse(gate.shouldSpeak(true, "other", callActive = false, standby = true, replyActive = false))
    }
}
