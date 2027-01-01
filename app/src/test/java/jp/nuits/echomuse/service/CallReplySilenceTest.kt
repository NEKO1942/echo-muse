package jp.nuits.echomuse.service

import com.sun.net.httpserver.HttpServer
import jp.nuits.echomuse.audio.Sbv2TtsPlayer
import jp.nuits.muse.protocol.CallSilenceTimer
import jp.nuits.muse.protocol.VoiceCallEvent
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class CallReplySilenceTest {
    private class Fixture {
        val state = MutableStateFlow(EchoMuseUiState(callPhase = CallPhase.CONNECTING))
        var active = true
        var ttsBusy = false
        var playing = false
        val soundBusy = false
        val monitor = CallReplyMonitor({ ttsBusy }, { playing })
        val timer = CallSilenceTimer({ monitor.isSilenceSuppressed() || soundBusy }, {})
        val events = CallCoordinator(
            _state = state,
            active = { active },
            silenceTimer = timer,
            playReady = {},
            onSpeakDelta = { _, text ->
                if (text.endsWith("。")) {
                    ttsBusy = true
                }
            },
            onSpeakDone = { _, text ->
                if (text.isNotEmpty()) ttsBusy = true
            },
            onSpeakFlush = {
                ttsBusy = false
                playing = false
            },
            replyMonitor = monitor,
        )

        init {
            events.onVoice(VoiceCallEvent.Ready)
        }
    }

    private fun assertFullWindow(timer: CallSilenceTimer, endMs: Long, timeoutMs: Long = 15_000L, fromTimer: Boolean = true) {
        var start = endMs
        if (fromTimer) {
            assertFalse(timer.expired(false, start))
            start += 100L
        }
        assertFalse(timer.expired(false, start))
        assertFalse(timer.expired(false, start + timeoutMs - 1))
        assertTrue(timer.expired(false, start + timeoutMs))
    }

    @Test fun thinkingAndStreamingHoldTheCallUntilTheReplyEnds() {
        val f = Fixture()
        assertFalse(f.timer.expired(false, 0L))
        assertFalse(f.timer.expired(false, 4_000L))

        f.events.onVoice(VoiceCallEvent.WorkingChanged(true))
        for (t in 5_000L..65_000L step 5_000L) {
            assertFalse("thinking at $t", f.timer.expired(false, t))
        }
        assertEquals(CallPhase.THINKING, f.state.value.callPhase)

        f.events.onVoice(VoiceCallEvent.WorkingChanged(false))
        f.events.onVoice(VoiceCallEvent.ResponseStarted("r1"))
        f.events.onVoice(VoiceCallEvent.TranscriptDelta("r1", "今日は"))
        assertFalse(f.ttsBusy)
        f.events.onVoice(VoiceCallEvent.AudioLevel(0, false))
        assertFalse(f.timer.expired(false, 70_000L))
        assertFalse(f.timer.expired(false, 120_000L))
        assertEquals(CallPhase.THINKING, f.state.value.callPhase)

        f.events.onVoice(VoiceCallEvent.ResponseDone("r1", "completed"))
        f.events.syncReplyState()
        assertEquals(CallPhase.LISTENING, f.state.value.callPhase)
        assertFullWindow(f.timer, 121_000L, fromTimer = false)
    }

    @Test fun synthesisAndPlaybackKeepSpeakingUiAndGiveFullWindowAfterwards() {
        val f = Fixture()
        f.events.onVoice(VoiceCallEvent.TranscriptDelta("r1", "こんにちは。"))
        f.events.onVoice(VoiceCallEvent.TranscriptDone("r1", "こんにちは。"))
        f.events.onVoice(VoiceCallEvent.ResponseDone("r1", "completed"))

        // The muted SDK audio finishes first, but local synthesis is still running.
        f.events.onVoice(VoiceCallEvent.AudioLevel(3, false))
        assertEquals(CallPhase.THINKING, f.state.value.callPhase)
        for (t in 0L..30_000L step 1_000L) assertFalse(f.timer.expired(false, t))

        f.playing = true
        f.events.syncReplyState()
        f.events.onVoice(VoiceCallEvent.AudioLevel(0, false))
        assertEquals(CallPhase.SPEAKING, f.state.value.callPhase)
        for (t in 31_000L..90_000L step 1_000L) assertFalse(f.timer.expired(false, t))

        f.state.value = f.state.value.copy(hangupSeconds = 2)
        f.events.syncReplyState()
        assertEquals(0, f.state.value.hangupSeconds)

        f.playing = false
        f.ttsBusy = false
        f.events.syncReplyState()
        assertEquals(CallPhase.LISTENING, f.state.value.callPhase)
        assertFullWindow(f.timer, 91_000L, fromTimer = false)
    }

    @Test fun timerItselfRestartsFullQuestionWindowWithoutWaitingForUiPolling() {
        val f = Fixture()
        f.events.onVoice(VoiceCallEvent.TranscriptDone("r1", "今日は暑いですか？"))
        assertFalse(f.timer.expired(false, 0L))
        assertFalse(f.timer.expired(false, 60_000L))
        f.ttsBusy = false
        assertFullWindow(f.timer, 60_100L, timeoutMs = 30_000L)
    }

    @Test fun shortReplyBetweenTimerChecksStillResetsAnExistingCountdown() {
        val f = Fixture()
        f.timer.speech()
        assertFalse(f.timer.expired(false, 0L))
        assertFalse(f.timer.expired(false, 14_000L))
        f.events.onVoice(VoiceCallEvent.WorkingChanged(true))
        f.events.onVoice(VoiceCallEvent.WorkingChanged(false))
        assertFalse(f.timer.expired(false, 15_000L))
        assertFalse(f.timer.expired(false, 29_999L))
        assertTrue(f.timer.expired(false, 30_000L))
    }

    @Test fun interruptionReturnsToListeningAndEndedCallsStayIdle() {
        val f = Fixture()
        f.events.onVoice(VoiceCallEvent.TranscriptDelta("r1", "こんにちは。"))
        f.playing = true
        f.events.onVoice(VoiceCallEvent.PlaybackFlushed(listOf("r1")))
        assertEquals(CallPhase.LISTENING, f.state.value.callPhase)
        assertFullWindow(f.timer, 1_000L, fromTimer = false)

        f.events.onVoice(VoiceCallEvent.TranscriptDelta("r2", "さようなら。"))
        f.playing = true
        f.events.syncReplyState()
        assertEquals(CallPhase.SPEAKING, f.state.value.callPhase)
        f.active = false
        f.state.value = EchoMuseUiState()
        f.events.syncReplyState()
        assertEquals(CallPhase.IDLE, f.state.value.callPhase)
    }

    @Test fun cancelledResponseAndMissingTranscriptDoneReleaseTheTimer() {
        val f = Fixture()
        f.events.onVoice(VoiceCallEvent.ResponseStarted("r1"))
        assertFalse(f.timer.expired(false, 0L))
        f.events.onVoice(VoiceCallEvent.ResponseDone("r1", "cancelled"))
        f.events.onVoice(VoiceCallEvent.TranscriptDone("r1", ""))
        assertFullWindow(f.timer, 100L, fromTimer = false)
    }

    private class Server(private val status: Int = 200) : AutoCloseable {
        val requested = CountDownLatch(1)
        val release = CountDownLatch(1)
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

        init {
            server.createContext("/speech") { exchange ->
                exchange.requestBody.readBytes()
                requested.countDown()
                try {
                    release.await(10, TimeUnit.SECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
                val body = jp.nuits.echomuse.audio.testWav(byteArrayOf(1, 0, 2, 0))
                exchange.sendResponseHeaders(status, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
        }

        val url: String get() = "http://127.0.0.1:" + server.address.port + "/speech"
        override fun close() {
            release.countDown()
            server.stop(0)
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            if (System.nanoTime() >= deadline) fail("Timed out waiting for TTS worker")
            Thread.sleep(10L)
        }
    }

    @Test fun actualPlayerHoldsTimerWhileQueuedSynthesizingAndPlaying() {
        Server().use { server ->
            val playbackStarted = CountDownLatch(1)
            val finishPlayback = CountDownLatch(1)
            val player = Sbv2TtsPlayer(
                speechUrl = server.url,
                echoTailMs = 0L,
                playbackOutput = {
                    playbackStarted.countDown()
                    finishPlayback.await(10, TimeUnit.SECONDS)
                },
            )
            val state = MutableStateFlow(EchoMuseUiState(callPhase = CallPhase.LISTENING))
            val monitor = CallReplyMonitor({ player.isBusy() }, { player.isPlaybackVisible() })
            val timer = CallSilenceTimer({ monitor.isSilenceSuppressed() }, {})
            val events = CallCoordinator(
                state, { true }, timer, {},
                onSpeakDelta = player::onTranscriptDelta,
                onSpeakDone = player::onTranscriptDone,
                onSpeakFlush = player::flush,
                replyMonitor = monitor,
            )
            try {
                events.onVoice(VoiceCallEvent.TranscriptDone("r1", "一つ目です。二つ目です。"))
                assertTrue(player.isBusy())
                assertTrue(server.requested.await(5, TimeUnit.SECONDS))
                assertFalse(timer.expired(false, 0L))
                assertFalse(timer.expired(false, 60_000L))
                events.syncReplyState()
                assertEquals(CallPhase.THINKING, state.value.callPhase)

                server.release.countDown()
                assertTrue(playbackStarted.await(5, TimeUnit.SECONDS))
                assertTrue(player.isPlaybackVisible())
                events.syncReplyState()
                assertEquals(CallPhase.SPEAKING, state.value.callPhase)
                assertFalse(timer.expired(false, 120_000L))

                finishPlayback.countDown()
                waitUntil { !player.isBusy() }
                events.syncReplyState()
                assertEquals(CallPhase.LISTENING, state.value.callPhase)
                assertFullWindow(timer, 121_000L, fromTimer = false)
            } finally {
                server.release.countDown()
                finishPlayback.countDown()
                player.flush()
            }
        }
    }

    @Test fun failedSynthesisAndFlushedQueueReleaseThePlayer() {
        Server(status = 500).use { server ->
            val player = Sbv2TtsPlayer(speechUrl = server.url, echoTailMs = 0L)
            val monitor = CallReplyMonitor({ player.isBusy() }, { player.isPlaybackVisible() })
            val timer = CallSilenceTimer({ monitor.isSilenceSuppressed() }, {})
            try {
                player.onTranscriptDone("r1", "一つ目です。二つ目です。三つ目です。")
                assertTrue(server.requested.await(5, TimeUnit.SECONDS))
                assertFalse(timer.expired(false, 0L))
                player.flush()
                server.release.countDown()
                waitUntil { !player.isBusy() }

                player.onTranscriptDone("r2", "再試行です。")
                waitUntil { !player.isBusy() }
                assertFalse(player.isPlaybackVisible())
                assertFullWindow(timer, 1_000L)
            } finally {
                player.flush()
            }
        }
    }
}
