package jp.nuits.echomuse.service

import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

internal enum class PostWakeCaptureState {
    /** Still listening for the utterance after the wake word. */
    COLLECTING,
    /** No speech began within the no-speech timeout: the user only said the wake word. */
    NO_SPEECH,
    /** Speech was captured and ended (trailing silence) or the window reached its cap. */
    READY,
}

/**
 * Collects the short utterance spoken right after the wake word so it can be checked for a
 * local command (e.g. "パソコンつけて") before a Muse call is started.
 *
 * Input frames are 24 kHz 16-bit mono little-endian PCM. Pure Kotlin so it is unit-testable.
 */
internal class PostWakeUtteranceBuffer(
    private val sampleRateHz: Int = 24_000,
    private val noSpeechTimeoutMs: Long = 1_200L,
    private val trailingSilenceMs: Long = 450L,
    private val maxWindowMs: Long = 2_600L,
    private val absoluteSpeechRms: Double = 700.0,
    private val noiseMultiplier: Double = 3.0,
) {
    private val frames = ArrayList<ByteArray>()
    private var totalMs = 0L
    private var speechMs = 0L
    private var silenceMs = 0L
    private var speechStarted = false
    private var noiseFloor = Double.MAX_VALUE
    var state: PostWakeCaptureState = PostWakeCaptureState.COLLECTING
        private set

    val elapsedMs: Long get() = totalMs
    val hasSpeech: Boolean get() = speechStarted

    fun offer(frame: ByteArray): PostWakeCaptureState {
        if (state != PostWakeCaptureState.COLLECTING) return state
        if (frame.size < 2) return state
        frames += frame.copyOf()
        val frameMs = (frame.size / 2).toLong() * 1000L / sampleRateHz
        totalMs += frameMs
        val rms = rms(frame)
        // Track the quietest frame as the noise floor so steady fan noise does not count as speech.
        // Only frames quieter than the absolute threshold update the floor, so an utterance that
        // starts immediately after the wake word is not mistaken for background noise.
        if (rms < absoluteSpeechRms && rms < noiseFloor) noiseFloor = rms
        val threshold = if (noiseFloor == Double.MAX_VALUE) absoluteSpeechRms else maxOf(absoluteSpeechRms, noiseFloor * noiseMultiplier)
        val voiced = rms >= threshold
        if (!speechStarted) {
            if (voiced) {
                speechMs += frameMs
                // Require ~80 ms of voice before declaring speech, to ignore clicks.
                if (speechMs >= 80L) speechStarted = true
            } else {
                speechMs = 0L
            }
            if (!speechStarted && totalMs >= noSpeechTimeoutMs) {
                state = PostWakeCaptureState.NO_SPEECH
                return state
            }
        } else {
            if (voiced) silenceMs = 0L else silenceMs += frameMs
            if (silenceMs >= trailingSilenceMs) {
                state = PostWakeCaptureState.READY
                return state
            }
        }
        if (totalMs >= maxWindowMs) {
            state = if (speechStarted) PostWakeCaptureState.READY else PostWakeCaptureState.NO_SPEECH
        }
        return state
    }

    /** Concatenated 24 kHz PCM of everything captured since the wake word. */
    fun pcm24k(): ByteArray {
        val out = ByteArrayOutputStream()
        for (f in frames) out.write(f)
        return out.toByteArray()
    }

    fun frames24k(): List<ByteArray> = frames.map { it.copyOf() }

    /** Captured audio resampled to 16 kHz mono PCM16 for the voice command server. */
    fun pcm16k(): ByteArray = resample24kTo16k(pcm24k())

    companion object {
        fun rms(frame: ByteArray): Double {
            val n = frame.size / 2
            if (n == 0) return 0.0
            var sum = 0.0
            for (i in 0 until n) {
                val lo = frame[i * 2].toInt() and 0xFF
                val hi = frame[i * 2 + 1].toInt()
                val s = ((hi shl 8) or lo).toShort().toInt()
                sum += s.toDouble() * s.toDouble()
            }
            return sqrt(sum / n)
        }

        /** Linear-interpolation resample of 24 kHz PCM16LE mono to 16 kHz (ratio 2/3). */
        fun resample24kTo16k(pcm: ByteArray): ByteArray {
            val inSamples = pcm.size / 2
            if (inSamples == 0) return ByteArray(0)
            fun sample(i: Int): Int {
                val idx = i.coerceIn(0, inSamples - 1)
                val lo = pcm[idx * 2].toInt() and 0xFF
                val hi = pcm[idx * 2 + 1].toInt()
                return ((hi shl 8) or lo).toShort().toInt()
            }
            val outSamples = (inSamples.toLong() * 2L / 3L).toInt()
            val out = ByteArray(outSamples * 2)
            for (o in 0 until outSamples) {
                // input position = o * 24000 / 16000 = o * 1.5
                val posNum = o * 3
                val i = posNum / 2
                val frac = if (posNum % 2 == 0) 0.0 else 0.5
                val s0 = sample(i)
                val s1 = sample(i + 1)
                val v = (s0 + (s1 - s0) * frac).toInt().coerceIn(-32768, 32767)
                out[o * 2] = (v and 0xFF).toByte()
                out[o * 2 + 1] = ((v shr 8) and 0xFF).toByte()
            }
            return out
        }
    }
}
