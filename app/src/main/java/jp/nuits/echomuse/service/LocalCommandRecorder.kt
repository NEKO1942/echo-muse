package jp.nuits.echomuse.service

import java.io.ByteArrayOutputStream

internal enum class LocalCommandRecordState { RECORDING, DONE }

/**
 * Records the command spoken after 「アレクサ」 put the device into local command listening mode.
 * Input: 24 kHz 16-bit mono PCM frames. Output: 16 kHz PCM.
 *
 * - Keeps ~300 ms of audio from before recording started (passed in as pre-roll).
 * - Waits up to [speechWaitMs] for speech; if none is detected it still finishes at that point and
 *   the captured window is sent anyway (never silently dropped).
 * - After speech starts, finishes after [trailingSilenceMs] of silence or at [maxMs] total.
 */
internal class LocalCommandRecorder(
    private val sampleRateHz: Int = 24_000,
    private val speechWaitMs: Long = 5_500L,
    private val trailingSilenceMs: Long = 680L,
    private val maxMs: Long = 6_500L,
    private val absoluteSpeechRms: Double = 350.0,
) {
    private val frames = ArrayList<ByteArray>()
    private var totalMs = 0L
    private var silenceMs = 0L
    private var voicedRunMs = 0L
    var speechStarted = false
        private set
    var state = LocalCommandRecordState.RECORDING
        private set
    var peakRms = 0.0
        private set
    private var noiseFloor = Double.MAX_VALUE

    val elapsedMs: Long get() = totalMs

    fun addPreRoll(preRoll: List<ByteArray>) {
        for (f in preRoll) frames += f.copyOf()
    }

    private fun frameMs(frame: ByteArray) = (frame.size / 2).toLong() * 1000L / sampleRateHz

    fun offer(frame: ByteArray): LocalCommandRecordState {
        if (state == LocalCommandRecordState.DONE || frame.size < 2) return state
        frames += frame.copyOf()
        val ms = frameMs(frame)
        totalMs += ms
        val rms = StandbyUtteranceDetector.rms(frame)
        if (rms > peakRms) peakRms = rms
        if (!speechStarted && rms < absoluteSpeechRms && rms < noiseFloor) noiseFloor = rms
        val threshold = if (noiseFloor == Double.MAX_VALUE) absoluteSpeechRms else maxOf(absoluteSpeechRms, noiseFloor * 2.5)
        val voiced = rms >= threshold
        if (!speechStarted) {
            if (voiced) {
                voicedRunMs += ms
                if (voicedRunMs >= 120L) speechStarted = true
            } else {
                voicedRunMs = 0L
            }
            if (!speechStarted && totalMs >= speechWaitMs) {
                state = LocalCommandRecordState.DONE
                return state
            }
        } else {
            if (voiced) silenceMs = 0L else silenceMs += ms
            if (silenceMs >= trailingSilenceMs) {
                state = LocalCommandRecordState.DONE
                return state
            }
        }
        if (totalMs >= maxMs) state = LocalCommandRecordState.DONE
        return state
    }

    fun pcm16k(): ByteArray {
        val out = ByteArrayOutputStream()
        for (f in frames) out.write(f)
        return StandbyUtteranceDetector.resample24kTo16k(out.toByteArray())
    }
}
