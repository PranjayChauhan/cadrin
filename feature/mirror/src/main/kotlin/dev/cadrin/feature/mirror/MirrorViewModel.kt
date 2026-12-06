package dev.cadrin.feature.mirror

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.cadrin.core.ble.WatchLinkManager
import dev.cadrin.core.data.WatchRepository
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.MirrorPreset
import dev.cadrin.core.model.WatchHardwareModel
import dev.cadrin.core.model.WatchIdentity
import dev.cadrin.core.model.WatchInputEvent
import dev.cadrin.core.model.WatchStorageAnalyzer
import dev.cadrin.core.model.WatchStorageBreakdown
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MirrorUiState(
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val pairedWatches: List<WatchIdentity> = emptyList(),
    val activePreset: MirrorPreset = MirrorPreset.DOT_DIAL,
    val showPixelGrid: Boolean = false,
    val isMutatingStorage: Boolean = false,
    val storageBreakdown: WatchStorageBreakdown = WatchStorageAnalyzer.analyze(
        WatchHardwareModel.WATCH_PRO_2,
        null,
    ),
    val lastActionMessage: String? = null,
    val themeMode: String = "DARK",
    val dynamicColorOptIn: Boolean = false,
)

@HiltViewModel
class MirrorViewModel @Inject constructor(
    private val linkManager: WatchLinkManager,
    private val repository: WatchRepository,
) : ViewModel() {

    private val activePreset = MutableStateFlow(MirrorPreset.DOT_DIAL)
    private val showPixelGrid = MutableStateFlow(false)
    private val isMutatingStorage = MutableStateFlow(false)
    private val lastActionMessage = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            var lastWatchKey: String? = null
            linkManager.connectionState.collect { conn ->
                val nextKey = when (conn) {
                    is ConnectionState.Connected -> "${conn.watch.idHash}:${conn.isDemoMode}"
                    is ConnectionState.Disconnected -> null
                    else -> lastWatchKey
                }
                if (nextKey != lastWatchKey) {
                    lastActionMessage.value = null
                    lastWatchKey = nextKey
                }
            }
        }
    }

    private val mirrorControls = combine(
        activePreset,
        showPixelGrid,
        isMutatingStorage,
        lastActionMessage,
    ) { preset, grid, mutating, msg ->
        ControlSnapshot(preset, grid, mutating, msg)
    }

    val uiState: StateFlow<MirrorUiState> = combine(
        linkManager.connectionState,
        repository.pairedWatches,
        mirrorControls,
        repository.settings,
    ) { conn, paired, controls, settings ->
        val model = (conn as? ConnectionState.Connected)?.watch?.hardwareModel
            ?: paired.firstOrNull()?.hardwareModel
            ?: WatchHardwareModel.WATCH_PRO_2
        val loader = (conn as? ConnectionState.Connected)?.loader
        MirrorUiState(
            connectionState = conn,
            pairedWatches = paired,
            activePreset = controls.preset,
            showPixelGrid = controls.grid,
            isMutatingStorage = controls.mutating,
            storageBreakdown = WatchStorageAnalyzer.analyze(model, loader),
            lastActionMessage = controls.message,
            themeMode = settings.themeMode,
            dynamicColorOptIn = settings.dynamicColorOptIn,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MirrorUiState(),
    )

    fun setThemeMode(mode: String) {
        viewModelScope.launch {
            repository.setThemeMode(mode)
        }
    }

    fun toggleQuickTheme(currentlyDark: Boolean) {
        setThemeMode(if (currentlyDark) "LIGHT" else "DARK")
    }

    fun setDynamicColorOptIn(enabled: Boolean) {
        viewModelScope.launch {
            repository.setDynamicColorOptIn(enabled)
        }
    }

    fun selectPreset(preset: MirrorPreset) {
        activePreset.value = preset
    }

    fun togglePixelGrid() {
        showPixelGrid.value = !showPixelGrid.value
    }

    fun onWatchInput(event: WatchInputEvent) {
        linkManager.sendMirrorInput(event)
    }

    fun removeSlot(slot: Int) {
        if (isMutatingStorage.value) return
        viewModelScope.launch {
            isMutatingStorage.value = true
            val ok = linkManager.deleteAppSlots(listOf(slot))
            lastActionMessage.value = if (ok) "Removed slot %02d.".format(slot) else "Could not remove slot %02d.".format(slot)
            isMutatingStorage.value = false
        }
    }

    fun reclaimUnusedSlots() {
        val suggestion = uiState.value.storageBreakdown.suggestion ?: return
        if (isMutatingStorage.value) return
        viewModelScope.launch {
            isMutatingStorage.value = true
            val ok = linkManager.deleteAppSlots(suggestion.candidateSlots)
            lastActionMessage.value = if (ok) {
                "Freed ${WatchStorageAnalyzer.formatBytes(suggestion.reclaimableBytes)} on watch flash."
            } else {
                "Unable to clear unused slots."
            }
            isMutatingStorage.value = false
        }
    }

    fun refreshLoader() {
        linkManager.refreshLoader()
    }

    fun reconnectLastWatch(onOpenPairing: () -> Unit) {
        viewModelScope.launch {
            val recent = repository.findMostRecentWatch()
            val mac = recent?.macAddress
            if (mac != null) {
                linkManager.connectToAddress(mac)
            } else {
                onOpenPairing()
            }
        }
    }

    fun launchDemoMode() {
        linkManager.connectDemoMode()
    }

    fun disconnect() {
        linkManager.disconnect(userInitiated = true)
    }

    private data class ControlSnapshot(
        val preset: MirrorPreset,
        val grid: Boolean,
        val mutating: Boolean,
        val message: String?,
    )
}
