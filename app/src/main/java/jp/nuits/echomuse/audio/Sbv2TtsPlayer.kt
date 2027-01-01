package jp.nuits.echomuse.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.SystemClock
import android.util.Log
import jp.nuits.muse.protocol.VoicePcmSink
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal object SilentVoicePcmSink : VoicePcmSink {
    override val queueCapacityBytes: Int = 96_000
    override val queuedBytes: Int = 0
    override fun writePcm(pcm: ByteArray): Int = pcm.size
    override fun flushPcm(): Int = 0
}

/**
 * Buffers streaming transcript deltas per responseId and emits sentences, or long clauses
 * at a natural pause, without duplicating text when TranscriptDone arrives.
 */
internal class Sbv2SentenceBuffer {
    private var currentResponseKey: String? = null
    private var fullReceived: String = ""
    private var emittedLength: Int = 0
    private var anonymousSeq: Long = 0L

    @Synchronized
    fun reset() {
        currentResponseKey = null
        fullReceived = ""
        emittedLength = 0
    }

    @Synchronized
    fun onDelta(responseId: String?, delta: String): List<String> {
        if (delta.isEmpty()) return emptyList()
        val key = responseId ?: "anon:$anonymousSeq"
        val previous = switchResponse(key, "")
        fullReceived += delta
        return previous + drainCompleteSentences()
    }

    @Synchronized
    fun onDone(responseId: String?, finalText: String): List<String> {
        val key = responseId ?: "anon:$anonymousSeq"
        val out = mutableListOf<String>()
        if (key != currentResponseKey) {
            out += switchResponse(key, finalText)
        } else if (finalText.length > fullReceived.length) {
            fullReceived = finalText
        }
        out += drainCompleteSentences()
        out += drainPending()
        if (responseId == null) anonymousSeq++
        return out
    }

    @Synchronized
    fun hasPendingText(): Boolean =
        emittedLength < fullReceived.length &&
            fullReceived.substring(emittedLength).any { it.isLetterOrDigit() }

    @Synchronized
    fun drainPendingForResponse(responseId: String?): List<String> {
        if (responseId != null && currentResponseKey != responseId) return emptyList()
        return drainPending()
    }

    /** Emits any unfinished text, for example when the server closes the stream. */
    @Synchronized
    fun drainPending(): List<String> {
        if (emittedLength >= fullReceived.length) return emptyList()
        val rest = fullReceived.substring(emittedLength).trim()
        emittedLength = fullReceived.length
        return if (isSpeakable(rest)) listOf(rest) else emptyList()
    }

    private fun switchResponse(key: String, initial: String): List<String> {
        if (key == currentResponseKey) return emptyList()
        val previous = drainPending()
        currentResponseKey = key
        fullReceived = initial
        emittedLength = 0
        return previous
    }

    private fun drainCompleteSentences(): List<String> {
        val out = mutableListOf<String>()
        var idx = emittedLength
        while (idx < fullReceived.length) {
            val ch = fullReceived[idx]
            val terminal = ch == '。' || ch == '！' || ch == '？' || ch == '!' || ch == '?' || ch == '\n'
            val clauseBreak = !terminal && (ch == '、' || ch == '，' || ch == ',') &&
                fullReceived.substring(emittedLength, idx).trim().length >= EARLY_CLAUSE_MIN_CHARS &&
                !isNumericComma(idx)
            if (terminal || clauseBreak) {
                val end = idx + 1
                val segment = fullReceived.substring(emittedLength, end).trim()
                emittedLength = end
                if (isSpeakable(segment)) out += segment
            }
            idx++
        }
        return out
    }

    private fun isNumericComma(idx: Int): Boolean {
        if (fullReceived[idx] != ',' || idx == 0 || !fullReceived[idx - 1].isDigit()) return false
        return idx + 1 >= fullReceived.length || fullReceived[idx + 1].isDigit()
    }

    private fun isSpeakable(text: String): Boolean =
        text.any { it.isLetterOrDigit() || it.code >= 0x3040 }

