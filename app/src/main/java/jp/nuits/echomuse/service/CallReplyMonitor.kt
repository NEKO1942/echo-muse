package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.VoiceCallEvent

/** Tracks the whole reply turn, including gaps between Muse events and local TTS. */
internal class CallReplyMonitor(
    private val ttsBusy: () -> Boolean,
    private val ttsPlaying: () -> Boolean,
) {
    data class Snapshot(
        val working: Boolean,
        val streaming: Boolean,
        val ttsBusy: Boolean,
        val playing: Boolean,
        val managed: Boolean,
    ) {
        val busy: Boolean get() = working || streaming || ttsBusy
    }

    private var working = false
    private var streaming = false
    private var streamId: String? = null
    private var managed = false
    private var pendingReset = false
    private var lastReply = ""
    private val completedResponses = LinkedHashSet<String>()

    private fun mark() {
        managed = true
        pendingReset = true
    }

    private fun finishStream(id: String?) {
        if (id == null || streamId == null || id == streamId) {
            streaming = false
            streamId = null
        }
    }

    @Synchronized
    fun onVoice(ev: VoiceCallEvent) {
        when (ev) {
            is VoiceCallEvent.Ready -> {
                working = false
                streaming = false
                streamId = null
            }
            is VoiceCallEvent.WorkingChanged -> {
                working = ev.working
                if (working) mark()
            }
            is VoiceCallEvent.ResponseStarted -> {
                ev.responseId?.let { completedResponses.remove(it) }
                streaming = true
                streamId = ev.responseId
                mark()
            }
            is VoiceCallEvent.TranscriptDelta -> {
                if (ev.text.isNotEmpty()) {
                    mark()
                    val id = ev.responseId
                    if (id == null || id !in completedResponses) {
                        streaming = true
                        streamId = id
                    }
                }
            }
            is VoiceCallEvent.TranscriptDone -> {
                if (ev.text.isNotEmpty()) mark()
                finishStream(ev.responseId)
            }
            is VoiceCallEvent.ResponseDone -> {
                ev.responseId?.let {
                    completedResponses.add(it)
                    if (completedResponses.size > 32) completedResponses.remove(completedResponses.first())
                }
                finishStream(ev.responseId)
            }
            is VoiceCallEvent.PlaybackFlushed -> {
                streaming = false
                streamId = null
            }
            is VoiceCallEvent.AudioChunk,
            is VoiceCallEvent.AudioLevel,
            VoiceCallEvent.InputSuppressed -> Unit
        }
    }

    @Synchronized
    fun rememberReply(text: String) {
        if (text.isNotBlank()) lastReply = text
        mark()
    }

    @Synchronized
    fun lastReplyText(): String = lastReply

    /** Drop state left open when the server ended the previous turn. */
    @Synchronized
    fun resetForFollowUp() {
        working = false
        streaming = false
        streamId = null
        pendingReset = false
        lastReply = ""
        completedResponses.clear()
    }

    @Synchronized
    fun snapshot(): Snapshot {
        val s = Snapshot(working, streaming, ttsBusy(), ttsPlaying(), managed || ttsBusy())
        if (s.busy) pendingReset = true
        return s
    }

    /**
     * Used directly by CallSilenceTimer. The first check after a reply also reports busy,
     * which clears the SDK timer so the following check starts a full silence window.
     */
    @Synchronized
    fun isSilenceSuppressed(): Boolean {
        if (snapshot().busy) return true
        if (pendingReset) {
            pendingReset = false
            return true
        }
        return false
    }

    /** Returns the reply text once, when the reply turn has completely finished. */
    @Synchronized
    fun takeFinishedReply(): String? {
        if (snapshot().busy || !pendingReset) return null
        pendingReset = false
        return lastReply
    }
}
