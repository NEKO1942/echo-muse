package jp.nuits.echomuse.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import jp.nuits.muse.wakeword.WakeSensitivity
import jp.nuits.muse.wakeword.WakeWordDetector
import java.io.File

/** Debug-only probe for PCM16LE mono 48 kHz files supplied through adb. */
class WakeWordProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "jp.nuits.echomuse.WAKE_LIVE") {
            WakeWordDiagnostics.enabled = intent.getBooleanExtra("enabled", false)
            Log.i("WakeLive", "enabled=${WakeWordDiagnostics.enabled}")
            return
        }
        val pending = goAsync()
        Thread {
            try {
                val rate = intent.getIntExtra("rate", 48000)
                require(rate == 16000 || rate == 48000)
                for (model in listOf("seia", "alexa")) {
                    WakeWordDetector(WakeSensitivity.DEFAULT, WakeWordModels.file(context, "$model.pte")).use { detector ->
                        for (sample in listOf("seia", "alexa")) {
                            detector.resetWithThreshold(0.22f)
                            val pcm = File(context.filesDir, "wakeword-probe/$sample${if (rate == 16000) "16" else ""}.pcm").readBytes()
                            var hit = false
                            var peak = 0f
                            for (offset in pcm.indices step (rate * 2 * 40 / 1000)) {
                                val frame = pcm.copyOfRange(offset, minOf(offset + rate * 2 * 40 / 1000, pcm.size))
                                hit = detector.feedPcm(frame, rate) || hit
                                peak = maxOf(peak, detector.takePeakWindowMean())
                            }
                            Log.i("WakeWordProbe", "rate=$rate model=$model sample=$sample hit=$hit peakMean=$peak")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("WakeWordProbe", "Probe failed", e)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
