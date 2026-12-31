package jp.nuits.echomuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherClientTest {
    private fun body(temp: String, code: String, isDay: String = "1") = """
        {
          "latitude": 35.7,
          "longitude": 139.625,
          "timezone": "Asia/Tokyo",
          "current_units": {"temperature_2m": "°C", "weather_code": "wmo code"},
          "current": {"time": "2026-12-31T21:45", "interval": 900, "temperature_2m": $temp, "weather_code": $code, "is_day": $isDay}
        }
    """.trimIndent()

    @Test
    fun parsesCurrentWeather() {
        val info = parseOpenMeteoJson(body("3.8", "51", "0"), 1234L)
        assertNotNull(info)
        assertEquals(4, info!!.temperatureC)
        assertEquals(51, info.weatherCode)
        assertFalse(info.isDay)
        assertEquals("霧雨", info.labelJa)
        assertEquals(1234L, info.updatedAtMs)
        assertEquals("霧雨 4°C", info.formatCompact())
    }

    @Test
    fun roundsTemperatureToNearestDegree() {
        assertEquals(8, parseOpenMeteoJson(body("8.4", "0"), 0L)!!.temperatureC)
        assertEquals(9, parseOpenMeteoJson(body("8.5", "0"), 0L)!!.temperatureC)
        assertEquals(-2, parseOpenMeteoJson(body("-1.6", "0"), 0L)!!.temperatureC)
        assertEquals(-2, parseOpenMeteoJson(body("-2.0", "0"), 0L)!!.temperatureC)
        assertTrue(parseOpenMeteoJson(body("12.0", "0", "1"), 0L)!!.isDay)
    }

    @Test
    fun mapsWmoCodesToShortJapaneseLabels() {
        assertEquals("快晴", describeWmoCode(0))
        assertEquals("晴れ", describeWmoCode(1))
        assertEquals("晴れ", describeWmoCode(2))
        assertEquals("くもり", describeWmoCode(3))
        for (c in listOf(45, 48)) assertEquals("霧", describeWmoCode(c))
        for (c in listOf(51, 53, 55, 56, 57)) assertEquals("霧雨", describeWmoCode(c))
        for (c in listOf(61, 63, 65, 66, 67, 80, 81, 82)) assertEquals("雨", describeWmoCode(c))
        for (c in listOf(71, 73, 75, 77, 85, 86)) assertEquals("雪", describeWmoCode(c))
        for (c in listOf(95, 96, 99)) assertEquals("雷雨", describeWmoCode(c))
        for (c in listOf(-1, 4, 50, 100)) assertEquals("不明", describeWmoCode(c))
    }

    @Test
    fun choosesWeatherIconsByCodeAndDayNight() {
        assertEquals(WeatherIcon.SUN, weatherIconFor(0, true))
        assertEquals(WeatherIcon.MOON, weatherIconFor(0, false))
        assertEquals(WeatherIcon.SUN, weatherIconFor(1, true))
        assertEquals(WeatherIcon.MOON, weatherIconFor(1, false))
        assertEquals(WeatherIcon.PARTLY_CLOUDY, weatherIconFor(2, true))
        assertEquals(WeatherIcon.PARTLY_CLOUDY, weatherIconFor(2, false))
        assertEquals(WeatherIcon.CLOUD, weatherIconFor(3, true))
        for (c in listOf(45, 48)) assertEquals(WeatherIcon.FOG, weatherIconFor(c, true))
        for (c in 51..67) assertEquals(WeatherIcon.RAIN, weatherIconFor(c, false))
        for (c in 80..82) assertEquals(WeatherIcon.RAIN, weatherIconFor(c, true))
        for (c in 71..77) assertEquals(WeatherIcon.SNOW, weatherIconFor(c, true))
        for (c in 85..86) assertEquals(WeatherIcon.SNOW, weatherIconFor(c, false))
        for (c in 95..99) assertEquals(WeatherIcon.THUNDER, weatherIconFor(c, true))
        for (c in listOf(-1, 4, 50, 68, 78, 83, 100)) assertEquals(WeatherIcon.CLOUD, weatherIconFor(c, true))
    }

    @Test
    fun rejectsInvalidOrIncompleteJson() {
        assertNull(parseOpenMeteoJson("", 0L))
        assertNull(parseOpenMeteoJson("   ", 0L))
        assertNull(parseOpenMeteoJson("not json", 0L))
        assertNull(parseOpenMeteoJson("{}", 0L))
        assertNull(parseOpenMeteoJson("""{"current": {"weather_code": 1}}""", 0L))
        assertNull(parseOpenMeteoJson("""{"current": {"temperature_2m": 5.0}}""", 0L))
        assertNull(parseOpenMeteoJson("""{"current": {"temperature_2m": null, "weather_code": 1}}""", 0L))
        assertNull(parseOpenMeteoJson("""{"current": []}""", 0L))
    }
}
