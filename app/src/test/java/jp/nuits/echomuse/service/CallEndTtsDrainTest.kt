package jp.nuits.echomuse.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallEndTtsDrainTest {
    @Test fun remoteEndingsAllowSeiaToFinishSpeaking() {
        for (reason in listOf("remote_stop", "remote_end", "media_lost")) {
            assertTrue(reason, shouldDrainTtsOnCallEnd(reason))
        }
    }

    @Test fun manualAndLocalStopsDoNotWaitForTts() {
        for (reason in listOf(
            "user_hangup", "back_button", "cancelled", "input_overflow",
            "owner_switched", "ui_preview", "remote_unpair", "refresh_rejected",
        )) {
            assertFalse(reason, shouldDrainTtsOnCallEnd(reason))
        }
    }

    @Test fun timeoutsAndUnknownReasonsDoNotExtendTheCall() {
        for (reason in listOf("idle_timeout", "overall_timeout", "no_speech", "timeout", "failed", "", "unknown")) {
            assertFalse(reason, shouldDrainTtsOnCallEnd(reason))
        }
    }
}
