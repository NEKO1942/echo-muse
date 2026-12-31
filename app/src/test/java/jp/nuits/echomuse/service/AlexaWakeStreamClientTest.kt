package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlexaWakeStreamClientTest {
    @Test
    fun wakeMeansAlexaLocalCommand() {
        assertEquals(WakeStreamEvent.ALEXA, parseWakeEvent("WAKE"))
        assertEquals(WakeStreamEvent.ALEXA, parseWakeEvent(" WAKE \r"))
    }

    @Test
    fun wakeMuseMeansSeiaMuseCall() {
        assertEquals(WakeStreamEvent.SEIA_MUSE, parseWakeEvent("WAKE_MUSE"))
        assertEquals(WakeStreamEvent.SEIA_MUSE, parseWakeEvent("WAKE_MUSE\r"))
    }

    @Test
    fun unknownLinesAreIgnored() {
        assertNull(parseWakeEvent(""))
        assertNull(parseWakeEvent("WAKE_"))
        assertNull(parseWakeEvent("WAKE MUSE"))
        assertNull(parseWakeEvent("wake"))
    }
}
