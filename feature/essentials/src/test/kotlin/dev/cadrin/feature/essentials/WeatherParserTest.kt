package dev.cadrin.feature.essentials

import dev.cadrin.core.model.WeatherPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherParserTest {

    @Test
    fun parsesOpenMeteoPayloadAccurately() {
        val json = """
            {
              "latitude": 37.77,
              "longitude": -122.42,
              "current": {
                "time": "2026-04-19T12:00",
                "temperature_2m": 18.6,
                "apparent_temperature": 17.2,
                "weather_code": 63,
                "wind_speed_10m": 21.4
              },
              "hourly": {
                "precipitation_probability": [65, 70, 50]
              }
            }
        """.trimIndent()

        val city = WeatherPresets.byId("sf")
        val snap = WeatherParser.parseOpenMeteo(json, city, nowEpochMs = 42L)
        assertNotNull(snap)
        assertEquals("SFO", snap!!.locationCode)
        assertEquals(19, snap.tempC)
        assertEquals(17, snap.feelsLikeC)
        assertEquals("RAIN", snap.conditionLabel)
        assertEquals(65, snap.precipChancePct)
        assertEquals(21, snap.windKmh)
        assertTrue(snap.isLive)

        val frame = WeatherParser.encodeWatchFrame(snap)
        assertTrue("Frame was ${frame.size} bytes", frame.size <= WeatherParser.MAX_WATCH_FRAME_BYTES)
        assertTrue(String(frame, Charsets.UTF_8).contains("\"t\":\"wx\""))
    }

    @Test
    fun mapsWmoWeatherCodes() {
        assertEquals("CLEAR", WeatherParser.mapWmoCondition(0))
        assertEquals("PARTLY CLOUDY", WeatherParser.mapWmoCondition(2))
        assertEquals("FOG", WeatherParser.mapWmoCondition(45))
        assertEquals("SNOW", WeatherParser.mapWmoCondition(73))
        assertEquals("THUNDERSTORM", WeatherParser.mapWmoCondition(95))
    }
}
