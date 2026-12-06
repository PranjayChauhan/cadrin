package dev.cadrin.core.protocol

import dev.cadrin.core.model.WatchHardwareModel

sealed class InstallException(
    val errorCode: String,
    val statusByte: Int?,
    message: String,
) : Exception(message) {
    class InvalidPackage(detail: String) :
        InstallException("BAD_PKG", null, "BAD_PKG — $detail")

    class NoStubLoader :
        InstallException("NO_STUB", null, "NO_STUB — Stock watch firmware does not expose the WP2A app loader")

    class WrongModel(expectedByte: Int, actualByte: Int) :
        InstallException(
            "WRONG_MODEL",
            null,
            "WRONG_MODEL — Loader model byte 0x%02X does not match watch (expected 0x%02X)".format(actualByte, expectedByte),
        )

    class Busy(val stage: String, status: Int) :
        InstallException(
            "BUSY",
            status,
            "BUSY (0x%02X) at $stage — Close any running watch app or the Apps menu on your watch and retry".format(status),
        )

    class NoFreeSlot(val totalSlots: Int) :
        InstallException(
            "NO_FREE_SLOT",
            null,
            "NO_FREE_SLOT — All $totalSlots app slots on the watch are occupied",
        )

    class NoSpace(val stage: String, status: Int) :
        InstallException(
            "NO_SPACE",
            status,
            "NO_SPACE (0x%02X) at $stage — Not enough free flash on watch".format(status),
        )

    class BadCrc(val stage: String, status: Int) :
        InstallException(
            "BAD_CRC",
            status,
            "BAD_CRC (0x%02X) at $stage — Watch rejected image checksum".format(status),
        )

    class Timeout(val stage: String, detail: String?) :
        InstallException(
            "TIMEOUT",
            null,
            "TIMEOUT at $stage${detail?.let { " — $it" } ?: ""}",
        )

    class Refused(val stage: String, status: Int, detail: String? = null) :
        InstallException(
            "REFUSED",
            status,
            "REFUSED (0x%02X / ${ChannelStatus.entries.firstOrNull { it.code == status }?.name ?: "UNKNOWN"}) at $stage${detail?.let { " — $it" } ?: ""}".format(status),
        )
}

data class InstallSuccess(
    val slot: Int,
    val header: ParsedPackageHeader,
    val transmittedBytes: Int,
    val chunkCount: Int,
    val stubVersion: Long,
    val crc32: Long,
)

/**
 * Clean-room STUB WP2A package installer over [ChannelSession]:
 * INFO (0xFE + slots) -> BEGIN (0x90A1) -> 128 B DATA/DATA_WP3 chunks -> END (0x90A3).
 */
object AppPackageInstaller {
    private const val HEADER_SIZE = 64
    private const val DATA_CHUNK_BYTES = 128
    private const val TRAILER_MIN_STUB_VERSION = 10L
    private const val LOADER_MODEL_OFFSET = 0x38
    private const val CODE_SIZE_OFFSET = 36
    private const val RELOC_COUNT_OFFSET = 44
    private const val END_TIMEOUT_MS = 15_000L

    fun stripWidgetTrailerIfNeeded(pkg: ByteArray, stubVersion: Long): ByteArray {
        if (stubVersion >= TRAILER_MIN_STUB_VERSION || pkg.size < HEADER_SIZE) return pkg
        val codeSize = pkg.readLe32(CODE_SIZE_OFFSET)
        val relocCount = pkg.readLe32(RELOC_COUNT_OFFSET)
        val endOffset = HEADER_SIZE.toLong() + codeSize + (4L * relocCount)
        return if (endOffset in HEADER_SIZE.toLong() until pkg.size.toLong()) {
            pkg.copyOf(endOffset.toInt())
        } else {
            pkg
        }
    }

