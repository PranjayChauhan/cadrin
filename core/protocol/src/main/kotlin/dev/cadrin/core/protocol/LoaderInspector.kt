package dev.cadrin.core.protocol

import dev.cadrin.core.model.InstalledAppSlot
import dev.cadrin.core.model.LoaderSummary
import dev.cadrin.core.model.WatchHardwareModel

data class ParsedPackageHeader(
    val kind: Int,
    val packageName: String,
    val versionCode: Long,
    val imageCrc: Long,
)

data class StubDescriptor(
    val version: Long,
    val abiMinor: Int?,
    val hardwareModel: WatchHardwareModel,
)

object LoaderInspector {
    const val STUB_INFO_SLOT: Int = 0xFE
    const val LOADER_SLOT: Int = 0xFF
    private const val HEADER_SIZE: Int = 64
    private val MAGIC = "WP2A".toByteArray(Charsets.US_ASCII)

    fun slotCapacityForStub(stubVersion: Long): Int = if (stubVersion >= 8L) 16 else 8

    fun parsePackageHeader(raw: ByteArray): ParsedPackageHeader? {
        if (raw.size < HEADER_SIZE || !raw.copyOf(4).contentEquals(MAGIC)) return null
        val nameBytes = raw.copyOfRange(8, 32).takeWhile { it != 0.toByte() }.toByteArray()
        return ParsedPackageHeader(
            kind = raw.readU8(6),
            packageName = String(nameBytes, Charsets.UTF_8).trim(),
            versionCode = raw.readLe32(32),
            imageCrc = raw.readLe32(48),
        )
    }

    fun parseStubReply(reply: ByteArray): StubDescriptor? {
        if (reply.isNotEmpty() && reply.readU8(0) == ChannelStatus.BAD_REQUEST.code) {
            return StubDescriptor(
                version = 1L,
                abiMinor = null,
                hardwareModel = WatchHardwareModel.WATCH_PRO_2,
            )
        }
        if ((reply.size != 6 && reply.size != 7) || reply.readU8(0) != ChannelStatus.OK.code) {
            return null
        }
        val model = when (if (reply.size == 7) reply.readU8(6) else 1) {
            1 -> WatchHardwareModel.WATCH_PRO_2
            2 -> WatchHardwareModel.WATCH_3_PRO
            else -> return null
        }
        return StubDescriptor(
            version = reply.readLe32(1),
            abiMinor = reply.readU8(5),
            hardwareModel = model,
        )
    }

    /**
     * Returns null when the watch runs stock firmware (silent to stub INFO probe).
     */
    suspend fun inspect(
        session: ChannelSession,
        probeTimeoutMs: Long = 2_500L,
        onLog: (String) -> Unit = {},
    ): LoaderSummary? {
        val stubReply = try {
            session.call(ChannelCommand.INFO, byteArrayOf(STUB_INFO_SLOT.toByte()), probeTimeoutMs)
        } catch (_: ProtocolException.Timeout) {
            return null
        }
        val stub = parseStubReply(stubReply)
            ?: throw ProtocolException.Refused(stubReply.firstOrNull()?.toInt()?.and(0xFF) ?: 0xFF)

        suspend fun readSlot(slot: Int): ParsedPackageHeader? {
            val r = try {
                session.call(ChannelCommand.INFO, byteArrayOf(slot.toByte()), 4_000L)
            } catch (e: ProtocolException) {
                onLog("Slot 0x%02X read skipped: %s".format(slot, e.message ?: "error"))
                return null
            }
            return if (r.isNotEmpty() && r.readU8(0) == ChannelStatus.OK.code) {
                parsePackageHeader(r.copyOfRange(1, r.size))
            } else {
                null
            }
        }

        val totalSlots = slotCapacityForStub(stub.version)
        val apps = buildList {
            for (slot in 0 until totalSlots) {
                val header = readSlot(slot) ?: continue
                add(
                    InstalledAppSlot(
                        slot = slot,
                        packageName = header.packageName,
                        versionCode = header.versionCode,
                        imageCrc = header.imageCrc,
                        isLoader = false,
                    ),
                )
            }
        }
        val loaderHeader = readSlot(LOADER_SLOT)

        return LoaderSummary(
            stubVersion = stub.version,
            abiMinor = stub.abiMinor,
            hardwareModel = stub.hardwareModel,
            loaderCrc = loaderHeader?.imageCrc,
            apps = apps,
            totalAppSlots = totalSlots,
        )
    }
}
