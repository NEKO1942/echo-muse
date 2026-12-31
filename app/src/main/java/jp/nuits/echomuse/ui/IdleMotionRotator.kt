package jp.nuits.echomuse.ui

import kotlin.random.Random

/**
 * Standby idle motion rotation for the bundled Seia avatar.
 *
 * While the standby screen shows the idle avatar, the base [LocalAvatarAssets.IDLE] clip plays for
 * about 12-16 s, then one randomly chosen variant (tea / read / sleepy / bird) plays for about
 * 10-12 s, then base idle again, and so on. The same variant is never chosen twice in a row.
 *
 * Pure Kotlin (no Android dependencies) so the timing and choice logic can be unit tested.
 * All times are monotonic milliseconds (e.g. SystemClock.elapsedRealtime()).
 */
class IdleMotionRotator(
    private val variants: List<String> = LocalAvatarAssets.IDLE_VARIANTS,
    private val random: Random = Random.Default,
    private val baseMinMs: Long = 12_000L,
    private val baseMaxMs: Long = 16_000L,
    private val variantMinMs: Long = 10_000L,
    private val variantMaxMs: Long = 12_000L,
) {
    /** True while standby idle rotation is running. */
    var active: Boolean = false
        private set

    /** Clip file name that should be playing now. */
    var currentClip: String = LocalAvatarAssets.IDLE
        private set

    private var lastVariant: String? = null
    private var nextSwitchAtMs: Long = 0L

    val isShowingVariant: Boolean
        get() = currentClip != LocalAvatarAssets.IDLE

    /**
     * Starts rotation from base idle if it is not running yet. If it is already running, the
     * current position in the rotation is kept. Returns the clip to show.
     */
    fun start(nowMs: Long): String {
        if (!active && variants.isNotEmpty()) {
            active = true
            currentClip = LocalAvatarAssets.IDLE
            nextSwitchAtMs = nowMs + pickDuration(baseMinMs, baseMaxMs)
        }
        return currentClip
    }

    /**
     * Stops rotation (leaving IDLE, entering slideshow / suspended mode, pausing, ...).
     * The next [start] begins again from base idle. Returns base idle.
     */
    fun stop(): String {
        active = false
        currentClip = LocalAvatarAssets.IDLE
        nextSwitchAtMs = 0L
        return currentClip
    }

    /** Milliseconds until the next switch, or null when rotation is not running. */
    fun millisUntilSwitch(nowMs: Long): Long? {
        if (!active) return null
        return (nextSwitchAtMs - nowMs).coerceAtLeast(0L)
    }

    /**
     * Advances the rotation if its scheduled switch time has arrived and returns the clip that
     * should be playing afterwards. Returns base idle when rotation is not running.
     */
    fun advanceIfDue(nowMs: Long): String {
        if (!active) return LocalAvatarAssets.IDLE
        if (nowMs < nextSwitchAtMs) return currentClip
        if (isShowingVariant) {
            currentClip = LocalAvatarAssets.IDLE
            nextSwitchAtMs = nowMs + pickDuration(baseMinMs, baseMaxMs)
        } else {
            val next = pickVariant()
            currentClip = next
            lastVariant = next
            nextSwitchAtMs = nowMs + pickDuration(variantMinMs, variantMaxMs)
        }
        return currentClip
    }

    private fun pickVariant(): String {
        val pool = if (variants.size > 1 && lastVariant != null) {
            variants.filter { it != lastVariant }
        } else {
            variants
        }
        return pool[random.nextInt(pool.size)]
    }

    private fun pickDuration(minMs: Long, maxMs: Long): Long {
        if (maxMs <= minMs) return minMs
        return minMs + random.nextLong(maxMs - minMs + 1)
    }
}
