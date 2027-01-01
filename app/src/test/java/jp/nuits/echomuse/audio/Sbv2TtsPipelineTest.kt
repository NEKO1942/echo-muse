package jp.nuits.echomuse.audio

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun testWav(pcm: ByteArray, streaming: Boolean = false, extraChunk: Boolean = false): ByteArray {
    val out = ByteArrayOutputStream()
    fun le(size: Int, value: Int): ByteArray {
        val b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
        return b.copyOf(size)
    }
    out.write("RIFF".toByteArray(Charsets.US_ASCII))
    out.write(le(4, if (streaming) -1 else 36 + pcm.size))
    out.write("WAVE".toByteArray(Charsets.US_ASCII))
    if (extraChunk) {
        out.write("LIST".toByteArray(Charsets.US_ASCII))
        out.write(le(4, 3))
        out.write(byteArrayOf(1, 2, 3, 0))
    }
    out.write("fmt ".toByteArray(Charsets.US_ASCII))
    out.write(le(4, 16))
    out.write(le(2, 1))
    out.write(le(2, 1))
    out.write(le(4, 24_000))
    out.write(le(4, 48_000))
    out.write(le(2, 2))
    out.write(le(2, 16))
    out.write("data".toByteArray(Charsets.US_ASCII))
    out.write(le(4, if (streaming) -1 else pcm.size))
    out.write(pcm)
    return out.toByteArray()
}

