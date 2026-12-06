package dev.cadrin.core.protocol

import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class DecodedFrame(
    val channelId: Int,
    val commandId: Int,
    val body: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is DecodedFrame &&
            channelId == other.channelId &&
            commandId == other.commandId &&
            body.contentEquals(other.body)

    override fun hashCode(): Int {
        var result = channelId
        result = 31 * result + commandId
        result = 31 * result + body.contentHashCode()
        return result
    }
}

object FrameCodec {
    const val PREAMBLE: Int = 0xF5
    const val HEADER_BYTES: Int = 11
    const val SYSTEM_CHANNEL: Int = 0xFFFF

    private val FIXED_IV = byteArrayOf(
        0x50, 0x51, 0x52, 0x53, 0x54, 0x55, 0x56, 0x57,
        0x60, 0x61, 0x62, 0x63, 0x64, 0x65, 0x66, 0x5A,
    )

    private val PLAIN_WATCH_REPLIES = setOf(0x0048)

    fun parseSecretKey(secretHex: String): ByteArray? =
        if (secretHex.length == 32) decodeHexOrNull(secretHex) else null

    fun encryptPayload(key: ByteArray, plaintext: ByteArray): ByteArray {
        require(key.size == 16) { "AES-128 key must be 16 bytes" }
        val payloadWithCrc = writeBytes {
            bytes(plaintext)
            le32(computeCrc32(plaintext))
        }
        return requireNotNull(runAesCbc(Cipher.ENCRYPT_MODE, key, payloadWithCrc)) {
            "AES-128-CBC encryption failed"
        }
    }

    fun decryptPayload(key: ByteArray, ciphertext: ByteArray): ByteArray? {
        if (key.size != 16 || ciphertext.isEmpty() || ciphertext.size % 16 != 0) return null
        val decrypted = runAesCbc(Cipher.DECRYPT_MODE, key, ciphertext) ?: return null
        if (decrypted.size < 4) return null
        val plain = decrypted.copyOf(decrypted.size - 4)
        val expectedCrc = decrypted.readLe32(decrypted.size - 4)
        return if (computeCrc32(plain) == expectedCrc) plain else null
    }

    fun encodeSystemFrame(commandId: Int, payload: ByteArray, key: ByteArray?): ByteArray {
        val body = if (key != null) {
            encryptPayload(key, payload)
        } else {
            writeBytes {
                bytes(payload)
                le32(computeCrc32(payload))
            }
        }
        return writeBytes {
            u8(PREAMBLE)
            be16(body.size)
            be16(SYSTEM_CHANNEL)
            be16(1)
            be16(1)
            be16(commandId)
            bytes(body)
        }
    }

    internal fun effectiveBodyLength(channelId: Int, commandId: Int, declaredLength: Int): Int =
        if (channelId == SYSTEM_CHANNEL && commandId in PLAIN_WATCH_REPLIES) {
            (declaredLength - 4).coerceAtLeast(0)
        } else {
            declaredLength
        }

    private fun runAesCbc(mode: Int, key: ByteArray, input: ByteArray): ByteArray? = try {
        Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(mode, SecretKeySpec(key, "AES"), IvParameterSpec(FIXED_IV))
            doFinal(input)
        }
    } catch (_: GeneralSecurityException) {
        null
    }
}

class FrameStreamDecoder {
    private var buffer = ByteArray(0)

    fun push(chunk: ByteArray): List<DecodedFrame> {
        if (chunk.isEmpty()) return emptyList()
        buffer += chunk
        val frames = mutableListOf<DecodedFrame>()
        while (true) {
            val syncIndex = buffer.indexOf(FrameCodec.PREAMBLE.toByte())
            if (syncIndex < 0) {
                buffer = ByteArray(0)
                break
            }
            if (syncIndex > 0) {
                buffer = buffer.copyOfRange(syncIndex, buffer.size)
            }
            if (buffer.size < FrameCodec.HEADER_BYTES) break

            val declaredLen = buffer.readBe16(1)
            val channelId = buffer.readBe16(3)
            val commandId = buffer.readBe16(9)
            val bodyLen = FrameCodec.effectiveBodyLength(channelId, commandId, declaredLen)
            val totalLen = FrameCodec.HEADER_BYTES + bodyLen
            if (buffer.size < totalLen) break

            frames += DecodedFrame(
                channelId = channelId,
                commandId = commandId,
                body = buffer.copyOfRange(FrameCodec.HEADER_BYTES, totalLen),
            )
            buffer = buffer.copyOfRange(totalLen, buffer.size)
        }
        return frames
    }
}
