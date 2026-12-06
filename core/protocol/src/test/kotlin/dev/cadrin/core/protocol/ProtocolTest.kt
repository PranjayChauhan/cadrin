package dev.cadrin.core.protocol

import dev.cadrin.core.model.WatchHardwareModel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProtocolTest {

    private val testKeyHex = "00112233445566778899aabbccddeeff"
    private val testKey = requireNotNull(FrameCodec.parseSecretKey(testKeyHex))

    @Test
    fun aesSealAndOpenRoundTrip() {
        val plain = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x7F)
        val sealed = FrameCodec.encryptPayload(testKey, plain)
        assertEquals(0, sealed.size % 16)
        assertArrayEquals(plain, FrameCodec.decryptPayload(testKey, sealed))

        // Flip one bit in ciphertext and confirm CRC/padding verification rejects it
        val tampered = sealed.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        assertNull(FrameCodec.decryptPayload(testKey, tampered))
    }

    @Test
    fun streamDecoderReassemblesSplitFrames() {
        val frameA = FrameCodec.encodeSystemFrame(ChannelCommand.PING, byteArrayOf(0), testKey)
        val frameB = FrameCodec.encodeSystemFrame(ChannelCommand.INFO, byteArrayOf(0xFE.toByte()), testKey)
        val combined = byteArrayOf(0x00, 0x12) + frameA + frameB

        val decoder = FrameStreamDecoder()
        val collected = mutableListOf<DecodedFrame>()
        for (offset in combined.indices step 7) {
            val end = (offset + 7).coerceAtMost(combined.size)
            collected += decoder.push(combined.copyOfRange(offset, end))
        }

        assertEquals(2, collected.size)
        assertEquals(ChannelCommand.PING, collected[0].commandId)
        assertEquals(ChannelCommand.INFO, collected[1].commandId)
        assertArrayEquals(byteArrayOf(0), FrameCodec.decryptPayload(testKey, collected[0].body))
    }

    @Test
    fun channelSessionHandshakeAndLoaderInspectOverFakeTransport() = runTest {
        val fake = FakeWatchTransport(testKeyHex, testKey)
        val opened = ChannelSession.open(fake, cachedSecretHex = null, registerWithPing = true)
        assertEquals(testKeyHex, opened.secretHex)

        val summary = LoaderInspector.inspect(opened.session)
        assertNotNull(summary)
        requireNotNull(summary)
        assertEquals(10L, summary.stubVersion)
        assertEquals(16, summary.totalAppSlots)
        assertEquals(WatchHardwareModel.WATCH_PRO_2, summary.hardwareModel)
        assertEquals(1, summary.apps.size)
        assertEquals("weather", summary.apps.first().packageName)
        assertEquals(0x12345678L, summary.loaderCrc)
    }

    @Test
    fun loaderInspectorSkipsSingleSlotErrorWithoutDroppingAllSlots() = runTest {
        val fake = FakeWatchTransport(testKeyHex, testKey, errorSlot = 1)
        fake.installedApps[0] = "OpenCode"
        fake.installedApps[2] = "Telegram"
        val opened = ChannelSession.open(fake, cachedSecretHex = testKeyHex, registerWithPing = true)

        val summary = LoaderInspector.inspect(opened.session)
        assertNotNull(summary)
        requireNotNull(summary)
        assertEquals(listOf("OpenCode", "Telegram"), summary.apps.map { it.packageName })
    }

    @Test
    fun rpcMultipartAndUtf8Truncation() {
        val request = RpcCodec.decodeRequest(
            "R1Q".toByteArray() + byteArrayOf(7, RpcMethod.CAPS.toByte()),
        )
        assertNotNull(request)
        assertEquals(7, request?.requestId)
        assertEquals(RpcMethod.CAPS, request?.methodId)

        val assembler = MultipartAssembler()
        assertNull(assembler.append("demo", 1, RpcMethod.HTTP_REQUEST, byteArrayOf(0, 2, 0x41, 0x42)))
        val joined = assembler.append("demo", 1, RpcMethod.HTTP_REQUEST, byteArrayOf(1, 2, 0x43))
        assertArrayEquals(byteArrayOf(0x41, 0x42, 0x43), joined)

        // Multi-byte UTF-8 boundary check ("é" is 2 bytes: C3 A9)
        val cut = RpcCodec.truncateUtf8("aéé", 4)
        assertEquals("aé", String(cut, Charsets.UTF_8))
    }

    @Test
    fun appSlotDeleteAndMirrorInputEncoding() = runTest {
        val fake = FakeWatchTransport(testKeyHex, testKey)
        val opened = ChannelSession.open(fake, cachedSecretHex = testKeyHex, registerWithPing = true)
        AppSlotController.deleteSlot(opened.session, slot = 0)

        val encoded = AppSlotController.encodeMirrorInput(dev.cadrin.core.model.WatchInputEvent.CrownRotate(steps = 2))
        assertEquals("C1I", String(encoded.copyOf(3), Charsets.US_ASCII))
        assertEquals(0x03, encoded.readU8(3))
        assertEquals(2, encoded.readU8(4))
    }

    @Test
    fun appPackageInstallerTransfersChunksVerifiesCrcAndHandlesStubVersions() = runTest {
        val fake = FakeWatchTransport(testKeyHex, testKey, stubVersion = 11L, hardwareModelCode = 1)
        val opened = ChannelSession.open(fake, cachedSecretHex = testKeyHex, registerWithPing = true)

        // 260B code + 4 relocs (16B) + 64B header = 340B core + 48B WP2W trailer = 388B total (4 chunks of <= 128B)
        val pkg = makeFullPackage(name = "OpenCode", version = 7L, codeSize = 260, relocCount = 4, trailerBytes = 48)
        val progressValues = mutableListOf<Float>()
        val result = AppPackageInstaller.install(
            session = opened.session,
            pkg = pkg,
            onProgress = { progressValues += it },
        )

        // Slot 0 is occupied by "weather", so new package goes to Slot 1
        assertEquals(1, result.slot)
        assertEquals(pkg.size, result.transmittedBytes)
        assertEquals(4, result.chunkCount)
        assertEquals(1f, progressValues.last(), 0.0001f)
        assertEquals(ChannelCommand.DATA, fake.lastDataCommand)
        assertArrayEquals(pkg, fake.receivedImage)
        assertEquals(computeCrc32(pkg), fake.beginCrc)

        // Updating same package name should reuse Slot 1 in-place
        fake.installedApps[1] = "OpenCode"
        val updateResult = AppPackageInstaller.install(session = opened.session, pkg = pkg)
        assertEquals(1, updateResult.slot)

        // Older stub (< 10) must strip the WP2W widget trailer
        val oldFake = FakeWatchTransport(testKeyHex, testKey, stubVersion = 9L, hardwareModelCode = 1)
        val oldOpened = ChannelSession.open(oldFake, cachedSecretHex = testKeyHex, registerWithPing = true)
        val oldResult = AppPackageInstaller.install(session = oldOpened.session, pkg = pkg)
        assertEquals(340, oldResult.transmittedBytes)
        assertArrayEquals(pkg.copyOf(340), oldFake.receivedImage)

        // Watch 3 Pro must use DATA_WP3 (0x90A9)
        val wp3Fake = FakeWatchTransport(testKeyHex, testKey, stubVersion = 11L, hardwareModelCode = 2)
        val wp3Opened = ChannelSession.open(wp3Fake, cachedSecretHex = testKeyHex, registerWithPing = true)
        AppPackageInstaller.install(session = wp3Opened.session, pkg = pkg)
        assertEquals(ChannelCommand.DATA_WP3, wp3Fake.lastDataCommand)
    }

    @Test
    fun appPackageInstallerSurfacesExplicitStatusErrors() = runTest {
        val pkg = makeFullPackage(name = "OpenCode", version = 7L, codeSize = 64, relocCount = 0, trailerBytes = 0)

        val busyFake = FakeWatchTransport(testKeyHex, testKey, beginReplyStatus = ChannelStatus.BUSY.code)
        val busySession = ChannelSession.open(busyFake, cachedSecretHex = testKeyHex, registerWithPing = true).session
        val busyErr = runCatching { AppPackageInstaller.install(busySession, pkg) }.exceptionOrNull() as InstallException.Busy
        assertEquals("BUSY", busyErr.errorCode)
        assertEquals(ChannelStatus.BUSY.code, busyErr.statusByte)

        val fullFake = FakeWatchTransport(testKeyHex, testKey, beginReplyStatus = ChannelStatus.FULL.code)
        val fullSession = ChannelSession.open(fullFake, cachedSecretHex = testKeyHex, registerWithPing = true).session
        val fullErr = runCatching { AppPackageInstaller.install(fullSession, pkg) }.exceptionOrNull() as InstallException.NoSpace
        assertEquals("NO_SPACE", fullErr.errorCode)

        val crcFake = FakeWatchTransport(testKeyHex, testKey, endReplyStatus = ChannelStatus.CRC.code)
        val crcSession = ChannelSession.open(crcFake, cachedSecretHex = testKeyHex, registerWithPing = true).session
        val crcErr = runCatching { AppPackageInstaller.install(crcSession, pkg) }.exceptionOrNull() as InstallException.BadCrc
        assertEquals("BAD_CRC", crcErr.errorCode)
    }

    private fun makeFullPackage(
        name: String,
        version: Long,
        codeSize: Int,
        relocCount: Int,
        trailerBytes: Int,
    ): ByteArray {
        val body = ByteArray(codeSize + relocCount * 4) { (it * 13 + 7).toByte() }
        val bodyCrc = computeCrc32(body)
        val trailer = ByteArray(trailerBytes) { (it + 0x50).toByte() }
        return writeBytes {
            bytes("WP2A".toByteArray(Charsets.US_ASCII))
            u8(1)
            u8(0)
            u8(0)
            u8(3)
            bytes(name.toByteArray(Charsets.UTF_8).copyOf(24))
            le32(version)
            le32(codeSize.toLong())
            le32(0L)
            le32(relocCount.toLong())
            le32(bodyCrc)
            bytes(ByteArray(12))
            bytes(body)
            bytes(trailer)
        }
    }

    private class FakeWatchTransport(
        private val secretHex: String,
        private val key: ByteArray,
        private val stubVersion: Long = 10L,
        private val hardwareModelCode: Int = 1,
        private val beginReplyStatus: Int = ChannelStatus.OK.code,
        private val endReplyStatus: Int = ChannelStatus.OK.code,
        private val errorSlot: Int? = null,
    ) : WatchTransport {
        private var listener: ((String, ByteArray) -> Unit)? = null
        private val decoder = FrameStreamDecoder()
        val installedApps = mutableMapOf(0 to "weather")
        var beginSize: Int = 0
        var beginCrc: Long = 0L
        var lastDataCommand: Int = 0
        private var writeBuf = ByteArray(0)
        val receivedImage: ByteArray get() = writeBuf

        override fun registerNotificationListener(listener: (String, ByteArray) -> Unit) {
            this.listener = listener
        }

        override suspend fun writeCharacteristic(uuid: String, payload: ByteArray) {
            val cb = listener ?: return
            when (uuid.uppercase()) {
                WatchUuids.SHELL_WRITE -> {
                    val cmd = String(payload, Charsets.US_ASCII)
                    if (cmd.startsWith("AT GETSECRET")) {
                        cb(WatchUuids.SHELL_NOTIFY, "GETSECRET:$secretHex,OK\r\n".toByteArray(Charsets.US_ASCII))
                    }
                }
                WatchUuids.CMD_WRITE -> {
                    for (frame in decoder.push(payload)) {
                        val plain = FrameCodec.decryptPayload(key, frame.body) ?: continue
                        val replyCmd = frame.commandId or 0xA000
                        val replyPayload = when (frame.commandId) {
                            ChannelCommand.PING -> byteArrayOf(0x00, 0xFF.toByte(), 0x01)
                            ChannelCommand.INFO -> handleInfo(plain.readU8(0))
                            ChannelCommand.DELETE -> byteArrayOf(ChannelStatus.OK.code.toByte())
                            ChannelCommand.BEGIN -> {
                                beginSize = plain.readLe32(1).toInt()
                                beginCrc = plain.readLe32(5)
                                writeBuf = ByteArray(beginSize)
                                byteArrayOf(beginReplyStatus.toByte())
                            }
                            ChannelCommand.DATA, ChannelCommand.DATA_WP3 -> {
                                lastDataCommand = frame.commandId
                                val offset = plain.readLe32(0).toInt()
                                val chunk = plain.copyOfRange(4, plain.size)
                                chunk.copyInto(writeBuf, destinationOffset = offset)
                                val end = offset + chunk.size
                                writeBytes {
                                    u8(ChannelStatus.OK.code)
                                    le32(end.toLong())
                                }
                            }
                            ChannelCommand.END -> {
                                val actualCrc = computeCrc32(writeBuf)
                                val status = if (endReplyStatus != ChannelStatus.OK.code) {
                                    endReplyStatus
                                } else if (actualCrc == beginCrc) {
                                    ChannelStatus.OK.code
                                } else {
                                    ChannelStatus.CRC.code
                                }
                                byteArrayOf(status.toByte())
                            }
                            else -> byteArrayOf(ChannelStatus.BAD_REQUEST.code.toByte())
                        }
                        cb(WatchUuids.CMD_NOTIFY, FrameCodec.encodeSystemFrame(replyCmd, replyPayload, key))
                    }
                }
            }
        }

        private fun handleInfo(slot: Int): ByteArray = when (slot) {
            errorSlot -> byteArrayOf(ChannelStatus.IO.code.toByte())
            LoaderInspector.STUB_INFO_SLOT -> writeBytes {
                u8(ChannelStatus.OK.code)
                le32(stubVersion)
                u8(4)
                u8(hardwareModelCode)
            }
            LoaderInspector.LOADER_SLOT -> byteArrayOf(ChannelStatus.OK.code.toByte()) + makePackageHeader(kind = 1, name = "loader", version = 1L, crc = 0x12345678L)
            else -> {
                val appName = installedApps[slot]
                if (appName != null) {
                    byteArrayOf(ChannelStatus.OK.code.toByte()) + makePackageHeader(kind = 0, name = appName, version = 1024L, crc = 0xAABBCCDDL)
                } else {
                    byteArrayOf(ChannelStatus.NO_APP.code.toByte())
                }
            }
        }

        private fun makePackageHeader(kind: Int, name: String, version: Long, crc: Long): ByteArray = writeBytes {
            bytes("WP2A".toByteArray(Charsets.US_ASCII))
            u8(1)
            u8(0)
            u8(kind)
            u8(4)
            bytes(name.toByteArray(Charsets.UTF_8).copyOf(24))
            le32(version)
            le32(0)
            le32(0)
            le32(0)
            le32(crc)
            bytes(ByteArray(12))
        }
    }
}
