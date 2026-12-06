package dev.cadrin.core.protocol

import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchRpcHandlerTest {

    private fun makeHandler(level: Int = 84, plugged: Boolean = true): WatchRpcHandler {
        val dir = Files.createTempDirectory("cadrin-rpc-test").toFile()
        dir.deleteOnExit()
        return WatchRpcHandler(
            storageRoot = dir,
            batteryProvider = object : PhoneBatteryProvider {
                override fun readBattery(): Pair<Int, Boolean> = level to plugged
            },
        )
    }

    private fun req(id: Int, method: Int, args: ByteArray = ByteArray(0)): ByteArray = writeBytes {
        bytes("R1Q".toByteArray(Charsets.US_ASCII))
        u8(id)
        u8(method)
        bytes(args)
    }

    @Test
    fun caps_and_battery_return_valid_records() {
        val handler = makeHandler(level = 77, plugged = false)

        val capsReply = handler.handle("cadrin.storage", req(1, RpcMethod.CAPS))
        assertEquals(1, capsReply.size)
        val caps = capsReply.first()
        assertEquals("R1A", String(caps.copyOfRange(0, 3), Charsets.US_ASCII))
        assertEquals(1, caps.readU8(3))
        assertEquals(RpcStatusCode.OK, caps.readU8(4))
        assertTrue(caps.copyOfRange(7, caps.size).contains(RpcMethod.STORAGE_PUT.toByte()))
        assertTrue(caps.copyOfRange(7, caps.size).contains(RpcMethod.BATTERY.toByte()))

        val battReply = handler.handle("cadrin.storage", req(2, RpcMethod.BATTERY))
        assertEquals(1, battReply.size)
        val batt = battReply.first()
        assertEquals(RpcStatusCode.OK, batt.readU8(4))
        assertEquals(77, batt.readU8(7))
        assertEquals(0, batt.readU8(8))
    }

    @Test
    fun storage_put_get_delete_roundtrip() {
        val handler = makeHandler()
        val key = "note_1".toByteArray(Charsets.US_ASCII)
        val value = "hello wrist".toByteArray(Charsets.UTF_8)

        val putArgs = writeBytes {
            u8(0)
            u8(1)
            u8(key.size)
            bytes(key)
            bytes(value)
        }
        val putReply = handler.handle("cadrin.storage", req(10, RpcMethod.STORAGE_PUT, putArgs))
        assertEquals(1, putReply.size)
        assertEquals(RpcStatusCode.OK, putReply.first().readU8(4))

        val getReply = handler.handle("cadrin.storage", req(11, RpcMethod.STORAGE_GET, key))
        assertEquals(2, getReply.size)
        assertEquals(value.size, getReply[0].readLe16(7))
        assertArrayEquals(value, getReply[1].copyOfRange(7, getReply[1].size))

        val delReply = handler.handle("cadrin.storage", req(12, RpcMethod.STORAGE_DELETE, key))
        assertEquals(1, delReply.size)
        assertEquals(RpcStatusCode.OK, delReply.first().readU8(4))

        val missingReply = handler.handle("cadrin.storage", req(13, RpcMethod.STORAGE_GET, key))
        assertEquals(1, missingReply.size)
        assertEquals(0, missingReply.first().readU8(6))
    }

    @Test
    fun invalid_storage_key_rejected() {
        val handler = makeHandler()
        val badKey = "../etc".toByteArray(Charsets.US_ASCII)
        val reply = handler.handle("cadrin.storage", req(20, RpcMethod.STORAGE_GET, badKey))
        assertEquals(1, reply.size)
        assertEquals(RpcStatusCode.BAD_REQUEST, reply.first().readU8(4))
    }
}
