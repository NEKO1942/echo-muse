package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class IdleMotionRotatorTest {
    private val idle = LocalAvatarAssets.IDLE
    private val daytime = LocalAvatarAssets.DAYTIME_VARIANTS
    private val lateBases = LocalAvatarAssets.LATE_NIGHT_BASES
    private val yawn = LocalAvatarAssets.IDLE_YAWN
    private val sleeping = LocalAvatarAssets.SLEEPING
    private val music = LocalAvatarAssets.MUSIC_LISTEN
    private val sleepy = LocalAvatarAssets.IDLE_SLEEPY

    private fun ctx(night: Boolean = false, spotify: Boolean = false, hour: Int = 12) =
        StandbyMotionContext(night, spotify, hour)

    private fun started(context: StandbyMotionContext, seed: Int = 1): IdleMotionRotator {
        val r = IdleMotionRotator(random = Random(seed))
        r.updateContext(context, 0L)
        r.start(0L)
        return r
    }

    private fun collect(r: IdleMotionRotator, steps: Int, start: Long = 0L): List<String> {
        var now = start
        val clips = mutableListOf(r.currentClip)
        repeat(steps) {
            val wait = r.millisUntilSwitch(now) ?: return clips
            now += wait
            clips += r.advanceIfDue(now)
        }
        return clips
    }

    @Test fun registersDaytimeAndContextClips() {
        assertEquals(
            listOf(
                "idle_look_around.mp4",
                "idle_sip_tea.mp4",
                "idle_tilt_head.mp4",
                "idle_read.mp4",
                "idle_bird.mp4",
            ),
            daytime,
        )
        assertEquals(listOf("idle_sleepy.mp4", "sleeping.mp4"), lateBases)
        assertFalse(LocalAvatarAssets.STANDBY_MOTIONS.contains("idle_tea.mp4"))
        assertFalse(daytime.contains(idle))
    }

    @Test fun priorityNightModeOverridesSpotifyAndTime() {
        assertEquals(StandbyMotionMode.NIGHT_SLEEP, ctx(night = true, spotify = true, hour = 14).mode)
        assertEquals(StandbyMotionMode.NIGHT_SLEEP, ctx(night = true, spotify = true, hour = 2).mode)
        assertEquals(StandbyMotionMode.NIGHT_SLEEP, ctx(night = true, spotify = false, hour = 23).mode)
    }

    @Test fun prioritySpotifyOverridesLateNightAndDaytime() {
        assertEquals(StandbyMotionMode.MUSIC, ctx(night = false, spotify = true, hour = 14).mode)
        assertEquals(StandbyMotionMode.MUSIC, ctx(night = false, spotify = true, hour = 23).mode)
        assertEquals(StandbyMotionMode.MUSIC, ctx(night = false, spotify = true, hour = 5).mode)
    }

    @Test fun lateNightIs23Through5AndDaytimeIs6Through22() {
        for (hour in listOf(23, 0, 5)) {
            assertEquals("hour $hour", StandbyMotionMode.LATE_NIGHT, ctx(hour = hour).mode)
        }
        for (hour in listOf(6, 12, 22)) {
            assertEquals("hour $hour", StandbyMotionMode.DAYTIME, ctx(hour = hour).mode)
        }
    }

    @Test fun nightModeStaysOnSleeping() {
        val r = started(ctx(night = true, spotify = true, hour = 1))
        assertEquals(sleeping, r.currentClip)
        assertNull(r.millisUntilSwitch(0L))
        assertEquals(sleeping, r.advanceIfDue(120_000L))
    }

    @Test fun spotifyStaysOnMusicListen() {
        val r = started(ctx(spotify = true, hour = 23))
        assertEquals(music, r.currentClip)
        assertNull(r.millisUntilSwitch(0L))
        assertEquals(music, r.advanceIfDue(120_000L))
    }

    @Test fun daytimeStartsWithIdleAndUsesOnlyDaytimeVariants() {
        repeat(30) { seed ->
            val r = started(ctx(hour = 10), seed)
            assertEquals(idle, r.currentClip)
            val clips = collect(r, 80)
            val allowed = daytime.toSet() + idle
            for (clip in clips) assertTrue("unexpected $clip", clip in allowed)
            assertEquals(daytime.toSet(), clips.filter { it != idle }.toSet())
            var expectVariant = true
            for (i in 1 until clips.size) {
                if (expectVariant) assertTrue(clips[i] in daytime) else assertEquals(idle, clips[i])
                expectVariant = !expectVariant
            }
        }
    }

    @Test fun daytimeBaseIdleLastsBetween12And16Seconds() {
        repeat(40) { seed ->
            val r = started(ctx(hour = 9), seed)
            val wait = r.millisUntilSwitch(0L)!!
            assertTrue("base wait $wait", wait in 12_000L..16_000L)
            assertEquals(idle, r.advanceIfDue(wait - 1))
            assertTrue(r.advanceIfDue(wait) in daytime)
        }
    }

    @Test fun daytimeVariantDurationsMatchClip() {
        val ranges = mapOf(
            LocalAvatarAssets.IDLE_LOOK_AROUND to setOf(3_600L, 7_200L),
            LocalAvatarAssets.IDLE_SIP_TEA to setOf(3_800L, 7_600L),
            LocalAvatarAssets.IDLE_TILT_HEAD to setOf(2_800L, 5_600L),
            LocalAvatarAssets.IDLE_READ to (10_000L..12_000L).toSet(),
            LocalAvatarAssets.IDLE_BIRD to (10_000L..12_000L).toSet(),
        )
        val seen = mutableMapOf<String, MutableSet<Long>>()
        repeat(80) { seed ->
            val r = started(ctx(hour = 15), seed)
            var now = 0L
            repeat(12) {
                now += r.millisUntilSwitch(now)!!
                val clip = r.advanceIfDue(now)
                if (clip != idle) {
                    val hold = r.millisUntilSwitch(now)!!
                    assertTrue("$clip hold $hold", hold in ranges.getValue(clip))
                    seen.getOrPut(clip) { mutableSetOf() }.add(hold)
                }
            }
        }
        assertEquals(setOf(3_600L, 7_200L), seen[LocalAvatarAssets.IDLE_LOOK_AROUND])
        assertEquals(setOf(3_800L, 7_600L), seen[LocalAvatarAssets.IDLE_SIP_TEA])
        assertEquals(setOf(2_800L, 5_600L), seen[LocalAvatarAssets.IDLE_TILT_HEAD])
    }

    @Test fun daytimeNeverRepeatsVariantConsecutively() {
        repeat(20) { seed ->
            val r = started(ctx(hour = 11), seed)
            val variants = collect(r, 50).filter { it != idle }
            for (i in 1 until variants.size) {
                assertNotEquals("variant repeated at $i", variants[i - 1], variants[i])
            }
        }
    }

    @Test fun lateNightUsesOnlySleepySleepingAndYawn() {
        repeat(40) { seed ->
            val r = started(ctx(hour = 23), seed)
            assertEquals(sleepy, r.currentClip)
            val clips = collect(r, 80)
            val allowed = setOf(sleepy, sleeping, yawn)
            for (clip in clips) assertTrue("unexpected $clip", clip in allowed)
            assertTrue(clips.contains(yawn))
            assertTrue(clips.contains(sleeping))
            assertTrue(clips.contains(sleepy))
        }
        val early = started(ctx(hour = 5), 3)
        assertEquals(sleepy, early.currentClip)
    }

    @Test fun lateNightBaseLasts14To18SecondsAndYawnLastsOneLoop() {
        var sawYawn = false
        repeat(60) { seed ->
            val r = started(ctx(hour = 1), seed)
            val baseWait = r.millisUntilSwitch(0L)!!
            assertTrue("late base $baseWait", baseWait in 14_000L..18_000L)
            var now = 0L
            repeat(16) {
                val before = r.currentClip
                val wait = r.millisUntilSwitch(now)!!
                if (before == yawn) {
                    assertEquals(3_600L, wait)
                    sawYawn = true
                } else {
                    assertTrue("$before hold $wait", wait in 14_000L..18_000L)
                }
                now += wait
                r.advanceIfDue(now)
            }
        }
        assertTrue(sawYawn)
    }

    @Test fun contextTransitionsSwitchImmediately() {
        val r = started(ctx(hour = 14), 4)
        assertEquals(idle, r.currentClip)

        assertTrue(r.updateContext(ctx(spotify = true, hour = 14), 1_000L))
        assertEquals(music, r.currentClip)
        assertEquals(StandbyMotionMode.MUSIC, r.mode)

        assertTrue(r.updateContext(ctx(spotify = false, hour = 14), 2_000L))
        assertEquals(idle, r.currentClip)
        assertEquals(StandbyMotionMode.DAYTIME, r.mode)

        assertTrue(r.updateContext(ctx(night = true, spotify = true, hour = 14), 3_000L))
        assertEquals(sleeping, r.currentClip)

        assertTrue(r.updateContext(ctx(night = false, spotify = true, hour = 14), 4_000L))
        assertEquals(music, r.currentClip)

        assertTrue(r.updateContext(ctx(night = false, spotify = false, hour = 23), 5_000L))
        assertEquals(sleepy, r.currentClip)
        assertEquals(StandbyMotionMode.LATE_NIGHT, r.mode)

        assertTrue(r.updateContext(ctx(night = true, hour = 23), 6_000L))
        assertEquals(sleeping, r.currentClip)

        assertTrue(r.updateContext(ctx(night = false, hour = 6), 7_000L))
        assertEquals(idle, r.currentClip)
        assertFalse(r.updateContext(ctx(night = false, hour = 8), 8_000L))
        assertEquals(idle, r.currentClip)
    }

    @Test fun startWhileActiveKeepsCurrentPosition() {
        val r = started(ctx(hour = 10), 3)
        val t1 = r.millisUntilSwitch(0L)!!
        val variant = r.advanceIfDue(t1)
        val remaining = r.millisUntilSwitch(t1 + 500L)
        assertEquals(variant, r.start(t1 + 500L))
        assertEquals(remaining, r.millisUntilSwitch(t1 + 500L))
    }

    @Test fun stopCancelsRotationAndNextStartUsesCurrentMode() {
        val r = started(ctx(hour = 10), 7)
        val t1 = r.millisUntilSwitch(0L)!!
        assertTrue(r.advanceIfDue(t1) in daytime)
        assertEquals(idle, r.stop())
        assertFalse(r.active)
        assertNull(r.millisUntilSwitch(t1))
        r.updateContext(ctx(night = true, hour = 10), t1 + 1_000L)
        assertEquals(idle, r.currentClip)
        assertEquals(sleeping, r.start(t1 + 1_000L))
        assertTrue(r.active)
    }
}
