package dev.cadrin.feature.essentials

import dev.cadrin.core.model.NavManeuver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavNotificationParserTest {

    @Test
    fun parsesGoogleMapsTurnRightNotification() {
        val state = NavNotificationParser.parse(
            title = "250 m · Turn right",
            text = "Turn right onto Market St",
            subText = "12 min · 4.2 km",
            nowEpochMs = 1_000L,
        )
        assertNotNull(state)
        assertEquals(NavManeuver.RIGHT, state!!.maneuver)
        assertEquals("250 M", state.distanceLabel)
        assertEquals("12 min", state.etaLabel)
        assertTrue(state.instruction.contains("Market St"))
    }

    @Test
    fun parsesRoundaboutAndSlightLeft() {
        val roundabout = NavNotificationParser.parse(
            title = "400 m",
            text = "At the roundabout take the 2nd exit",
            subText = "8 min",
        )
        assertEquals(NavManeuver.ROUNDABOUT, roundabout?.maneuver)

        val slightLeft = NavNotificationParser.parse(
            title = "1.2 km",
            text = "Keep left toward Embarcadero",
            subText = "5 min",
        )
        assertEquals(NavManeuver.SLIGHT_LEFT, slightLeft?.maneuver)
    }

    @Test
    fun ignoresNonNavigationNotifications() {
        val promo = NavNotificationParser.parse(
            title = "Rate your recent visit",
            text = "Tell others what you thought about Blue Bottle",
            subText = null,
        )
        assertNull(promo)
    }

    @Test
    fun encodedWatchFrameNeverExceeds128Bytes() {
        val state = NavNotificationParser.parse(
            title = "150 m",
            text = "Turn left onto Avenida Presidente Juscelino Kubitschek de Oliveira Extended Boulevard",
            subText = "1 hr 22 min",
        )!!
        val bytes = NavNotificationParser.encodeWatchFrame(state)
        assertTrue("Frame was ${bytes.size} bytes", bytes.size <= NavNotificationParser.MAX_WATCH_FRAME_BYTES)
        val decoded = String(bytes, Charsets.UTF_8)
        assertTrue(decoded.contains("\"t\":\"nav\""))
        assertTrue(decoded.contains("\"m\":\"L\""))
    }
}
