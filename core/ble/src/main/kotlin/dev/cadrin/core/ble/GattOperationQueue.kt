package dev.cadrin.core.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import dev.cadrin.core.protocol.WatchUuids
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

class GattException(
    message: String,
    val status: Int? = null,
) : Exception(message)

/**
 * Strictly serialized BluetoothGatt state machine.
 * Enforces single-flight GATT operations (connect, MTU, service discovery, CCCD, write, RSSI)
 * to eliminate race conditions and GATT 133/8 failures on Android 12–16.
 */
@SuppressLint("MissingPermission")
class GattOperationQueue(
    private val context: Context,
    private val device: BluetoothDevice,
    private val onUnexpectedDisconnect: (status: Int) -> Unit,
) {
    private val opMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val characteristics = ConcurrentHashMap<String, BluetoothGattCharacteristic>()
    private val notificationListener = AtomicReference<((String, ByteArray) -> Unit)?>(null)
    private val negotiatedMtu = AtomicInteger(23)

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var connectDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var mtuDeferred: CompletableDeferred<Int>? = null

    @Volatile
    private var servicesDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var writeDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var descriptorDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var rssiDeferred: CompletableDeferred<Int>? = null

    val currentMtu: Int get() = negotiatedMtu.get()

    fun setNotificationListener(listener: (uuid: String, payload: ByteArray) -> Unit) {
        notificationListener.set(listener)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectDeferred?.complete(Unit)
                connectDeferred = null
                return
            }

            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val pendingConnect = connectDeferred
                connectDeferred = null
                if (pendingConnect != null && !pendingConnect.isCompleted) {
                    pendingConnect.completeExceptionally(
                        GattException("GATT connect failed (status=$status)", status),
                    )
                } else if (!closed.get()) {
                    failAllPending(GattException("BLE link dropped (status=$status)", status))
                    onUnexpectedDisconnect(status)
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            val resolved = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 23
            negotiatedMtu.set(resolved)
            mtuDeferred?.complete(resolved)
            mtuDeferred = null
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val d = servicesDeferred
            servicesDeferred = null
            if (status == BluetoothGatt.GATT_SUCCESS) {
                characteristics.clear()
                for (service in gatt.services) {
                    for (char in service.characteristics) {
                        characteristics[char.uuid.toString().uppercase()] = char
                    }
                }
                d?.complete(Unit)
            } else {
                d?.completeExceptionally(GattException("Service discovery failed (status=$status)", status))
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            val d = writeDeferred
            writeDeferred = null
            if (status == BluetoothGatt.GATT_SUCCESS) {
                d?.complete(Unit)
            } else {
                d?.completeExceptionally(GattException("GATT write failed (status=$status)", status))
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            val d = descriptorDeferred
            descriptorDeferred = null
            if (status == BluetoothGatt.GATT_SUCCESS) {
                d?.complete(Unit)
            } else {
                d?.completeExceptionally(GattException("CCCD write failed (status=$status)", status))
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            notificationListener.get()?.invoke(characteristic.uuid.toString().uppercase(), value)
        }

        @Deprecated("Deprecated in Android 13")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                val copy = characteristic.value?.copyOf() ?: return
                notificationListener.get()?.invoke(characteristic.uuid.toString().uppercase(), copy)
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            val d = rssiDeferred
            rssiDeferred = null
            if (status == BluetoothGatt.GATT_SUCCESS) {
                d?.complete(rssi)
            } else {
                d?.completeExceptionally(GattException("RSSI read failed (status=$status)", status))
            }
        }
    }

    suspend fun connectAndPrepare(requestedMtu: Int = 247): Int = opMutex.withLock {
        if (closed.get()) throw GattException("GATT queue already closed")
        val conn = CompletableDeferred<Unit>()
        connectDeferred = conn
        val g = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw GattException("connectGatt returned null")
        gatt = g

        withTimeout(12_000L) { conn.await() }

        // Negotiate high MTU (247) so encrypted watch frames fit cleanly
        val mtuDef = CompletableDeferred<Int>()
        mtuDeferred = mtuDef
        val mtu = if (g.requestMtu(requestedMtu)) {
            runCatching { withTimeout(4_000L) { mtuDef.await() } }.getOrDefault(23)
        } else {
            mtuDeferred = null
            23
        }
        negotiatedMtu.set(mtu)

        val discDef = CompletableDeferred<Unit>()
        servicesDeferred = discDef
        if (!g.discoverServices()) {
            servicesDeferred = null
            throw GattException("discoverServices() failed to start")
        }
        withTimeout(10_000L) { discDef.await() }

        val missing = WatchUuids.REQUIRED_CHARACTERISTICS.filterNot { characteristics.containsKey(it) }
        if (missing.isNotEmpty()) {
            throw GattException("Watch missing required GATT characteristics (${missing.size})")
        }

        // Enable notifications on all present watch notify channels
        for (uuid in WatchUuids.NOTIFY_CHARACTERISTICS) {
            val char = characteristics[uuid] ?: continue
            enableNotificationLocked(g, char)
        }
        mtu
    }

    suspend fun write(uuid: String, payload: ByteArray, timeoutMs: Long = 8_000L) = opMutex.withLock {
        val g = gatt ?: throw GattException("Not connected")
        if (closed.get()) throw GattException("GATT queue closed")
        val char = characteristics[uuid.uppercase()]
            ?: throw GattException("Characteristic $uuid not found")

        val supportsWriteWithResponse =
            (char.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
        val writeType = if (supportsWriteWithResponse || payload.size > (currentMtu - 3)) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }

        val def = CompletableDeferred<Unit>()
        writeDeferred = def

        val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(char, payload, writeType) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                char.writeType = writeType
                char.value = payload
                g.writeCharacteristic(char)
            }
        }
        if (!initiated) {
            writeDeferred = null
            throw GattException("writeCharacteristic rejected for $uuid")
        }
        withTimeout(timeoutMs) { def.await() }
    }

    suspend fun readRssi(): Int? = opMutex.withLock {
        val g = gatt ?: return null
        if (closed.get()) return null
        val def = CompletableDeferred<Int>()
        rssiDeferred = def
        if (!g.readRemoteRssi()) {
            rssiDeferred = null
            return null
        }
        runCatching { withTimeout(3_000L) { def.await() } }.getOrNull()
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        failAllPending(GattException("GATT link closed"))
        val g = gatt
        gatt = null
        runCatching { g?.disconnect() }
        runCatching { g?.close() }
        characteristics.clear()
    }

    private suspend fun enableNotificationLocked(g: BluetoothGatt, char: BluetoothGattCharacteristic) {
        if (!g.setCharacteristicNotification(char, true)) {
            throw GattException("setCharacteristicNotification failed for ${char.uuid}")
        }
        val cccd = char.getDescriptor(UUID.fromString(WatchUuids.CCCD)) ?: return
        val def = CompletableDeferred<Unit>()
        descriptorDeferred = def
        val initiated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(cccd)
            }
        }
        if (!initiated) {
            descriptorDeferred = null
            throw GattException("writeDescriptor rejected for ${char.uuid}")
        }
        withTimeout(5_000L) { def.await() }
    }

    private fun failAllPending(error: Throwable) {
        connectDeferred?.completeExceptionally(error)
        connectDeferred = null
        mtuDeferred?.completeExceptionally(error)
        mtuDeferred = null
        servicesDeferred?.completeExceptionally(error)
        servicesDeferred = null
        writeDeferred?.completeExceptionally(error)
        writeDeferred = null
        descriptorDeferred?.completeExceptionally(error)
        descriptorDeferred = null
        rssiDeferred?.completeExceptionally(error)
        rssiDeferred = null
    }
}
