package dev.cadrin.feature.ai

import android.app.Activity
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cadrin.core.design.component.DotMatrixCanvas
import dev.cadrin.core.design.component.DotMatrixPattern
import dev.cadrin.core.design.component.HairlineDivider
import dev.cadrin.core.design.component.InstrumentCard
import dev.cadrin.core.design.component.MetricColumn
import dev.cadrin.core.design.component.TactileActionButton
import dev.cadrin.core.design.component.TactileButtonTone
import dev.cadrin.core.design.component.TelemetryChip
import dev.cadrin.core.design.component.TelemetryStatus
import dev.cadrin.core.design.haptic.LocalCadrinHaptics
import dev.cadrin.core.design.icon.CadrinIcons
import dev.cadrin.core.design.theme.CadrinTheme
import dev.cadrin.core.model.AgentApprovalItem
import dev.cadrin.core.model.AiTurnState
import dev.cadrin.core.model.BridgeAgentStatus
import dev.cadrin.core.model.BridgeConnectionState
import dev.cadrin.core.model.WristAiTurn
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun AiHubScreen(
    viewModel: AiHubViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val motion = CadrinTheme.motion
    val haptics = LocalCadrinHaptics.current

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                haptics?.lockInChord()
                if (state.selectedSection == AiHubSection.WATCH_AI) {
                    viewModel.submitWatchAiPrompt(spoken, motion.streamCharIntervalMs)
                } else {
                    viewModel.submitBridgePrompt(spoken)
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = spacing.md,
            end = spacing.md,
            top = spacing.md,
            bottom = spacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        // Header + Watch Link Status + Section Switcher
        item(key = "ai_header") {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                        Text(
                            text = "AI Hub",
                            style = typography.displaySection,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = if (state.watchConnected) {
                                "Linked · ${state.watchDisplayName}"
                            } else {
                                "No watch linked"
                            },
                            style = typography.labelEngraved,
                            color = colors.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TelemetryChip(
                        text = when {
                            state.bridgeState == BridgeConnectionState.CONNECTED -> "BRIDGE LIVE"
                            state.bridgeState == BridgeConnectionState.SIMULATOR -> "SIM BRIDGE"
                            state.watchConnected -> "WATCH READY"
                            else -> "OFFLINE"
                        },
                        status = when {
                            state.bridgeState == BridgeConnectionState.CONNECTED -> TelemetryStatus.ONLINE
                            state.bridgeState == BridgeConnectionState.SIMULATOR -> TelemetryStatus.ACTIVE
                            state.watchConnected -> TelemetryStatus.ONLINE
                            else -> TelemetryStatus.IDLE
                        },
                    )
                }

                AiSectionSwitcher(
                    selected = state.selectedSection,
                    pendingApprovalsCount = state.bridgeSnapshot.pendingPermissions.size,
                    onSelect = viewModel::selectSection,
                )

                AnimatedVisibility(visible = !state.statusBanner.isNullOrBlank()) {
                    state.statusBanner?.let { banner ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CadrinTheme.shapes.control)
                                .background(colors.recessed)
                                .border(spacing.hairline, colors.borderActive, CadrinTheme.shapes.control)
                                .padding(horizontal = spacing.sm, vertical = spacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            Icon(
                                imageVector = CadrinIcons.Check,
                                contentDescription = null,
                                tint = colors.statusOk,
                                modifier = Modifier.size(spacing.iconSmall),
                            )
                            Text(
                                text = banner,
                                style = typography.bodyCompact,
                                color = colors.inkPrimary,
                            )
                        }
                    }
                }
            }
        }

        // Body switched between Built Watch AI Suite & OpenCode Laptop Bridge
        item(key = "ai_body") {
            AnimatedContent(
                targetState = state.selectedSection,
                transitionSpec = {
                    fadeIn(motion.snapSpring()) togetherWith fadeOut(motion.snapSpring())
                },
                label = "ai_section_content",
            ) { section ->
                when (section) {
                    AiHubSection.WATCH_AI -> WatchAiSuiteSection(
                        state = state,
                        onSelectApp = viewModel::selectWatchAiApp,
                        onInstallApp = viewModel::installWatchAiApp,
                        onOpenBridge = { viewModel.selectSection(AiHubSection.LAPTOP_BRIDGE) },
                        onToggleApiKeyEditor = viewModel::toggleApiKeyEditor,
                        onApiKeyInputChange = viewModel::onApiKeyInputChanged,
                        onSaveApiKey = viewModel::saveSelectedApiKey,
                        onClearApiKey = viewModel::clearSelectedApiKey,
                        onPromptChange = viewModel::onWatchPromptChanged,
                        onSubmitPrompt = { text ->
                            viewModel.submitWatchAiPrompt(text, motion.streamCharIntervalMs)
                        },
                        onStartVoice = {
                            if (state.speechAvailable) {
                                runCatching { speechLauncher.launch(viewModel.buildSpeechIntent()) }
                            }
                        },
                        onPushToWatch = {
                            haptics?.lockInChord()
                            viewModel.pushActiveWatchReplyToWatch()
                        },
                    )

                    AiHubSection.LAPTOP_BRIDGE -> LaptopBridgeSection(
                        state = state,
                        onUrlChange = viewModel::onBridgeUrlChanged,
                        onTokenChange = viewModel::onBridgeTokenChanged,
                        onClearToken = viewModel::clearStoredBridgeToken,
                        onToggleAutoPush = viewModel::toggleAutoPushToWatch,
                        onConnect = viewModel::connectLiveBridge,
                        onStartSimulator = viewModel::startBridgeSimulator,
                        onDisconnect = viewModel::disconnectBridge,
                        onApprove = { id ->
                            haptics?.lockInChord()
                            viewModel.respondToPermission(id, approve = true)
                        },
                        onReject = { id ->
                            haptics?.refusalDoubleTap()
                            viewModel.respondToPermission(id, approve = false)
                        },
                        onPromptChange = viewModel::onBridgePromptChanged,
                        onSubmitPrompt = { viewModel.submitBridgePrompt(state.bridgePromptDraft) },
                        onStartVoice = {
                            if (state.speechAvailable) {
                                runCatching { speechLauncher.launch(viewModel.buildSpeechIntent()) }
                            }
                        },
                        onAbort = {
                            haptics?.refusalDoubleTap()
                            viewModel.abortActiveSession()
                        },
                        onPushLatestToWatch = {
                            haptics?.lockInChord()
                            viewModel.pushLatestBridgeResultToWatch()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AiSectionSwitcher(
    selected: AiHubSection,
    pendingApprovalsCount: Int,
    onSelect: (AiHubSection) -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val motion = CadrinTheme.motion
    val haptics = LocalCadrinHaptics.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.pill)
            .background(colors.panel)
            .border(spacing.hairline, colors.borderHairline, shapes.pill)
            .padding(spacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
    ) {
        AiHubSection.entries.forEach { section ->
            val isSelected = section == selected
            val interactionSource = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = spacing.minTouchTarget)
                    .clip(shapes.pill)
                    .background(if (isSelected) colors.inkPrimary else colors.panel)
                    .clickable(
                        role = Role.Tab,
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            if (!isSelected) {
                                haptics?.detentTick()
                                onSelect(section)
                            }
                        },
                    )
                    .padding(horizontal = spacing.sm, vertical = spacing.xs),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (section == AiHubSection.WATCH_AI) CadrinIcons.AiHub else CadrinIcons.Laptop,
                    contentDescription = null,
                    tint = if (isSelected) colors.canvas else colors.inkSecondary,
                    modifier = Modifier.size(spacing.iconSmall),
                )
                Spacer(Modifier.size(spacing.xs))
                Text(
                    text = section.label,
                    style = typography.labelEngraved,
                    color = if (isSelected) colors.canvas else colors.inkSecondary,
                    maxLines = 1,
                )
                if (section == AiHubSection.LAPTOP_BRIDGE && pendingApprovalsCount > 0) {
                    Spacer(Modifier.size(spacing.xs))
                    Box(
                        modifier = Modifier
                            .size(spacing.xs)
                            .clip(shapes.pill)
                            .background(colors.signalPrimary),
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchAiSuiteSection(
    state: AiHubUiState,
    onSelectApp: (String) -> Unit,
    onInstallApp: (String) -> Unit,
    onOpenBridge: () -> Unit,
    onToggleApiKeyEditor: () -> Unit,
    onApiKeyInputChange: (String) -> Unit,
    onSaveApiKey: () -> Unit,
    onClearApiKey: () -> Unit,
    onPromptChange: (String) -> Unit,
    onSubmitPrompt: (String) -> Unit,
    onStartVoice: () -> Unit,
    onPushToWatch: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val motion = CadrinTheme.motion
    val haptics = LocalCadrinHaptics.current

    val installedCount = state.watchAiApps.count { it.installed }
    val selectedApp = state.selectedWatchAi

    Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        // 01: Built Watch AI Apps — 2x2 Tactile Matrix
        Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "01 · WATCH AI APPS",
                    style = typography.labelEngraved,
                    color = colors.inkSecondary,
                )
                Text(
                    text = "$installedCount/${state.watchAiApps.size} ON WATCH",
                    style = typography.labelEngraved,
                    color = if (installedCount > 0) colors.statusOk else colors.inkTertiary,
                )
            }

            state.watchAiApps.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    rowItems.forEach { app ->
                        WatchAiAppCard(
                            app = app,
                            isSelected = app.curatedApp.id == state.selectedWatchAiId,
                            watchConnected = state.watchConnected,
                            onSelect = {
                                haptics?.detentTick()
                                onSelectApp(app.curatedApp.id)
                            },
                            onInstall = {
                                haptics?.lockInChord()
                                onInstallApp(app.curatedApp.id)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // 02: Active Wrist AI Studio
        if (selectedApp != null) {
            AnimatedContent(
                targetState = selectedApp.curatedApp.id,
                transitionSpec = {
                    fadeIn(motion.snapSpring()) togetherWith fadeOut(motion.snapSpring())
                },
                label = "watch_ai_studio_card",
            ) { activeId ->
                val current = state.watchAiApps.firstOrNull { it.curatedApp.id == activeId } ?: selectedApp
                val accent = Color(current.accentColorArgb)

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = shapes.module,
                    color = colors.panel,
                    border = BorderStroke(spacing.hairline, colors.borderHairline),
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.md),
                        verticalArrangement = Arrangement.spacedBy(spacing.md),
                    ) {
                        // Studio Header
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            AiBrandBadge(
                                providerId = current.providerId,
                                accentColor = accent,
                                size = 42.dp,
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = current.curatedApp.name,
                                    style = typography.titleCard,
                                    color = colors.inkPrimary,
                                )
                                Text(
                                    text = current.modelTag,
                                    style = typography.labelEngraved,
                                    color = colors.inkTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TelemetryChip(
                                text = when {
                                    current.providerId == "opencode" ->
                                        if (state.bridgeState == BridgeConnectionState.CONNECTED) "LIVE SSE" else "BRIDGE"
                                    current.hasApiKey -> "API LIVE"
                                    else -> "WRIST READY"
                                },
                                status = when {
                                    current.providerId == "opencode" && state.bridgeState == BridgeConnectionState.CONNECTED -> TelemetryStatus.ONLINE
                                    current.hasApiKey -> TelemetryStatus.ONLINE
                                    else -> TelemetryStatus.ACTIVE
                                },
                            )
                        }

                        if (current.providerId == "opencode") {
                            Text(
                                text = "Dedicated CMF Watch agent app (${current.curatedApp.sizeLabel}). Stream tool approvals, bash runs, and coding replies over ABI 1.2 BLE frames.",
                                style = typography.bodyCompact,
                                color = colors.inkSecondary,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                TactileActionButton(
                                    label = "Open OpenCode Bridge",
                                    onClick = onOpenBridge,
                                    tone = TactileButtonTone.SIGNAL,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!current.installed || current.needsUpdate) {
                                    TactileActionButton(
                                        label = if (current.needsUpdate) "Update" else "Install",
                                        onClick = { onInstallApp(current.curatedApp.id) },
                                        busy = current.installProgress != null,
                                        tone = TactileButtonTone.MONOCHROME,
                                        modifier = Modifier.weight(0.62f),
                                    )
                                }
                            }
                        } else {
                            // Collapsible Keystore Cloud API Key Row
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shapes.control)
                                    .background(colors.recessed)
                                    .border(
                                        spacing.hairline,
                                        if (current.hasApiKey) colors.statusOk.copy(alpha = 0.45f) else colors.borderHairline,
                                        shapes.control,
                                    )
                                    .padding(horizontal = spacing.sm, vertical = spacing.xs),
                                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 36.dp)
                                        .clickable(role = Role.Button) {
                                            haptics?.detentTick()
                                            onToggleApiKeyEditor()
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(if (current.hasApiKey) colors.statusOk else accent),
                                        )
                                        Text(
                                            text = if (current.hasApiKey) {
                                                "${current.curatedApp.name} API key sealed in Keystore"
                                            } else {
                                                "Optional: Add ${current.curatedApp.name} API key for live answers"
                                            },
                                            style = typography.bodyCompact,
                                            color = if (current.hasApiKey) colors.inkPrimary else colors.inkSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.size(spacing.xs))
                                    Text(
                                        text = when {
                                            state.apiKeyExpanded -> "CLOSE"
                                            current.hasApiKey -> "EDIT"
                                            else -> "ADD KEY"
                                        },
                                        style = typography.labelEngraved,
                                        color = if (current.hasApiKey) colors.inkPrimary else accent,
                                    )
                                }

                                AnimatedVisibility(visible = state.apiKeyExpanded) {
                                    Column(
                                        modifier = Modifier.padding(top = spacing.xxs, bottom = spacing.xxs),
                                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                                    ) {
                                        InstrumentTextField(
                                            value = state.apiKeyInput,
                                            onValueChange = onApiKeyInputChange,
                                            placeholder = current.keyPlaceholder,
                                            masked = true,
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                                        ) {
                                            TactileActionButton(
                                                label = "Save Key",
                                                onClick = {
                                                    haptics?.lockInChord()
                                                    onSaveApiKey()
                                                },
                                                enabled = state.apiKeyInput.isNotBlank(),
                                                tone = TactileButtonTone.MONOCHROME,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (current.hasApiKey) {
                                                TactileActionButton(
                                                    label = "Clear",
                                                    onClick = {
                                                        haptics?.detentTick()
                                                        onClearApiKey()
                                                    },
                                                    tone = TactileButtonTone.GHOST,
                                                    modifier = Modifier.weight(0.55f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Curated Quick Prompts matching watch app
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                current.quickPrompts.forEach { preset ->
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = spacing.chipHeight)
                                            .clip(shapes.pill)
                                            .background(colors.recessed)
                                            .border(spacing.hairline, colors.borderHairline, shapes.pill)
                                            .clickable(role = Role.Button) {
                                                haptics?.detentTick()
                                                onSubmitPrompt(preset)
                                            }
                                            .padding(horizontal = spacing.sm, vertical = spacing.xs),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = preset,
                                            style = typography.bodyCompact,
                                            color = colors.inkPrimary,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            // Input bar + voice trigger + send
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                            ) {
                                InstrumentTextField(
                                    value = state.watchPromptDraft,
                                    onValueChange = onPromptChange,
                                    placeholder = "Ask ${current.curatedApp.name} on your wrist...",
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.speechAvailable) {
                                    InstrumentIconButton(
                                        icon = CadrinIcons.Mic,
                                        contentDescription = "Voice prompt",
                                        highlighted = true,
                                        onClick = onStartVoice,
                                    )
                                }
                                InstrumentIconButton(
                                    icon = CadrinIcons.Send,
                                    contentDescription = "Send prompt",
                                    enabled = state.watchPromptDraft.isNotBlank(),
                                    onClick = { onSubmitPrompt(state.watchPromptDraft) },
                                )
                            }

                            // Active turn with Dot-Matrix Thinking loader + streamed wrist reply
                            state.activeWatchTurn?.let { turn ->
                                HairlineDivider()
                                WristReplyStreamPanel(
                                    turn = turn,
                                    onPushToWatch = onPushToWatch,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchAiAppCard(
    app: BuiltWatchAiApp,
    isSelected: Boolean,
    watchConnected: Boolean,
    onSelect: () -> Unit,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val accent = Color(app.accentColorArgb)

    val borderColor by animateColorAsState(
        targetValue = when {
            isSelected && app.providerId == "opencode" -> colors.inkPrimary
            isSelected -> accent.copy(alpha = 0.85f)
            else -> colors.borderHairline
        },
        label = "watch_ai_card_border",
    )
    val cardBg by animateColorAsState(
        targetValue = if (isSelected) colors.elevated else colors.panel,
        label = "watch_ai_card_bg",
    )

    val isInstalling = app.installProgress != null
    val progressAnim by animateFloatAsState(
        targetValue = app.installProgress ?: 0f,
        label = "watch_ai_install_progress",
    )

    Surface(
        modifier = modifier
            .clip(shapes.module)
            .clickable(role = Role.Button, onClick = onSelect),
        shape = shapes.module,
        color = cardBg,
        border = BorderStroke(if (isSelected) 1.dp else spacing.hairline, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            // Top row: official vector brand badge + compact size / status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AiBrandBadge(
                    providerId = app.providerId,
                    accentColor = accent,
                    size = 40.dp,
                )

                val statusText = when {
                    isInstalling -> "${(progressAnim * 100f).roundToInt()}%"
                    app.installed && app.needsUpdate -> "UPDATE"
                    app.installed -> "ON WATCH"
                    else -> app.curatedApp.sizeLabel
                }
                val statusColor = when {
                    isInstalling -> accent
                    app.installed && app.needsUpdate -> colors.signalPrimary
                    app.installed -> colors.statusOk
                    else -> colors.inkTertiary
                }
                Box(
                    modifier = Modifier
                        .clip(shapes.pill)
                        .background(colors.recessed)
                        .border(spacing.hairline, statusColor.copy(alpha = 0.35f), shapes.pill)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = statusText,
                        style = typography.labelEngraved,
                        color = statusColor,
                        maxLines = 1,
                    )
                }
            }

            // Middle: App name + compact model/role subtitle
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = app.curatedApp.name,
                    style = typography.titleCard,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        app.providerId == "opencode" -> "Coding Agent"
                        app.hasApiKey -> "Live Cloud API"
                        else -> app.modelTag
                    },
                    style = typography.labelEngraved,
                    color = if (app.hasApiKey) colors.statusOk else colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Bottom: Install progress bar OR 1-tap Install / Update / Ready control
            if (isInstalling) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(shapes.pill)
                        .background(colors.recessed)
                        .border(spacing.hairline, colors.borderHairline, shapes.pill),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressAnim.coerceIn(0.08f, 1f))
                            .clip(shapes.pill)
                            .background(accent.copy(alpha = 0.35f)),
                    )
                    Text(
                        text = "INSTALLING ${(progressAnim * 100f).roundToInt()}%",
                        style = typography.labelEngraved,
                        color = colors.inkPrimary,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            } else if (!app.installed || app.needsUpdate) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 32.dp)
                        .clip(shapes.pill)
                        .background(
                            if (watchConnected) colors.inkPrimary else colors.recessed,
                        )
                        .border(
                            spacing.hairline,
                            if (watchConnected) colors.inkPrimary else colors.borderHairline,
                            shapes.pill,
                        )
                        .clickable(role = Role.Button, onClick = onInstall)
                        .padding(horizontal = spacing.sm, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            app.needsUpdate -> "UPDATE WATCH"
                            watchConnected -> "INSTALL"
                            else -> "LINK TO INSTALL"
                        },
                        style = typography.labelEngraved,
                        color = if (watchConnected) colors.canvas else colors.inkSecondary,
                        maxLines = 1,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 32.dp)
                        .clip(shapes.pill)
                        .background(colors.recessed)
                        .border(spacing.hairline, colors.borderHairline, shapes.pill)
                        .padding(horizontal = spacing.sm, vertical = 6.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = CadrinIcons.Check,
                        contentDescription = null,
                        tint = colors.statusOk,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.size(5.dp))
                    Text(
                        text = "READY",
                        style = typography.labelEngraved,
                        color = colors.inkPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun AiBrandBadge(
    providerId: String,
    accentColor: Color,
    size: Dp,
) {
    val shapes = CadrinTheme.shapes
    Box(
        modifier = Modifier
            .size(size)
            .clip(shapes.control)
            .background(Color(0xFF0A0A0A))
            .border(0.75.dp, accentColor.copy(alpha = 0.28f), shapes.control),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size * 0.64f)) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) / 2f

            when (providerId.lowercase()) {
                "opencode" -> {
                    // Geometric nested OpenCode frame with active bottom block
                    val pad = r * 0.14f
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(pad, pad),
                        size = Size(w - pad * 2f, h - pad * 2f),
                        cornerRadius = CornerRadius(r * 0.24f, r * 0.24f),
                        style = Stroke(width = r * 0.18f),
                    )
                    drawRoundRect(
                        color = Color.White,
                        topLeft = Offset(cx - r * 0.34f, cy - r * 0.04f),
                        size = Size(r * 0.68f, r * 0.38f),
                        cornerRadius = CornerRadius(r * 0.10f, r * 0.10f),
                    )
                    drawCircle(
                        color = Color(0xFFD71921),
                        radius = r * 0.13f,
                        center = Offset(cx + r * 0.22f, cy - r * 0.30f),
                    )
                }

                "gemini" -> {
                    // Official concave 4-point Gemini sparkle with blue -> violet -> cyan sweep
                    val star = Path().apply {
                        val tip = r * 0.96f
                        val ctrl = r * 0.14f
                        moveTo(cx, cy - tip)
                        quadraticTo(cx + ctrl, cy - ctrl, cx + tip, cy)
                        quadraticTo(cx + ctrl, cy + ctrl, cx, cy + tip)
                        quadraticTo(cx - ctrl, cy + ctrl, cx - tip, cy)
                        quadraticTo(cx - ctrl, cy - ctrl, cx, cy - tip)
                        close()
                    }
                    drawPath(
                        path = star,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF4285F4),
                                Color(0xFF9B72CB),
                                Color(0xFF4FC3F7),
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(w, h),
                        ),
                    )
                }

                "chatgpt" -> {
                    // Official 6-petal interwoven OpenAI knot in emerald
                    val strokeW = r * 0.17f
                    val ringR = r * 0.44f
                    val loopR = r * 0.42f
                    val emerald = Color(0xFF10A37F)
                    for (i in 0 until 6) {
                        val a = (i * 60.0 - 90.0) * PI / 180.0
                        val lx = cx + (ringR * cos(a)).toFloat()
                        val ly = cy + (ringR * sin(a)).toFloat()
                        drawCircle(
                            color = emerald,
                            radius = loopR,
                            center = Offset(lx, ly),
                            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                    drawCircle(
                        color = Color(0xFF0A0A0A),
                        radius = r * 0.23f,
                        center = Offset(cx, cy),
                    )
                }

                "claude" -> {
                    // Official 12-ray Anthropic Claude starburst in warm terracotta
                    val terracotta = Color(0xFFD97757)
                    val rayCount = 12
                    for (i in 0 until rayCount) {
                        val a = (i * (360.0 / rayCount) - 90.0) * PI / 180.0
                        val outer = if (i % 2 == 0) r * 0.94f else r * 0.72f
                        val inner = r * 0.22f
                        val x0 = cx + (inner * cos(a)).toFloat()
                        val y0 = cy + (inner * sin(a)).toFloat()
                        val x1 = cx + (outer * cos(a)).toFloat()
                        val y1 = cy + (outer * sin(a)).toFloat()
                        drawLine(
                            color = terracotta,
                            start = Offset(x0, y0),
                            end = Offset(x1, y1),
                            strokeWidth = if (i % 2 == 0) r * 0.19f else r * 0.15f,
                            cap = StrokeCap.Round,
                        )
                    }
                    drawCircle(
                        color = terracotta,
                        radius = r * 0.22f,
                        center = Offset(cx, cy),
                    )
                }
            }
        }
    }
}

@Composable
private fun WristReplyStreamPanel(
    turn: WristAiTurn,
    onPushToWatch: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shapes.control)
            .background(colors.recessed)
            .border(spacing.hairline, colors.borderHairline, shapes.control)
            .padding(spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${turn.providerLabel.uppercase()} · ${turn.prompt.uppercase()}",
                style = typography.labelEngraved,
                color = colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (turn.frameCount > 0) {
                Text(
                    text = "${turn.frameCount}F · ${turn.maxFrameBytes}B",
                    style = typography.labelEngraved,
                    color = colors.inkTertiary,
                )
            }
        }

        if (turn.state == AiTurnState.THINKING) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                DotMatrixCanvas(
                    pattern = DotMatrixPattern.THINKING,
                    gridSize = 5,
                    size = spacing.xl,
                )
                Text(
                    text = "${turn.providerLabel} is thinking...",
                    style = typography.bodyCompact,
                    color = colors.inkSecondary,
                )
            }
        } else {
            Text(
                text = turn.visibleReply,
                style = typography.bodyDefault,
                color = colors.inkPrimary,
            )
        }

        if (turn.state == AiTurnState.DONE) {
            TactileActionButton(
                label = if (turn.pushedToWatch) "Synced to Watch" else "Push to Watch",
                onClick = onPushToWatch,
                tone = if (turn.pushedToWatch) TactileButtonTone.MONOCHROME else TactileButtonTone.SIGNAL,
            )
        }
    }
}

@Composable
private fun LaptopBridgeSection(
    state: AiHubUiState,
    onUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onClearToken: () -> Unit,
    onToggleAutoPush: () -> Unit,
    onConnect: () -> Unit,
    onStartSimulator: () -> Unit,
    onDisconnect: () -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onPromptChange: (String) -> Unit,
    onSubmitPrompt: () -> Unit,
    onStartVoice: () -> Unit,
    onAbort: () -> Unit,
    onPushLatestToWatch: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val motion = CadrinTheme.motion
    val haptics = LocalCadrinHaptics.current

    val isConnectedOrSim = state.bridgeState == BridgeConnectionState.CONNECTED ||
        state.bridgeState == BridgeConnectionState.SIMULATOR
    val snap = state.bridgeSnapshot

    Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        // Pending Tool Approvals Deck — elevated to top with Signal Red focus when present
        if (snap.pendingPermissions.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = shapes.module,
                color = colors.panel,
                border = BorderStroke(spacing.hairline, colors.signalPrimary),
            ) {
                Column(
                    modifier = Modifier.padding(spacing.md),
                    verticalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "ACTION REQUIRED · WRIST APPROVAL",
                            style = typography.labelEngraved,
                            color = colors.signalPrimary,
                        )
                        TelemetryChip(
                            text = "${snap.pendingPermissions.size} PENDING",
                            status = TelemetryStatus.ACTIVE,
                        )
                    }

                    snap.pendingPermissions.forEachIndexed { idx, item ->
                        if (idx > 0) HairlineDivider()
                        ApprovalCardItem(
                            item = item,
                            onApprove = { onApprove(item.permissionId) },
                            onReject = { onReject(item.permissionId) },
                        )
                    }
                }
            }
        }

        // 01: Cadrin Desktop Bridge Pairing & Security
        InstrumentCard(
            indexLabel = "01",
            title = "OpenCode Desktop Bridge",
            trailing = {
                TelemetryChip(
                    text = when (state.bridgeState) {
                        BridgeConnectionState.CONNECTED -> "LIVE SSE"
                        BridgeConnectionState.CONNECTING -> "LINKING"
                        BridgeConnectionState.SIMULATOR -> "SIMULATOR"
                        BridgeConnectionState.ERROR -> "ERROR"
                        BridgeConnectionState.DISCONNECTED -> "IDLE"
                    },
                    status = when (state.bridgeState) {
                        BridgeConnectionState.CONNECTED -> TelemetryStatus.ONLINE
                        BridgeConnectionState.CONNECTING -> TelemetryStatus.ACTIVE
                        BridgeConnectionState.SIMULATOR -> TelemetryStatus.ACTIVE
                        BridgeConnectionState.ERROR -> TelemetryStatus.ERROR
                        BridgeConnectionState.DISCONNECTED -> TelemetryStatus.IDLE
                    },
                )
            },
        ) {
            Text(
                text = "Pair with your local OpenCode bridge over HTTPS, mDNS (.local), or adb reverse tcp:8787. Approvals strictly enforce once-only (remember=false).",
                style = typography.bodyCompact,
                color = colors.inkSecondary,
            )

            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(
                    text = "BRIDGE ENDPOINT",
                    style = typography.labelEngraved,
                    color = colors.inkTertiary,
                )
                InstrumentTextField(
                    value = state.bridgeUrlInput,
                    onValueChange = onUrlChange,
                    placeholder = "http://localhost:8787 or https://devbox.local:8787",
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.hasStoredBridgeToken) {
                            "BEARER TOKEN · KEYSTORE SEALED"
                        } else {
                            "BEARER TOKEN (OPTIONAL ON LOCALHOST)"
                        },
                        style = typography.labelEngraved,
                        color = if (state.hasStoredBridgeToken) colors.statusOk else colors.inkTertiary,
                    )
                    if (state.hasStoredBridgeToken) {
                        Text(
                            text = "CLEAR",
                            style = typography.labelEngraved,
                            color = colors.signalPrimary,
                            modifier = Modifier
                                .clickable(role = Role.Button) {
                                    haptics?.detentTick()
                                    onClearToken()
                                }
                                .padding(horizontal = spacing.xs),
                        )
                    }
                }
                InstrumentTextField(
                    value = state.bridgeTokenInput,
                    onValueChange = onTokenChange,
                    placeholder = if (state.hasStoredBridgeToken) "•••••••••••••••• (replace token)" else "Paste BRIDGE_API_KEY",
                    masked = true,
                )
            }

            // Auto-push toggle row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = spacing.minTouchTarget)
                    .clip(shapes.control)
                    .background(colors.recessed)
                    .border(spacing.hairline, colors.borderHairline, shapes.control)
                    .clickable(role = Role.Switch) {
                        haptics?.detentTick()
                        onToggleAutoPush()
                    }
                    .padding(horizontal = spacing.sm, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-relay approvals & output to watch",
                        style = typography.bodyCompact,
                        color = colors.inkPrimary,
                    )
                    Text(
                        text = "ABI 1.2 <= 128 B compact JSON frames",
                        style = typography.labelEngraved,
                        color = colors.inkTertiary,
                    )
                }
                TelemetryChip(
                    text = if (state.autoPushToWatch) "ON" else "OFF",
                    status = if (state.autoPushToWatch) TelemetryStatus.ONLINE else TelemetryStatus.IDLE,
                )
            }

            state.bridgeError?.let { errorMsg ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shapes.control)
                        .background(colors.recessed)
                        .border(spacing.hairline, colors.statusError, shapes.control)
                        .padding(spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    Icon(
                        imageVector = CadrinIcons.Alert,
                        contentDescription = null,
                        tint = colors.statusError,
                        modifier = Modifier.size(spacing.iconSmall),
                    )
                    Text(
                        text = errorMsg,
                        style = typography.bodyCompact,
                        color = colors.inkPrimary,
                    )
                }
            }

            if (isConnectedOrSim) {
                TactileActionButton(
                    label = "Disconnect Bridge",
                    onClick = onDisconnect,
                    tone = TactileButtonTone.GHOST,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    TactileActionButton(
                        label = if (state.bridgeState == BridgeConnectionState.CONNECTING) {
                            "Connecting Bridge..."
                        } else {
                            "Connect OpenCode Bridge"
                        },
                        onClick = onConnect,
                        busy = state.bridgeState == BridgeConnectionState.CONNECTING,
                        tone = TactileButtonTone.SIGNAL,
                    )
                    TactileActionButton(
                        label = "Try Bridge Simulator",
                        onClick = onStartSimulator,
                        tone = TactileButtonTone.GHOST,
                    )
                }
            }
        }

        // 02: Live Agent Console & Streamed Output
        if (isConnectedOrSim) {
            InstrumentCard(
                indexLabel = "02",
                title = "Agent Console & Stream",
                trailing = {
                    if (snap.agentStatus == BridgeAgentStatus.RUNNING) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = spacing.chipHeight)
                                .clip(shapes.pill)
                                .background(colors.signalPrimary)
                                .clickable(role = Role.Button, onClick = onAbort)
                                .padding(horizontal = spacing.sm, vertical = spacing.xs),
                            contentAlignment = Alignment.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
                            ) {
                                Icon(
                                    imageVector = CadrinIcons.Stop,
                                    contentDescription = "Abort agent",
                                    tint = colors.signalOnPrimary,
                                    modifier = Modifier.size(spacing.iconSmall),
                                )
                                Text(
                                    text = "ABORT",
                                    style = typography.labelEngraved,
                                    color = colors.signalOnPrimary,
                                )
                            }
                        }
                    }
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MetricColumn(
                        label = "AGENT",
                        value = snap.agentStatus.label,
                        highlight = snap.agentStatus == BridgeAgentStatus.RUNNING || snap.agentStatus == BridgeAgentStatus.ERROR,
                    )
                    MetricColumn(
                        label = "SESSION",
                        value = snap.activeSessionId?.takeLast(10) ?: "NEW",
                    )
                    MetricColumn(
                        label = "WRIST FRAMES",
                        value = "${state.lastWristFramesCount} TX",
                    )
                }

                // Prompt composer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    InstrumentTextField(
                        value = state.bridgePromptDraft,
                        onValueChange = onPromptChange,
                        placeholder = "Dispatch prompt to OpenCode...",
                        modifier = Modifier.weight(1f),
                    )
                    if (state.speechAvailable) {
                        InstrumentIconButton(
                            icon = CadrinIcons.Mic,
                            contentDescription = "Voice prompt to laptop agent",
                            onClick = onStartVoice,
                        )
                    }
                    InstrumentIconButton(
                        icon = CadrinIcons.Send,
                        contentDescription = "Send prompt to bridge",
                        enabled = state.bridgePromptDraft.isNotBlank(),
                        highlighted = state.bridgePromptDraft.isNotBlank(),
                        onClick = onSubmitPrompt,
                    )
                }

                // Live streaming or latest result box
                val activeResult = snap.streamingResult ?: snap.latestResult
                if (snap.agentStatus == BridgeAgentStatus.RUNNING || activeResult != null) {
                    HairlineDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shapes.control)
                            .background(colors.recessed)
                            .border(spacing.hairline, colors.borderHairline, shapes.control)
                            .padding(spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                        ) {
                            if (snap.agentStatus == BridgeAgentStatus.RUNNING) {
                                DotMatrixCanvas(
                                    pattern = DotMatrixPattern.THINKING,
                                    gridSize = 5,
                                    size = spacing.lg,
                                )
                            }
                            Text(
                                text = snap.statusMessage.uppercase(),
                                style = typography.labelEngraved,
                                color = colors.inkSecondary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (activeResult != null && activeResult.text.isNotBlank()) {
                            Text(
                                text = activeResult.text,
                                style = typography.bodyDefault,
                                color = colors.inkPrimary,
                            )
                            Spacer(Modifier.height(spacing.xxs))
                            TactileActionButton(
                                label = "Push Output to Watch",
                                onClick = onPushLatestToWatch,
                                tone = TactileButtonTone.MONOCHROME,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApprovalCardItem(
    item: AgentApprovalItem,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Box(
                modifier = Modifier
                    .clip(shapes.micro)
                    .background(colors.recessed)
                    .border(spacing.hairline, colors.borderActive, shapes.micro)
                    .padding(horizontal = spacing.xs, vertical = spacing.xxs),
            ) {
                Text(
                    text = item.tool.uppercase(),
                    style = typography.labelEngraved,
                    color = colors.signalPrimary,
                )
            }
            Text(
                text = "ONCE · REMEMBER=FALSE",
                style = typography.labelEngraved,
                color = colors.inkTertiary,
            )
        }

        Text(
            text = item.summary,
            style = typography.bodyDefault,
            color = colors.inkPrimary,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            TactileActionButton(
                label = "Approve Once",
                onClick = onApprove,
                busy = item.busy,
                tone = TactileButtonTone.MONOCHROME,
                modifier = Modifier.weight(1f),
            )
            TactileActionButton(
                label = "Reject",
                onClick = onReject,
                enabled = !item.busy,
                tone = TactileButtonTone.GHOST,
                modifier = Modifier.weight(0.75f),
            )
        }
    }
}

@Composable
private fun InstrumentTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    masked: Boolean = false,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    Box(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.inputMinHeight)
            .clip(shapes.control)
            .background(colors.recessed)
            .border(spacing.hairline, colors.borderHairline, shapes.control)
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = typography.bodyCompact,
                color = colors.inkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = typography.bodyCompact.copy(color = colors.inkPrimary),
            cursorBrush = SolidColor(colors.signalPrimary),
            visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun InstrumentIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    highlighted: Boolean = false,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val haptics = LocalCadrinHaptics.current

    val bg = when {
        !enabled -> colors.recessed
        highlighted -> colors.signalPrimary
        else -> colors.elevated
    }
    val tint = when {
        !enabled -> colors.inkTertiary
        highlighted -> colors.signalOnPrimary
        else -> colors.inkPrimary
    }

    Box(
        modifier = Modifier
            .size(spacing.minTouchTarget)
            .clip(shapes.control)
            .background(bg)
            .border(
                spacing.hairline,
                if (highlighted && enabled) colors.signalPrimary else colors.borderHairline,
                shapes.control,
            )
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptics?.mechanicalClick()
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(spacing.iconSize),
        )
    }
}
