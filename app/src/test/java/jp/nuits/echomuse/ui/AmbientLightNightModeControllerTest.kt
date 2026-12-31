package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientLightNightModeControllerTest {
    private fun assertTransition(expected: Boolean?, actual: Boolean?) {
        assertEquals(expected, actual)
    }

    private fun darkController(): AmbientLightNightModeController {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(0f, 0L))
        assertTransition(true, c.evaluate(5_000L))
        return c
    }

    @Test
    fun noSensorReadingDoesNothing() {
        val c = AmbientLightNightModeController()
        assertNull(c.evaluate(0L))
        assertNull(c.evaluate(60_000L))
        assertFalse(c.nightMode)
    }

    @Test
    fun darkMustBeSustainedForFiveSeconds() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(5f, 1_000L))
        assertNull(c.onLux(3f, 3_000L))
        assertNull(c.evaluate(5_999L))
        assertFalse(c.nightMode)
        assertTransition(true, c.evaluate(6_000L))
        assertTrue(c.nightMode)
        assertNull(c.evaluate(7_000L))
    }

    @Test
    fun brightMustBeSustainedForThreeSeconds() {
        val c = darkController()
        assertNull(c.onLux(15f, 6_000L))
        assertNull(c.onLux(40f, 7_000L))
        assertNull(c.evaluate(8_999L))
        assertTrue(c.nightMode)
        assertTransition(false, c.evaluate(9_000L))
        assertFalse(c.nightMode)
        assertNull(c.evaluate(10_000L))
    }

    @Test
    fun onChangeSensorCompletesDebounceFromPeriodicEvaluation() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(0f, 0L))
        for (t in 1_000L..4_000L step 1_000L) assertNull(c.evaluate(t))
        assertTransition(true, c.evaluate(5_000L))

        assertNull(c.onLux(100f, 6_000L))
        assertNull(c.evaluate(7_000L))
        assertNull(c.evaluate(8_000L))
        assertTransition(false, c.evaluate(9_000L))
    }

    @Test
    fun briefChangesDoNotSwitchMode() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(100f, 0L))
        assertNull(c.onLux(1f, 1_000L))
        assertNull(c.onLux(100f, 5_000L))
        assertNull(c.evaluate(20_000L))
        assertFalse(c.nightMode)

        assertNull(c.onLux(1f, 21_000L))
        assertNull(c.evaluate(25_999L))
        assertTransition(true, c.evaluate(26_000L))

        assertNull(c.onLux(100f, 27_000L))
        assertNull(c.onLux(0f, 29_000L))
        assertNull(c.evaluate(40_000L))
        assertTrue(c.nightMode)
    }

    @Test
    fun hysteresisBandHoldsStateAndResetsPendingTimers() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(2f, 0L))
        assertNull(c.onLux(10f, 4_000L))
        assertNull(c.evaluate(10_000L))
        assertFalse(c.nightMode)

        assertNull(c.onLux(2f, 11_000L))
        assertNull(c.evaluate(15_999L))
        assertTransition(true, c.evaluate(16_000L))

        assertNull(c.onLux(20f, 17_000L))
        assertNull(c.onLux(14.9f, 19_000L))
        assertNull(c.evaluate(25_000L))
        assertTrue(c.nightMode)
        assertNull(c.onLux(5.1f, 26_000L))
        assertTrue(c.nightMode)

        assertNull(c.onLux(20f, 27_000L))
        assertNull(c.evaluate(29_999L))
        assertTransition(false, c.evaluate(30_000L))

        assertNull(c.onLux(10f, 31_000L))
        assertNull(c.evaluate(60_000L))
        assertFalse(c.nightMode)
    }

    @Test
    fun manualOffWhileDarkLastsUntilRoomBecomesBright() {
        val c = darkController()
        c.onManualToggle(false)
        assertTrue(c.manualOverrideActive)
        assertNull(c.onLux(0f, 6_000L))
        assertNull(c.evaluate(60_000L))
        assertNull(c.onLux(10f, 61_000L))
        assertNull(c.evaluate(70_000L))
        assertFalse(c.nightMode)

        // A brief bright reading must not clear the override.
        assertNull(c.onLux(30f, 71_000L))
        assertNull(c.onLux(0f, 73_000L))
        assertNull(c.evaluate(80_000L))
        assertTrue(c.manualOverrideActive)
        assertFalse(c.nightMode)

        assertNull(c.onLux(30f, 81_000L))
        assertNull(c.evaluate(83_999L))
        assertTrue(c.manualOverrideActive)
        assertNull(c.evaluate(84_000L))
        assertFalse(c.manualOverrideActive)
        assertFalse(c.nightMode)

        assertNull(c.onLux(0f, 85_000L))
        assertTransition(true, c.evaluate(90_000L))
    }

    @Test
    fun manualOnWhileBrightLastsUntilRoomBecomesDark() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(80f, 0L))
        c.onManualToggle(true)
        assertTrue(c.manualOverrideActive)
        assertNull(c.onLux(90f, 1_000L))
        assertNull(c.evaluate(60_000L))
        assertNull(c.onLux(10f, 61_000L))
        assertNull(c.onLux(80f, 62_000L))
        assertNull(c.evaluate(70_000L))
        assertTrue(c.nightMode)

        // A brief dark reading must not clear the override.
        assertNull(c.onLux(0f, 71_000L))
        assertNull(c.onLux(80f, 75_000L))
        assertNull(c.evaluate(80_000L))
        assertTrue(c.manualOverrideActive)
        assertTrue(c.nightMode)

        assertNull(c.onLux(0f, 81_000L))
        assertNull(c.evaluate(85_999L))
        assertTrue(c.manualOverrideActive)
        assertNull(c.evaluate(86_000L))
        assertFalse(c.manualOverrideActive)
        assertTrue(c.nightMode)

        assertNull(c.onLux(80f, 87_000L))
        assertTransition(false, c.evaluate(90_000L))
    }

    @Test
    fun manualToggleCancelsPendingTransition() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(0f, 0L))
        c.onManualToggle(true)
        c.onManualToggle(false)
        assertNull(c.evaluate(5_000L))
        assertNull(c.evaluate(60_000L))
        assertFalse(c.nightMode)
        assertTrue(c.manualOverrideActive)
    }

    @Test
    fun manualToggleBackToMatchingStateRestoresAutomaticControl() {
        val c = darkController()
        c.onManualToggle(false)
        c.onManualToggle(true)
        assertNull(c.evaluate(6_000L))
        assertNull(c.evaluate(11_000L))
        assertFalse(c.manualOverrideActive)

        assertNull(c.onLux(50f, 12_000L))
        assertTransition(false, c.evaluate(15_000L))
    }

    @Test
    fun pausingDropsStaleReadingButKeepsManualOverride() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(0f, 0L))
        c.resetSensor()
        assertNull(c.evaluate(10_000L))
        assertFalse(c.nightMode)

        assertNull(c.onLux(0f, 11_000L))
        assertNull(c.evaluate(15_999L))
        assertTransition(true, c.evaluate(16_000L))

        c.onManualToggle(false)
        c.resetSensor()
        assertNull(c.onLux(0f, 20_000L))
        assertNull(c.evaluate(30_000L))
        assertFalse(c.nightMode)
        assertTrue(c.manualOverrideActive)
    }

    @Test
    fun invalidReadingsAreIgnored() {
        val c = AmbientLightNightModeController()
        assertNull(c.onLux(Float.NaN, 0L))
        assertNull(c.onLux(-1f, 1_000L))
        assertNull(c.latestLux)
        assertNull(c.onLux(0f, 2_000L))
        assertNull(c.onLux(Float.NaN, 3_000L))
        assertTransition(true, c.evaluate(7_000L))
    }
}
