package dev.cadrin.feature.ai

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.cadrin.core.ble.InstallAppResult
import dev.cadrin.core.ble.WatchLinkManager
import dev.cadrin.core.ble.WristPushResult
import dev.cadrin.core.data.WatchRepository
import dev.cadrin.core.model.AgentApprovalItem
import dev.cadrin.core.model.AgentResultItem
import dev.cadrin.core.model.AiTurnState
import dev.cadrin.core.model.BridgeAgentStatus
import dev.cadrin.core.model.BridgeConnectionState
import dev.cadrin.core.model.BridgeSnapshot
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.CuratedStoreCatalog
import dev.cadrin.core.model.CuratedWatchApp
import dev.cadrin.core.model.InstalledAppSlot
import dev.cadrin.core.model.WristAiTurn
import dev.cadrin.core.protocol.CadrinBridgeCodec
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AiHubSection(val label: String) {
    WATCH_AI("WATCH AI"),
    LAPTOP_BRIDGE("OPENCODE BRIDGE"),
}

data class BuiltWatchAiApp(
    val curatedApp: CuratedWatchApp,
    val providerId: String,
    val modelTag: String,
    val keyPlaceholder: String,
    val accentColorArgb: Long,
    val quickPrompts: List<String>,
    val installed: Boolean = false,
    val installedVersion: Long? = null,
    val installProgress: Float? = null,
    val hasApiKey: Boolean = false,
    val supportsCloudKey: Boolean = true,
) {
    val needsUpdate: Boolean
        get() = installed && (installedVersion ?: 0L) < curatedApp.versionCode
}

data class AiHubUiState(
    val selectedSection: AiHubSection = AiHubSection.WATCH_AI,
    val watchConnected: Boolean = false,
    val watchDisplayName: String = "No Watch Linked",
    val isWatchDemoMode: Boolean = false,
    val lastWristFramesCount: Int = 0,
    // Part A: Built Watch AI Suite (OpenCode, Gemini, ChatGPT, Claude)
    val watchAiApps: List<BuiltWatchAiApp> = emptyList(),
    val selectedWatchAiId: String = "gemini-watch",
    val apiKeyInput: String = "",
    val apiKeyExpanded: Boolean = false,
    val speechAvailable: Boolean = false,
    val watchPromptDraft: String = "",
    val activeWatchTurn: WristAiTurn? = null,
    // Part B: Cadrin Laptop Bridge (OpenCode)
    val bridgeUrlInput: String = "http://localhost:8787",
    val bridgeTokenInput: String = "",
    val hasStoredBridgeToken: Boolean = false,
    val autoPushToWatch: Boolean = true,
    val bridgeState: BridgeConnectionState = BridgeConnectionState.DISCONNECTED,
    val bridgeError: String? = null,
    val bridgePromptDraft: String = "",
    val bridgeSnapshot: BridgeSnapshot = BridgeSnapshot(),
    val statusBanner: String? = null,
) {
    val selectedWatchAi: BuiltWatchAiApp?
        get() = watchAiApps.firstOrNull { it.curatedApp.id == selectedWatchAiId }
            ?: watchAiApps.firstOrNull()
}

