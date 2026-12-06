package dev.cadrin.feature.store

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.cadrin.core.ble.InstallAppResult
import dev.cadrin.core.ble.WatchLinkManager
import dev.cadrin.core.ble.WristPushResult
import dev.cadrin.core.data.WatchRepository
import dev.cadrin.core.data.prefs.UserSettings
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.CuratedStoreCatalog
import dev.cadrin.core.model.CuratedWatchApp
import dev.cadrin.core.model.InstalledAppSlot
import dev.cadrin.core.model.MediaDeckState
import dev.cadrin.core.model.NavTurnState
import dev.cadrin.core.model.QuickReplyThread
import dev.cadrin.core.model.StoreCategory
import dev.cadrin.core.model.WatchHardwareModel
import dev.cadrin.core.model.WatchStorageAnalyzer
import dev.cadrin.core.model.WatchStorageBreakdown
import dev.cadrin.core.model.WeatherCityPreset
import dev.cadrin.core.model.WeatherPresets
import dev.cadrin.core.model.WeatherSnapshot
import dev.cadrin.feature.essentials.EssentialsBus
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class StoreUiState(
    val selectedCategory: StoreCategory = StoreCategory.ALL,
    val visibleApps: List<CuratedWatchApp> = CuratedStoreCatalog.apps,
    val inspectedApp: CuratedWatchApp? = null,
    val connectionState: ConnectionState = ConnectionState.Disconnected,
    val installedPackages: Set<String> = emptySet(),
    val installedSlots: List<InstalledAppSlot> = emptyList(),
    val installedCuratedIds: Set<String> = emptySet(),
    val hasPairedWatch: Boolean = false,
    val installProgress: Map<String, Float> = emptyMap(),
    val storageBreakdown: WatchStorageBreakdown = WatchStorageAnalyzer.analyze(
        WatchHardwareModel.WATCH_PRO_2,
        null,
    ),
    val notificationAccessGranted: Boolean = false,
    val navState: NavTurnState = NavTurnState(),
    val quickReplyThreads: List<QuickReplyThread> = emptyList(),
    val quickReplyPresets: List<String> = UserSettings.DEFAULT_QUICK_REPLIES,
    val mediaState: MediaDeckState = MediaDeckState(),
    val selectedWeatherCity: WeatherCityPreset = WeatherPresets.cities.first(),
    val weatherState: WeatherSnapshot = WeatherSnapshot(
        locationName = "San Francisco",
        locationCode = "SFO",
        tempC = 21,
        feelsLikeC = 20,
        conditionLabel = "CLEAR",
        precipChancePct = 10,
        windKmh = 14,
        wmoCode = 0,
        updatedEpochMs = 0L,
        isLive = false,
    ),
    val isFetchingWeather: Boolean = false,
    val statusReadout: String? = null,
)

