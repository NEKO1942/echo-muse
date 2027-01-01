package jp.nuits.echomuse.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import jp.nuits.muse.protocol.CallSilenceTimer
import jp.nuits.muse.protocol.VoiceCallEvent
import jp.nuits.muse.rtc.VideoCallEvent

internal class CallCoordinator(
    private val _state: MutableStateFlow<EchoMuseUiState>,
    private val active: () -> Boolean,
    private val silenceTimer: CallSilenceTimer,
    private val playReady: () -> Unit,
    private val onSpeakDelta: (String?, String) -> Unit = { _, _ -> },
    private val onSpeakDone: (String?, String) -> Unit = { _, _ -> },
    private val onSpeakFlush: () -> Unit = {},
    private val replyMonitor: CallReplyMonitor? = null,
    private val onSpeakEnd: (String?) -> Unit = {},
) {
    constructor(
        _state: MutableStateFlow<EchoMuseUiState>,
        active: () -> Boolean,
        silenceTimer: CallSilenceTimer,
        playReady: () -> Unit,
    ) : this(_state, active, silenceTimer, playReady, { _, _ -> }, { _, _ -> }, {})

    private val transcript = CallTranscript()

    private inline fun updateCall(change: (EchoMuseUiState) -> EchoMuseUiState) {
        _state.update { if (active() && it.callPhase != CallPhase.IDLE) change(it) else it }
    }

    private fun ready(transport: String? = null) {
        CallDiagnostics.record("call", if (transport == null) "voice_ready" else "video_ready")
        playReady()
        updateCall { it.copy(callPhase = CallPhase.LISTENING, videoTransport = transport ?: it.videoTransport) }
    }

    private fun localReplyPhase(state: EchoMuseUiState, s: CallReplyMonitor.Snapshot): CallPhase = when {
        state.callPhase == CallPhase.CONNECTING || state.callPhase == CallPhase.WAKING_VM -> state.callPhase
        s.playing -> CallPhase.SPEAKING
        s.ttsBusy -> CallPhase.THINKING
        s.working || s.streaming -> CallPhase.THINKING
        else -> CallPhase.LISTENING
    }

    /** Keeps the displayed call phase and the silence timer aligned with the local TTS reply. */
    fun syncReplyState() {
        val monitor = replyMonitor ?: return
        if (!active() || _state.value.callPhase == CallPhase.IDLE) return
        val finished = monitor.takeFinishedReply()
        if (finished != null) {
            if (finished.isNotBlank()) silenceTimer.reply(finished) else silenceTimer.speech()
        }
        val s = monitor.snapshot()
        if (!s.managed) return
        updateCall { state ->
            val phase = localReplyPhase(state, s)
            val seconds = if (s.busy || finished != null) 0 else state.hangupSeconds
            if (state.callPhase == phase && state.hangupSeconds == seconds) state
            else state.copy(callPhase = phase, hangupSeconds = seconds)
        }
    }

    private fun audioLevel(rms: Int, speaking: Boolean) = updateCall { state ->
        val local = replyMonitor?.snapshot()
        if (local != null && local.managed) {
            val phase = localReplyPhase(state, local)
            return@updateCall if (state.micRms == rms && state.callPhase == phase) state
            else state.copy(micRms = rms, callPhase = phase)
        }
        val phase = when {
            speaking -> CallPhase.SPEAKING
            state.callPhase == CallPhase.SPEAKING -> CallPhase.LISTENING
            else -> state.callPhase
        }
        if (state.micRms == rms && state.callPhase == phase) state
        else state.copy(micRms = rms, callPhase = phase)
    }

    fun onVoice(ev: VoiceCallEvent) {
        if (!active() || _state.value.callPhase == CallPhase.IDLE) return
        replyMonitor?.onVoice(ev)
        try {
            handleVoice(ev)
        } finally {
            syncReplyState()
        }
    }

    private fun handleVoice(ev: VoiceCallEvent) {
        when (ev) {
            is VoiceCallEvent.Ready -> ready()
            is VoiceCallEvent.WorkingChanged -> updateCall { state ->
                when {
                    ev.working && state.callPhase != CallPhase.SPEAKING -> state.copy(callPhase = CallPhase.THINKING)
                    !ev.working && state.callPhase == CallPhase.THINKING -> state.copy(callPhase = CallPhase.LISTENING)
                    else -> state
                }
            }
            is VoiceCallEvent.TranscriptDelta -> {
                val delta = sanitizeDisplayText(ev.text)
                onSpeakDelta(ev.responseId, delta)
                val text = transcript.update(ev.responseId, delta, final = false)
                replyMonitor?.rememberReply(text.takeLast(32))
                silenceTimer.reply(text.takeLast(32))
                updateCall { it.copy(callPhase = CallPhase.SPEAKING, transcriptText = text) }
            }
            is VoiceCallEvent.TranscriptDone -> {
                val cleaned = sanitizeDisplayText(ev.text)
                // An empty final transcript still completes any text received in earlier deltas.
                if (cleaned.isEmpty()) onSpeakEnd(ev.responseId)
                if (cleaned.isNotEmpty()) {
                    onSpeakDone(ev.responseId, cleaned)
                    replyMonitor?.rememberReply(cleaned.takeLast(32))
                    silenceTimer.reply(cleaned)
                    val text = transcript.update(ev.responseId, cleaned, final = true)
                    updateCall { it.copy(transcriptText = text) }
                }
            }
            is VoiceCallEvent.AudioLevel -> audioLevel(ev.micRms, ev.speaking)
            is VoiceCallEvent.PlaybackFlushed -> {
                onSpeakFlush()
                updateCall { it.copy(callPhase = CallPhase.LISTENING) }
            }
            is VoiceCallEvent.ResponseDone -> {
                // Speak any remaining text if the response ends without a final transcript.
                onSpeakEnd(ev.responseId)
            }
            is VoiceCallEvent.ResponseStarted,
            is VoiceCallEvent.AudioChunk,
            VoiceCallEvent.InputSuppressed -> Unit
        }
    }

    fun onVideo(ev: VideoCallEvent) {
        if (!active() || _state.value.callPhase == CallPhase.IDLE) return
        when (ev) {
            is VideoCallEvent.Connected -> ready(ev.transport)
            is VideoCallEvent.VideoFrame -> updateCall {
                if (it.liveVideoWidth == ev.width && it.liveVideoHeight == ev.height) it
                else it.copy(liveVideoWidth = ev.width, liveVideoHeight = ev.height)
            }
            is VideoCallEvent.AudioLevel -> audioLevel(ev.micRms, ev.speaking)
        }
    }
}

internal class CallTranscript {
    private val responses = linkedMapOf<String, String>()
    private var anonymous = 0L

    fun update(id: String?, text: String, final: Boolean): String {
        val key = id?.let { "id:$it" } ?: "anonymous:$anonymous"
        responses[key] = (if (final) text else responses[key].orEmpty() + text).takeLast(2400)
        if (id == null && final) anonymous++
        while (responses.size > 1 && responses.values.drop(1).sumOf { it.length + 2 } >= 2400)
            responses.remove(responses.keys.first())
        return responses.values.joinToString("\n\n").takeLast(2400)
    }
}

internal fun sanitizeDisplayText(raw: String): String =
    buildString(raw.length) {
        for (ch in raw) {
            if (ch == '\n' || ch == '\t' || ch.code >= 0x20) append(ch)
        }
    }



