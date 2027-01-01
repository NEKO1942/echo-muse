package jp.nuits.echomuse.service

import android.content.Context
import android.util.Log
import java.io.File
import org.json.JSONObject

/** Local, app-private settings. Never package this file as an Android asset. */
internal class EndpointSettings(
    val ttsUrl: String = "",
    val ttsToken: String = "",
    val homeAssistantBaseUrl: String = "",
    val voiceCommandUrl: String = "",
    val localCommandUrl: String = "",
    val alexaHost: String = "",
    val videoBaseUrl: String = "",
)

internal fun parseEndpointSettings(body: String): EndpointSettings {
    val json = JSONObject(body)
    fun value(key: String) = json.optString(key, "").trim()
    return EndpointSettings(
        ttsUrl = value("tts_url"),
        ttsToken = value("tts_token"),
        homeAssistantBaseUrl = value("home_assistant_base_url").trimEnd('/'),
        voiceCommandUrl = value("voice_command_url"),
        localCommandUrl = value("local_command_url"),
        alexaHost = value("alexa_host"),
        videoBaseUrl = value("video_base_url").trimEnd('/'),
    )
}

internal object PrivateEndpoints {
    @Volatile var current = EndpointSettings()
        private set
    private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        val file = File(context.filesDir, "private_endpoints.json")
        current = if (file.isFile) {
            try {
                parseEndpointSettings(file.readText())
            } catch (e: Exception) {
                Log.w("PrivateEndpoints", "Cannot read local settings: " + e.javaClass.simpleName)
                EndpointSettings()
            }
        } else EndpointSettings()
        initialized = true
    }
}
