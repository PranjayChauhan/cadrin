package dev.cadrin.core.protocol

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

interface WatchTransport {
    suspend fun writeCharacteristic(uuid: String, payload: ByteArray)
    fun registerNotificationListener(listener: (uuid: String, payload: ByteArray) -> Unit)
}

object ChannelCommand {
    const val INFO = 0x90A0
    const val BEGIN = 0x90A1
    const val DATA = 0x90A2
    const val END = 0x90A3
    const val DELETE = 0x90A4
    const val MSG = 0x90A5
    const val PING = 0x90A7
    const val PUSH = 0x90A8
    const val DATA_WP3 = 0x90A9
    const val EVENT = 0xB0A6
}

enum class ChannelStatus(val code: Int) {
    OK(0x00),
    BAD_REQUEST(0x01),
    IO(0x02),
    SEQUENCE(0x03),
    CRC(0x04),
    BUSY(0x05),
    INVALID(0x06),
    NO_APP(0x07),
    FULL(0x08),
    PAUSED(0x09),
}

sealed class ProtocolException(message: String) : Exception(message) {
    class Timeout(reason: String) : ProtocolException(reason)
    class Refused(val statusCode: Int) : ProtocolException("Watch refused command (0x%02X)".format(statusCode))
    data object NoRunningApp : ProtocolException("No watch app is currently active")
}

