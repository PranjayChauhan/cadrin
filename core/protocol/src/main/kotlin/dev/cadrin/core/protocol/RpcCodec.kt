package dev.cadrin.core.protocol

object RpcMethod {
    const val CAPS = 0x01
    const val CALENDAR = 0x10
    const val LOCATION = 0x20
    const val WEATHER = 0x30
    const val HTTP_GET = 0x40
    const val HTTP_REQUEST = 0x41
    const val NOTIFICATIONS = 0x50
    const val NOTIFY = 0x51
    const val STORAGE_GET = 0x60
    const val STORAGE_PUT = 0x61
    const val STORAGE_DELETE = 0x62
    const val BATTERY = 0x70
    const val MEDIA_STATE = 0x80
    const val MEDIA_CONTROL = 0x81
    const val JOB_SET = 0x90
    const val JOB_DELETE = 0x91

    val MULTIPART_METHODS: Set<Int> = setOf(HTTP_REQUEST, STORAGE_PUT, JOB_SET)
}

object RpcStatusCode {
    const val OK = 0
    const val BAD_REQUEST = 1
    const val DENIED = 2
    const val UNAVAILABLE = 3
    const val ASK = 4
    const val TOO_LARGE = 5
}

data class RpcRequest(
    val requestId: Int,
    val methodId: Int?,
    val args: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is RpcRequest &&
            requestId == other.requestId &&
            methodId == other.methodId &&
            args.contentEquals(other.args)

    override fun hashCode(): Int {
        var result = requestId
        result = 31 * result + (methodId ?: -1)
        result = 31 * result + args.contentHashCode()
        return result
    }
}

object RpcCodec {
    const val MAX_RECORD_BYTES: Int = 121
    private val REQ_PREFIX = "R1Q".toByteArray(Charsets.US_ASCII)
    private val REP_PREFIX = "R1A".toByteArray(Charsets.US_ASCII)

    fun decodeRequest(raw: ByteArray): RpcRequest? {
        if (raw.size < 4) return null
        if (raw[0] != REQ_PREFIX[0] || raw[1] != REQ_PREFIX[1] || raw[2] != REQ_PREFIX[2]) {
            return null
        }
        val id = raw.readU8(3)
        if (raw.size == 4) return RpcRequest(requestId = id, methodId = null, args = ByteArray(0))
        return RpcRequest(
            requestId = id,
            methodId = raw.readU8(4),
            args = raw.copyOfRange(5, raw.size),
        )
    }

    fun encodeReplies(
        requestId: Int,
        status: Int,
        records: List<ByteArray> = emptyList(),
    ): List<ByteArray> {
        fun single(index: Int, total: Int, record: ByteArray): ByteArray = writeBytes {
            bytes(REP_PREFIX)
            u8(requestId)
            u8(status)
            u8(index)
            u8(total)
            bytes(record)
        }
        if (status != RpcStatusCode.OK || records.isEmpty()) {
            return listOf(single(index = 0, total = 0, record = ByteArray(0)))
        }
        return records.mapIndexed { idx, record ->
            single(index = idx, total = records.size, record = record)
        }
    }

    fun truncateUtf8(text: String, maxBytes: Int): ByteArray {
        val encoded = text.toByteArray(Charsets.UTF_8)
        if (encoded.size <= maxBytes) return encoded
        var cut = maxBytes
        while (cut > 0 && (encoded[cut].toInt() and 0xC0) == 0x80) {
            cut--
        }
        return encoded.copyOf(cut)
    }
}

class MultipartAssembler {
    private data class InFlight(
        val requestId: Int,
        val methodId: Int,
        val totalParts: Int,
        val nextIndex: Int,
        val payload: ByteArray,
    )

    private val active = mutableMapOf<String, InFlight>()

    @Synchronized
    fun append(packageName: String, requestId: Int, methodId: Int, partArgs: ByteArray): ByteArray? {
        val previous = active.remove(packageName)
        if (partArgs.size < 2) throw IllegalArgumentException("Part header truncated")
        val index = partArgs.readU8(0)
        val total = partArgs.readU8(1)
        val chunk = partArgs.copyOfRange(2, partArgs.size)
        if (total !in 1..9 || chunk.size > RpcCodec.MAX_RECORD_BYTES) {
            throw IllegalArgumentException("Invalid multipart bounds")
        }

        val combined = if (previous != null) {
            if (
                previous.requestId != requestId ||
                previous.methodId != methodId ||
                previous.totalParts != total ||
                previous.nextIndex != index
            ) {
                throw IllegalArgumentException("Multipart sequence mismatch")
            }
            previous.payload + chunk
        } else {
            if (index != 0) throw IllegalArgumentException("First part must start at index 0")
            chunk
        }

        if (index == total - 1) return combined
        active[packageName] = InFlight(
            requestId = requestId,
            methodId = methodId,
            totalParts = total,
            nextIndex = index + 1,
            payload = combined,
        )
        return null
    }
}
