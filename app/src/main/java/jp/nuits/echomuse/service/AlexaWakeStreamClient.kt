package jp.nuits.echomuse.service

import android.os.SystemClock
import android.util.Log
import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Streams standby mic audio (16 kHz PCM16 mono) to the neko Alexa wake-word listener (:18892)
 * and calls [onAlexaWake] when the server reports "WAKE" (「アレクサ」, local command mode)
 * or [onSeiaWake] when it reports "WAKE_MUSE" (「セイア」, start a Muse call).
 *
 * All network I/O happens on its own threads; [offer24k] only enqueues and never blocks the
 * audio thread. Connection failures are retried with backoff and never affect Muse.
 */
internal class AlexaWakeStreamClient(
    private val host: String = PrivateEndpoints.current.alexaHost,
    private val port: Int = 18892,
    private val onAlexaWake: () -> Unit,
    private val onSeiaWake: () -> Unit = {},
) {
    private val queue = ArrayBlockingQueue<ByteArray>(64)
    @Volatile private var running = false
    @Volatile private var streaming = false
    @Volatile private var socket: Socket? = null
    private var thread: Thread? = null

    fun start() {
        if (running || host.isBlank()) return
        running = true
        thread = Thread(::runLoop, "echomuse-alexa-wake").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        closeSocket()
    }

    /** Enable/disable sending audio (disabled outside standby and during local command mode). */
    fun setStreaming(enabled: Boolean) {
        if (streaming != enabled) {
            streaming = enabled
            if (!enabled) queue.clear()
        }
    }

    val isStreaming: Boolean get() = streaming

    /** Called from the audio thread with a 24 kHz frame. */
    fun offer24k(frame: ByteArray) {
        if (!running || !streaming) return
        val pcm16 = StandbyUtteranceDetector.resample24kTo16k(frame)
        if (!queue.offer(pcm16)) {
            queue.poll()
            queue.offer(pcm16)
        }
    }

    private fun closeSocket() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
    }

    private fun runLoop() {
        var backoffMs = 1_000L
        while (running) {
            var s: Socket? = null
            try {
                s = Socket()
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), 2_000)
                socket = s
                backoffMs = 1_000L
                Log.i(TAG, "Alexa wake stream connected to $host:$port")
                queue.clear()
                val sock = s
                val reader = Thread({ readLoop(sock) }, "echomuse-alexa-wake-reader").apply {
                    isDaemon = true
                    start()
                }
                val out = s.getOutputStream()
                while (running && !s.isClosed) {
                    val chunk = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    if (!streaming) continue
                    out.write(chunk)
                }
                reader.interrupt()
            } catch (e: Exception) {
                if (running) Log.i(TAG, "Alexa wake stream unavailable: ${e.message}; retry in ${backoffMs}ms")
            } finally {
                try {
                    s?.close()
                } catch (_: Exception) {
                }
                socket = null
            }
            if (!running) break
            try {
                Thread.sleep(backoffMs)
            } catch (_: InterruptedException) {
            }
            backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
        }
    }

    private fun readLoop(s: Socket) {
        try {
            val input = BufferedInputStream(s.getInputStream())
            val line = StringBuilder()
            while (running && !s.isClosed) {
                val b = input.read()
                if (b < 0) break
                if (b == '\n'.code) {
                    val text = line.toString().trim()
                    line.setLength(0)
                    when (parseWakeEvent(text)) {
                        WakeStreamEvent.ALEXA -> {
                            Log.i(TAG, "Alexa wake detected by neko at ${SystemClock.elapsedRealtime()}")
                            try {
                                onAlexaWake()
                            } catch (e: Exception) {
                                Log.w(TAG, "onAlexaWake failed: ${e.message}")
                            }
                        }
                        WakeStreamEvent.SEIA_MUSE -> {
                            Log.i(TAG, "Seia wake detected by neko at ${SystemClock.elapsedRealtime()}")
                            try {
                                onSeiaWake()
                            } catch (e: Exception) {
                                Log.w(TAG, "onSeiaWake failed: ${e.message}")
                            }
                        }
                        null -> Unit
                    }
                } else if (line.length < 64) {
                    line.append(b.toChar())
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                s.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val TAG = "AlexaWakeStream"
    }
}

internal enum class WakeStreamEvent { ALEXA, SEIA_MUSE }

/** Exact line match: "WAKE_MUSE" must not be treated as the "WAKE" prefix. */
internal fun parseWakeEvent(line: String): WakeStreamEvent? = when (line.trim()) {
    "WAKE" -> WakeStreamEvent.ALEXA
    "WAKE_MUSE" -> WakeStreamEvent.SEIA_MUSE
    else -> null
}
