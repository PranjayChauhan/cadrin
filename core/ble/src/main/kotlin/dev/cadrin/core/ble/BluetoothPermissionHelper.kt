package dev.cadrin.core.ble

import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class BluetoothPermissionState(
    val hasConnect: Boolean,
    val hasScan: Boolean,
    val hasNotifications: Boolean,
    val isBluetoothEnabled: Boolean,
    val hasBleHardware: Boolean,
) {
    val canOperateBle: Boolean get() = hasConnect && hasScan && isBluetoothEnabled && hasBleHardware
    val allRequiredGranted: Boolean get() = hasConnect && hasScan
}

@Singleton
class BluetoothPermissionHelper @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun currentState(): BluetoothPermissionState {
        val btManager = context.getSystemService(BluetoothManager::class.java)
        val adapter = btManager?.adapter
        val hasConnect = isGranted(Manifest.permission.BLUETOOTH_CONNECT)
        val hasScan = isGranted(Manifest.permission.BLUETOOTH_SCAN)
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val hasBle = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        return BluetoothPermissionState(
            hasConnect = hasConnect,
            hasScan = hasScan,
            hasNotifications = hasNotif,
            isBluetoothEnabled = adapter?.isEnabled == true,
            hasBleHardware = hasBle,
        )
    }

    fun requiredPermissions(): Array<String> = buildList {
        add(Manifest.permission.BLUETOOTH_CONNECT)
        add(Manifest.permission.BLUETOOTH_SCAN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    fun hasConnectPermission(): Boolean = isGranted(Manifest.permission.BLUETOOTH_CONNECT)

    fun hasScanPermission(): Boolean = isGranted(Manifest.permission.BLUETOOTH_SCAN)

    private fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