    suspend fun install(
        session: ChannelSession,
        pkg: ByteArray,
        onLog: (String) -> Unit = {},
        onProgress: (Float) -> Unit = {},
    ): InstallSuccess {
        val header = LoaderInspector.parsePackageHeader(pkg)
            ?.takeIf { it.kind == 0 || it.kind == 1 }
            ?: throw InstallException.InvalidPackage("Missing or invalid WP2A header (${pkg.size} B)")

        val stubReply = callStage(session, "INFO_STUB", ChannelCommand.INFO, byteArrayOf(LoaderInspector.STUB_INFO_SLOT.toByte()), 2_500L)
            ?: throw InstallException.NoStubLoader()
        val stub = LoaderInspector.parseStubReply(stubReply)
            ?: throw mapStatusFailure("INFO_STUB", stubReply.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF)

        val expectedLoaderModel = if (stub.hardwareModel == WatchHardwareModel.WATCH_3_PRO) 2 else 0
        var image = pkg
        val targetSlot: Int
        if (header.kind == 1) {
            val actualModel = pkg.readU8(LOADER_MODEL_OFFSET)
            if (actualModel != expectedLoaderModel) {
                throw InstallException.WrongModel(expectedLoaderModel, actualModel)
            }
            targetSlot = LoaderInspector.LOADER_SLOT
        } else {
            image = stripWidgetTrailerIfNeeded(pkg, stub.version)
            val totalSlots = LoaderInspector.slotCapacityForStub(stub.version)
            val occupied = sortedMapOf<Int, ParsedPackageHeader>()
            for (slot in 0 until totalSlots) {
                val slotReply = callStageRequired(session, "INFO_SLOT_$slot", ChannelCommand.INFO, byteArrayOf(slot.toByte()), 4_000L)
                val status = slotReply.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
                when (status) {
                    ChannelStatus.OK.code -> {
                        val body = slotReply.copyOfRange(1, slotReply.size)
                        LoaderInspector.parsePackageHeader(body)?.let { occupied[slot] = it }
                    }
                    ChannelStatus.NO_APP.code -> {
                        // Empty slot on stubs that report NO_APP instead of blank bytes
                    }
                    else -> throw mapStatusFailure("INFO_SLOT_$slot", status)
                }
            }
            targetSlot = occupied.entries.firstOrNull { it.value.packageName == header.packageName }?.key
                ?: (0 until totalSlots).firstOrNull { it !in occupied }
                ?: throw InstallException.NoFreeSlot(totalSlots)
        }

        val imageCrc = computeCrc32(image)
        val totalChunks = (image.size + DATA_CHUNK_BYTES - 1) / DATA_CHUNK_BYTES
        onLog(
            "Prepared ${header.packageName} v${header.versionCode} (${image.size} B, $totalChunks chunks, crc=0x%08X) -> slot $targetSlot on STUB v${stub.version} (${stub.hardwareModel.label})".format(imageCrc),
        )

        val beginPayload = writeBytes {
            u8(targetSlot)
            le32(image.size.toLong())
            le32(imageCrc)
        }
        val beginReply = callStageRequired(session, "BEGIN", ChannelCommand.BEGIN, beginPayload, 6_000L)
        requireOkStatus("BEGIN", beginReply)
        onLog("BEGIN (0x90A1) ACK OK for slot $targetSlot")

        val dataCommand = if (stub.hardwareModel == WatchHardwareModel.WATCH_3_PRO) {
            ChannelCommand.DATA_WP3
        } else {
            ChannelCommand.DATA
        }

        var chunkIndex = 0
        var lastLoggedQuarter = 0
        for (offset in image.indices step DATA_CHUNK_BYTES) {
            val end = minOf(offset + DATA_CHUNK_BYTES, image.size)
            val chunkPayload = writeBytes {
                le32(offset.toLong())
                bytes(image.copyOfRange(offset, end))
            }
            val stage = "DATA@$offset"
            val dataReply = callStageRequired(session, stage, dataCommand, chunkPayload, 6_000L)
            requireOkStatus(stage, dataReply)
            if (dataReply.size != 5 || dataReply.readLe32(1) != end.toLong()) {
                val gotEnd = if (dataReply.size >= 5) dataReply.readLe32(1) else -1L
                throw InstallException.Refused(
                    stage = stage,
                    status = 0xFE,
                    detail = "Expected ack offset $end, got $gotEnd (len=${dataReply.size})",
                )
            }
            chunkIndex++
            val fraction = end.toFloat() / image.size.toFloat()
            onProgress(fraction)
            val pct = (fraction * 100f).toInt()
            val quarter = pct / 25
            if (quarter > lastLoggedQuarter) {
                lastLoggedQuarter = quarter
                onLog("DATA (0x%04X) progress %d%% (%d/%d B, chunk %d/%d)".format(dataCommand, pct, end, image.size, chunkIndex, totalChunks))
            }
        }

        val endReply = callStageRequired(session, "END", ChannelCommand.END, byteArrayOf(0), END_TIMEOUT_MS)
        requireOkStatus("END", endReply)
        onLog("END (0x90A3) commit OK for ${header.packageName} in slot $targetSlot")

        return InstallSuccess(
            slot = targetSlot,
            header = header,
            transmittedBytes = image.size,
            chunkCount = chunkIndex,
            stubVersion = stub.version,
            crc32 = imageCrc,
        )
    }

    private suspend fun callStage(
        session: ChannelSession,
        stage: String,
        commandId: Int,
        payload: ByteArray,
        timeoutMs: Long,
    ): ByteArray? = try {
        session.call(commandId, payload, timeoutMs)
    } catch (_: ProtocolException.Timeout) {
        if (stage == "INFO_STUB") null else throw InstallException.Timeout(stage, "No reply to 0x%04X within ${timeoutMs}ms".format(commandId))
    }

    private suspend fun callStageRequired(
        session: ChannelSession,
        stage: String,
        commandId: Int,
        payload: ByteArray,
        timeoutMs: Long,
    ): ByteArray = try {
        session.call(commandId, payload, timeoutMs)
    } catch (e: ProtocolException.Timeout) {
        throw InstallException.Timeout(stage, e.message)
    }

    private fun requireOkStatus(stage: String, reply: ByteArray) {
        val status = reply.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF
        if (status != ChannelStatus.OK.code) {
            throw mapStatusFailure(stage, status)
        }
    }

    private fun mapStatusFailure(stage: String, status: Int): InstallException = when (status) {
        ChannelStatus.BUSY.code -> InstallException.Busy(stage, status)
        ChannelStatus.FULL.code -> InstallException.NoSpace(stage, status)
        ChannelStatus.CRC.code -> InstallException.BadCrc(stage, status)
        else -> InstallException.Refused(stage, status)
    }
}
