package dev.cadrin.core.protocol

import dev.cadrin.core.model.BridgeAgentStatus
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CadrinBridgeCodecTest {

    @Test
    fun `status and perm frames always respect 128-byte ABI 1_1 budget`() {
        val status = CadrinBridgeCodec.encodeStatus(
            status = BridgeAgentStatus.RUNNING,
            message = "Running Gradle release verification and benchmark compilation across all modules right now",
        )
        assertTrue("Expected <= 128 B, got ${status.size}", status.size <= CadrinBridgeCodec.ABI_MSG_MAX_BYTES)
        val statusText = String(status, Charsets.UTF_8)
        assertTrue(statusText.startsWith("""{"t":"status","s":"running","m":"""))

        val perm = CadrinBridgeCodec.encodePerm(
            permissionId = "perm_1234567890",
            tool = "bash",
            summary = "Run \"./gradlew :app:assembleRelease\" with full stacktrace and very long argument list that would otherwise overflow the 128 byte limit",
        )
        assertTrue("Expected <= 128 B, got ${perm.size}", perm.size <= CadrinBridgeCodec.ABI_MSG_MAX_BYTES)
        val permText = String(perm, Charsets.UTF_8)
        assertTrue(permText.contains(""""t":"perm""""))
        assertTrue(permText.contains(""""id":"perm_1234567890""""))
        assertTrue(permText.contains(""""tool":"bash""""))
    }

    @Test
    fun `markdown stripping and multi-chunk result encoding stay under 128 bytes per frame`() {
        val md = """
            ## Build Summary
            - **Tests**: `7/7 passed` in [ProtocolTest](https://example.com)
            - **APK**: `2.01 MB` (well under 12 MB budget)
            ```kotlin
            val ok = true
            ```
            > Ready for next phase!
        """.trimIndent()

        val plain = CadrinBridgeCodec.stripMarkdownToPlainText(md)
        assertTrue(!plain.contains("**"))
        assertTrue(!plain.contains("```"))
        assertTrue(plain.contains("Build Summary"))
        assertTrue(plain.contains("ProtocolTest"))

        val chunks = CadrinBridgeCodec.encodeResultChunks(md, maxChunks = 5)
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.size <= 5)
        chunks.forEachIndexed { idx, frame ->
            assertTrue("Chunk $idx exceeded 128 B (${frame.size})", frame.size <= CadrinBridgeCodec.ABI_MSG_MAX_BYTES)
            val s = String(frame, Charsets.UTF_8)
            assertTrue(s.contains(""""t":"res","i":$idx,"n":${chunks.size}"""))
        }
    }

    @Test
    fun `decodes all watch to host bridge actions and rejects malformed frames`() {
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.PermissionResponse("perm_42", approve = true),
            CadrinBridgeCodec.decodeWatchAction("""{"t":"resp","id":"perm_42","a":"approve"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.PermissionResponse("perm_42", approve = false),
            CadrinBridgeCodec.decodeWatchAction("""{"t":"resp","id":"perm_42","a":"reject"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.Abort,
            CadrinBridgeCodec.decodeWatchAction("""{"t":"abort"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.Ping,
            CadrinBridgeCodec.decodeWatchAction("""{"t":"ping"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.PromptSend("d_7"),
            CadrinBridgeCodec.decodeWatchAction("""{"t":"prompt_send","id":"d_7"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.PromptDelete("d_7"),
            CadrinBridgeCodec.decodeWatchAction("""{"t":"prompt_del","id":"d_7"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.AiPrompt("gemini", "Summarize today"),
            CadrinBridgeCodec.decodeWatchAction("""{"t":"ai_prompt","p":"gemini","q":"Summarize today"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.AiVoice("chatgpt"),
            CadrinBridgeCodec.decodeWatchAction("""{"t":"ai_voice","p":"chatgpt"}""".toByteArray()),
        )
        assertEquals(
            CadrinBridgeCodec.WatchBridgeAction.AiReady("claude"),
            CadrinBridgeCodec.decodeWatchAction("""{"t":"ai_ready","p":"claude"}""".toByteArray()),
        )

        val audioRaw = byteArrayOf('A'.code.toByte(), 3, 0x11, 0x22, 0x33)
        val decodedAudio = CadrinBridgeCodec.decodeWatchAction(audioRaw) as CadrinBridgeCodec.WatchBridgeAction.AudioChunk
        assertEquals(3, decodedAudio.sequence)
        assertArrayEquals(byteArrayOf(0x11, 0x22, 0x33), decodedAudio.block)

        assertNull(CadrinBridgeCodec.decodeWatchAction(ByteArray(0)))
        assertNull(CadrinBridgeCodec.decodeWatchAction("not json".toByteArray()))
        assertNull(CadrinBridgeCodec.decodeWatchAction("""{"t":"resp","id":"p1","a":"always"}""".toByteArray()))
        assertNull(CadrinBridgeCodec.decodeWatchAction(ByteArray(CadrinBridgeCodec.ABI_MSG_MAX_BYTES + 1) { 'a'.code.toByte() }))
    }
}
