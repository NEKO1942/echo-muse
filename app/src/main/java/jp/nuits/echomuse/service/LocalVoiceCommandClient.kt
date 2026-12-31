package jp.nuits.echomuse.service

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal data class LocalVoiceCommandResult(
    val matched: Boolean,
    val command: String = "",
    val transcript: String = "",
    val reply: String = "",
) {
    companion object {
        val NO_MATCH = LocalVoiceCommandResult(matched = false)
    }
}

/** Parses the neko voice-command JSON. Anything malformed or unmatched is treated as no match. */
internal fun parseLocalVoiceCommandResponse(body: String?): LocalVoiceCommandResult {
    if (body.isNullOrBlank()) return LocalVoiceCommandResult.NO_MATCH
    return try {
        val json = JSONObject(body)
        val matched = json.optBoolean("matched", false)
        if (!matched) {
            LocalVoiceCommandResult(matched = false, transcript = json.optString("transcript", ""))
        } else {
            LocalVoiceCommandResult(
                matched = true,
                command = json.optString("command", ""),
                transcript = json.optString("transcript", ""),
                reply = json.optString("reply", "").ifBlank { DEFAULT_WOL_REPLY },
            )
        }
    } catch (_: Exception) {
        LocalVoiceCommandResult.NO_MATCH
    }
}

internal const val DEFAULT_WOL_REPLY = "パソコンの電源を入れました。"

/**
 * Asks the neko local voice-command server whether a standby utterance is a local command.
 * Fail-open: any network error, timeout or bad response returns matched=false so Muse still starts.
 */
internal class LocalVoiceCommandClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val connectTimeoutMs: Int = 1_500,
    private val readTimeoutMs: Int = 6_000,
) {
    fun check(pcm16k: ByteArray): LocalVoiceCommandResult {
        if (pcm16k.isEmpty()) return LocalVoiceCommandResult.NO_MATCH
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Content-Type", "application/octet-stream")
                setFixedLengthStreamingMode(pcm16k.size)
            }
            conn.outputStream.use { it.write(pcm16k) }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "voice-command HTTP $code")
                return LocalVoiceCommandResult.NO_MATCH
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseLocalVoiceCommandResponse(body)
        } catch (e: Exception) {
            Log.w(TAG, "voice-command request failed: ${e.message}")
            LocalVoiceCommandResult.NO_MATCH
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val TAG = "LocalVoiceCommand"
        const val DEFAULT_ENDPOINT = "http://192.168.1.5:18891/api/voice-command"
        const val LOCAL_COMMAND_ENDPOINT = "http://192.168.1.5:18891/api/local-command"
    }
}