class Sbv2TtsPipelineTest {
    private fun waitFor(message: String = "condition", condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            if (System.nanoTime() >= deadline) fail("Timed out waiting for " + message)
            Thread.sleep(5L)
        }
    }

    @Test fun parsesNormalAndStreamingWavHeadersWithoutConsumingPcm() {
        val pcm = byteArrayOf(1, 2, 3, 4)
        val normal = ByteArrayInputStream(testWav(pcm))
        val h = parseWavHeader(normal)
        assertEquals(WavHeader(24_000, 1, 4L), h)
        assertArrayEquals(pcm, normal.readBytes())

        val encoded = testWav(pcm, streaming = true, extraChunk = true)
        // Return only one byte per read to simulate fragmented HTTP delivery.
        val source = ByteArrayInputStream(encoded)
        val fragmented = object : InputStream() {
            override fun read(): Int = source.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                source.read(b, off, minOf(1, len))
        }
        assertEquals(WavHeader(24_000, 1, null), parseWavHeader(fragmented))
        assertArrayEquals(pcm, fragmented.readBytes())
    }

    @Test(expected = IOException::class)
    fun rejectsInvalidWav() {
        parseWavHeader(ByteArrayInputStream(ByteArray(44)))
    }

    private class Server(
        val status: Int = 200,
        val holdHeader: CountDownLatch? = null,
        val holdBody: CountDownLatch? = null,
    ) : AutoCloseable {
        val requests = CopyOnWriteArrayList<String>()
        private val executor = Executors.newCachedThreadPool()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url get() = "http://127.0.0.1:" + server.address.port + "/speech"

        init {
            server.executor = executor
            server.createContext("/speech") { ex ->
                try {
                    val input = JSONObject(ex.requestBody.readBytes().toString(Charsets.UTF_8)).getString("input")
                    requests.add(input)
                    holdHeader?.await(10, TimeUnit.SECONDS)
                    if (status != 200) {
                        ex.sendResponseHeaders(status, -1)
                    } else {
                        val id = input[0].code.toByte()
                        val wav = testWav(byteArrayOf(id, 0, id, 0, id, 0), streaming = true)
                        ex.sendResponseHeaders(200, 0)
                        val body = ex.responseBody
                        // Split inside a 16-bit frame.
                        body.write(wav, 0, wav.size - 3)
                        body.flush()
                        holdBody?.await(10, TimeUnit.SECONDS)
                        body.write(wav, wav.size - 3, 3)
                        body.flush()
                    }
                } catch (_: Exception) {
                } finally {
                    ex.close()
                }
            }
            server.start()
        }

        override fun close() {
            holdHeader?.countDown()
            holdBody?.countDown()
            server.stop(0)
            executor.shutdownNow()
        }
    }

    @Test fun streamsFirstPcmBeforeTheDownloadFinishesAndKeepsFramesAligned() {
        val body = CountDownLatch(1)
        Server(holdBody = body).use { server ->
            val chunks = CopyOnWriteArrayList<ByteArray>()
            val player = Sbv2TtsPlayer(speechUrl = server.url, echoTailMs = 0L, streamingOutput = { chunks.add(it) })
            try {
                assertFalse(player.isPlaying())
                player.onTranscriptDone("r", "Aです。")
                waitFor("first streamed chunk") { chunks.isNotEmpty() }
                assertTrue(player.isBusy())
                assertTrue(player.isPlaying())
                assertTrue(player.isPlaybackVisible())
                body.countDown()
                waitFor("end") { !player.isBusy() }
                assertTrue(chunks.all { it.size % 2 == 0 })
                val id = 'A'.code.toByte()
                assertArrayEquals(byteArrayOf(id, 0, id, 0, id, 0), chunks.flatMap { it.toList() }.toByteArray())
                assertFalse(player.isPlaying())
            } finally {
                body.countDown()
                player.flush()
            }
        }
    }

    @Test fun prefetchesWithBoundedQueueAndRemainsBusyAcrossEveryHandoff() {
        Server().use { server ->
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val played = CopyOnWriteArrayList<Byte>()
            val player = Sbv2TtsPlayer(
                speechUrl = server.url,
                echoTailMs = 0L,
                playbackOutput = { pcm ->
                    started.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    played.add(pcm[0])
                },
            )
            var monitor: Thread? = null
            val running = java.util.concurrent.atomic.AtomicBoolean(true)
            val sawIdle = java.util.concurrent.atomic.AtomicBoolean(false)
            try {
                player.onTranscriptDelta("r", "途中の文")
                assertTrue(player.isBusy())
                player.onTranscriptDone("r", "")
                waitFor("initial partial playback") { started.count == 0L }
                release.countDown()
                waitFor("initial idle") { !player.isBusy() }

                // Use a fresh player below with independent blocking state.
            } finally {
                release.countDown()
                player.flush()
            }

            val firstStarted = CountDownLatch(1)
            val unblock = CountDownLatch(1)
            val secondStarted = CountDownLatch(1)
            val unblockSecond = CountDownLatch(1)
            val order = CopyOnWriteArrayList<Char>()
            val p = Sbv2TtsPlayer(
                speechUrl = server.url,
                echoTailMs = 0L,
                playbackOutput = { pcm ->
                    val c = (pcm[0].toInt() and 0xFF).toChar()
                    order.add(c)
                    if (c == 'A') {
                        firstStarted.countDown()
                        unblock.await(10, TimeUnit.SECONDS)
                    } else if (c == 'B') {
                        secondStarted.countDown()
                        unblockSecond.await(10, TimeUnit.SECONDS)
                    }
                },
            )
            try {
                server.requests.clear()
                p.onTranscriptDone("next", "Aです。Bです。Cです。Dです。Eです。Fです。")
                assertTrue(firstStarted.await(5, TimeUnit.SECONDS))
                waitFor("prefetch") { server.requests.size >= 3 }
                Thread.sleep(100L)
                // One clip is playing and two more are prefetched.
                assertEquals(3, server.requests.size)

                monitor = Thread {
                    while (running.get()) {
                        if (!p.isBusy()) sawIdle.set(true)
                        Thread.yield()
                    }
                }.apply { isDaemon = true; start() }

                unblock.countDown()
                assertTrue(secondStarted.await(5, TimeUnit.SECONDS))
                running.set(false)
                monitor.join(1000L)
                assertFalse("pipeline became idle between utterances", sawIdle.get())
                assertTrue(p.isBusy())

                running.set(true)
                monitor = Thread {
                    while (running.get()) {
                        if (!p.isBusy()) {
                            if (order.size < 6) sawIdle.set(true)
                        }
                        Thread.yield()
                    }
                }.apply { isDaemon = true; start() }
                unblockSecond.countDown()
                waitFor("all playback") { !p.isBusy() }
                running.set(false)
                monitor.join(1000L)
                assertEquals(listOf('A', 'B', 'C', 'D', 'E', 'F'), order.toList())
                assertFalse(sawIdle.get())
                assertEquals(6, server.requests.size)
            } finally {
                running.set(false)
                unblock.countDown()
                unblockSecond.countDown()
                p.flush()
            }
        }
    }

    @Test fun flushClearsQueuedAndPlayingAudioAndAllowsANewGeneration() {
        Server().use { server ->
            val started = CountDownLatch(1)
            val block = CountDownLatch(1)
            val played = CopyOnWriteArrayList<Char>()
            val p = Sbv2TtsPlayer(
                speechUrl = server.url,
                echoTailMs = 0L,
                streamingOutput = { pcm ->
                    val c = (pcm[0].toInt() and 0xFF).toChar()
                    played.add(c)
                    if (c == 'A') {
                        started.countDown()
                        block.await(10, TimeUnit.SECONDS)
                    }
                },
            )
            try {
                p.onTranscriptDone("r", "Aです。Bです。Cです。Dです。Eです。")
                p.onTranscriptDelta("r", "残り")
                assertTrue(started.await(5, TimeUnit.SECONDS))
                waitFor("prefetch queue") { server.requests.size >= 3 }
                p.flush()
                assertFalse(p.isBusy())
                assertFalse(p.isPlaying())
                p.onTranscriptDone("new", "Zです。")
                block.countDown()
                waitFor("new generation") { played.contains('Z') && !p.isBusy() }
                assertFalse(played.any { it in listOf('B', 'C', 'D', 'E') })
                assertFalse(server.requests.contains("Dです。"))
            } finally {
                block.countDown()
                p.flush()
            }
        }
    }

    @Test fun flushCancelsAnOutstandingSynthesisRequest() {
        val header = CountDownLatch(1)
        Server(holdHeader = header).use { server ->
            val played = CopyOnWriteArrayList<ByteArray>()
            val p = Sbv2TtsPlayer(speechUrl = server.url, echoTailMs = 0L, streamingOutput = { played.add(it) })
            try {
                p.onTranscriptDone("r", "Aです。Bです。")
                waitFor("request") { server.requests.isNotEmpty() }
                assertTrue(p.isBusy())
                assertFalse(p.isPlaybackVisible())
                p.flush()
                assertFalse(p.isBusy())
                header.countDown()
                Thread.sleep(100L)
                assertTrue(played.isEmpty())
                assertFalse(p.isBusy())
                assertEquals(1, server.requests.size)
            } finally {
                header.countDown()
                p.flush()
            }
        }
    }

    @Test fun synthesisErrorsReleaseBusyStateAndPendingTextCanBeFinished() {
        Server(status = 500).use { server ->
            val p = Sbv2TtsPlayer(speechUrl = server.url, echoTailMs = 0L)
            try {
                p.onTranscriptDelta("r", "未完了の文")
                assertTrue(p.isBusy())
                p.finishPendingText()
                waitFor("failed request") { server.requests.size == 1 && !p.isBusy() }
                assertFalse(p.isPlaying())
            } finally {
                p.flush()
            }
        }
    }
}
