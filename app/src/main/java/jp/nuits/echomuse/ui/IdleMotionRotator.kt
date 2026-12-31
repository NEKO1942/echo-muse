package jp.nuits.echomuse.ui

import kotlin.random.Random

/**
 * Inputs that decide which standby motion set is used on the normal standby screen.
 *
 * Priority: night mode > Spotify playing > late night (23:00-05:59) > daytime.
 */
data class StandbyMotionContext(
    val isNightMode: Boolean,
    val isSpotifyPlaying: Boolean,
    val hourOfDay: Int,
) {
    val isLateNight: Boolean
        get() = hourOfDay >= 23 || hourOfDay < 6

    val mode: StandbyMotionMode
        get() = when {
            isNightMode -> StandbyMotionMode.NIGHT_SLEEP
            isSpotifyPlaying -> StandbyMotionMode.MUSIC
            isLateNight -> StandbyMotionMode.LATE_NIGHT
            else -> StandbyMotionMode.DAYTIME
        }
}

enum class StandbyMotionMode {
    /** Night mode (dim scrim) on: fixed [LocalAvatarAssets.SLEEPING]. */
    NIGHT_SLEEP,
    /** Spotify playing, night mode off: fixed [LocalAvatarAssets.MUSIC_LISTEN]. */
    MUSIC,
    /** Late night, night mode off, Spotify not playing: sleepy / sleeping, occasional yawn. */
    LATE_NIGHT,
    /** Daytime, night mode off, Spotify not playing: base idle plus daytime inserts. */
    DAYTIME,
}

/**
 * Context-aware standby idle motion rotation for the bundled Seia avatar.
 *
 * Pure Kotlin (no Android dependencies) so the timing and choice logic can be unit tested.
 * All times are monotonic milliseconds (e.g. SystemClock.elapsedRealtime()).
 */
