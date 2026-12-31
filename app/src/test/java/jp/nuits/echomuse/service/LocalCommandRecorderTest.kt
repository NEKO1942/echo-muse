package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class LocalCommandRecorderTest {
    private fun tone(amplitude: Int): ByteArray {
        val out = ByteArray(960 * 2)
        for (i in 0 until 960) {
            val v = (sin(i * 0.3) * amplitude).toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun feed(r: LocalCommandRecorder, frame: ByteArray, count: Int): LocalCommandRecordState {
        var s = r.state
        repeat(count) { s = r.offer(frame) }
        return s
    }

    private fun durationMs(pcm: ByteArray) = (pcm.size / 2).toLong() * 1000L / 16_000L

    @Test
    fun noSpeechStillFinishesAfterWaitWindowAndKeepsAudio() {
        val r = LocalCommandRecorder()
        assertEquals(LocalCommandRecordState.RECORDING, feed(r, tone(15), 80)) // 3.2 s: still listening
        val s = feed(r, tone(15), 60)
        assertEquals(LocalCommandRecordState.DONE, s)
        assertFalse(r.speechStarted)
        assertTrue(r.elapsedMs in 5_500L..5_540L)
        assertTrue(durationMs(r.pcm16k()) >= 5_500L)
    }

    @Test
    fun speechThenTrailingSilenceEndsRecording() {
        val r = LocalCommandRecorder()
        feed(r, tone(15), 10)
        feed(r, tone(4000), 25) // 1 s command
        assertTrue(r.speechStarted)
        assertEquals(LocalCommandRecordState.RECORDING, feed(r, tone(15), 15)) // 600 ms
        assertEquals(LocalCommandRecordState.DONE, feed(r, tone(15), 2)) // 680 ms
        assertTrue(r.elapsedMs < 2_200L)
    }

    @Test
    fun quietSpeechAboveLowThresholdIsDetected() {
        val r = LocalCommandRecorder()
        feed(r, tone(10), 5)
        feed(r, tone(500), 20)
        assertTrue(r.speechStarted)
    }

    @Test
    fun continuousSpeechStopsAtMaxLength() {
        val r = LocalCommandRecorder()
        val s = feed(r, tone(4000), 170)
        assertEquals(LocalCommandRecordState.DONE, s)
        assertTrue(r.elapsedMs in 6_500L..6_540L)
    }

    @Test
    fun preRollIsIncluded() {
        val r = LocalCommandRecorder()
        r.addPreRoll(List(7) { tone(15) })
        feed(r, tone(15), 140)
        assertEquals(LocalCommandRecordState.DONE, r.state)
        assertTrue(durationMs(r.pcm16k()) >= 5_500L + 280L - 40L)
    }
}
