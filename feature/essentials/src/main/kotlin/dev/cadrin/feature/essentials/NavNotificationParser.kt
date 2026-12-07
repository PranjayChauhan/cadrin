package dev.cadrin.feature.essentials

import dev.cadrin.core.model.NavManeuver
import dev.cadrin.core.model.NavTurnState

/**
 * Pure Kotlin parser that extracts turn-by-turn navigation cues from Google Maps notifications
 * and encodes compact <= 128-byte UTF-8 JSON frames for the watch BLE channel.
 */
object NavNotificationParser {
    const val GOOGLE_MAPS_PACKAGE: String = "com.google.android.apps.maps"
    const val MAX_WATCH_FRAME_BYTES: Int = 128

    private val DISTANCE_REGEX = Regex(
        pattern = """\b(\d+(?:[.,]\d+)?\s?(?:km|m|mi|ft|yd))\b""",
        option = RegexOption.IGNORE_CASE,
    )
    private val ETA_REGEX = Regex(
        pattern = """\b(\d+\s?(?:hr|h|min|m)\b(?:\s+\d+\s?(?:min|m)\b)?)""",
        option = RegexOption.IGNORE_CASE,
    )

    fun parse(
        title: String?,
        text: String?,
        subText: String?,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): NavTurnState? {
        val cleanTitle = title?.trim().orEmpty()
        val cleanText = text?.trim().orEmpty()
        val cleanSub = subText?.trim().orEmpty()
        if (cleanTitle.isEmpty() && cleanText.isEmpty()) return null

        val combined = listOf(cleanTitle, cleanText, cleanSub)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")

        // Ignore non-navigation Maps promotions or background sync notices
        val distanceMatch = DISTANCE_REGEX.find(cleanTitle) ?: DISTANCE_REGEX.find(cleanText)
        val maneuver = detectManeuver(combined)
        val hasNavCue = distanceMatch != null ||
            maneuver != NavManeuver.STRAIGHT ||
            combined.contains("min", ignoreCase = true) ||
            combined.contains("ETA", ignoreCase = true) ||
            combined.contains("toward", ignoreCase = true) ||
            combined.contains("onto", ignoreCase = true)
        if (!hasNavCue) return null

        val distance = distanceMatch?.groupValues?.getOrNull(1)?.uppercase()?.trim()
            ?: if (maneuver == NavManeuver.ARRIVE) "0 M" else "NOW"

        val eta = ETA_REGEX.find(cleanSub)?.groupValues?.getOrNull(1)
            ?: ETA_REGEX.find(cleanText)?.groupValues?.getOrNull(1)
            ?: "--"

        val remainingDist = DISTANCE_REGEX.find(cleanSub)?.groupValues?.getOrNull(1)?.lowercase()?.trim()
            ?: distance.lowercase()

        val streetCandidate = cleanText.ifEmpty { cleanTitle }
            .replace(DISTANCE_REGEX, "")
            .replace("·", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { maneuver.label }

        return NavTurnState(
            active = true,
            maneuver = maneuver,
            instruction = streetCandidate.take(48),
            distanceLabel = distance.take(12),
            etaLabel = eta.take(12),
            remainingDistanceLabel = remainingDist.take(12),
            sourceApp = "Google Maps",
            updatedEpochMs = nowEpochMs,
        )
    }

    fun detectManeuver(raw: String): NavManeuver {
        val lower = raw.lowercase()
        return when {
            lower.contains("arrive") || lower.contains("destination") -> NavManeuver.ARRIVE
            lower.contains("u-turn") || lower.contains("make a u") -> NavManeuver.UTURN
            lower.contains("roundabout") || lower.contains("traffic circle") -> NavManeuver.ROUNDABOUT
            lower.contains("slight left") || lower.contains("keep left") -> NavManeuver.SLIGHT_LEFT
            lower.contains("slight right") || lower.contains("keep right") -> NavManeuver.SLIGHT_RIGHT
            lower.contains("left") -> NavManeuver.LEFT
            lower.contains("right") -> NavManeuver.RIGHT
            else -> NavManeuver.STRAIGHT
        }
    }

    fun encodeWatchFrame(state: NavTurnState): ByteArray {
        val m = escapeJson(state.maneuver.shortCode)
        val d = escapeJson(state.distanceLabel.take(12))
        val e = escapeJson(state.etaLabel.take(10))
        val r = escapeJson(state.remainingDistanceLabel.take(10))
        var instr = state.instruction.take(40)
        while (true) {
            val json = """{"t":"nav","m":"$m","d":"$d","e":"$e","r":"$r","i":"${escapeJson(instr)}"}"""
            val bytes = json.toByteArray(Charsets.UTF_8)
            if (bytes.size <= MAX_WATCH_FRAME_BYTES || instr.isEmpty()) {
                return bytes
            }
            instr = instr.dropLast(2)
        }
    }

    private fun escapeJson(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n', '\r', '\t' -> append(' ')
                else -> if (ch.code >= 0x20) append(ch)
            }
        }
    }
}
