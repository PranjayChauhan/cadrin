package dev.cadrin.core.protocol

import java.io.File

interface PhoneBatteryProvider {
    /** Returns `(levelPercent, isPluggedIn)` or `null` if unavailable. */
    fun readBattery(): Pair<Int, Boolean>?
}

/**
 * Pure-JVM handler for watch miniapp `R1Q` RPC calls (`caps`, `storage.*`, `phone.battery`)
 * routed over `EVENT` (`0xB0A6`) and replied via `MSG` (`0x90A5`).
 */
class WatchRpcHandler(
    private val storageRoot: File,
    private val batteryProvider: PhoneBatteryProvider,
) {
    private val assembler = MultipartAssembler()

    fun isRpcRequest(payload: ByteArray): Boolean =
        payload.size >= 4 &&
            payload[0] == 'R'.code.toByte() &&
            payload[1] == '1'.code.toByte() &&
            payload[2] == 'Q'.code.toByte()

    fun handle(packageName: String, raw: ByteArray): List<ByteArray> {
        val req = RpcCodec.decodeRequest(raw) ?: return emptyList()
        val method = req.methodId
            ?: return RpcCodec.encodeReplies(req.requestId, RpcStatusCode.BAD_REQUEST)

        val effectiveArgs = if (method in RpcMethod.MULTIPART_METHODS) {
            try {
                assembler.append(packageName, req.requestId, method, req.args)
                    ?: return emptyList()
            } catch (e: IllegalArgumentException) {
                return RpcCodec.encodeReplies(req.requestId, RpcStatusCode.BAD_REQUEST)
            }
        } else {
            req.args
        }

        return when (method) {
            RpcMethod.CAPS -> handleCaps(req.requestId, effectiveArgs)
            RpcMethod.BATTERY -> handleBattery(req.requestId, effectiveArgs)
            RpcMethod.STORAGE_GET -> handleStorageGet(packageName, req.requestId, effectiveArgs)
            RpcMethod.STORAGE_PUT -> handleStoragePut(packageName, req.requestId, effectiveArgs)
            RpcMethod.STORAGE_DELETE -> handleStorageDelete(packageName, req.requestId, effectiveArgs)
            else -> RpcCodec.encodeReplies(req.requestId, RpcStatusCode.UNAVAILABLE)
        }
    }

    private fun handleCaps(requestId: Int, args: ByteArray): List<ByteArray> {
        if (args.isNotEmpty()) {
            return RpcCodec.encodeReplies(requestId, RpcStatusCode.BAD_REQUEST)
        }
        val supported = byteArrayOf(
            RpcMethod.STORAGE_GET.toByte(),
            RpcMethod.STORAGE_PUT.toByte(),
            RpcMethod.STORAGE_DELETE.toByte(),
            RpcMethod.BATTERY.toByte(),
        )
        return RpcCodec.encodeReplies(requestId, RpcStatusCode.OK, listOf(supported))
    }

    private fun handleBattery(requestId: Int, args: ByteArray): List<ByteArray> {
        if (args.isNotEmpty()) {
            return RpcCodec.encodeReplies(requestId, RpcStatusCode.BAD_REQUEST)
        }
        val reading = batteryProvider.readBattery()
            ?: return RpcCodec.encodeReplies(requestId, RpcStatusCode.UNAVAILABLE)
        val level = reading.first.coerceIn(0, 100)
        val flags = if (reading.second) 0x01 else 0x00
        val record = byteArrayOf(level.toByte(), flags.toByte())
        return RpcCodec.encodeReplies(requestId, RpcStatusCode.OK, listOf(record))
    }

    private fun handleStorageGet(
        packageName: String,
        requestId: Int,
        args: ByteArray,
    ): List<ByteArray> {
        val key = parseKey(args)
            ?: return RpcCodec.encodeReplies(requestId, RpcStatusCode.BAD_REQUEST)
        val file = keyFile(packageName, key)
        if (!file.exists()) {
            return RpcCodec.encodeReplies(requestId, RpcStatusCode.OK, emptyList())
        }
        val data = file.readBytes()
        val header = writeBytes { le16(data.size) }
        val records = buildList {
            add(header)
            var offset = 0
            while (offset < data.size) {
                val end = (offset + RpcCodec.MAX_RECORD_BYTES).coerceAtMost(data.size)
                add(data.copyOfRange(offset, end))
                offset = end
            }
        }
        return RpcCodec.encodeReplies(requestId, RpcStatusCode.OK, records)
    }

    private fun handleStoragePut(
        packageName: String,
        requestId: Int,
        joined: ByteArray,
    ): List<ByteArray> {
        if (joined.isEmpty()) {
            return RpcCodec.encodeReplies(requestId, RpcStatusCode.BAD_REQUEST)
        }
        val keyLen = joined.readU8(0)
        if (keyLen !in 1..16 || joined.size < 1 + keyLen) {
            return RpcCodec.encodeReplies(requestId, RpcStatusCode.BAD_REQUEST)
        }
        val key = parseKey(joined.copyOfRange(1, 1 + keyLen))
            ?: return RpcCodec.encodeReplies(requestId, RpcStatusCode.BAD_REQUEST)
        val value = joined.copyOfRange(1 + keyLen, joined.size)

        val pkgDir = packageDir(packageName)
        pkgDir.mkdirs()
        val target = keyFile(packageName, key)
        val currentTotal = pkgDir.listFiles()?.sumOf { file ->
            if (file.name == target.name) 0L else file.name.length.toLong() + file.length()
        } ?: 0L
        val nextTotal = currentTotal + key.length.toLong() + value.size.toLong()
        if (nextTotal > MAX_PACKAGE_STORAGE_BYTES) {
            return RpcCodec.encodeReplies(requestId, RpcStatusCode.TOO_LARGE)
        }
        target.writeBytes(value)
        return RpcCodec.encodeReplies(requestId, RpcStatusCode.OK)
    }

    private fun handleStorageDelete(
        packageName: String,
        requestId: Int,
        args: ByteArray,
    ): List<ByteArray> {
        val key = parseKey(args)
            ?: return RpcCodec.encodeReplies(requestId, RpcStatusCode.BAD_REQUEST)
        val target = keyFile(packageName, key)
        if (target.exists()) {
            target.delete()
        }
        return RpcCodec.encodeReplies(requestId, RpcStatusCode.OK)
    }

    private fun packageDir(packageName: String): File {
        val safeName = sha256ShortId(packageName)
        return File(storageRoot, safeName)
    }

    private fun keyFile(packageName: String, key: String): File =
        File(packageDir(packageName), key)

    private fun parseKey(raw: ByteArray): String? {
        if (raw.isEmpty() || raw.size > 16) return null
        val str = String(raw, Charsets.US_ASCII)
        return if (VALID_KEY_PATTERN.matches(str)) str else null
    }

    companion object {
        private const val MAX_PACKAGE_STORAGE_BYTES = 64L * 1024L
        private val VALID_KEY_PATTERN = Regex("^[A-Za-z0-9._-]{1,16}$")
    }
}