@HiltViewModel
class AiHubViewModel @Inject constructor(
    private val phoneAiDetector: PhoneAiDetector,
    private val watchAiApiClient: WatchAiApiClient,
    private val bridgeClient: CadrinBridgeClient,
    private val watchLinkManager: WatchLinkManager,
    private val repository: WatchRepository,
) : ViewModel() {

    private var installedWatchSlots: List<InstalledAppSlot> = emptyList()
    private val installProgressByAppId = mutableMapOf<String, Float>()

    private val _uiState = MutableStateFlow(
        AiHubUiState(
            watchAiApps = buildWatchAiCatalog(installedSlots = emptyList()),
            speechAvailable = phoneAiDetector.isSpeechRecognitionAvailable(),
            hasStoredBridgeToken = !repository.readBridgeApiToken().isNullOrBlank(),
        ),
    )
    val uiState: StateFlow<AiHubUiState> = _uiState.asStateFlow()

    private var watchStreamJob: Job? = null
    private var sseJob: Job? = null
    private var simulatorJob: Job? = null
    private var turnCounter: Int = 0
    private var simPermCounter: Int = 0
    private var simResultCounter: Int = 0
    private var lastForwardedPermId: String? = null

    init {
        observeSettings()
        observeWatchConnection()
        observeIncomingWatchEvents()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            repository.settings.collect { settings ->
                _uiState.update { cur ->
                    cur.copy(
                        watchAiApps = buildWatchAiCatalog(installedWatchSlots),
                        bridgeUrlInput = if (cur.bridgeState == BridgeConnectionState.DISCONNECTED) {
                            settings.bridgeBaseUrl
                        } else {
                            cur.bridgeUrlInput
                        },
                        autoPushToWatch = settings.bridgeAutoPushToWatch,
                        hasStoredBridgeToken = !repository.readBridgeApiToken().isNullOrBlank(),
                    )
                }
            }
        }
    }

    private fun observeWatchConnection() {
        viewModelScope.launch {
            watchLinkManager.connectionState.collect { linkState ->
                val connected = linkState as? ConnectionState.Connected
                installedWatchSlots = connected?.loader?.apps.orEmpty()
                _uiState.update { cur ->
                    cur.copy(
                        watchConnected = connected != null,
                        watchDisplayName = connected?.watch?.displayName ?: "No Watch Linked",
                        isWatchDemoMode = connected?.isDemoMode == true,
                        watchAiApps = buildWatchAiCatalog(installedWatchSlots),
                    )
                }
            }
        }
        viewModelScope.launch {
            watchLinkManager.lastPushedWristFrames.collect { frames ->
                _uiState.update { it.copy(lastWristFramesCount = frames.size) }
            }
        }
    }

    private fun observeIncomingWatchEvents() {
        viewModelScope.launch {
            watchLinkManager.incomingWatchEvents.collect { raw ->
                val action = CadrinBridgeCodec.decodeWatchAction(raw) ?: return@collect
                handleWatchBridgeAction(action)
            }
        }
    }

    fun selectSection(section: AiHubSection) {
        _uiState.update { it.copy(selectedSection = section, statusBanner = null) }
    }

    fun selectWatchAiApp(appId: String) {
        _uiState.update { cur ->
            cur.copy(
                selectedWatchAiId = appId,
                apiKeyInput = "",
                apiKeyExpanded = false,
                statusBanner = null,
            )
        }
    }

    fun installWatchAiApp(appId: String) {
        val target = _uiState.value.watchAiApps.firstOrNull { it.curatedApp.id == appId } ?: return
        if (installProgressByAppId.containsKey(appId)) return
        if (!_uiState.value.watchConnected) {
            _uiState.update {
                it.copy(statusBanner = "Link your CMF Watch in Control Room first to install ${target.curatedApp.name}")
            }
            return
        }

        installProgressByAppId[appId] = 0.02f
        _uiState.update {
            it.copy(
                watchAiApps = buildWatchAiCatalog(installedWatchSlots),
                statusBanner = "Flashing ${target.curatedApp.name} (${target.curatedApp.sizeLabel}) to watch...",
            )
        }

        viewModelScope.launch {
            val result = watchLinkManager.installCuratedApp(target.curatedApp) { pct ->
                installProgressByAppId[appId] = pct.coerceIn(0.02f, 0.99f)
                _uiState.update { cur ->
                    cur.copy(watchAiApps = buildWatchAiCatalog(installedWatchSlots))
                }
            }
            installProgressByAppId.remove(appId)
            val latestSlots = (watchLinkManager.connectionState.value as? ConnectionState.Connected)
                ?.loader?.apps
                ?: installedWatchSlots
            installedWatchSlots = latestSlots

            _uiState.update { cur ->
                cur.copy(
                    watchAiApps = buildWatchAiCatalog(installedWatchSlots),
                    statusBanner = when (result) {
                        is InstallAppResult.Installed ->
                            "${target.curatedApp.name} installed on slot ${result.slot} · Ready on your wrist"
                        is InstallAppResult.Failed ->
                            "${target.curatedApp.name} install failed: ${result.reason}"
                    },
                )
            }
        }
    }

    fun toggleApiKeyEditor() {
        _uiState.update { cur ->
            cur.copy(
                apiKeyExpanded = !cur.apiKeyExpanded,
                apiKeyInput = if (cur.apiKeyExpanded) "" else cur.apiKeyInput,
            )
        }
    }

    fun onApiKeyInputChanged(value: String) {
        _uiState.update { it.copy(apiKeyInput = value) }
    }

    fun saveSelectedApiKey() {
        val selected = _uiState.value.selectedWatchAi ?: return
        if (!selected.supportsCloudKey) return
        val key = _uiState.value.apiKeyInput.trim()
        if (key.isEmpty()) return
        repository.saveProviderApiKey(selected.providerId, key)
        _uiState.update { cur ->
            cur.copy(
                apiKeyInput = "",
                apiKeyExpanded = false,
                watchAiApps = buildWatchAiCatalog(installedWatchSlots),
                statusBanner = "${selected.curatedApp.name} API key sealed in Android Keystore",
            )
        }
    }

    fun clearSelectedApiKey() {
        val selected = _uiState.value.selectedWatchAi ?: return
        if (!selected.supportsCloudKey) return
        repository.clearProviderApiKey(selected.providerId)
        _uiState.update { cur ->
            cur.copy(
                apiKeyInput = "",
                apiKeyExpanded = false,
                watchAiApps = buildWatchAiCatalog(installedWatchSlots),
                statusBanner = "${selected.curatedApp.name} API key cleared from Keystore",
            )
        }
    }

    fun buildSpeechIntent(): Intent {
        val label = if (_uiState.value.selectedSection == AiHubSection.LAPTOP_BRIDGE) {
            "OpenCode"
        } else {
            _uiState.value.selectedWatchAi?.curatedApp?.name ?: "Watch AI"
        }
        return phoneAiDetector.buildSpeechIntent("Ask $label for your wrist")
    }

    fun onWatchPromptChanged(text: String) {
        _uiState.update { it.copy(watchPromptDraft = text) }
    }

    fun submitWatchAiPrompt(
        rawPrompt: String,
        streamIntervalMs: Long = 16L,
        overrideProviderId: String? = null,
    ) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return

        val target = overrideProviderId?.let { id ->
            _uiState.value.watchAiApps.firstOrNull { it.providerId.equals(id, ignoreCase = true) }
        } ?: _uiState.value.selectedWatchAi ?: return

        if (target.providerId == "opencode") {
            val state = _uiState.value
            _uiState.update {
                it.copy(
                    selectedSection = AiHubSection.LAPTOP_BRIDGE,
                    selectedWatchAiId = target.curatedApp.id,
                    watchPromptDraft = "",
                )
            }
            if (state.bridgeState == BridgeConnectionState.CONNECTED ||
                state.bridgeState == BridgeConnectionState.SIMULATOR
            ) {
                submitBridgePrompt(prompt)
            } else {
                _uiState.update {
                    it.copy(
                        bridgePromptDraft = prompt,
                        statusBanner = "Connect OpenCode Bridge or start Bridge Simulator to run this prompt",
                    )
                }
            }
            return
        }

        watchStreamJob?.cancel()
        val turnId = "turn_${++turnCounter}"
        val apiKey = repository.readProviderApiKey(target.providerId)

        _uiState.update {
            it.copy(
                selectedWatchAiId = target.curatedApp.id,
                watchPromptDraft = "",
                statusBanner = null,
                activeWatchTurn = WristAiTurn(
                    id = turnId,
                    prompt = prompt,
                    fullReply = "",
                    visibleReply = "",
                    providerLabel = target.curatedApp.name,
                    state = AiTurnState.THINKING,
                    frameCount = 0,
                    maxFrameBytes = 0,
                ),
            )
        }

        watchStreamJob = viewModelScope.launch {
            if (_uiState.value.watchConnected) {
                watchLinkManager.sendWatchAppFrames(
                    listOf(
                        CadrinBridgeCodec.encodeStatus(
                            BridgeAgentStatus.RUNNING,
                            "${target.curatedApp.name} thinking...",
                        ),
                    ),
                )
            }

            val replyText = if (!apiKey.isNullOrBlank()) {
                val cloud = watchAiApiClient.ask(target.providerId, apiKey, prompt)
                cloud.getOrElse { err ->
                    "Cloud request failed (${CadrinBridgeCodec.truncateText(err.message ?: "network error", 64)}). Check your ${target.curatedApp.name} key or connection."
                }
            } else {
                delay(480L)
                buildConciseWristReply(prompt = prompt, appName = target.curatedApp.name)
            }

            val encodedFrames = CadrinBridgeCodec.encodeResultChunks(replyText)
            val maxFrameBytes = encodedFrames.maxOfOrNull { it.size } ?: 0

            val pushResult = if (_uiState.value.watchConnected) {
                watchLinkManager.sendWatchAppFramesResult(encodedFrames)
            } else {
                WristPushResult.NotConnected
            }
            val autoPushed = pushResult is WristPushResult.Delivered

            _uiState.update { cur ->
                cur.copy(
                    activeWatchTurn = cur.activeWatchTurn?.copy(
                        fullReply = replyText,
                        state = AiTurnState.STREAMING,
                        frameCount = encodedFrames.size,
                        maxFrameBytes = maxFrameBytes,
                        pushedToWatch = autoPushed,
                    ),
                )
            }

            // Stream word-by-word on phone in parallel with watch 60 ms StreamingText
            val words = replyText.split(" ")
            val builder = StringBuilder()
            for ((index, word) in words.withIndex()) {
                if (index > 0) builder.append(' ')
                builder.append(word)
                val snapshot = builder.toString()
                _uiState.update { cur ->
                    cur.copy(activeWatchTurn = cur.activeWatchTurn?.copy(visibleReply = snapshot))
                }
                delay((streamIntervalMs * 2L).coerceAtLeast(12L))
            }

            _uiState.update { cur ->
                cur.copy(
                    activeWatchTurn = cur.activeWatchTurn?.copy(
                        visibleReply = replyText,
                        state = AiTurnState.DONE,
                        pushedToWatch = autoPushed,
                    ),
                    statusBanner = when (pushResult) {
                        is WristPushResult.Delivered ->
                            "Streamed ${pushResult.frameCount} frames to ${target.curatedApp.name} on ${cur.watchDisplayName}"
                        WristPushResult.NoActiveWatchApp ->
                            "Watch linked — open ${target.curatedApp.name} on your wrist to receive replies"
                        else -> cur.statusBanner
                    },
                )
            }
        }
    }

    fun pushActiveWatchReplyToWatch() {
        val turn = _uiState.value.activeWatchTurn ?: return
        if (turn.fullReply.isBlank()) return
        val appName = turn.providerLabel
        viewModelScope.launch {
            val frames = CadrinBridgeCodec.encodeResultChunks(turn.fullReply)
            val result = watchLinkManager.sendWatchAppFramesResult(frames)
            val ok = result is WristPushResult.Delivered
            _uiState.update { cur ->
                cur.copy(
                    activeWatchTurn = cur.activeWatchTurn?.copy(
                        pushedToWatch = ok,
                        frameCount = frames.size,
                        maxFrameBytes = frames.maxOfOrNull { it.size } ?: 0,
                    ),
                    statusBanner = when (result) {
                        is WristPushResult.Delivered ->
                            "Pushed ${result.frameCount} ABI 1.2 frames to $appName on ${cur.watchDisplayName}"
                        WristPushResult.NoActiveWatchApp ->
                            "Watch linked (${cur.watchDisplayName}) — open $appName on your wrist first"
                        WristPushResult.NotConnected ->
                            "Link your watch in Control Room to push replies to the wrist"
                        is WristPushResult.Failed ->
                            "Watch push failed: ${result.reason}"
                    },
                )
            }
        }
    }

    // --- Part B: Cadrin Laptop Bridge (OpenCode) ---

    fun onBridgeUrlChanged(url: String) {
        _uiState.update { it.copy(bridgeUrlInput = url, bridgeError = null) }
    }

    fun onBridgeTokenChanged(token: String) {
        _uiState.update { it.copy(bridgeTokenInput = token, bridgeError = null) }
    }

    fun clearStoredBridgeToken() {
        repository.clearBridgeApiToken()
        _uiState.update {
            it.copy(
                bridgeTokenInput = "",
                hasStoredBridgeToken = false,
                statusBanner = "Bridge token cleared from Keystore",
            )
        }
    }

    fun toggleAutoPushToWatch() {
        val next = !_uiState.value.autoPushToWatch
        viewModelScope.launch {
            repository.setBridgeAutoPushToWatch(next)
        }
    }

    fun onBridgePromptChanged(text: String) {
        _uiState.update { it.copy(bridgePromptDraft = text) }
    }

    fun connectLiveBridge() {
        sseJob?.cancel()
        simulatorJob?.cancel()

        val normalizedUrl = CadrinBridgeParser.normalizeBaseUrl(_uiState.value.bridgeUrlInput)
        val newToken = _uiState.value.bridgeTokenInput.trim()
        if (newToken.isNotEmpty()) {
            repository.saveBridgeApiToken(newToken)
        }
        val activeToken = repository.readBridgeApiToken()

        viewModelScope.launch {
            repository.saveBridgeBaseUrl(normalizedUrl)
            _uiState.update {
                it.copy(
                    bridgeUrlInput = normalizedUrl,
                    bridgeTokenInput = "",
                    hasStoredBridgeToken = !activeToken.isNullOrBlank(),
                    bridgeState = BridgeConnectionState.CONNECTING,
                    bridgeError = null,
                    statusBanner = null,
                )
            }

            val healthResult = bridgeClient.fetchHealth(normalizedUrl)
            if (healthResult.isFailure) {
                _uiState.update {
                    it.copy(
                        bridgeState = BridgeConnectionState.ERROR,
                        bridgeError = healthResult.exceptionOrNull()?.message ?: "Bridge unreachable",
                    )
                }
                return@launch
            }

            val snapResult = bridgeClient.fetchSnapshot(normalizedUrl, activeToken)
            snapResult.onSuccess { snap ->
                applyBridgeSnapshot(snap)
                _uiState.update {
                    it.copy(
                        bridgeState = BridgeConnectionState.CONNECTED,
                        bridgeError = null,
                        statusBanner = "Connected to Cadrin Bridge · SSE live",
                    )
                }
                startSseStream(normalizedUrl, activeToken)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        bridgeState = BridgeConnectionState.ERROR,
                        bridgeError = err.message ?: "Failed to fetch bridge state",
                    )
                }
            }
        }
    }

    fun startBridgeSimulator() {
        sseJob?.cancel()
        simulatorJob?.cancel()

        val simPermId = "perm_sim_${++simPermCounter}"
        val initialSnapshot = BridgeSnapshot(
            bridgeOk = true,
            agentOk = true,
            agentStatus = BridgeAgentStatus.RUNNING,
            statusMessage = "Awaiting wrist approval · bash",
            activeSessionId = "ses_cadrin_sim",
            sseConnected = true,
            watchTransport = "cadrin-ble",
            pendingPermissions = listOf(
                AgentApprovalItem(
                    permissionId = simPermId,
                    sessionId = "ses_cadrin_sim",
                    tool = "bash",
                    summary = "Run ./gradlew :core:protocol:test :feature:ai:testDebugUnitTest?",
                    createdAtSec = System.currentTimeMillis() / 1000.0,
                ),
            ),
            latestResult = AgentResultItem(
                resultId = "r_sim_0",
                prompt = "Inspect wrist ABI 1.2 packet size",
                text = "All status, approval, and result frames stay strictly under 128 bytes with binary-search UTF-8 fitting.",
                sessionId = "ses_cadrin_sim",
                status = "done",
                createdAtSec = System.currentTimeMillis() / 1000.0,
            ),
        )

        _uiState.update {
            it.copy(
                bridgeState = BridgeConnectionState.SIMULATOR,
                bridgeError = null,
                bridgeSnapshot = initialSnapshot,
                statusBanner = "Bridge Simulator active · Tap Approve Once to test live stream",
            )
        }

        viewModelScope.launch {
            forwardPendingPermissionIfNeeded(initialSnapshot)
        }
    }

    fun disconnectBridge() {
        sseJob?.cancel()
        sseJob = null
        simulatorJob?.cancel()
        simulatorJob = null
        lastForwardedPermId = null
        _uiState.update {
            it.copy(
                bridgeState = BridgeConnectionState.DISCONNECTED,
                bridgeError = null,
                bridgeSnapshot = BridgeSnapshot(),
                statusBanner = "Disconnected from desktop bridge",
            )
        }
    }

    fun submitBridgePrompt(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return
        _uiState.update { it.copy(bridgePromptDraft = "", bridgeError = null) }

        val state = _uiState.value
        if (state.bridgeState == BridgeConnectionState.SIMULATOR) {
            runSimulatedPrompt(prompt)
            return
        }
        if (state.bridgeState != BridgeConnectionState.CONNECTED) {
            _uiState.update { it.copy(bridgeError = "Connect to Cadrin Bridge or start Bridge Simulator first") }
            return
        }

        viewModelScope.launch {
            val token = repository.readBridgeApiToken()
            bridgeClient.submitPrompt(
                rawBaseUrl = state.bridgeUrlInput,
                bearerToken = token,
                prompt = prompt,
                sessionId = state.bridgeSnapshot.activeSessionId,
            ).onSuccess { sid ->
                _uiState.update { cur ->
                    cur.copy(
                        bridgeSnapshot = cur.bridgeSnapshot.copy(
                            activeSessionId = sid,
                            agentStatus = BridgeAgentStatus.RUNNING,
                            statusMessage = "Prompt queued",
                        ),
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(bridgeError = err.message ?: "Prompt failed") }
            }
        }
    }

    fun respondToPermission(permissionId: String, approve: Boolean) {
        val state = _uiState.value
        _uiState.update { cur ->
            cur.copy(
                bridgeSnapshot = cur.bridgeSnapshot.copy(
                    pendingPermissions = cur.bridgeSnapshot.pendingPermissions.map {
                        if (it.permissionId == permissionId) it.copy(busy = true) else it
                    },
                ),
            )
        }

        if (state.bridgeState == BridgeConnectionState.SIMULATOR) {
            handleSimulatedPermissionDecision(permissionId, approve)
            return
        }

        viewModelScope.launch {
            val token = repository.readBridgeApiToken()
            bridgeClient.respondPermission(
                rawBaseUrl = state.bridgeUrlInput,
                bearerToken = token,
                permissionId = permissionId,
                approve = approve,
            ).onSuccess {
                _uiState.update { cur ->
                    val remaining = cur.bridgeSnapshot.pendingPermissions.filterNot { it.permissionId == permissionId }
                    cur.copy(
                        bridgeSnapshot = cur.bridgeSnapshot.copy(pendingPermissions = remaining),
                        statusBanner = if (approve) "Approved once (remember=false)" else "Permission rejected",
                    )
                }
                if (state.autoPushToWatch && state.watchConnected) {
                    watchLinkManager.sendWatchAppFrames(listOf(CadrinBridgeCodec.encodeClear(permissionId)))
                }
            }.onFailure { err ->
                _uiState.update { cur ->
                    cur.copy(
                        bridgeError = err.message ?: "Permission decision failed",
                        bridgeSnapshot = cur.bridgeSnapshot.copy(
                            pendingPermissions = cur.bridgeSnapshot.pendingPermissions.map {
                                if (it.permissionId == permissionId) it.copy(busy = false) else it
                            },
                        ),
                    )
                }
            }
        }
    }

    fun abortActiveSession() {
        val state = _uiState.value
        if (state.bridgeState == BridgeConnectionState.SIMULATOR) {
            simulatorJob?.cancel()
            _uiState.update { cur ->
                cur.copy(
                    bridgeSnapshot = cur.bridgeSnapshot.copy(
                        agentStatus = BridgeAgentStatus.IDLE,
                        statusMessage = "Aborted by user",
                        streamingResult = null,
                    ),
                    statusBanner = "Simulated agent run aborted",
                )
            }
            viewModelScope.launch {
                if (state.autoPushToWatch && state.watchConnected) {
                    watchLinkManager.sendWatchAppFrames(
                        listOf(CadrinBridgeCodec.encodeStatus(BridgeAgentStatus.IDLE, "Aborted")),
                    )
                }
            }
            return
        }

        viewModelScope.launch {
            val token = repository.readBridgeApiToken()
            bridgeClient.abortSession(
                rawBaseUrl = state.bridgeUrlInput,
                bearerToken = token,
                sessionId = state.bridgeSnapshot.activeSessionId,
            ).onSuccess {
                _uiState.update { cur ->
                    cur.copy(
                        bridgeSnapshot = cur.bridgeSnapshot.copy(
                            agentStatus = BridgeAgentStatus.IDLE,
                            statusMessage = "Aborted",
                        ),
                        statusBanner = "Sent emergency abort to OpenCode",
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(bridgeError = err.message ?: "Abort failed") }
            }
        }
    }

    fun pushLatestBridgeResultToWatch() {
        val snap = _uiState.value.bridgeSnapshot
        val text = snap.streamingResult?.text?.takeIf { it.isNotBlank() }
            ?: snap.latestResult?.text?.takeIf { it.isNotBlank() }
            ?: return
        viewModelScope.launch {
            val frames = CadrinBridgeCodec.encodeResultChunks(text)
            val result = watchLinkManager.sendWatchAppFramesResult(frames)
            _uiState.update { cur ->
                cur.copy(
                    statusBanner = when (result) {
                        is WristPushResult.Delivered ->
                            "Streamed ${result.frameCount} ABI 1.2 frames to ${cur.watchDisplayName}"
                        WristPushResult.NoActiveWatchApp ->
                            "Watch linked (${cur.watchDisplayName}) — open OpenCode on your wrist to receive frames"
                        WristPushResult.NotConnected ->
                            "Link a watch in Control Room to push bridge output"
                        is WristPushResult.Failed ->
                            "Watch push failed: ${result.reason}"
                    },
                )
            }
        }
    }

    private fun startSseStream(baseUrl: String, token: String?) {
        sseJob?.cancel()
        sseJob = viewModelScope.launch {
            bridgeClient.streamEvents(baseUrl, token).collect { event ->
                when (event) {
                    is BridgeSseEvent.Snapshot -> applyBridgeSnapshot(event.snapshot)
                    is BridgeSseEvent.Status -> {
                        _uiState.update { cur ->
                            cur.copy(
                                bridgeSnapshot = cur.bridgeSnapshot.copy(
                                    agentStatus = event.status,
                                    statusMessage = event.message,
                                    activeSessionId = event.sessionId ?: cur.bridgeSnapshot.activeSessionId,
                                ),
                            )
                        }
                        if (_uiState.value.autoPushToWatch && _uiState.value.watchConnected) {
                            watchLinkManager.sendWatchAppFrames(
                                listOf(CadrinBridgeCodec.encodeStatus(event.status, event.message)),
                            )
                        }
                    }
                    is BridgeSseEvent.Permissions -> {
                        val updatedSnap = _uiState.value.bridgeSnapshot.copy(pendingPermissions = event.pending)
                        _uiState.update { it.copy(bridgeSnapshot = updatedSnap) }
                        forwardPendingPermissionIfNeeded(updatedSnap)
                    }
                    is BridgeSseEvent.ResultStart -> {
                        _uiState.update { cur ->
                            cur.copy(bridgeSnapshot = cur.bridgeSnapshot.copy(streamingResult = event.item))
                        }
                    }
                    is BridgeSseEvent.ResultDelta -> {
                        _uiState.update { cur ->
                            val existing = cur.bridgeSnapshot.streamingResult
                            val next = existing?.copy(text = event.fullText) ?: AgentResultItem(
                                resultId = event.resultId,
                                prompt = "",
                                text = event.fullText,
                                sessionId = cur.bridgeSnapshot.activeSessionId,
                                status = "streaming",
                            )
                            cur.copy(bridgeSnapshot = cur.bridgeSnapshot.copy(streamingResult = next))
                        }
                    }
                    is BridgeSseEvent.ResultDone -> {
                        _uiState.update { cur ->
                            val history = (listOf(event.item) + cur.bridgeSnapshot.history).take(12)
                            cur.copy(
                                bridgeSnapshot = cur.bridgeSnapshot.copy(
                                    streamingResult = null,
                                    latestResult = event.item,
                                    history = history,
                                ),
                            )
                        }
                        if (_uiState.value.autoPushToWatch && _uiState.value.watchConnected) {
                            val frames = CadrinBridgeCodec.encodeResultChunks(event.item.text)
                            watchLinkManager.sendWatchAppFrames(frames)
                        }
                    }
                    is BridgeSseEvent.SseUpstream -> {
                        _uiState.update { cur ->
                            cur.copy(bridgeSnapshot = cur.bridgeSnapshot.copy(sseConnected = event.connected))
                        }
                    }
                }
            }
        }
    }

    private suspend fun applyBridgeSnapshot(snapshot: BridgeSnapshot) {
        _uiState.update { it.copy(bridgeSnapshot = snapshot) }
        forwardPendingPermissionIfNeeded(snapshot)
    }

    private suspend fun forwardPendingPermissionIfNeeded(snapshot: BridgeSnapshot) {
        val state = _uiState.value
        if (!state.autoPushToWatch || !state.watchConnected) return
        val firstPerm = snapshot.pendingPermissions.firstOrNull()
        if (firstPerm != null && firstPerm.permissionId != lastForwardedPermId) {
            lastForwardedPermId = firstPerm.permissionId
            watchLinkManager.sendWatchAppFrames(
                listOf(
                    CadrinBridgeCodec.encodePerm(
                        permissionId = firstPerm.permissionId,
                        tool = firstPerm.tool,
                        summary = firstPerm.summary,
                    ),
                ),
            )
        } else if (firstPerm == null && lastForwardedPermId != null) {
            val clearedId = lastForwardedPermId ?: ""
            lastForwardedPermId = null
            watchLinkManager.sendWatchAppFrames(listOf(CadrinBridgeCodec.encodeClear(clearedId)))
        }
    }

    private fun handleWatchBridgeAction(action: CadrinBridgeCodec.WatchBridgeAction) {
        // Dedicated watch AI app events work directly without requiring Laptop Bridge
        when (action) {
            is CadrinBridgeCodec.WatchBridgeAction.AiPrompt -> {
                submitWatchAiPrompt(
                    rawPrompt = action.prompt,
                    overrideProviderId = action.provider,
                )
                return
            }
            is CadrinBridgeCodec.WatchBridgeAction.AiVoice -> {
                val app = _uiState.value.watchAiApps.firstOrNull {
                    it.providerId.equals(action.provider, ignoreCase = true)
                }
                if (app != null) {
                    _uiState.update {
                        it.copy(
                            selectedSection = AiHubSection.WATCH_AI,
                            selectedWatchAiId = app.curatedApp.id,
                            statusBanner = "Watch requested Voice Ask on ${app.curatedApp.name} — tap the mic below",
                        )
                    }
                }
                return
            }
            is CadrinBridgeCodec.WatchBridgeAction.AiReady -> {
                val app = _uiState.value.watchAiApps.firstOrNull {
                    it.providerId.equals(action.provider, ignoreCase = true)
                }
                if (app != null) {
                    _uiState.update { it.copy(selectedWatchAiId = app.curatedApp.id) }
                    viewModelScope.launch {
                        if (_uiState.value.watchConnected) {
                            val keyReady = !repository.readProviderApiKey(app.providerId).isNullOrBlank()
                            val msg = if (keyReady) "API Live" else "Cadrin Ready"
                            watchLinkManager.sendWatchAppFrames(
                                listOf(CadrinBridgeCodec.encodeStatus(BridgeAgentStatus.IDLE, msg)),
                            )
                        }
                    }
                }
                return
            }
            else -> Unit
        }

        val state = _uiState.value
        val bridgeActive = state.bridgeState == BridgeConnectionState.CONNECTED ||
            state.bridgeState == BridgeConnectionState.SIMULATOR
        if (!bridgeActive) return

        when (action) {
            is CadrinBridgeCodec.WatchBridgeAction.PermissionResponse -> {
                respondToPermission(action.permissionId, action.approve)
            }
            CadrinBridgeCodec.WatchBridgeAction.Abort -> abortActiveSession()
            CadrinBridgeCodec.WatchBridgeAction.Ping -> {
                viewModelScope.launch {
                    val snap = _uiState.value.bridgeSnapshot
                    val frames = buildList {
                        add(CadrinBridgeCodec.encodeStatus(snap.agentStatus, snap.statusMessage))
                        snap.pendingPermissions.firstOrNull()?.let { perm ->
                            add(CadrinBridgeCodec.encodePerm(perm.permissionId, perm.tool, perm.summary))
                        }
                    }
                    watchLinkManager.sendWatchAppFrames(frames)
                }
            }
            else -> Unit
        }
    }

    private fun handleSimulatedPermissionDecision(permissionId: String, approve: Boolean) {
        simulatorJob?.cancel()
        val remaining = _uiState.value.bridgeSnapshot.pendingPermissions.filterNot { it.permissionId == permissionId }
        if (!approve) {
            _uiState.update { cur ->
                cur.copy(
                    bridgeSnapshot = cur.bridgeSnapshot.copy(
                        agentStatus = BridgeAgentStatus.IDLE,
                        statusMessage = "Tool call rejected",
                        pendingPermissions = remaining,
                    ),
                    statusBanner = "Rejected tool request · cleared on watch",
                )
            }
            viewModelScope.launch {
                if (_uiState.value.autoPushToWatch && _uiState.value.watchConnected) {
                    watchLinkManager.sendWatchAppFrames(
                        listOf(
                            CadrinBridgeCodec.encodeClear(permissionId),
                            CadrinBridgeCodec.encodeStatus(BridgeAgentStatus.IDLE, "Rejected"),
                        ),
                    )
                }
            }
            return
        }

        val resultId = "r_sim_${++simResultCounter}"
        val chunks = listOf(
            "Approved once (remember=false). ",
            "Running :core:protocol:test and :feature:ai:testDebugUnitTest... ",
            "All tests passed in 0.41s. ",
            "Zero warnings. Ready for wrist push.",
        )

        _uiState.update { cur ->
            cur.copy(
                bridgeSnapshot = cur.bridgeSnapshot.copy(
                    agentStatus = BridgeAgentStatus.RUNNING,
                    statusMessage = "Executing approved command...",
                    pendingPermissions = remaining,
                    streamingResult = AgentResultItem(
                        resultId = resultId,
                        prompt = "Approved bash command",
                        text = "",
                        sessionId = "ses_cadrin_sim",
                        status = "streaming",
                    ),
                ),
                statusBanner = "Approved once (remember=false)",
            )
        }

        simulatorJob = viewModelScope.launch {
            if (_uiState.value.autoPushToWatch && _uiState.value.watchConnected) {
                watchLinkManager.sendWatchAppFrames(
                    listOf(
                        CadrinBridgeCodec.encodeClear(permissionId),
                        CadrinBridgeCodec.encodeStatus(BridgeAgentStatus.RUNNING, "Running tests..."),
                    ),
                )
            }
            val acc = StringBuilder()
            for (part in chunks) {
                delay(280L)
                acc.append(part)
                val currentText = acc.toString()
                _uiState.update { cur ->
                    cur.copy(
                        bridgeSnapshot = cur.bridgeSnapshot.copy(
                            streamingResult = cur.bridgeSnapshot.streamingResult?.copy(text = currentText),
                        ),
                    )
                }
            }
            val finalItem = AgentResultItem(
                resultId = resultId,
                prompt = "Approved bash command",
                text = acc.toString().trim(),
                sessionId = "ses_cadrin_sim",
                status = "done",
                createdAtSec = System.currentTimeMillis() / 1000.0,
            )
            _uiState.update { cur ->
                cur.copy(
                    bridgeSnapshot = cur.bridgeSnapshot.copy(
                        agentStatus = BridgeAgentStatus.DONE,
                        statusMessage = "Tests passed",
                        streamingResult = null,
                        latestResult = finalItem,
                        history = (listOf(finalItem) + cur.bridgeSnapshot.history).take(12),
                    ),
                )
            }
            if (_uiState.value.autoPushToWatch && _uiState.value.watchConnected) {
                val resFrames = CadrinBridgeCodec.encodeResultChunks(finalItem.text)
                watchLinkManager.sendWatchAppFrames(
                    listOf(CadrinBridgeCodec.encodeStatus(BridgeAgentStatus.DONE, "Tests passed")) + resFrames,
                )
            }
        }
    }

    private fun runSimulatedPrompt(prompt: String) {
        simulatorJob?.cancel()
        val permId = "perm_sim_${++simPermCounter}"
        _uiState.update { cur ->
            cur.copy(
                bridgeSnapshot = cur.bridgeSnapshot.copy(
                    agentStatus = BridgeAgentStatus.RUNNING,
                    statusMessage = "Planning: ${CadrinBridgeCodec.truncateText(prompt, 36)}",
                ),
            )
        }
        simulatorJob = viewModelScope.launch {
            delay(450L)
            val newPerm = AgentApprovalItem(
                permissionId = permId,
                sessionId = "ses_cadrin_sim",
                tool = "edit",
                summary = "Apply changes for \"${CadrinBridgeCodec.truncateText(prompt, 56)}\"?",
                createdAtSec = System.currentTimeMillis() / 1000.0,
            )
            val nextSnap = _uiState.value.bridgeSnapshot.copy(
                statusMessage = "Awaiting wrist approval · edit",
                pendingPermissions = listOf(newPerm) + _uiState.value.bridgeSnapshot.pendingPermissions,
            )
            _uiState.update { it.copy(bridgeSnapshot = nextSnap) }
            forwardPendingPermissionIfNeeded(nextSnap)
        }
    }

    private fun buildWatchAiCatalog(installedSlots: List<InstalledAppSlot>): List<BuiltWatchAiApp> {
        val specs = listOf(
            WatchAiSpec(
                catalogId = "opencode-agent",
                providerId = "opencode",
                modelTag = "LOCAL BRIDGE · ABI 1.2",
                keyPlaceholder = "",
                accentColorArgb = 0xFFFFFFFFL,
                quickPrompts = listOf("Run tests", "Git status", "Build release", "Summarize diff"),
                supportsCloudKey = false,
            ),
            WatchAiSpec(
                catalogId = "gemini-watch",
                providerId = "gemini",
                modelTag = "GEMINI 2.5 FLASH",
                keyPlaceholder = "Paste Gemini API key (AIza...)",
                accentColorArgb = 0xFF4285F4L,
                quickPrompts = listOf("Summarize today", "Quick idea", "Weather brief", "Draft reply"),
                supportsCloudKey = true,
            ),
            WatchAiSpec(
                catalogId = "chatgpt-watch",
                providerId = "chatgpt",
                modelTag = "GPT-4O MINI",
                keyPlaceholder = "Paste OpenAI API key (sk-...)",
                accentColorArgb = 0xFF10A37FL,
                quickPrompts = listOf("Brainstorm 3", "Explain simply", "Quick reply", "Focus tip"),
                supportsCloudKey = true,
            ),
            WatchAiSpec(
                catalogId = "claude-watch",
                providerId = "claude",
                modelTag = "CLAUDE 3.5 HAIKU",
                keyPlaceholder = "Paste Anthropic key (sk-ant-...)",
                accentColorArgb = 0xFFD97757L,
                quickPrompts = listOf("Plan next hour", "Sharp critique", "Calm reset", "Draft note"),
                supportsCloudKey = true,
            ),
        )

        return specs.mapNotNull { spec ->
            val app = CuratedStoreCatalog.apps.firstOrNull { it.id == spec.catalogId } ?: return@mapNotNull null
            val matchedSlot = installedSlots.firstOrNull { app.matchesPackage(it.packageName) }
            BuiltWatchAiApp(
                curatedApp = app,
                providerId = spec.providerId,
                modelTag = spec.modelTag,
                keyPlaceholder = spec.keyPlaceholder,
                accentColorArgb = spec.accentColorArgb,
                quickPrompts = spec.quickPrompts,
                installed = matchedSlot != null,
                installedVersion = matchedSlot?.versionCode,
                installProgress = installProgressByAppId[app.id],
                hasApiKey = spec.supportsCloudKey && !repository.readProviderApiKey(spec.providerId).isNullOrBlank(),
                supportsCloudKey = spec.supportsCloudKey,
            )
        }
    }

    private fun buildConciseWristReply(
        prompt: String,
        appName: String,
    ): String {
        val lower = prompt.lowercase()
        val body = when {
            lower.contains("timer") || lower.contains("alarm") || lower.contains("focus") ->
                "Lock in a 25-minute single-task sprint: silence pings, ship one clear deliverable, then take a 5-minute walk."
            lower.contains("weather") || lower.contains("rain") ->
                "Open SkyCast on your wrist for live Open-Meteo telemetry, hourly rain risk, and local temperature."
            lower.contains("summary") || lower.contains("today") || lower.contains("plan") ->
                "Pick your top 2 priorities for the next hour, clear quick messages in one batch, and protect a 45-minute deep block."
            lower.contains("reply") || lower.contains("message") || lower.contains("note") ->
                "Draft reply: \"Got it — wrapping up a quick task now and I'll follow up shortly.\""
            lower.contains("brainstorm") || lower.contains("idea") ->
                "Three angles: cut one step from the flow, automate the repetitive trigger, and keep the wrist screen to 3 lines max."
            lower.contains("calm") || lower.contains("reset") ->
                "Inhale 4 seconds, hold 4, exhale 6. Drop your shoulders and pick just the very next physical step."
            else ->
                "$appName wrist brief for \"${CadrinBridgeCodec.truncateText(prompt, 44)}\": concise plain-text card ready for 466 px OLED."
        }
        return "$body Add a $appName API key in AI Hub for live cloud answers."
    }

    private data class WatchAiSpec(
        val catalogId: String,
        val providerId: String,
        val modelTag: String,
        val keyPlaceholder: String,
        val accentColorArgb: Long,
        val quickPrompts: List<String>,
        val supportsCloudKey: Boolean,
    )
}