    companion object {
        const val EARLY_CLAUSE_MIN_CHARS = 14
    }
}

internal data class WavHeader(
    val sampleRate: Int,
    val channels: Int,
    /** Null when the server streams PCM until the input ends. */
    val dataSize: Long?,
) {
    val frameSize: Int get() = channels * 2
}

/** Reads a WAV stream up to, but not including, the first PCM byte. */
internal fun parseWavHeader(input: InputStream): WavHeader {
    fun readExact(size: Int): ByteArray {
        val bytes = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val n = input.read(bytes, offset, size - offset)
            if (n < 0) throw EOFException("Unexpected end of WAV header")
            if (n == 0) {
                val b = input.read()
                if (b < 0) throw EOFException("Unexpected end of WAV header")
                bytes[offset++] = b.toByte()
            } else {
                offset += n
            }
        }
        return bytes
    }

    fun skip(size: Long) {
        val buffer = ByteArray(4096)
        var remaining = size
        while (remaining > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("Unexpected end of WAV chunk")
            if (n == 0) {
                if (input.read() < 0) throw EOFException("Unexpected end of WAV chunk")
                remaining--
            } else {
                remaining -= n
            }
        }
    }

    val riff = readExact(12)
    if (String(riff, 0, 4, Charsets.US_ASCII) != "RIFF" ||
        String(riff, 8, 4, Charsets.US_ASCII) != "WAVE"
    ) throw IOException("Invalid WAV header")

    var format: WavHeader? = null
    while (true) {
        val chunk = readExact(8)
        val id = String(chunk, 0, 4, Charsets.US_ASCII)
        val size = ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
        when (id) {
            "fmt " -> {
                if (size < 16L) throw IOException("Invalid WAV format chunk")
                val fmt = ByteBuffer.wrap(readExact(16)).order(ByteOrder.LITTLE_ENDIAN)
                fmt.short // encoding
                val channels = fmt.short.toInt() and 0xFFFF
                val sampleRate = fmt.int
                fmt.int // byte rate
                fmt.short // block align
                val bits = fmt.short.toInt() and 0xFFFF
                if (bits != 16 ||
                    channels !in 1..2 || sampleRate <= 0
                ) throw IOException("Unsupported WAV format")
                format = WavHeader(sampleRate, channels, null)
                skip(size - 16L + (size and 1L))
            }
            "data" -> {
                val f = format ?: throw IOException("WAV data arrived before format")
                return f.copy(dataSize = if (size == 0xFFFFFFFFL || size == 0L) null else size)
            }
            else -> skip(size + (size and 1L))
        }
    }
}

