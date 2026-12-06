package dev.cadrin.feature.essentials

import dev.cadrin.core.model.WeatherCityPreset
import dev.cadrin.core.model.WeatherSnapshot
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lightweight HTTPS weather client querying Open-Meteo with zero API keys or tracking SDKs.
 */
@Singleton
class WeatherClient @Inject constructor() {

    suspend fun fetchCurrent(city: WeatherCityPreset): Result<WeatherSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m&hourly=precipitation_probability&forecast_days=1",
                city.latitude,
                city.longitude,
            )
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7_000
                readTimeout = 7_000
                setRequestProperty("Accept", "application/json")
            }
            try {
                val status = conn.responseCode
                if (status !in 200..299) {
                    error("Weather service returned HTTP $status")
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                WeatherParser.parseOpenMeteo(body, city)
                    ?: error("Unexpected Open-Meteo payload format")
            } finally {
                conn.disconnect()
            }
        }
    }
}
