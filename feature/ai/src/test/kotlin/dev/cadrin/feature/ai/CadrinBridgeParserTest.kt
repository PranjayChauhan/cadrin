package dev.cadrin.feature.ai

import dev.cadrin.core.model.BridgeAgentStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CadrinBridgeParserTest {

    @Test
    fun `normalizes bridge urls cleanly`() {
        assertEquals("http://localhost:8787", CadrinBridgeParser.normalizeBaseUrl("localhost:8787/"))
        assertEquals("https://devbox.local:8787", CadrinBridgeParser.normalizeBaseUrl("  https://devbox.local:8787/// "))
        assertEquals("", CadrinBridgeParser.normalizeBaseUrl("   "))
    }

    @Test
    fun `parses bridge health and full ui snapshot`() {
        val healthJson = """{"bridge":"ok","agent":"ok","sse_connected":true,"watch_transport":"mock","pending_permissions":2}"""
        val health = CadrinBridgeParser.parseHealth(healthJson)
        assertNotNull(health)
        assertTrue(health!!.bridgeOk)
        assertTrue(health.agentOk)
        assertTrue(health.sseConnected)
        assertEquals(2, health.pendingPermissions)

        val snapJson = """
            {
              "bridge": "ok",
              "agent": "ok",
              "status": "running",
              "status_message": "Running unit tests",
              "active_session_id": "ses_42",
              "sse_connected": true,
              "watch_transport": "cadrin-ble",
              "pending_permissions": [
                {
                  "permission_id": "perm_9",
                  "session_id": "ses_42",
                  "tool": "bash",
                  "summary": "Run ./gradlew test?",
                  "created_at": 1730000000.5
                }
              ],
              "streaming_result": {
                "result_id": "r_1",
                "prompt": "Run tests",
                "text": "Executing protocol suite...",
                "session_id": "ses_42",
                "status": "streaming",
                "created_at": 1730000001.0
              },
              "latest_result": null,
              "history": []
            }
        """.trimIndent()

        val snap = CadrinBridgeParser.parseSnapshot(snapJson)
        assertNotNull(snap)
        assertEquals(BridgeAgentStatus.RUNNING, snap!!.agentStatus)
        assertEquals("ses_42", snap.activeSessionId)
        assertEquals(1, snap.pendingPermissions.size)
        assertEquals("perm_9", snap.pendingPermissions.first().permissionId)
        assertEquals("bash", snap.pendingPermissions.first().tool)
        assertEquals("Executing protocol suite...", snap.streamingResult?.text)
    }

    @Test
    fun `parses sse delta and permission updates`() {
        val deltaEv = CadrinBridgeParser.parseSseEvent(
            eventType = "result_delta",
            dataJson = """{"result_id":"r_2","delta":" passed","text":"All tests passed"}""",
        ) as? BridgeSseEvent.ResultDelta
        assertNotNull(deltaEv)
        assertEquals("r_2", deltaEv!!.resultId)
        assertEquals("All tests passed", deltaEv.fullText)

        val permEv = CadrinBridgeParser.parseSseEvent(
            eventType = "permission",
            dataJson = """{"pending":[]}""",
        ) as? BridgeSseEvent.Permissions
        assertNotNull(permEv)
        assertTrue(permEv!!.pending.isEmpty())

        val sseDown = CadrinBridgeParser.parseSseEvent(
            eventType = "sse",
            dataJson = """{"sse_connected":false}""",
        ) as? BridgeSseEvent.SseUpstream
        assertNotNull(sseDown)
        assertFalse(sseDown!!.connected)
    }

    @Test
    fun `encodes prompt request json safely with escaping`() {
        val body = CadrinBridgeParser.encodePromptBody(
            prompt = "Check \"MainActivity.kt\"\nline 12",
            sessionId = "ses_1",
        )
        assertEquals("""{"prompt":"Check \"MainActivity.kt\"\nline 12","session_id":"ses_1"}""", body)
    }
}
