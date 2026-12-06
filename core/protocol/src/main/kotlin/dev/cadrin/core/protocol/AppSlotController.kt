package dev.cadrin.core.protocol

import dev.cadrin.core.model.SwipeDirection
import dev.cadrin.core.model.WatchInputEvent

/**
 * Clean-room watch slot lifecycle & live mirror input helper over [ChannelSession].
 */
object AppSlotController {
    private val MIRROR_INPUT_MAGIC = "C1I".toByteArray(Charsets.US_ASCII)

    suspend fun deleteSlot(session: ChannelSession, slot: Int, timeoutMs: Long = 6_000L) {
        val reply = session.call(
            commandId = ChannelCommand.DELETE,
            payload = byteArrayOf(slot.toByte()),
            timeoutMs = timeoutMs,
        )
        val status = reply.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
        if (status != ChannelStatus.OK.code && status != ChannelStatus.NO_APP.code) {
            throw ProtocolException.Refused(status)
        }
    }

    fun encodeMirrorInput(event: WatchInputEvent): ByteArray = writeBytes {
        bytes(MIRROR_INPUT_MAGIC)
        when (event) {
            is WatchInputEvent.Tap -> {
                u8(0x01)
                u8((event.normX.coerceIn(0f, 1f) * 255f).toInt())
                u8((event.normY.coerceIn(0f, 1f) * 255f).toInt())
            }
            is WatchInputEvent.Swipe -> {
                u8(0x02)
                u8(
                    when (event.direction) {
                        SwipeDirection.UP -> 0
                        SwipeDirection.DOWN -> 1
                        SwipeDirection.LEFT -> 2
                        SwipeDirection.RIGHT -> 3
                    },
                )
            }
            is WatchInputEvent.CrownRotate -> {
                u8(0x03)
                u8(event.steps.coerceIn(-127, 127) and 0xFF)
            }
            WatchInputEvent.CrownPress -> {
                u8(0x04)
            }
        }
    }

    suspend fun sendMirrorInput(session: ChannelSession, event: WatchInputEvent) {
        session.sendAppMessage(encodeMirrorInput(event), maxRetryWindowMs = 1_500L)
    }
}