@HiltViewModel
class StoreViewModel @Inject constructor(
    private val linkManager: WatchLinkManager,
    private val repository: WatchRepository,
    private val essentialsBus: EssentialsBus,
) : ViewModel() {

    private val selectedCategory = MutableStateFlow(StoreCategory.ALL)
    private val inspectedAppId = MutableStateFlow<String?>(null)
    private val installProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    private val statusReadout = MutableStateFlow<String?>(null)

    private val storeMeta = combine(
        selectedCategory,
        inspectedAppId,
        installProgress,
        statusReadout,
        repository.settings,
    ) { category, inspectedId, progress, status, settings ->
        StoreMetaSnapshot(category, inspectedId, progress, status, settings)
    }

    private val essentialsSnapshot = combine(
        essentialsBus.notificationAccessGranted,
        essentialsBus.navState,
        essentialsBus.quickReplyThreads,
        essentialsBus.mediaState,
        essentialsBus.weatherState,
    ) { notifGranted, nav, threads, media, weather ->
        EssentialsSnapshot(notifGranted, nav, threads, media, weather)
    }

    val uiState: StateFlow<StoreUiState> = combine(
        storeMeta,
        linkManager.connectionState,
        essentialsSnapshot,
        essentialsBus.isFetchingWeather,
        repository.pairedWatches,
    ) { meta, conn, essentials, fetchingWx, paired ->
        val connected = conn as? ConnectionState.Connected
        val model = connected?.watch?.hardwareModel ?: paired.firstOrNull()?.hardwareModel ?: WatchHardwareModel.WATCH_PRO_2
        val loader = connected?.loader
        val slots = loader?.apps.orEmpty().sortedBy { it.slot }
        val installed = slots.map { it.packageName }.toSet()
        val curatedInstalled = CuratedStoreCatalog.apps
            .filter { app -> slots.any { app.matchesPackage(it.packageName) } }
            .map { it.id }
            .toSet()
        val breakdown = WatchStorageAnalyzer.analyze(model, loader)
        val city = WeatherPresets.byId(meta.settings.selectedWeatherCityId)
        val filteredApps = when (meta.category) {
            StoreCategory.INSTALLED -> CuratedStoreCatalog.apps.filter { it.id in curatedInstalled }
            else -> CuratedStoreCatalog.filter(meta.category)
        }

        StoreUiState(
            selectedCategory = meta.category,
            visibleApps = filteredApps,
            inspectedApp = meta.inspectedId?.let { CuratedStoreCatalog.byId(it) },
            connectionState = conn,
            installedPackages = installed,
            installedSlots = slots,
            installedCuratedIds = curatedInstalled,
            hasPairedWatch = paired.isNotEmpty(),
            installProgress = meta.progress,
            storageBreakdown = breakdown,
            notificationAccessGranted = essentials.notifGranted,
            navState = essentials.nav,
            quickReplyThreads = essentials.threads,
            quickReplyPresets = meta.settings.quickReplyPresets,
            mediaState = essentials.media,
            selectedWeatherCity = city,
            weatherState = essentials.weather,
            isFetchingWeather = fetchingWx,
            statusReadout = meta.status,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = StoreUiState(),
    )

    init {
        viewModelScope.launch {
            essentialsBus.pendingDeepLinkAppId.collect { appId ->
                if (appId != null) {
                    inspectedAppId.value = appId
                    essentialsBus.consumeDeepLinkAppId()
                    val label = if (appId == "telegram-watch") "Telegram" else "WhatsApp"
                    statusReadout.value = "Linked $label via watch QR — notification relay active"
                }
            }
        }
    }

    fun refreshBridges() {
        essentialsBus.refreshSystemBridges()
    }

    fun selectCategory(category: StoreCategory) {
        selectedCategory.value = category
    }

    fun inspectApp(app: CuratedWatchApp) {
        essentialsBus.refreshSystemBridges()
        inspectedAppId.value = app.id
        statusReadout.value = null
    }

    fun dismissDetail() {
        inspectedAppId.value = null
    }

    fun clearStatusReadout() {
        statusReadout.value = null
    }

    fun installApp(app: CuratedWatchApp) {
        if (installProgress.value.containsKey(app.id)) return
        viewModelScope.launch {
            statusReadout.value = "[INSTALLING ${app.name.uppercase()} · ${app.sizeLabel}]"
            installProgress.value = installProgress.value + (app.id to 0.02f)
            val result = linkManager.installCuratedApp(app) { pct ->
                installProgress.value = installProgress.value + (app.id to pct)
                val pctInt = (pct * 100f).toInt().coerceIn(0, 100)
                statusReadout.value = "[TRANSFERRING ${app.name.uppercase()} · $pctInt%]"
            }
            installProgress.value = installProgress.value - app.id
            statusReadout.value = when (result) {
                is InstallAppResult.Installed -> result.note
                is InstallAppResult.Failed -> "[ERROR · ${result.reason}]"
            }
        }
    }

    fun uninstallApp(app: CuratedWatchApp) {
        viewModelScope.launch {
            val ok = linkManager.uninstallPackage(app.packageName)
            statusReadout.value = if (ok) {
                "[REMOVED · FREED ${app.sizeLabel}]"
            } else {
                "[UNABLE TO REMOVE SLOT]"
            }
        }
    }

    fun removeWatchSlot(slot: Int, displayName: String) {
        viewModelScope.launch {
            val ok = linkManager.deleteAppSlots(listOf(slot))
            statusReadout.value = if (ok) {
                "[REMOVED $displayName · SLOT %02d]".format(slot)
            } else {
                "[UNABLE TO REMOVE SLOT %02d]".format(slot)
            }
        }
    }

    fun refreshWatchApps() {
        linkManager.refreshLoader()
    }

    fun reconnectWatch() {
        viewModelScope.launch {
            val recent = repository.findMostRecentWatch()
            val mac = recent?.macAddress
            if (mac != null) {
                linkManager.connectToAddress(mac)
            } else {
                linkManager.connectDemoMode()
            }
        }
    }

    fun notificationAccessSettingsIntent(): Intent =
        essentialsBus.notificationAccessSettingsIntent()

    fun openGoogleMapsIntent(): Intent =
        essentialsBus.openGoogleMapsIntent()

    fun openMessagingAppIntent(isWhatsApp: Boolean): Intent =
        essentialsBus.openMessagingAppIntent(isWhatsApp)

    fun syncChatsToWatch(appName: String) {
        viewModelScope.launch {
            statusReadout.value = when (val res = essentialsBus.syncThreadsToWatch(appName)) {
                is WristPushResult.Delivered -> "Synced $appName chats to watch"
                WristPushResult.NoActiveWatchApp -> "Open $appName on your watch (or send a test chat)"
                WristPushResult.NotConnected -> "Connect your watch to sync $appName"
                is WristPushResult.Failed -> "Sync failed: ${res.reason}"
            }
        }
    }

    fun simulateNavTurn() {
        viewModelScope.launch {
            statusReadout.value = when (val pushed = essentialsBus.simulateAndPushNavTurn()) {
                is WristPushResult.Delivered -> "[TURN FRAME PUSHED]"
                WristPushResult.NoActiveWatchApp -> "[WATCH LINKED · OPEN APP ON WRIST]"
                WristPushResult.NotConnected -> "[PREVIEW UPDATED · LINK WATCH]"
                is WristPushResult.Failed -> "[PUSH FAILED · ${pushed.reason}]"
            }
        }
    }

    fun sendQuickReply(threadKey: String?, replyText: String, targetAppLabel: String? = null) {
        viewModelScope.launch {
            statusReadout.value = essentialsBus.sendQuickReply(threadKey, replyText, targetAppLabel)
        }
    }

    fun mediaPlayPause() {
        viewModelScope.launch {
            val state = essentialsBus.mediaPlayPause()
            statusReadout.value = if (state.isPlaying) "[AUDIO PLAYING]" else "[AUDIO PAUSED]"
        }
    }

    fun mediaNext() {
        viewModelScope.launch {
            essentialsBus.mediaNext()
            statusReadout.value = "[NEXT TRACK SENT]"
        }
    }

    fun mediaPrevious() {
        viewModelScope.launch {
            essentialsBus.mediaPrevious()
            statusReadout.value = "[PREVIOUS TRACK SENT]"
        }
    }

    fun mediaAdjustVolume(increase: Boolean) {
        viewModelScope.launch {
            val state = essentialsBus.mediaAdjustVolume(increase)
            statusReadout.value = "[VOLUME ${state.volumePercent}%]"
        }
    }

    fun selectWeatherCity(city: WeatherCityPreset) {
        viewModelScope.launch {
            repository.setSelectedWeatherCityId(city.id)
            essentialsBus.selectOfflineCityPreview(city)
            statusReadout.value = "[CITY · ${city.shortCode}]"
        }
    }

    fun fetchLiveWeather() {
        val city = uiState.value.selectedWeatherCity
        viewModelScope.launch {
            statusReadout.value = "[FETCHING OPEN-METEO…]"
            val res = essentialsBus.fetchLiveWeather(city)
            statusReadout.value = res.fold(
                onSuccess = { snap -> "[LIVE · ${snap.tempC}°C ${snap.conditionLabel}]" },
                onFailure = { err -> "[OFFLINE · ${err.message ?: "Check network"}]" },
            )
        }
    }

    fun pushWeatherToWatch() {
        viewModelScope.launch {
            statusReadout.value = when (val res = essentialsBus.pushCurrentWeatherToWatch()) {
                is WristPushResult.Delivered -> "[WEATHER SYNCED TO WRIST]"
                WristPushResult.NoActiveWatchApp -> "[WATCH LINKED · OPEN APP ON WRIST]"
                WristPushResult.NotConnected -> "[LINK WATCH TO PUSH]"
                is WristPushResult.Failed -> "[PUSH FAILED · ${res.reason}]"
            }
        }
    }

    fun connectDemoWatch() {
        linkManager.connectDemoMode()
        statusReadout.value = "[DEMO WATCH LINKED]"
    }

    fun reclaimUnusedFlash() {
        val suggestion = uiState.value.storageBreakdown.suggestion ?: return
        viewModelScope.launch {
            val ok = linkManager.deleteAppSlots(suggestion.candidateSlots)
            statusReadout.value = if (ok) {
                "[RECLAIMED ${WatchStorageAnalyzer.formatBytes(suggestion.reclaimableBytes)}]"
            } else {
                "[CLEANUP FAILED]"
            }
        }
    }

    private data class StoreMetaSnapshot(
        val category: StoreCategory,
        val inspectedId: String?,
        val progress: Map<String, Float>,
        val status: String?,
        val settings: UserSettings,
    )

    private data class EssentialsSnapshot(
        val notifGranted: Boolean,
        val nav: NavTurnState,
        val threads: List<QuickReplyThread>,
        val media: MediaDeckState,
        val weather: WeatherSnapshot,
    )
}
