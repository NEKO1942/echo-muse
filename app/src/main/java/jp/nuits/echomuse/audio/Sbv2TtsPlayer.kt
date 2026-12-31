package jp.nuits.echomuse.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import jp.nuits.muse.protocol.VoicePcmSink
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

internal object SilentVoicePcmSink : VoicePcmSink {
    override val queueCapacityBytes: Int = 96_000
    override val queuedBytes: Int = 0
    override fun writePcm(pcm: ByteArray): Int = pcm.size
    override fun flushPcm(): Int = 0
}

/**
 * Buffers streaming transcript deltas per responseId and emits complete sentences
 * without duplicating text when TranscriptDone arrives.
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
        if (key != currentResponseKey) {
            currentResponseKey = key
            fullReceived = ""
            emittedLength = 0
        }
        fullReceived += delta
        return drainCompleteSentences()
    }

    @Synchronized
    fun onDone(responseId: String?, finalText: String): List<String> {
        val key = responseId ?: "anon:$anonymousSeq"
        if (key != currentResponseKey) {
            currentResponseKey = key
            fullReceived = finalText
            emittedLength = 0
        } else if (finalText.length > fullReceived.length) {
            fullReceived = finalText
        }
        val out = mutableListOf<String>()
        out += drainCompleteSentences()
        if (emittedLength < fullReceived.length) {
            val rest = fullReceived.substring(emittedLength).trim()
            emittedLength = fullReceived.length
            if (isSpeakable(rest)) out += rest
        }
        if (responseId == null) anonymousSeq++
        return out
    }

    private fun drainCompleteSentences(): List<String> {
        val out = mutableListOf<String>()
        var idx = emittedLength
        while (idx < fullReceived.length) {
            val ch = fullReceived[idx]
            if (ch == '。' || ch == '！' || ch == '？' || ch == '!' || ch == '?' || ch == '\n') {
                val end = idx + 1
                val segment = fullReceived.substring(emittedLength, end).trim()
                emittedLength = end
                if (isSpeakable(segment)) out += segment
            }
            idx++
        }
        return out
    }

    private fun isSpeakable(text: String): Boolean =
        text.any { it.isLetterOrDigit() || it.code >= 0x3040 }
}

internal class Sbv2TtsPlayer(
    private val speechUrl: String = DEFAULT_SPEECH_URL,
    private val bearerToken: String = DEFAULT_TOKEN,
    private val voiceId: String = DEFAULT_VOICE_ID,
    private val echoTailMs: Long = 350L,
    private val playbackOutput: ((ByteArray) -> Unit)? = null,
) {
    private data class Utterance(val gen: Int, val text: String)

    private val queue = LinkedBlockingQueue<Utterance>()
    private val generation = AtomicInteger(0)
    private val activeWork = AtomicInteger(0)
    private val echoTailUntilMs = AtomicLong(0L)
    private val sentenceBuffer = Sbv2SentenceBuffer()
    private val workLock = Any()

    @Volatile
    private var playing = false

    @Volatile
    private var currentTrack: AudioTrack? = null

    @Volatile
    private var currentConn: HttpURLConnection? = null

    private val worker = Thread(::runLoop, "echomuse-irodori-tts").apply {
        isDaemon = true
        start()
    }

    fun isBusy(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean =
        synchronized(workLock) {
            activeWork.get() > 0 || nowElapsedMs < echoTailUntilMs.get()
        }

    /** True during playback and its echo tail, unless another utterance is already being prepared. */
    fun isPlaybackVisible(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean =
        synchronized(workLock) {
            playing || (activeWork.get() == 0 && nowElapsedMs < echoTailUntilMs.get())
        }

    fun onTranscriptDelta(responseId: String?, text: String) {
        val gen = generation.get()
        for (sentence in sentenceBuffer.onDelta(responseId, text)) {
            enqueue(gen, sentence)
        }
    }

    fun onTranscriptDone(responseId: String?, text: String) {
        val gen = generation.get()
        for (sentence in sentenceBuffer.onDone(responseId, text)) {
            enqueue(gen, sentence)
        }
    }

    fun flush() {
        synchronized(workLock) {
            generation.incrementAndGet()
            sentenceBuffer.reset()
            while (queue.poll() != null) activeWork.decrementAndGet()
            echoTailUntilMs.set(0L)
        }
        try {
            currentConn?.disconnect()
        } catch (_: Exception) {
        }
        val track = currentTrack
        if (track != null) {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Exception) {
            }
        }
    }

    private fun enqueue(gen: Int, text: String) {
        // Count the utterance before publishing it so it is never invisible between the queue and the worker.
        synchronized(workLock) {
            if (gen != generation.get()) return
            activeWork.incrementAndGet()
            queue.offer(Utterance(gen, text))
        }
    }

    private fun runLoop() {
        while (true) {
            val item = try {
                queue.take()
            } catch (_: InterruptedException) {
                continue
            }
            try {
                if (item.gen == generation.get()) synthesizeAndPlay(item)
            } catch (e: Exception) {
                if (item.gen == generation.get()) {
                    Log.w(TAG, "Irodori TTS failed for '${item.text.take(32)}': ${e.message}")
                }
            } finally {
                synchronized(workLock) {
                    if (item.gen == generation.get()) {
                        echoTailUntilMs.set(SystemClock.elapsedRealtime() + echoTailMs)
                    }
                    activeWork.decrementAndGet()
                }
            }
        }
    }

    private fun synthesizeAndPlay(item: Utterance) {
        val payload = JSONObject()
            .put("model", "irodori")
            .put("input", item.text)
            .put("voice", voiceId)
            .put("response_format", "wav")
            .toString()
            .toByteArray(Charsets.UTF_8)

        val url = URL(speechUrl)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 5_000
            readTimeout = 30_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (bearerToken.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        currentConn = conn
        val wavBytes = try {
            conn.outputStream.use { it.write(payload) }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "Irodori HTTP $code")
                return
            }
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16_384)
                while (true) {
                    if (item.gen != generation.get()) return
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
        } finally {
            currentConn = null
            conn.disconnect()
        }

        if (item.gen != generation.get()) return
        if (playbackOutput != null) {
            playing = true
            try {
                playbackOutput(wavBytes)
            } finally {
                playing = false
            }
        } else {
            playWav(wavBytes, item.gen)
        }
    }

    private fun playWav(wav: ByteArray, gen: Int) {
        if (wav.size < 44) return
        val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        var sampleRate = 24_000
        var channels = 1
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= wav.size) {
            val id = String(wav, pos, 4, Charsets.US_ASCII)
            val size = bb.getInt(pos + 4)
            val chunkStart = pos + 8
            if (id == "fmt " && size >= 16 && chunkStart + 16 <= wav.size) {
                channels = bb.getShort(chunkStart + 2).toInt() and 0xFFFF
                sampleRate = bb.getInt(chunkStart + 4)
                bitsPerSample = bb.getShort(chunkStart + 14).toInt() and 0xFFFF
            } else if (id == "data") {
                dataOffset = chunkStart
                val remaining = wav.size - chunkStart; dataSize = if (size <= 0 || size > remaining) remaining else size
                break
            }
            pos = chunkStart + size + (size and 1)
        }
        if (dataOffset < 0 || dataSize <= 0 || bitsPerSample != 16) return

        val channelConfig = if (channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, channelConfig, AudioFormat.ENCODING_PCM_16BIT)
            .coerceAtLeast(8192)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(channelConfig)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        currentTrack = track
        try {
            playing = true
            track.play()
            var written = 0
            val chunk = 4096
            while (written < dataSize && gen == generation.get()) {
                val len = (dataSize - written).coerceAtMost(chunk)
                val res = track.write(wav, dataOffset + written, len)
                if (res <= 0) break
                written += res
            }
            if (gen == generation.get()) {
                val tailMs = ((minBuf.toLong() * 1000L) / (sampleRate * channels * 2)).coerceIn(80L, 400L)
                Thread.sleep(tailMs)
            }
        } finally {
            playing = false
            currentTrack = null
            try {
                track.stop()
            } catch (_: Exception) {
            }
            try {
                track.release()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val TAG = "IrodoriTtsPlayer"
        const val DEFAULT_SPEECH_URL = "http://192.168.1.5:18889/v1/audio/speech"
        const val DEFAULT_TOKEN = "echomuse-irodori"
        const val DEFAULT_VOICE_ID = "de863f21-0f74-460b-bbf5-7aeddc113a84"
    }
}