data class WatchEventPacket(
    val sequence: Int,
    val slot: Int,
    val payload: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is WatchEventPacket &&
            sequence == other.sequence &&
            slot == other.slot &&
            payload.contentEquals(other.payload)

    override fun hashCode(): Int {
        var result = sequence
        result = 31 * result + slot
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

data class PingReply(
    val activeSlot: Int,
    val flags: Int,
)

class ChannelSession private constructor(
    private val transport: WatchTransport,
    private val key: ByteArray,
) {
    private val requestMutex = Mutex()
    private val replyQueue = Channel<DecodedFrame>(Channel.UNLIMITED)
    private val eventQueue = Channel<ByteArray>(Channel.UNLIMITED)
    private val streamDecoder = FrameStreamDecoder()

    @Synchronized
    internal fun onCommandNotification(chunk: ByteArray) {
        for (frame in streamDecoder.push(chunk)) {
            if (frame.channelId != FrameCodec.SYSTEM_CHANNEL) continue
            if (frame.commandId == ChannelCommand.EVENT) {
                eventQueue.trySend(frame.body)
            } else {
                replyQueue.trySend(frame)
            }
        }
    }

    suspend fun call(commandId: Int, payload: ByteArray, timeoutMs: Long = 6_000L): ByteArray =
        requestMutex.withLock {
            while (replyQueue.tryReceive().isSuccess) {
                // Drain stale responses before issuing a single-flight command
            }
            val encoded = FrameCodec.encodeSystemFrame(commandId, payload, key)
            transport.writeCharacteristic(WatchUuids.CMD_WRITE, encoded)

            val expectedReplyCommand = commandId or 0xA000
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                val remaining = deadline - System.currentTimeMillis()
                val frame = if (remaining > 0L) {
                    withTimeoutOrNull(remaining) { replyQueue.receive() }
                } else {
                    null
                } ?: throw ProtocolException.Timeout("No reply for 0x%04X".format(commandId))

                if (frame.commandId == expectedReplyCommand) {
                    FrameCodec.decryptPayload(key, frame.body)?.let { return@withLock it }
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("Unreachable")
        }

    suspend fun ping(timeoutMs: Long = 5_000L): PingReply {
        val reply = call(ChannelCommand.PING, byteArrayOf(0), timeoutMs)
        if (reply.size != 3 || reply.readU8(0) != ChannelStatus.OK.code) {
            throw ProtocolException.Refused(reply.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF)
        }
        return PingReply(activeSlot = reply.readU8(1), flags = reply.readU8(2))
    }

    suspend fun sendAppMessage(payload: ByteArray, maxRetryWindowMs: Long = 10_000L) {
        val deadline = System.currentTimeMillis() + maxRetryWindowMs
        var backoffMs = 20L
        val body = byteArrayOf(0xFF.toByte()) + payload
        while (true) {
            val reply = call(ChannelCommand.MSG, body)
            val status = reply.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
            when (status) {
                ChannelStatus.OK.code -> return
                ChannelStatus.NO_APP.code -> throw ProtocolException.NoRunningApp
                ChannelStatus.FULL.code, ChannelStatus.PAUSED.code -> {
                    if (System.currentTimeMillis() + backoffMs >= deadline) {
                        throw ProtocolException.Refused(status)
                    }
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2L).coerceAtMost(500L)
                }
                else -> throw ProtocolException.Refused(status)
            }
        }
    }

    suspend fun receiveEvent(timeoutMs: Long): WatchEventPacket {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) throw ProtocolException.Timeout("Timed out waiting for watch event")
            val encrypted = withTimeoutOrNull(remaining) { eventQueue.receive() }
                ?: throw ProtocolException.Timeout("Timed out waiting for watch event")
            val plain = FrameCodec.decryptPayload(key, encrypted)
            if (plain != null && plain.size >= 3) {
                return WatchEventPacket(
                    sequence = plain.readU8(0),
                    slot = plain.readU8(1),
                    payload = plain.copyOfRange(2, plain.size),
                )
            }
        }
    }

    companion object {
        data class OpenedSession(
            val session: ChannelSession,
            val secretHex: String,
        )

        suspend fun open(
            transport: WatchTransport,
            cachedSecretHex: String? = null,
            registerWithPing: Boolean = true,
        ): OpenedSession {
            val shellQueue = Channel<ByteArray>(Channel.UNLIMITED)
            val sessionRef = AtomicReference<ChannelSession?>(null)

            transport.registerNotificationListener { uuid, payload ->
                when (uuid.uppercase()) {
                    WatchUuids.SHELL_NOTIFY -> shellQueue.trySend(payload)
                    WatchUuids.CMD_NOTIFY -> sessionRef.get()?.onCommandNotification(payload)
                }
            }

            val secretHex = cachedSecretHex ?: fetchSecretOverShell(transport, shellQueue)
            val key = FrameCodec.parseSecretKey(secretHex)
                ?: throw ProtocolException.Refused(0xFF)

            val session = ChannelSession(transport, key)
            sessionRef.set(session)
            if (registerWithPing) {
                session.ping()
            }
            return OpenedSession(session = session, secretHex = secretHex)
        }

        private suspend fun fetchSecretOverShell(
            transport: WatchTransport,
            shellQueue: Channel<ByteArray>,
        ): String {
            repeat(3) { attempt ->
                while (shellQueue.tryReceive().isSuccess) {
                    // Flush stale shell output
                }
                transport.writeCharacteristic(
                    WatchUuids.SHELL_WRITE,
                    "AT GETSECRET\r\n".toByteArray(Charsets.US_ASCII),
                )
                val replyBuilder = StringBuilder()
                while (true) {
                    val text = replyBuilder.toString()
                    if (text.contains("OK") || text.contains("ERROR") || text.contains("FAIL")) break
                    val chunk = withTimeoutOrNull(6_000L) { shellQueue.receive() } ?: break
                    replyBuilder.append(String(chunk, Charsets.UTF_8))
                }
                val trimmed = replyBuilder.toString().trim()
                if (trimmed.startsWith("GETSECRET:") && trimmed.endsWith(",OK")) {
                    return trimmed.removePrefix("GETSECRET:").removeSuffix(",OK")
                }
                if (attempt == 2) {
                    throw ProtocolException.Timeout("Watch shell did not return pairing secret")
                }
            }
            throw ProtocolException.Timeout("Watch shell did not return pairing secret")
        }
    }
}
