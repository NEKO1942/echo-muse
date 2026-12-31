package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class PostWakeUtteranceBufferTest {
    private val frameSamples = 960 // 40 ms at 24 kHz

    private fun silence(amplitude: Int = 20): ByteArray = tone(amplitude)

    private fun tone(amplitude: Int): ByteArray {
        val out = ByteArray(frameSamples * 2)
        for (i in 0 until frameSamples) {
            val v = (sin(i * 0.3) * amplitude).toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun feed(b: PostWakeUtteranceBuffer, frame: ByteArray, count: Int): PostWakeCaptureState {
        var s = b.state
        repeat(count) { s = b.offer(frame) }
        return s
    }

    @Test
    fun noSpeechTimesOutEarly() {
        val b = PostWakeUtteranceBuffer()
        val s = feed(b, silence(), 30) // 1.2 s
        assertEquals(PostWakeCaptureState.NO_SPEECH, s)
        assertTrue(b.elapsedMs <= 1_240L)
        assertFalse(b.hasSpeech)
    }

    @Test
    fun stillCollectingBeforeNoSpeechTimeout() {
        val b = PostWakeUtteranceBuffer()
        assertEquals(PostWakeCaptureState.COLLECTING, feed(b, silence(), 25)) // 1.0 s
    }

    @Test
    fun speechThenTrailingSilenceEndsReady() {
        val b = PostWakeUtteranceBuffer()
        feed(b, silence(), 5)
        feed(b, tone(6000), 15) // 600 ms speech
        assertEquals(PostWakeCaptureState.COLLECTING, b.state)
        val s = feed(b, silence(), 12) // 480 ms silence
        assertEquals(PostWakeCaptureState.READY, s)
        // ends well before the 2.6 s cap: 5 + 15 + ~12 frames
        assertTrue(b.elapsedMs < 1_400L)
    }

    @Test
    fun trailingSilenceShorterThanThresholdKeepsCollecting() {
        val b = PostWakeUtteranceBuffer()
        feed(b, tone(6000), 10)
        feed(b, silence(), 8) // 320 ms
        assertEquals(PostWakeCaptureState.COLLECTING, b.state)
        feed(b, tone(6000), 3)
        feed(b, silence(), 8)
        assertEquals(PostWakeCaptureState.COLLECTING, b.state)
    }

    @Test
    fun continuousSpeechStopsAtMaxWindow() {
        val b = PostWakeUtteranceBuffer()
        val s = feed(b, tone(6000), 80)
        assertEquals(PostWakeCaptureState.READY, s)
        assertTrue(b.elapsedMs in 2_600L..2_640L)
    }

    @Test
    fun finishedBufferIgnoresFurtherFrames() {
        val b = PostWakeUtteranceBuffer()
        feed(b, silence(), 30)
        val before = b.elapsedMs
        assertEquals(PostWakeCaptureState.NO_SPEECH, b.offer(tone(6000)))
        assertEquals(before, b.elapsedMs)
    }

    @Test
    fun resampleProducesTwoThirdsOfSamples() {
        val pcm = ByteArray(2400 * 2) // 100 ms at 24 kHz
        val out = PostWakeUtteranceBuffer.resample24kTo16k(pcm)
        assertEquals(1600 * 2, out.size)
        val b = PostWakeUtteranceBuffer()
        feed(b, tone(3000), 10)
        assertEquals(10 * 640 * 2, b.pcm16k().size)
        assertEquals(10 * frameSamples * 2, b.pcm24k().size)
    }
}