class IdleMotionRotator(
    private val random: Random = Random.Default,
    private val baseMinMs: Long = 12_000L,
    private val baseMaxMs: Long = 16_000L,
    private val lateNightBaseMinMs: Long = 14_000L,
    private val lateNightBaseMaxMs: Long = 18_000L,
    private val yawnMs: Long = 3_600L,
    /** Chance, in percent, that a late-night base period is followed by a yawn instead of the other sleepy clip. */
    private val yawnChancePercent: Int = 30,
) {
    /** True while standby idle rotation is running. */
    var active: Boolean = false
        private set

    /** Clip file name that should be playing now. */
    var currentClip: String = LocalAvatarAssets.IDLE
        private set

    var context: StandbyMotionContext = StandbyMotionContext(
        isNightMode = false,
        isSpotifyPlaying = false,
        hourOfDay = 12,
    )
        private set

    val mode: StandbyMotionMode
        get() = context.mode

    private var lastDayVariant: String? = null
    private var nextSwitchAtMs: Long = 0L

    val isShowingVariant: Boolean
        get() = currentClip != baseClipFor(mode)

    /**
     * Applies a new context. If the effective mode changes while rotation is running, the
     * rotation restarts from the new mode's starting clip. Returns true when the mode changed.
     * While rotation is stopped, the context is only remembered for the next [start].
     */
    fun updateContext(newContext: StandbyMotionContext, nowMs: Long): Boolean {
        val previousMode = context.mode
        context = newContext
        val newMode = context.mode
        if (previousMode == newMode) return false
        if (active) beginMode(nowMs)
        return true
    }

    /**
     * Starts rotation if it is not running yet. If it is already running, the current position
     * is kept. Returns the clip to show.
     */
    fun start(nowMs: Long): String {
        if (!active) {
            active = true
            beginMode(nowMs)
        }
        return currentClip
    }

    /**
     * Stops rotation (leaving IDLE, entering slideshow / suspended mode, pausing, ...).
     * The next [start] begins again from the current mode's starting clip.
     */
    fun stop(): String {
        active = false
        currentClip = LocalAvatarAssets.IDLE
        nextSwitchAtMs = 0L
        return currentClip
    }

    /** Milliseconds until the next switch, or null when rotation is not running or the mode is fixed. */
    fun millisUntilSwitch(nowMs: Long): Long? {
        if (!active) return null
        if (mode == StandbyMotionMode.NIGHT_SLEEP || mode == StandbyMotionMode.MUSIC) return null
        return (nextSwitchAtMs - nowMs).coerceAtLeast(0L)
    }

    /**
     * Advances the rotation if its scheduled switch time has arrived and returns the clip that
     * should be playing afterwards.
     */
    fun advanceIfDue(nowMs: Long): String {
        if (!active) return LocalAvatarAssets.IDLE
        if (mode == StandbyMotionMode.NIGHT_SLEEP || mode == StandbyMotionMode.MUSIC) return currentClip
        if (nowMs < nextSwitchAtMs) return currentClip
        when (mode) {
            StandbyMotionMode.DAYTIME -> advanceDaytime(nowMs)
            StandbyMotionMode.LATE_NIGHT -> advanceLateNight(nowMs)
            else -> Unit
        }
        return currentClip
    }

    private fun beginMode(nowMs: Long) {
        when (mode) {
            StandbyMotionMode.NIGHT_SLEEP -> {
                currentClip = LocalAvatarAssets.SLEEPING
                nextSwitchAtMs = 0L
            }
            StandbyMotionMode.MUSIC -> {
                currentClip = LocalAvatarAssets.MUSIC_LISTEN
                nextSwitchAtMs = 0L
            }
            StandbyMotionMode.LATE_NIGHT -> {
                currentClip = LocalAvatarAssets.IDLE_SLEEPY
                nextSwitchAtMs = nowMs + pickDuration(lateNightBaseMinMs, lateNightBaseMaxMs)
            }
            StandbyMotionMode.DAYTIME -> {
                currentClip = LocalAvatarAssets.IDLE
                nextSwitchAtMs = nowMs + pickDuration(baseMinMs, baseMaxMs)
            }
        }
    }

    private fun advanceDaytime(nowMs: Long) {
        if (currentClip == LocalAvatarAssets.IDLE) {
            val next = pickDayVariant()
            currentClip = next
            lastDayVariant = next
            nextSwitchAtMs = nowMs + daytimeVariantDuration(next)
        } else {
            currentClip = LocalAvatarAssets.IDLE
            nextSwitchAtMs = nowMs + pickDuration(baseMinMs, baseMaxMs)
        }
    }

    private fun advanceLateNight(nowMs: Long) {
        if (currentClip == LocalAvatarAssets.IDLE_YAWN) {
            currentClip = otherLateNightBase(lastLateNightBase)
            lastLateNightBase = currentClip
            nextSwitchAtMs = nowMs + pickDuration(lateNightBaseMinMs, lateNightBaseMaxMs)
            return
        }
        lastLateNightBase = currentClip
        val yawn = random.nextInt(100) < yawnChancePercent
        currentClip = if (yawn) LocalAvatarAssets.IDLE_YAWN else otherLateNightBase(currentClip)
        nextSwitchAtMs = if (yawn) nowMs + yawnMs else nowMs + pickDuration(lateNightBaseMinMs, lateNightBaseMaxMs)
    }

    private var lastLateNightBase: String = LocalAvatarAssets.IDLE_SLEEPY

    private fun otherLateNightBase(current: String): String =
        if (current == LocalAvatarAssets.IDLE_SLEEPY) LocalAvatarAssets.SLEEPING else LocalAvatarAssets.IDLE_SLEEPY

    private fun pickDayVariant(): String {
        val pool = LocalAvatarAssets.DAYTIME_VARIANTS
        val choices = if (pool.size > 1 && lastDayVariant != null) pool.filter { it != lastDayVariant } else pool
        return choices[random.nextInt(choices.size)]
    }

    private fun daytimeVariantDuration(name: String): Long = when (name) {
        LocalAvatarAssets.IDLE_LOOK_AROUND -> if (random.nextBoolean()) 3_600L else 7_200L
        LocalAvatarAssets.IDLE_SIP_TEA -> if (random.nextBoolean()) 3_800L else 7_600L
        LocalAvatarAssets.IDLE_TILT_HEAD -> if (random.nextBoolean()) 2_800L else 5_600L
        else -> pickDuration(10_000L, 12_000L)
    }

    private fun baseClipFor(m: StandbyMotionMode): String = when (m) {
        StandbyMotionMode.NIGHT_SLEEP -> LocalAvatarAssets.SLEEPING
        StandbyMotionMode.MUSIC -> LocalAvatarAssets.MUSIC_LISTEN
        StandbyMotionMode.LATE_NIGHT -> LocalAvatarAssets.IDLE_SLEEPY
        StandbyMotionMode.DAYTIME -> LocalAvatarAssets.IDLE
    }

    private fun pickDuration(minMs: Long, maxMs: Long): Long {
        if (maxMs <= minMs) return minMs
        return minMs + random.nextLong(maxMs - minMs + 1)
    }
}
