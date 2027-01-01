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
        val pending = goAsync()
        Thread {
            try {
                for (model in listOf("seia", "alexa")) {
                    WakeWordDetector(WakeSensitivity.DEFAULT, WakeWordModels.file(context, "$model.pte")).use { detector ->
                        for (sample in listOf("seia", "alexa")) {
                            detector.resetWithThreshold(0.22f)
                            val pcm = File(context.filesDir, "wakeword-probe/$sample.pcm").readBytes()
                            var hit = false
                            var peak = 0f
                            for (offset in pcm.indices step 3840) {
                                val frame = pcm.copyOfRange(offset, minOf(offset + 3840, pcm.size))
                                hit = detector.feedPcm(frame, 48000) || hit
                                peak = maxOf(peak, detector.takePeakWindowMean())
                            }
                            Log.i("WakeWordProbe", "model=$model sample=$sample hit=$hit peakMean=$peak")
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
