package dev.cadrin.feature.onboarding

import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.cadrin.core.ble.AssociationLaunchResult
import dev.cadrin.core.ble.BluetoothPermissionHelper
import dev.cadrin.core.ble.BluetoothPermissionState
import dev.cadrin.core.ble.WatchCompanionAssociation
import dev.cadrin.core.ble.WatchLinkManager
import dev.cadrin.core.data.WatchRepository
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.WatchIdentity
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class OnboardingStep {
    WELCOME,
    PERMISSIONS,
    PAIRING,
    LOCKED_IN,
}

data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val permissionState: BluetoothPermissionState,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val discoveredWatches: List<WatchIdentity> = emptyList(),
    val statusNotice: String? = null,
    val supportsCompanionChooser: Boolean = true,
)

sealed interface OnboardingEffect {
    data class LaunchCompanionChooser(val intentSender: IntentSender) : OnboardingEffect
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val linkManager: WatchLinkManager,
    private val permissionHelper: BluetoothPermissionHelper,
    private val companionAssociation: WatchCompanionAssociation,
    private val repository: WatchRepository,
) : ViewModel() {

    private val currentStep = MutableStateFlow(OnboardingStep.WELCOME)
    private val permissionState = MutableStateFlow(permissionHelper.currentState())
    private val statusNotice = MutableStateFlow<String?>(null)

    private val _effects = MutableSharedFlow<OnboardingEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<OnboardingEffect> = _effects.asSharedFlow()

    val uiState: StateFlow<OnboardingUiState> = combine(
        currentStep,
        permissionState,
        linkManager.connectionState,
        linkManager.discoveredWatches,
        statusNotice,
    ) { step, perms, conn, watches, notice ->
        val resolvedStep = when {
            conn is ConnectionState.Connected -> OnboardingStep.LOCKED_IN
            else -> step
        }
        OnboardingUiState(
            step = resolvedStep,
            permissionState = perms,
            connectionState = conn,
            discoveredWatches = watches,
            statusNotice = notice,
            supportsCompanionChooser = companionAssociation.isSupported(),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = OnboardingUiState(
            permissionState = permissionHelper.currentState(),
            supportsCompanionChooser = companionAssociation.isSupported(),
        ),
    )

    fun requiredPermissions(): Array<String> = permissionHelper.requiredPermissions()

    fun refreshPermissions() {
        val updated = linkManager.refreshBluetoothState()
        permissionState.value = updated
        if (currentStep.value == OnboardingStep.PERMISSIONS && updated.allRequiredGranted) {
            enterPairingStage()
        }
    }

    fun onBeginSetup() {
        val perms = linkManager.refreshBluetoothState()
        permissionState.value = perms
        if (perms.allRequiredGranted) {
            enterPairingStage()
        } else {
            currentStep.value = OnboardingStep.PERMISSIONS
        }
    }

    fun onPermissionsResult() {
        val perms = linkManager.refreshBluetoothState()
        permissionState.value = perms
        if (perms.allRequiredGranted) {
            statusNotice.value = null
            enterPairingStage()
        } else {
            statusNotice.value = "Nearby Devices permission is required to talk to your watch."
        }
    }

    fun startScanning() {
        statusNotice.value = null
        val perms = linkManager.refreshBluetoothState()
        permissionState.value = perms
        linkManager.startScan()
    }

    fun launchSystemWatchChooser(executor: Executor) {
        statusNotice.value = null
        companionAssociation.requestWatchAssociation(executor) { result ->
            when (result) {
                is AssociationLaunchResult.ChooserReady -> {
                    _effects.tryEmit(OnboardingEffect.LaunchCompanionChooser(result.intentSender))
                }
                is AssociationLaunchResult.AlreadyAssociated -> {
                    val mac = result.macAddress
                    if (mac != null) {
                        linkManager.connectToAddress(mac)
                    } else {
                        linkManager.startScan()
                    }
                }
                is AssociationLaunchResult.Failure -> {
                    statusNotice.value = result.reason
                    linkManager.startScan()
                }
            }
        }
    }

    fun onCompanionChooserResult(data: Intent?) {
        val device: BluetoothDevice? = companionAssociation.extractDeviceFromResult(data)
        if (device != null) {
            linkManager.connectToDevice(device)
        } else {
            statusNotice.value = "No watch selected. Scanning nearby instead."
            linkManager.startScan()
        }
    }

    fun connectWatch(identity: WatchIdentity) {
        statusNotice.value = null
        val mac = identity.macAddress ?: return
        linkManager.connectToAddress(mac)
    }

    fun launchDemoMode() {
        statusNotice.value = null
        linkManager.connectDemoMode()
    }

    fun finishOnboarding(onCompleted: () -> Unit) {
        viewModelScope.launch {
            repository.completeOnboarding()
            onCompleted()
        }
    }

    fun switchWatchAndRescan() {
        statusNotice.value = null
        linkManager.disconnect(userInitiated = true)
        onBeginSetup()
    }

    private fun enterPairingStage() {
        currentStep.value = OnboardingStep.PAIRING
        if (permissionState.value.isBluetoothEnabled) {
            linkManager.startScan()
        }
    }

    override fun onCleared() {
        linkManager.stopScan()
        super.onCleared()
    }
}
