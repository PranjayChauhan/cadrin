package dev.cadrin.feature.essentials

import dev.cadrin.core.model.WeatherCityPreset
import dev.cadrin.core.model.WeatherSnapshot
import kotlin.math.roundToInt

/**
 * Zero-dependency Open-Meteo JSON parser and compact <= 128 B watch weather frame encoder.
 */
object WeatherParser {
    const val MAX_WATCH_FRAME_BYTES: Int = 128

    private val NUMBER_PATTERN = Regex("""-?\d+(?:\.\d+)?""")

    fun parseOpenMeteo(
        jsonBody: String,
        city: WeatherCityPreset,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): WeatherSnapshot? {
        val currentSection = extractObject(jsonBody, "\"current\"") ?: return null
        val temp = extractDouble(currentSection, "\"temperature_2m\"") ?: return null
        val feelsLike = extractDouble(currentSection, "\"apparent_temperature\"") ?: temp
        val wind = extractDouble(currentSection, "\"wind_speed_10m\"") ?: 0.0
        val wmo = extractDouble(currentSection, "\"weather_code\"")?.roundToInt() ?: 0

        val hourlySection = extractObject(jsonBody, "\"hourly\"")
        val precipPct = if (hourlySection != null) {
            extractFirstArrayInt(hourlySection, "\"precipitation_probability\"") ?: 0
        } else {
            0
        }

        return WeatherSnapshot(
            locationName = city.name,
            locationCode = city.shortCode,
            tempC = temp.roundToInt(),
            feelsLikeC = feelsLike.roundToInt(),
            conditionLabel = mapWmoCondition(wmo),
            precipChancePct = precipPct.coerceIn(0, 100),
            windKmh = wind.roundToInt().coerceAtLeast(0),
            wmoCode = wmo,
            updatedEpochMs = nowEpochMs,
            isLive = true,
        )
    }

    fun mapWmoCondition(code: Int): String = when (code) {
        0 -> "CLEAR"
        1, 2 -> "PARTLY CLOUDY"
        3 -> "OVERCAST"
        45, 48 -> "FOG"
        51, 53, 55, 56, 57 -> "DRIZZLE"
        61, 63, 65, 66, 67 -> "RAIN"
        71, 73, 75, 77 -> "SNOW"
        80, 81, 82 -> "SHOWERS"
        85, 86 -> "SNOW SHOWERS"
        95, 96, 99 -> "THUNDERSTORM"
        else -> "CALM"
    }

    fun encodeWatchFrame(snapshot: WeatherSnapshot): ByteArray {
        val code = snapshot.locationCode.take(6)
        val cond = snapshot.conditionLabel.take(16)
        val json = """{"t":"wx","l":"$code","c":${snapshot.tempC},"f":${snapshot.feelsLikeC},"p":${snapshot.precipChancePct},"k":${snapshot.windKmh},"w":"$cond"}"""
        val bytes = json.toByteArray(Charsets.UTF_8)
        return if (bytes.size <= MAX_WATCH_FRAME_BYTES) bytes else bytes.copyOf(MAX_WATCH_FRAME_BYTES)
    }

    private fun extractObject(source: String, keyLiteral: String): String? {
        val keyIdx = source.indexOf(keyLiteral)
        if (keyIdx < 0) return null
        val braceStart = source.indexOf('{', startIndex = keyIdx + keyLiteral.length)
        if (braceStart < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in braceStart until source.length) {
            val c = source[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return source.substring(braceStart, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun extractDouble(objectSlice: String, keyLiteral: String): Double? {
        val keyIdx = objectSlice.indexOf(keyLiteral)
        if (keyIdx < 0) return null
        val colonIdx = objectSlice.indexOf(':', startIndex = keyIdx + keyLiteral.length)
        if (colonIdx < 0) return null
        val tail = objectSlice.substring(colonIdx + 1)
        return NUMBER_PATTERN.find(tail)?.value?.toDoubleOrNull()
    }

    private fun extractFirstArrayInt(objectSlice: String, keyLiteral: String): Int? {
        val keyIdx = objectSlice.indexOf(keyLiteral)
        if (keyIdx < 0) return null
        val bracketIdx = objectSlice.indexOf('[', startIndex = keyIdx + keyLiteral.length)
        if (bracketIdx < 0) return null
        val endIdx = objectSlice.indexOf(']', startIndex = bracketIdx)
        if (endIdx < 0) return null
        val inside = objectSlice.substring(bracketIdx + 1, endIdx)
        return NUMBER_PATTERN.find(inside)?.value?.toDoubleOrNull()?.roundToInt()
    }
}
