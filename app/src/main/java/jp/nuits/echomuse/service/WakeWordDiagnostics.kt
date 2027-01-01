package jp.nuits.echomuse.service

/** Opt-in debug metrics. Microphone samples are never stored. */
internal object WakeWordDiagnostics {
    @Volatile var enabled: Boolean = false
}
