package jp.nuits.echomuse.service

import jp.nuits.muse.protocol.CallSilenceConfig
import jp.nuits.muse.protocol.CallSilenceTimer
import jp.nuits.muse.protocol.VoiceCallEvent
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test

class CallAutoContinuationTest {
    @Test fun continuesAfterRemoteEndWhenSeiaAudioWasDrained() {
        for (reason in listOf("remote_stop", "remote_end")) {
            assertTrue(reason, shouldAutoContinueAfterTtsDrain(reason, true, true, 0))
            assertTrue(reason, shouldAutoContinueAfterTtsDrain(reason, true, true, 9))
        }
    }

    @Test fun doesNotContinueWhenThereWasNoAudioToDrain() {
        assertFalse(shouldAutoContinueAfterTtsDrain("remote_stop", false, true, 0))
        assertFalse(shouldAutoContinueAfterTtsDrain("remote_end", false, true, 1))
    }

    @Test fun doesNotContinueAfterHangupOrTimeout() {
        for (reason in listOf("user_hangup", "back_button", "cancelled", "idle_timeout", "overall_timeout", "no_speech", "media_lost")) {
            assertFalse(reason, shouldAutoContinueAfterTtsDrain(reason, true, true, 0))
        }
    }

    @Test fun doesNotContinueIfUserEndedTheCallDuringDrain() {
        assertFalse(shouldAutoContinueAfterTtsDrain("remote_stop", true, false, 0))
        assertFalse(shouldAutoContinueAfterTtsDrain("remote_end", true, false, 0))
    }

    @Test fun stopsAtTheContinuationLimit() {
        assertFalse(shouldAutoContinueAfterTtsDrain("remote_stop", true, true, 10))
        assertFalse(shouldAutoContinueAfterTtsDrain("remote_stop", true, true, 11))
        assertTrue(shouldAutoContinueAfterTtsDrain("remote_stop", true, true, 2, maxAutoContinuations = 3))
        assertFalse(shouldAutoContinueAfterTtsDrain("remote_stop", true, true, 3, maxAutoContinuations = 3))
    }

    @Test fun resettingAnUnfinishedTurnGivesTheFollowUpAFullSilenceWindow() {
        val monitor = CallReplyMonitor({ false }, { false })
        val timer = CallSilenceTimer(CallSilenceConfig(initialTimeoutMs = 5_000L), { monitor.isSilenceSuppressed() }, {})
        val state = MutableStateFlow(EchoMuseUiState(callPhase = CallPhase.LISTENING))
        val events = CallCoordinator(state, { true }, timer, {}, replyMonitor = monitor)

        events.onVoice(VoiceCallEvent.WorkingChanged(true))
        events.onVoice(VoiceCallEvent.TranscriptDelta("r1", "今日はどうしますか？"))
        val last = monitor.lastReplyText()
        timer.expired(false, 0L)

        monitor.resetForFollowUp()
        timer.reply(last)
        events.syncReplyState()
        assertEquals(CallPhase.LISTENING, state.value.callPhase)
        assertFalse(monitor.snapshot().busy)
        assertFalse(timer.expired(false, 1_000L))
        assertFalse(timer.expired(false, 30_999L))
        assertTrue(timer.expired(false, 31_000L))

        monitor.resetForFollowUp()
        timer.reply("了解です。")
        assertFalse(timer.expired(false, 40_000L))
        assertFalse(timer.expired(false, 54_999L))
        assertTrue(timer.expired(false, 55_000L))
    }
}
