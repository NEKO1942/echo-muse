package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class IdleMotionRotatorTest {
    private val base = LocalAvatarAssets.IDLE
    private val variants = LocalAvatarAssets.IDLE_VARIANTS

    @Test fun registersFourStandbyVariants() {
        assertEquals(
            listOf("idle_tea.mp4", "idle_read.mp4", "idle_sleepy.mp4", "idle_bird.mp4"),
            variants,
        )
        assertFalse(variants.contains(base))
    }

    @Test fun startsWithBaseIdle() {
        val r = IdleMotionRotator(random = Random(1))
        assertFalse(r.active)
        assertEquals(base, r.start(0L))
        assertTrue(r.active)
        assertFalse(r.isShowingVariant)
    }

    @Test fun baseIdleLastsBetween12And16Seconds() {
        repeat(50) { seed ->
            val r = IdleMotionRotator(random = Random(seed))
            r.start(1_000L)
            val wait = r.millisUntilSwitch(1_000L)!!
            assertTrue("base wait $wait", wait in 12_000L..16_000L)
            assertEquals(base, r.advanceIfDue(1_000L + wait - 1))
            assertNotEquals(base, r.advanceIfDue(1_000L + wait))
        }
    }

    @Test fun variantLastsBetween10And12SecondsThenReturnsToBase() {
        repeat(50) { seed ->
            val r = IdleMotionRotator(random = Random(seed))
            r.start(0L)
            val t1 = r.millisUntilSwitch(0L)!!
            val variant = r.advanceIfDue(t1)
            assertTrue(variant in variants)
            assertTrue(r.isShowingVariant)
            val hold = r.millisUntilSwitch(t1)!!
            assertTrue("variant hold $hold", hold in 10_000L..12_000L)
            assertEquals(variant, r.advanceIfDue(t1 + hold - 1))
            assertEquals(base, r.advanceIfDue(t1 + hold))
            assertFalse(r.isShowingVariant)
        }
    }

    @Test fun alternatesBaseAndVariantAndNeverRepeatsVariantConsecutively() {
        repeat(20) { seed ->
            val r = IdleMotionRotator(random = Random(seed))
            var now = 0L
            r.start(now)
            val seenVariants = mutableListOf<String>()
            var expectVariant = true
            repeat(60) {
                now += r.millisUntilSwitch(now)!!
                val clip = r.advanceIfDue(now)
                if (expectVariant) {
                    assertTrue("expected variant, got $clip", clip in variants)
                    seenVariants += clip
                } else {
                    assertEquals(base, clip)
                }
                expectVariant = !expectVariant
            }
            for (i in 1 until seenVariants.size) {
                assertNotEquals("variant repeated at $i", seenVariants[i - 1], seenVariants[i])
            }
            assertEquals(variants.toSet(), seenVariants.toSet())
        }
    }

    @Test fun startWhileActiveKeepsCurrentPosition() {
        val r = IdleMotionRotator(random = Random(3))
        r.start(0L)
        val t1 = r.millisUntilSwitch(0L)!!
        val variant = r.advanceIfDue(t1)
        val remaining = r.millisUntilSwitch(t1 + 1_000L)
        assertEquals(variant, r.start(t1 + 1_000L))
        assertEquals(remaining, r.millisUntilSwitch(t1 + 1_000L))
    }

    @Test fun stopCancelsRotationAndNextStartBeginsFromBaseIdle() {
        val r = IdleMotionRotator(random = Random(7))
        r.start(0L)
        val t1 = r.millisUntilSwitch(0L)!!
        assertTrue(r.advanceIfDue(t1) in variants)
        assertEquals(base, r.stop())
        assertFalse(r.active)
        assertNull(r.millisUntilSwitch(t1))
        // Ticks after stop never bring a variant back.
        assertEquals(base, r.advanceIfDue(t1 + 60_000L))
        assertEquals(base, r.start(t1 + 60_000L))
        assertFalse(r.isShowingVariant)
        val wait = r.millisUntilSwitch(t1 + 60_000L)!!
        assertTrue(wait in 12_000L..16_000L)
    }

    @Test fun noVariantsMeansStaysOnBaseIdle() {
        val r = IdleMotionRotator(variants = emptyList(), random = Random(1))
        assertEquals(base, r.start(0L))
        assertFalse(r.active)
        assertNull(r.millisUntilSwitch(0L))
        assertEquals(base, r.advanceIfDue(100_000L))
    }
}
