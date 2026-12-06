package dev.cadrin.core.ble

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.os.Build
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Receives OS-level watch proximity events from Android CompanionDeviceManager (API 33+)
 * so Cadrin reconnects automatically without background BLE polling.
 */
@AndroidEntryPoint
class CadrinCompanionDeviceService : CompanionDeviceService() {

    @Inject lateinit var linkManager: WatchLinkManager

    @Deprecated("Deprecated in Android 13")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            linkManager.onCompanionDeviceAppeared(address)
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val mac = associationInfo.deviceMacAddress?.toString() ?: return
            linkManager.onCompanionDeviceAppeared(mac)
        }
    }

    @Deprecated("Deprecated in Android 13")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            linkManager.onCompanionDeviceDisappeared()
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        linkManager.onCompanionDeviceDisappeared()
    }
}