internal class Sbv2TtsPlayer(
    private val speechUrl: String = DEFAULT_SPEECH_URL,
    private val bearerToken: String = DEFAULT_TOKEN,
    private val voiceId: String = DEFAULT_VOICE_ID,
    private val echoTailMs: Long = 350L,
    private val playbackOutput: ((ByteArray) -> Unit)? = null,
    private val streamingOutput: ((ByteArray) -> Unit)? = null,
) {
    private class Utterance(val gen: Int, val text: String) {
        var completed = false
    }

    private class Clip(val item: Utterance, val header: WavHeader) {
        private val chunks = LinkedBlockingQueue<ByteArray>()
        @Volatile private var ended = false

        @Synchronized
        fun append(bytes: ByteArray) {
            if (!ended && bytes.isNotEmpty()) chunks.offer(bytes)
        }

        @Synchronized
        fun end() {
            if (!ended) {
                ended = true
                chunks.offer(END)
            }
        }

        fun next(): ByteArray? {
            while (true) {
                val chunk = chunks.take()
                return if (chunk === END) null else chunk
            }
        }

        fun allPcm(): ByteArray {
            val out = ByteArrayOutputStream()
            while (true) {
                val chunk = next() ?: return out.toByteArray()
                out.write(chunk)
            }
        }
    }

    private inner class Output(val header: WavHeader, val gen: Int) {
        private val minBuf = AudioTrack.getMinBufferSize(
            header.sampleRate,
            if (header.channels == 2) AudioChannel.STEREO else AudioChannel.MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(8192)

        val track: AudioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(header.sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(if (header.channels == 2) AudioChannel.STEREO else AudioChannel.MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        var framesWritten = 0L

        fun compatible(clip: Clip): Boolean =
            clip.item.gen == gen && current(gen) &&
                clip.header.sampleRate == header.sampleRate &&
                clip.header.channels == header.channels

        fun start() {
            lock.withLock {
                if (!current(gen)) throw IOException("TTS playback cancelled")
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        track.setStartThresholdInFrames(1)
                    } catch (_: Exception) {
                    }
                }
                currentTrack = track
                playing = true
                track.play()
            }
        }

        fun write(bytes: ByteArray) {
            var offset = 0
            while (offset < bytes.size && current(gen)) {
                val n = track.write(bytes, offset, minOf(4096, bytes.size - offset))
                if (n <= 0) {
                    if (!current(gen)) return
                    throw IOException("AudioTrack write failed: " + n)
                }
                offset += n
                framesWritten += n / header.frameSize
            }
        }

        fun close(drain: Boolean) {
            try {
                if (drain && current(gen) && framesWritten > 0L) {
                    val maxMs = (minBuf.toLong() * 1000L / (header.sampleRate * header.frameSize))
                        .coerceIn(80L, 400L) + 100L
                    val started = SystemClock.elapsedRealtime()
                    // Ending the stream also releases playback of clips shorter than the start buffer.
                    track.stop()
                    while (current(gen) && SystemClock.elapsedRealtime() - started < maxMs) {
                        val head = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        if (head >= (framesWritten and 0xFFFFFFFFL)) break
                        Thread.sleep(5L)
                    }
                }
            } catch (_: Exception) {
            } finally {
                lock.withLock {
                    if (currentTrack === track) {
                        currentTrack = null
                        playing = false
                    }
                    try {
                        track.release()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private object AudioChannel {
        const val MONO = AudioFormat.CHANNEL_OUT_MONO
        const val STEREO = AudioFormat.CHANNEL_OUT_STEREO
    }

    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val textQueue = ArrayDeque<Utterance>()
    private val playbackQueue = ArrayDeque<Clip>()
    private val activeItems = LinkedHashSet<Utterance>()
    private var generation = 0
    private var echoTailUntilMs = 0L
    private val sentenceBuffer = Sbv2SentenceBuffer()

    @Volatile
    private var playing = false
    private var currentTrack: AudioTrack? = null
    private var currentConn: HttpURLConnection? = null
    private var streamingClip: Clip? = null
    private var playingClip: Clip? = null

    private val synthesisWorker = daemonThread("echomuse-irodori-tts", ::synthesisLoop)
    private val playbackWorker = daemonThread("echomuse-irodori-playback", ::playbackLoop)

    private fun daemonThread(name: String, body: () -> Unit): Thread =
        Thread(body, name).apply {
            isDaemon = true
            start()
        }

    private fun current(gen: Int): Boolean = lock.withLock { generation == gen }

    fun isBusy(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean =
        lock.withLock {
            activeItems.isNotEmpty() || sentenceBuffer.hasPendingText() || nowElapsedMs < echoTailUntilMs
        }

    fun isPlaying(): Boolean = playing

    /** True during playback and its echo tail, unless another utterance is already being prepared. */
    fun isPlaybackVisible(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean =
        lock.withLock {
            playing || (activeItems.isEmpty() && !sentenceBuffer.hasPendingText() && nowElapsedMs < echoTailUntilMs)
        }

    fun onTranscriptDelta(responseId: String?, text: String) {
        lock.withLock {
            for (sentence in sentenceBuffer.onDelta(responseId, text)) enqueueLocked(sentence)
        }
    }

    fun onTranscriptDone(responseId: String?, text: String) {
        lock.withLock {
            for (sentence in sentenceBuffer.onDone(responseId, text)) enqueueLocked(sentence)
        }
    }

    /** Sends unfinished buffered text to synthesis when no more transcript will arrive. */
    fun finishPendingText() {
        lock.withLock {
            for (sentence in sentenceBuffer.drainPending()) enqueueLocked(sentence)
        }
    }

    fun finishPendingTextForResponse(responseId: String?) {
        lock.withLock {
            for (sentence in sentenceBuffer.drainPendingForResponse(responseId)) enqueueLocked(sentence)
        }
    }

    fun flush() {
        val conn: HttpURLConnection?
        val track: AudioTrack?
        lock.withLock {
            generation++
            sentenceBuffer.reset()
            textQueue.clear()
            for (clip in playbackQueue) clip.item.completed = true
            playbackQueue.clear()
            for (item in activeItems) item.completed = true
            activeItems.clear()
            echoTailUntilMs = 0L
            playing = false
            conn = currentConn
            track = currentTrack
            // Unblock a playback worker waiting for more PCM from the cancelled clip.
            streamingClip?.end()
            playingClip?.end()
            changed.signalAll()
        }
        try {
            conn?.disconnect()
        } catch (_: Exception) {
        }
        lock.withLock {
            if (track != null && currentTrack === track) {
                try {
                    track.pause()
                    track.flush()
                    track.stop()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun enqueueLocked(text: String) {
        val item = Utterance(generation, text)
        activeItems.add(item)
        textQueue.addLast(item)
        changed.signalAll()
    }

    private fun completeLocked(item: Utterance, tail: Boolean) {
        if (!item.completed) {
            item.completed = true
            activeItems.remove(item)
            if (tail && item.gen == generation) {
                echoTailUntilMs = SystemClock.elapsedRealtime() + echoTailMs
            }
        }
        changed.signalAll()
    }

    private fun synthesisLoop() {
        while (true) {
            val item = try {
                lock.withLock {
                    while (textQueue.isEmpty() || playbackQueue.size >= PLAYBACK_QUEUE_CAPACITY) {
                        // Discard cancelled entries; active ones are removed by flush().
                        changed.await()
                    }
                    textQueue.removeFirst()
                }
            } catch (_: InterruptedException) {
                continue
            }
            var clip: Clip? = null
            try {
                if (current(item.gen)) {
                    synthesize(item) { header ->
                        lock.withLock {
                            if (item.gen != generation) {
                                null
                            } else {
                                Clip(item, header).also {
                                    clip = it
                                    streamingClip = it
                                    playbackQueue.addLast(it)
                                    changed.signalAll()
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (current(item.gen)) {
                    Log.w(TAG, "Irodori TTS failed for '" + item.text.take(32) + "': " + e.message)
                }
            } finally {
                lock.withLock {
                    clip?.end()
                    if (streamingClip === clip) streamingClip = null
                    if (clip == null) completeLocked(item, tail = false)
                    changed.signalAll()
                }
            }
        }
    }

    private fun synthesize(item: Utterance, publish: (WavHeader) -> Clip?) {
        val payload = JSONObject()
            .put("model", "irodori")
            .put("input", item.text)
            .put("voice", voiceId)
            .put("response_format", "wav")
            .toString()
            .toByteArray(Charsets.UTF_8)

        val conn = URL(speechUrl).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 5_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (bearerToken.isNotBlank()) {
                conn.setRequestProperty("Authorization", "Bearer " + bearerToken)
            }
            lock.withLock {
                if (item.gen != generation) return
                currentConn = conn
            }

            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "Irodori HTTP " + code)
                conn.errorStream?.close()
                return
            }
            conn.inputStream.use { input ->
                val header = parseWavHeader(input)
                // Publish as soon as the header is known so the first PCM can play immediately.
                val clip = publish(header) ?: return
                val buffer = ByteArray(8192)
                var carry = 0
                var remaining = header.dataSize ?: Long.MAX_VALUE
                while (current(item.gen) && remaining > 0L) {
                    val wanted = minOf((buffer.size - carry).toLong(), remaining).toInt()
                    val n = input.read(buffer, carry, wanted)
                    if (n < 0) break
                    if (n == 0) continue
                    if (remaining != Long.MAX_VALUE) remaining -= n
                    val total = carry + n
                    val aligned = total - total % header.frameSize
                    if (aligned > 0) clip.append(buffer.copyOf(aligned))
                    carry = total - aligned
                    if (carry > 0) System.arraycopy(buffer, aligned, buffer, 0, carry)
                }
            }
        } finally {
            lock.withLock {
                if (currentConn === conn) currentConn = null
            }
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun playbackLoop() {
        var output: Output? = null
        try {
            while (true) {
                val clip = try {
                    lock.withLock {
                        while (playbackQueue.isEmpty()) changed.await()
                        playbackQueue.removeFirst().also {
                            playingClip = it
                            changed.signalAll()
                        }
                    }
                } catch (_: InterruptedException) {
                    continue
                }
                val item = clip.item
                var failed = false
                try {
                    if (current(item.gen)) {
                        when {
                            streamingOutput != null -> {
                                lock.withLock { if (item.gen == generation) playing = true }
                                while (current(item.gen)) {
                                    val chunk = clip.next() ?: break
                                    streamingOutput(chunk)
                                }
                            }
                            playbackOutput != null -> {
                                lock.withLock { if (item.gen == generation) playing = true }
                                playbackOutput(clip.allPcm())
                            }
                            else -> {
                                var first = true
                                while (current(item.gen)) {
                                    val chunk = clip.next() ?: break
                                    if (first) {
                                        first = false
                                        if (output != null && !output.compatible(clip)) {
                                            output.close(drain = true)
                                            output = null
                                        }
                                        if (output == null) {
                                            val created = Output(clip.header, item.gen)
                                            try {
                                                created.start()
                                            } catch (e: Exception) {
                                                created.close(drain = false)
                                                throw e
                                            }
                                            output = created
                                        }
                                        lock.withLock { if (item.gen == generation) playing = true }
                                    }
                                    output?.write(chunk)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    failed = true
                    if (current(item.gen)) {
                        Log.w(TAG, "Irodori playback failed: " + e.message)
                    }
                }

                // Keep the same AudioTrack for consecutive clips with the same format.
                var keep = false
                val out = output
                if (out != null && !failed && current(item.gen)) {
                    keep = try {
                        lock.withLock {
                            var waitedNs = 0L
                            val limitNs = TimeUnit.MILLISECONDS.toNanos(40L)
                            val start = System.nanoTime()
                            while (playbackQueue.isEmpty() && item.gen == generation &&
                                activeItems.any { it !== item } && waitedNs < limitNs
                            ) {
                                changed.awaitNanos(limitNs - waitedNs)
                                waitedNs = System.nanoTime() - start
                            }
                            val next = playbackQueue.firstOrNull()
                            next != null && out.compatible(next)
                        }
                    } catch (_: InterruptedException) {
                        false
                    }
                }
                if (!keep && output != null) {
                    val closing = output
                    output = null
                    closing.close(drain = !failed)
                }
                lock.withLock {
                    if (playingClip === clip) playingClip = null
                    if (!keep) {
                        // A new generation has its own playback state.
                        if (item.gen == generation) playing = false
                    }
                    completeLocked(item, tail = true)
                }
            }
        } finally {
            output?.close(drain = false)
        }
    }

    companion object {
        private const val TAG = "IrodoriTtsPlayer"
        private const val PLAYBACK_QUEUE_CAPACITY = 2
        private val END = ByteArray(0)
        const val DEFAULT_SPEECH_URL = "http://192.168.1.5:18889/v1/audio/speech"
        const val DEFAULT_TOKEN = "echomuse-irodori"
        const val DEFAULT_VOICE_ID = "de863f21-0f74-460b-bbf5-7aeddc113a84"
    }
}
