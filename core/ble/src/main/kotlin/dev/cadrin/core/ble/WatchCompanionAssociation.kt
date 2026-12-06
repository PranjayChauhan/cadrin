package dev.cadrin.core.ble

import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.Executor
import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AssociationLaunchResult {
    data class ChooserReady(val intentSender: IntentSender) : AssociationLaunchResult
    data class AlreadyAssociated(val macAddress: String?) : AssociationLaunchResult
    data class Failure(val reason: String) : AssociationLaunchResult
}

/**
 * Play-preferred Android CompanionDeviceManager (CDM) pairing helper.
 * Presents the system watch chooser without requesting any location permission.
 */
@Singleton
class WatchCompanionAssociation @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val manager: CompanionDeviceManager?
        get() = context.getSystemService(CompanionDeviceManager::class.java)

    fun isSupported(): Boolean = manager != null

    fun requestWatchAssociation(
        executor: Executor,
        onResult: (AssociationLaunchResult) -> Unit,
    ) {
        val cdm = manager
        if (cdm == null) {
            onResult(AssociationLaunchResult.Failure("CompanionDeviceManager unavailable on this device"))
            return
        }

        val bleFilter = BluetoothLeDeviceFilter.Builder()
            .setNamePattern(WATCH_NAME_PATTERN)
            .build()

        val request = AssociationRequest.Builder()
            .addDeviceFilter(bleFilter)
            .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_WATCH)
            .setSingleDevice(false)
            .build()

        val callback = object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
                onResult(AssociationLaunchResult.ChooserReady(intentSender))
            }

            @Deprecated("Deprecated in Android 13")
            override fun onDeviceFound(chooserLauncher: IntentSender) {
                onResult(AssociationLaunchResult.ChooserReady(chooserLauncher))
            }

            override fun onAssociationCreated(associationInfo: AssociationInfo) {
                val mac = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    associationInfo.deviceMacAddress?.toString()
                } else {
                    null
                }
                onResult(AssociationLaunchResult.AlreadyAssociated(mac))
            }

            override fun onFailure(error: CharSequence?) {
                onResult(AssociationLaunchResult.Failure(error?.toString() ?: "Association cancelled"))
            }
        }

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                cdm.associate(request, executor, callback)
            } else {
                @Suppress("DEPRECATION")
                cdm.associate(request, callback, null)
            }
        }.onFailure { err ->
            onResult(AssociationLaunchResult.Failure(err.message ?: "Unable to launch watch chooser"))
        }
    }

    @Suppress("DEPRECATION")
    fun extractDeviceFromResult(data: Intent?): BluetoothDevice? {
        if (data == null) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, AssociationInfo::class.java)
                ?.associatedDevice
                ?.bleDevice
                ?.device
                ?.let { return it }
            data.getParcelableExtra(CompanionDeviceManager.EXTRA_DEVICE, ScanResult::class.java)
                ?.device
                ?.let { return it }
            data.getParcelableExtra(CompanionDeviceManager.EXTRA_DEVICE, BluetoothDevice::class.java)
                ?.let { return it }
        } else {
            val raw = data.getParcelableExtra<android.os.Parcelable>(CompanionDeviceManager.EXTRA_DEVICE)
            when (raw) {
                is ScanResult -> return raw.device
                is BluetoothDevice -> return raw
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    fun startObservingPresenceIfSupported(macAddress: String) {
        val cdm = manager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { cdm.startObservingDevicePresence(macAddress) }
        }
    }

    companion object {
        val WATCH_NAME_PATTERN: Pattern = Pattern.compile("CMF Watch.*", Pattern.CASE_INSENSITIVE)

        fun matchesWatchName(name: String?): Boolean =
            !name.isNullOrBlank() && WATCH_NAME_PATTERN.matcher(name).matches()
    }
}
