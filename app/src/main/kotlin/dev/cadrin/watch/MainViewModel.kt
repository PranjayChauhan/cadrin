package dev.cadrin.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.cadrin.core.ble.WatchLinkManager
import dev.cadrin.core.data.WatchRepository
import dev.cadrin.core.data.prefs.UserSettings
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.WatchIdentity
import dev.cadrin.feature.essentials.EssentialsBus
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val settingsLoaded: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val showPairingFlow: Boolean = false,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val pairedWatches: List<WatchIdentity> = emptyList(),
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repository: WatchRepository,
    private val linkManager: WatchLinkManager,
    essentialsBus: EssentialsBus,
) : ViewModel() {

    val pendingDeepLinkAppId: StateFlow<String?> = essentialsBus.pendingDeepLinkAppId

    private val explicitPairingOpen = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            repository.settings.collect { settings ->
                if (settings.onboardingCompleted) {
                    linkManager.autoConnectIfPaired()
                }
            }
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        repository.settings,
        explicitPairingOpen,
        linkManager.connectionState,
        repository.pairedWatches,
    ) { settings, pairingOpen, connection, watches ->
        MainUiState(
            settingsLoaded = true,
            settings = settings,
            showPairingFlow = !settings.onboardingCompleted || pairingOpen,
            connectionState = connection,
            pairedWatches = watches,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(),
    )

    fun openPairingFlow() {
        val current = linkManager.connectionState.value
        if (current is ConnectionState.Connected && current.isDemoMode) {
            linkManager.disconnect(userInitiated = false)
        }
        explicitPairingOpen.value = true
    }

    fun closePairingFlow() {
        explicitPairingOpen.value = false
    }

    fun refreshLoader() {
        linkManager.refreshLoader()
    }

    fun reconnectLastWatch() {
        viewModelScope.launch {
            val recent = repository.findMostRecentWatch()
            val mac = recent?.macAddress
            if (mac != null) {
                linkManager.connectToAddress(mac)
            } else {
                explicitPairingOpen.value = true
            }
        }
    }

    fun launchDemoMode() {
        linkManager.connectDemoMode()
    }

    fun disconnect() {
        linkManager.disconnect(userInitiated = true)
    }
}
