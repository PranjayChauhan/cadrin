package dev.cadrin.core.model

enum class NavManeuver(val shortCode: String, val label: String) {
    STRAIGHT("S", "CONTINUE"),
    LEFT("L", "TURN LEFT"),
    RIGHT("R", "TURN RIGHT"),
    SLIGHT_LEFT("SL", "KEEP LEFT"),
    SLIGHT_RIGHT("SR", "KEEP RIGHT"),
    UTURN("U", "U-TURN"),
    ROUNDABOUT("RB", "ROUNDABOUT"),
    ARRIVE("A", "ARRIVE"),
}

data class NavTurnState(
    val active: Boolean = false,
    val maneuver: NavManeuver = NavManeuver.STRAIGHT,
    val instruction: String = "No active navigation",
    val distanceLabel: String = "--",
    val etaLabel: String = "--",
    val remainingDistanceLabel: String = "1.4 km",
    val sourceApp: String = "Google Maps",
    val updatedEpochMs: Long = 0L,
)

data class QuickReplyThread(
    val key: String,
    val appLabel: String,
    val sender: String,
    val messagePreview: String,
    val timestampEpochMs: Long,
    val canReplyInline: Boolean,
)

data class MediaDeckState(
    val title: String = "System Audio",
    val artist: String = "Ready for transport control",
    val isPlaying: Boolean = false,
    val volumePercent: Int = 50,
)

data class WeatherCityPreset(
    val id: String,
    val name: String,
    val shortCode: String,
    val latitude: Double,
    val longitude: Double,
)

data class WeatherSnapshot(
    val locationName: String,
    val locationCode: String,
    val tempC: Int,
    val feelsLikeC: Int,
    val conditionLabel: String,
    val precipChancePct: Int,
    val windKmh: Int,
    val wmoCode: Int,
    val updatedEpochMs: Long,
    val isLive: Boolean,
)

object WeatherPresets {
    val cities: List<WeatherCityPreset> = listOf(
        WeatherCityPreset("sf", "San Francisco", "SFO", 37.7749, -122.4194),
        WeatherCityPreset("nyc", "New York", "NYC", 40.7128, -74.0060),
        WeatherCityPreset("lon", "London", "LON", 51.5072, -0.1276),
        WeatherCityPreset("tyo", "Tokyo", "TYO", 35.6762, 139.6503),
        WeatherCityPreset("blr", "Bengaluru", "BLR", 12.9716, 77.5946),
        WeatherCityPreset("ber", "Berlin", "BER", 52.5200, 13.4050),
    )

    fun byId(id: String): WeatherCityPreset = cities.firstOrNull { it.id == id } ?: cities.first()
}
