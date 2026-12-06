package dev.cadrin.core.protocol

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.CRC32

internal fun ByteArray.readU8(offset: Int): Int = this[offset].toInt() and 0xFF

internal fun ByteArray.readBe16(offset: Int): Int =
    (readU8(offset) shl 8) or readU8(offset + 1)

internal fun ByteArray.readLe16(offset: Int): Int =
    readU8(offset) or (readU8(offset + 1) shl 8)

internal fun ByteArray.readLe32(offset: Int): Long =
    readLe16(offset).toLong() or (readLe16(offset + 2).toLong() shl 16)

fun ByteArray.toHexString(): String = joinToString(separator = "") { "%02x".format(it) }

fun decodeHexOrNull(hex: String): ByteArray? {
    if (hex.isEmpty() || hex.length % 2 != 0) return null
    return ByteArray(hex.length / 2) { index ->
        val hi = Character.digit(hex[index * 2], 16)
        val lo = Character.digit(hex[index * 2 + 1], 16)
        if (hi < 0 || lo < 0) return null
        ((hi shl 4) or lo).toByte()
    }
}

fun sha256ShortId(rawIdentifier: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(rawIdentifier.toByteArray(Charsets.UTF_8))
        .toHexString()
        .take(16)

fun computeCrc32(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value

class ByteWriter {
    private val stream = ByteArrayOutputStream()

    fun u8(value: Int) = apply { stream.write(value and 0xFF) }

    fun be16(value: Int) = apply {
        stream.write((value ushr 8) and 0xFF)
        stream.write(value and 0xFF)
    }

    fun le16(value: Int) = apply {
        stream.write(value and 0xFF)
        stream.write((value ushr 8) and 0xFF)
    }

    fun le32(value: Long) = apply {
        le16(value.toInt())
        le16((value ushr 16).toInt())
    }

    fun bytes(data: ByteArray) = apply { stream.write(data) }

    fun build(): ByteArray = stream.toByteArray()
}

inline fun writeBytes(block: ByteWriter.() -> Unit): ByteArray = ByteWriter().apply(block).build()
