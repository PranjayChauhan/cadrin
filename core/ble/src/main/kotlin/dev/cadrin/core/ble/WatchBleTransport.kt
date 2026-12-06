package dev.cadrin.core.ble

import dev.cadrin.core.protocol.WatchTransport

class WatchBleTransport(
    private val gattQueue: GattOperationQueue,
) : WatchTransport {
    override suspend fun writeCharacteristic(uuid: String, payload: ByteArray) {
        gattQueue.write(uuid, payload)
    }

    override fun registerNotificationListener(listener: (uuid: String, payload: ByteArray) -> Unit) {
        gattQueue.setNotificationListener(listener)
    }
}
