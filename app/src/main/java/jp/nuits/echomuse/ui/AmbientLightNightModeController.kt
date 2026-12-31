package jp.nuits.echomuse.ui

/**
 * Decides automatic night-mode changes from ambient light.
 *
 * The latest lux value is retained, so [evaluate] completes a debounced transition even when an
 * on-change sensor does not emit another event. [onLux] and [evaluate] return the new night-mode
 * state only when it changes, and null otherwise.
 */
class AmbientLightNightModeController(initialNightMode: Boolean = false) {
    var nightMode: Boolean = initialNightMode
        private set

    var manualOverrideActive: Boolean = false
        private set

    var latestLux: Float? = null
        private set

    private var pendingTarget: Boolean? = null
    private var pendingSinceMs: Long = 0L

    /** Records the user's manual choice and holds it until the lighting agrees with that choice. */
    fun onManualToggle(nightModeEnabled: Boolean) {
        nightMode = nightModeEnabled
        manualOverrideActive = true
        clearPending()
    }

    fun onLux(lux: Float, nowMs: Long): Boolean? {
        if (lux.isNaN() || lux < 0f) return null
        latestLux = lux
        return evaluate(nowMs)
    }

    fun evaluate(nowMs: Long): Boolean? {
        val lux = latestLux ?: return null
        val target = when {
            lux <= DARK_LUX_THRESHOLD -> true
            lux >= BRIGHT_LUX_THRESHOLD -> false
            else -> {
                clearPending()
                return null
            }
        }

        if (manualOverrideActive) {
            // Wait for a sustained change to the lighting that matches the manual choice.
            if (target != nightMode) {
                clearPending()
                return null
            }
        } else if (target == nightMode) {
            clearPending()
            return null
        }

        if (pendingTarget != target) {
            pendingTarget = target
            pendingSinceMs = nowMs
            return null
        }

        val requiredMs = if (target) DARK_DEBOUNCE_MS else BRIGHT_DEBOUNCE_MS
        if (nowMs - pendingSinceMs < requiredMs) return null

        clearPending()
        manualOverrideActive = false
        if (nightMode == target) return null
        nightMode = target
        return target
    }

    /** Drops sensor data while the activity is paused, keeping night mode and manual overrides. */
    fun resetSensor() {
        latestLux = null
        clearPending()
    }

    private fun clearPending() {
        pendingTarget = null
        pendingSinceMs = 0L
    }

    companion object {
        const val DARK_LUX_THRESHOLD = 5f
        const val BRIGHT_LUX_THRESHOLD = 15f
        const val DARK_DEBOUNCE_MS = 5_000L
        const val BRIGHT_DEBOUNCE_MS = 3_000L
    }
}
