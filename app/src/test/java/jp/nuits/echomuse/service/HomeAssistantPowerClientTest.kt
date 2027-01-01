package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeAssistantPowerClientTest {

    @Test
    fun parsePowerStateWatts() {
        val body = """{"entity_id":"sensor.pc_power","state":"123.4","attributes":{"unit_of_measurement":"W"}}"""
        assertEquals(123.4, parsePowerStateJson(body)!!, 0.001)
    }

    @Test
    fun parsePowerStateKilowatts() {
        val body = """{"entity_id":"sensor.pc_power","state":"0.25","attributes":{"unit_of_measurement":"kW"}}"""
        assertEquals(250.0, parsePowerStateJson(body)!!, 0.001)
    }

    @Test
    fun parsePowerStateWithoutUnit() {
        assertEquals(42.0, parsePowerStateJson("""{"state":"42"}""")!!, 0.001)
    }

    @Test
    fun parsePowerStateUnavailable() {
        assertNull(parsePowerStateJson("""{"state":"unavailable","attributes":{"unit_of_measurement":"W"}}"""))
        assertNull(parsePowerStateJson("""{"state":"unknown"}"""))
        assertNull(parsePowerStateJson(""))
        assertNull(parsePowerStateJson("not json"))
    }

    @Test
    fun parseConfigWithExplicitBaseUrl() {
        val config = parseHomeAssistantPowerConfig(
            """{"base_url":"http://home-assistant.example:8123","token":"abc","entities":{"windows":"sensor.a","ps5":"sensor.b"}}""",
        )!!
        assertEquals("http://home-assistant.example:8123", config.baseUrl)
        assertEquals("sensor.a", config.windowsEntity)
        assertEquals("", config.steamMachineEntity)
        assertEquals("sensor.b", config.ps5Entity)
    }

    @Test
    fun parseConfigTrimsTrailingSlash() {
        val config = parseHomeAssistantPowerConfig(
            """{"base_url":"http://home-assistant.example:8123/","token":"abc","entities":{"ubuntu":"sensor.c"}}""",
        )!!
        assertEquals("http://home-assistant.example:8123", config.baseUrl)
    }

    @Test
    fun parseConfigRejectsMissingTokenOrEntities() {
        assertNull(parseHomeAssistantPowerConfig("""{"entities":{"windows":"sensor.a"}}"""))
        assertNull(parseHomeAssistantPowerConfig("""{"token":"abc"}"""))
        assertNull(parseHomeAssistantPowerConfig("""{"token":"abc","entities":{}}"""))
        assertNull(parseHomeAssistantPowerConfig(""))
    }

    @Test
    fun formatWattsRoundsAndHandlesNull() {
        assertEquals("123", formatWatts(123.4))
        assertEquals("124", formatWatts(123.5))
        assertEquals("--", formatWatts(null))
    }
}
