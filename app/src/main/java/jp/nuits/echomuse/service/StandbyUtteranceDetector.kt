package jp.nuits.echomuse.service

import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Standby voice-activity detector that cuts out complete utterances (e.g. 「アレクサ、パソコンつけて」)
 * from the 24 kHz 16-bit mono mic stream while the device is idle.
 *
 * - Keeps a ~300 ms pre-speech ring buffer so the beginning of the first word is not clipped.
 * - Starts recording when the frame level exceeds the speech threshold.
 * - Finishes after ~480 ms of trailing silence or ~3.8 s total.
 * - Drops utterances with less than ~0.7 s of active speech (short noises).
 *
 * Pure Kotlin so it is unit-testable. Not thread-safe; call from the audio thread only.
 */
internal class StandbyUtteranceDetector(
    private val sampleRateHz: Int = 24_000,
    private val preRollMs: Long = 300L,
    private val trailingSilenceMs: Long = 480L,
    private val maxUtteranceMs: Long = 3_800L,
    private val minActiveSpeechMs: Long = 700L,
    private val absoluteSpeechRms: Double = 700.0,
    private val noiseMultiplier: Double = 3.0,
) {
    private val preRoll = ArrayDeque<ByteArray>()
    private var preRollMsStored = 0L
    private val recorded = ArrayList<ByteArray>()
    private var recordedMs = 0L
    private var activeSpeechMs = 0L
    private var silenceMs = 0L
    private var recording = false
    private var noiseFloor = Double.MAX_VALUE

    val isRecording: Boolean get() = recording
    var lastActiveSpeechMs: Long = 0L
        private set
    var lastDiscardedShort = false
        private set

    fun reset() {
        preRoll.clear()
        preRollMsStored = 0L
        recorded.clear()
        recordedMs = 0L
        activeSpeechMs = 0L
        silenceMs = 0L
        recording = false
    }

    private fun frameMs(frame: ByteArray): Long = (frame.size / 2).toLong() * 1000L / sampleRateHz

    /**
     * Feeds one frame. Returns 16 kHz PCM of a completed utterance, or null.
     * [lastDiscardedShort] is set when a finished segment was dropped as too short.
     */
    fun offer(frame: ByteArray): ByteArray? {
        lastDiscardedShort = false
        if (frame.size < 2) return null
        val ms = frameMs(frame)
        val rms = rms(frame)
        if (!recording && rms < absoluteSpeechRms && rms < noiseFloor) noiseFloor = rms
        val threshold = if (noiseFloor == Double.MAX_VALUE) absoluteSpeechRms else maxOf(absoluteSpeechRms, noiseFloor * noiseMultiplier)
        val voiced = rms >= threshold

        if (!recording) {
            if (voiced) {
                recording = true
                recorded.clear()
                for (f in preRoll) recorded += f
                recorded += frame.copyOf()
                recordedMs = preRollMsStored + ms
                activeSpeechMs = ms
                silenceMs = 0L
                preRoll.clear()
                preRollMsStored = 0L
                return null
            }
            preRoll.addLast(frame.copyOf())
            preRollMsStored += ms
            while (preRollMsStored > preRollMs && preRoll.isNotEmpty()) {
                preRollMsStored -= frameMs(preRoll.removeFirst())
            }
            return null
        }

        recorded += frame.copyOf()
        recordedMs += ms
        if (voiced) {
            activeSpeechMs += ms
            silenceMs = 0L
        } else {
            silenceMs += ms
        }
        if (silenceMs >= trailingSilenceMs || recordedMs >= maxUtteranceMs) {
            return finish()
        }
        return null
    }

    private fun finish(): ByteArray? {
        val active = activeSpeechMs
        lastActiveSpeechMs = active
        val out = ByteArrayOutputStream()
        for (f in recorded) out.write(f)
        reset()
        if (active < minActiveSpeechMs) {
            lastDiscardedShort = true
            return null
        }
        return resample24kTo16k(out.toByteArray())
    }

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

/**
 * Decides whether a finished standby utterance may be sent, and whether a reply may be spoken.
 * Pure Kotlin for unit tests.
 */
internal class StandbyCommandGate(private val cooldownMs: Long = 4_000L) {
    private var inFlight = false
    private var cooldownUntilMs = 0L

    @Synchronized
    fun tryStartRequest(nowMs: Long): Boolean {
        if (inFlight || nowMs < cooldownUntilMs) return false
        inFlight = true
        return true
    }

    @Synchronized
    fun finishRequest(nowMs: Long, matched: Boolean) {
        inFlight = false
        if (matched) cooldownUntilMs = nowMs + cooldownMs
    }

    /** A match may be acted on only while still in standby and not in a Muse call. */
    fun shouldSpeak(matched: Boolean, command: String, callActive: Boolean, standby: Boolean, replyActive: Boolean): Boolean =
        matched && command == "wol_pc" && !callActive && standby && !replyActive
}
