package dev.cadrin.feature.mirror

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cadrin.core.design.component.EngravedMeter
import dev.cadrin.core.design.component.HairlineDivider
import dev.cadrin.core.design.component.InstrumentCard
import dev.cadrin.core.design.component.MetricColumn
import dev.cadrin.core.design.component.PulseRingMode
import dev.cadrin.core.design.component.QualityBadge
import dev.cadrin.core.design.component.TactileActionButton
import dev.cadrin.core.design.component.TactileButtonTone
import dev.cadrin.core.design.component.TelemetryChip
import dev.cadrin.core.design.component.TelemetryStatus
import dev.cadrin.core.design.component.WatchBezelStage
import dev.cadrin.core.design.haptic.LocalCadrinHaptics
import dev.cadrin.core.design.icon.CadrinIcons
import dev.cadrin.core.design.theme.CadrinTheme
import dev.cadrin.core.design.theme.CadrinThemeMode
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.JankSnapshot
import dev.cadrin.core.model.MirrorPreset
import dev.cadrin.core.model.WatchAppTelemetry
import dev.cadrin.core.model.WatchStorageAnalyzer
import java.util.Locale

@Composable
fun ControlRoomScreen(
    jankSnapshot: JankSnapshot,
    onOpenPairing: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MirrorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current
    val conn = state.connectionState

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.md, vertical = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Control Room header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
            ) {
                Text(
                    text = when (conn) {
                        is ConnectionState.Connected -> conn.watch.displayName
                        is ConnectionState.Reconnecting -> conn.watchName
                        is ConnectionState.Connecting -> conn.watchName
                        is ConnectionState.Handshaking -> conn.watchName
                        else -> state.pairedWatches.firstOrNull()?.displayName ?: "No Watch Linked"
                    },
                    style = typography.displaySection,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Control Room",
                    style = typography.bodyCompact,
                    color = colors.inkSecondary,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isDark = CadrinTheme.isDark
                ThemeQuickToggleButton(
                    isDark = isDark,
                    onClick = {
                        haptics?.detentTick()
                        viewModel.toggleQuickTheme(isDark)
                    },
                )
                GridInspectorButton(
                    active = state.showPixelGrid,
                    onClick = {
                        haptics?.detentTick()
                        viewModel.togglePixelGrid()
                    },
                )
                TelemetryChip(
                    text = connectionChipLabel(conn),
                    status = connectionChipStatus(conn),
                )
            }
        }

        // Live Watch Face Preview (centered 466x466 OLED dial, no decorative crown widget)
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            WatchBezelStage(
                ringMode = ringModeFor(conn),
                diameter = spacing.bezelHeroSize,
            ) {
                WatchDisplayRenderer(
                    preset = state.activePreset,
                    showPixelGrid = state.showPixelGrid,
                    connectionState = conn,
                    storageBreakdown = state.storageBreakdown,
                    onWatchInput = viewModel::onWatchInput,
                )
            }
            Text(
                text = when (conn) {
                    is ConnectionState.Connected -> {
                        val fwTag = conn.loader?.let { "STUB v${it.stubVersion}" } ?: "STOCK"
                        val rssiTag = conn.rssi?.let { " · $it dBm" }.orEmpty()
                        "LIVE WATCH FACE · ${conn.watch.hardwareModel.label.uppercase(Locale.US)} · $fwTag$rssiTag"
                    }
                    else -> "WATCH FACE PREVIEW · 466×466 AMOLED"
                },
                style = typography.labelEngraved,
                color = if (conn is ConnectionState.Connected) colors.inkSecondary else colors.inkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Interactive Mirror Scene Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            MirrorPreset.entries.forEach { preset ->
                val selected = preset == state.activePreset
                PresetPill(
                    label = preset.tag,
                    selected = selected,
                    onClick = {
                        haptics?.detentTick()
                        viewModel.selectPreset(preset)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Cadrin Watch OS Loader Card — 1-tap BLE replacement for FMC's on-watch launcher
        if (conn is ConnectionState.Connected && conn.loader != null) {
            InstrumentCard(
                indexLabel = "OS",
                title = "Cadrin Watch OS",
                trailing = {
                    TelemetryChip(
                        text = when {
                            state.isInstallingWatchOs -> "${(state.watchOsInstallProgress * 100).toInt()}%"
                            state.isCadrinOsActive -> "CADRIN ACTIVE"
                            else -> "FMC DETECTED"
                        },
                        status = when {
                            state.isInstallingWatchOs -> TelemetryStatus.ACTIVE
                            state.isCadrinOsActive -> TelemetryStatus.ONLINE
                            else -> TelemetryStatus.ACTIVE
                        },
                    )
                },
            ) {
                Text(
                    text = if (state.isCadrinOsActive) {
                        "Your watch is running Cadrin Watch OS (Nothing OLED launcher + ABI 1.3 runtime). Zero FMC runtime code active."
                    } else {
                        "Replace FMC's on-watch launcher with Cadrin Watch OS (61 KB over BLE, pure #000000 OLED UI, Signal Red dot header). Close any open app on your watch first."
                    },
                    style = typography.bodyCompact,
                    color = colors.inkSecondary,
                )

                if (state.isInstallingWatchOs) {
                    EngravedMeter(fraction = state.watchOsInstallProgress, segments = 20)
                }

                TactileActionButton(
                    label = when {
                        state.isInstallingWatchOs -> "Flashing Cadrin OS (${(state.watchOsInstallProgress * 100).toInt()}%)…"
                        state.isCadrinOsActive -> "Re-flash Cadrin Watch OS"
                        else -> "Install Cadrin Watch OS"
                    },
                    onClick = {
                        haptics?.lockInChord()
                        viewModel.installCadrinWatchOs()
                    },
                    busy = state.isInstallingWatchOs,
                    enabled = !state.isInstallingWatchOs && !state.isMutatingStorage,
                    tone = if (state.isCadrinOsActive) TactileButtonTone.MONOCHROME else TactileButtonTone.SIGNAL,
                )

                state.watchOsStatusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = typography.bodyCompact,
                        color = if (msg.startsWith("Failed")) colors.statusError else colors.statusOk,
                    )
                }
            }
        }

        // Installed Watch Apps Card (placed directly under the bezel + presets for immediate visibility)
        val storage = state.storageBreakdown
        InstrumentCard(
            indexLabel = "Apps",
            title = if (conn is ConnectionState.Connected && conn.loader != null) {
                "Installed on Watch (${storage.appBreakdowns.size}/${storage.totalSlots})"
            } else {
                "Installed on Watch"
            },
            trailing = if (conn is ConnectionState.Connected && !conn.isDemoMode) {
                {
                    RefreshIconButton(
                        enabled = !state.isMutatingStorage,
                        onClick = {
                            haptics?.detentTick()
                            viewModel.refreshLoader()
                        },
                    )
                }
            } else {
                null
            },
        ) {
            when (conn) {
                is ConnectionState.Connected -> {
                    if (conn.loader == null) {
                        Text(
                            text = "Stock firmware detected or loader probe timed out. Tap refresh to re-scan watch slots.",
                            style = typography.bodyCompact,
                            color = colors.inkSecondary,
                        )
                        if (!conn.isDemoMode) {
                            TactileActionButton(
                                label = "Re-scan Watch Slots",
                                onClick = viewModel::refreshLoader,
                                tone = TactileButtonTone.MONOCHROME,
                            )
                        }
                    } else if (storage.appBreakdowns.isEmpty()) {
                        Text(
                            text = "All ${storage.totalSlots} slots on your watch are empty. Install apps from the Store tab.",
                            style = typography.bodyCompact,
                            color = colors.inkSecondary,
                        )
                    } else {
                        storage.appBreakdowns.forEachIndexed { idx, app ->
                            if (idx > 0) HairlineDivider()
                            SlotAuditRow(
                                app = app,
                                enabled = !state.isMutatingStorage,
                                onRemove = { viewModel.removeSlot(app.slot) },
                            )
                        }
                    }
                }

                is ConnectionState.Connecting,
                is ConnectionState.Handshaking,
                is ConnectionState.Reconnecting,
                is ConnectionState.Scanning -> {
                    Text(
                        text = "Linking with watch and reading installed slots…",
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }

                else -> {
                    Text(
                        text = "Watch is offline. Connect to read all apps currently installed on your watch.",
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                    TactileActionButton(
                        label = if (state.pairedWatches.isNotEmpty()) "Connect & Read Apps" else "Pair Watch",
                        onClick = { viewModel.reconnectLastWatch(onOpenPairing) },
                        tone = TactileButtonTone.SIGNAL,
                    )
                }
            }
        }

        // 9.0 MB Flash Storage & Battery Intelligence Card
        InstrumentCard(
            indexLabel = "9 MB",
            title = "Flash Storage",
            trailing = {
                Text(
                    text = "${WatchStorageAnalyzer.formatBytes(storage.freeBytes)} FREE",
                    style = typography.labelEngraved,
                    color = colors.statusOk,
                )
            },
        ) {
            EngravedMeter(fraction = storage.usedFraction, segments = 20)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricColumn(label = "SYSTEM", value = WatchStorageAnalyzer.formatBytes(storage.systemReservedBytes))
                MetricColumn(label = "FACES", value = WatchStorageAnalyzer.formatBytes(storage.watchFacesBytes))
                MetricColumn(label = "APPS", value = WatchStorageAnalyzer.formatBytes(storage.appsBytes))
                MetricColumn(label = "SLOTS", value = "${storage.usedSlots}/${storage.totalSlots}")
            }

            val suggestion = storage.suggestion
            if (suggestion != null && conn is ConnectionState.Connected) {
                HairlineDivider()
                Surface(
                    shape = CadrinTheme.shapes.control,
                    color = colors.recessed,
                    border = BorderStroke(spacing.hairline, colors.borderActive),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        Text(
                            text = "SMART SUGGESTION",
                            style = typography.labelEngraved,
                            color = colors.signalPrimary,
                        )
                        Text(
                            text = suggestion.headline,
                            style = typography.titleCard,
                            color = colors.inkPrimary,
                        )
                        Text(
                            text = suggestion.detail,
                            style = typography.bodyCompact,
                            color = colors.inkSecondary,
                        )
                        TactileActionButton(
                            label = if (state.isMutatingStorage) "Reclaiming Flash…" else "Reclaim ${WatchStorageAnalyzer.formatBytes(suggestion.reclaimableBytes)}",
                            onClick = {
                                haptics?.lockInChord()
                                viewModel.reclaimUnusedSlots()
                            },
                            busy = state.isMutatingStorage,
                            enabled = !state.isMutatingStorage,
                            tone = TactileButtonTone.SIGNAL,
                        )
                    }
                }
            }

            state.lastActionMessage?.let { msg ->
                Text(
                    text = msg,
                    style = typography.bodyCompact,
                    color = colors.statusOk,
                )
            }
        }

        // Live BLE Transport Telemetry Card
        InstrumentCard(
            indexLabel = "BLE",
            title = "TRANSPORT TELEMETRY",
        ) {
            when (conn) {
                is ConnectionState.Connected -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MetricColumn(label = "MODEL", value = conn.watch.hardwareModel.label)
                        MetricColumn(label = "MTU", value = "${conn.mtu} B")
                        MetricColumn(label = "SIGNAL", value = conn.rssi?.let { "$it dBm" } ?: "--")
                    }
                    HairlineDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MetricColumn(
                            label = "FIRMWARE",
                            value = conn.loader?.let { "STUB v${it.stubVersion}" } ?: "STOCK",
                        )
                        MetricColumn(
                            label = "CHANNEL",
                            value = if (conn.isDemoMode) "SIM" else "AES-128",
                            highlight = !conn.isDemoMode,
                        )
                        MetricColumn(
                            label = "JANK",
                            value = String.format(Locale.US, "%.2f%%", jankSnapshot.jankPercent),
                            highlight = jankSnapshot.jankPercent > 2.0f,
                        )
                    }
                }

                is ConnectionState.Reconnecting -> {
                    Text(
                        text = "Link interrupted. Attempt ${conn.attempt} of 5 in ${conn.nextRetryInSeconds}s.",
                        style = typography.bodyCompact,
                        color = colors.statusWarn,
                    )
                }

                is ConnectionState.Failed -> {
                    Text(
                        text = conn.error.detail ?: "Watch link failed (${conn.error.kind.name}).",
                        style = typography.bodyCompact,
                        color = colors.statusError,
                    )
                }

                else -> {
                    Text(
                        text = "Pair a Watch Pro 2 / Watch 3 Pro over Bluetooth LE or inspect the simulated instrument.",
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
            }
        }

        // Appearance & Guarded Material You Card
        val currentThemeMode = CadrinThemeMode.fromStored(state.themeMode)
        InstrumentCard(
            indexLabel = "THEME",
            title = "INSTRUMENT APPEARANCE",
            trailing = {
                Text(
                    text = if (state.dynamicColorOptIn) "MATERIAL YOU" else "PURE MONO",
                    style = typography.labelEngraved,
                    color = if (state.dynamicColorOptIn) colors.signalPrimary else colors.inkTertiary,
                )
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                CadrinThemeMode.entries.forEach { mode ->
                    PresetPill(
                        label = mode.label,
                        selected = mode == currentThemeMode,
                        onClick = {
                            haptics?.detentTick()
                            viewModel.setThemeMode(mode.name)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            HairlineDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(
                        text = "Guarded Material You Tint",
                        style = typography.titleCard,
                        color = colors.inkPrimary,
                    )
                    Text(
                        text = "Subtly tints neutral surfaces from your wallpaper while keeping Signal Red and the OLED bezel crisp.",
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
                PresetPill(
                    label = if (state.dynamicColorOptIn) "ON" else "OFF",
                    selected = state.dynamicColorOptIn,
                    onClick = {
                        haptics?.mechanicalClick()
                        viewModel.setDynamicColorOptIn(!state.dynamicColorOptIn)
                    },
                    modifier = Modifier.padding(start = spacing.sm),
                )
            }
        }

        // Control Actions
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            when (conn) {
                is ConnectionState.Connected -> {
                    if (!conn.isDemoMode) {
                        TactileActionButton(
                            label = "Refresh Watch Telemetry",
                            onClick = viewModel::refreshLoader,
                            tone = TactileButtonTone.MONOCHROME,
                        )
                    }
                    TactileActionButton(
                        label = "Pair / Switch Watch",
                        onClick = onOpenPairing,
                        tone = TactileButtonTone.GHOST,
                    )
                    TactileActionButton(
                        label = "Disconnect Link",
                        onClick = viewModel::disconnect,
                        tone = TactileButtonTone.GHOST,
                    )
                }

                else -> {
                    TactileActionButton(
                        label = if (state.pairedWatches.isNotEmpty()) "Reconnect Watch" else "Pair Watch",
                        onClick = { viewModel.reconnectLastWatch(onOpenPairing) },
                        tone = TactileButtonTone.SIGNAL,
                    )
                    TactileActionButton(
                        label = "Explore Demo Watch",
                        onClick = viewModel::launchDemoMode,
                        tone = TactileButtonTone.GHOST,
                    )
                }
            }
        }
    }
}

@Composable
private fun SlotAuditRow(
    app: WatchAppTelemetry,
    enabled: Boolean,
    onRemove: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(spacing.xxs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = "SLOT %02d".format(app.slot),
                    style = typography.labelEngraved,
                    color = colors.signalPrimary,
                )
                Text(
                    text = app.displayName,
                    style = typography.titleCard,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "v${app.versionCode}",
                    style = typography.labelEngraved,
                    color = colors.inkTertiary,
                )
                if (app.isUnusedCandidate) {
                    Text(
                        text = "${app.daysSinceLastUse}D IDLE",
                        style = typography.labelEngraved,
                        color = colors.statusWarn,
                    )
                }
            }
            if (!app.packageName.equals(app.displayName, ignoreCase = true)) {
                Text(
                    text = app.packageName,
                    style = typography.labelEngraved,
                    color = colors.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            QualityBadge(
                fpsLabel = "${app.measuredFps}HZ",
                sizeLabel = WatchStorageAnalyzer.formatBytes(app.estimatedSizeBytes),
                batteryLabel = app.batteryImpact.label,
            )
        }
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = spacing.minTouchTarget, minHeight = spacing.minTouchTarget)
                .clip(shapes.control)
                .background(colors.recessed)
                .border(spacing.hairline, colors.borderHairline, shapes.control)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = {
                        haptics?.mechanicalClick()
                        onRemove()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = CadrinIcons.Trash,
                contentDescription = "Remove ${app.displayName}",
                tint = colors.inkSecondary,
                modifier = Modifier.size(spacing.iconSmall),
            )
        }
    }
}

@Composable
private fun RefreshIconButton(
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = spacing.chipHeight, minHeight = spacing.chipHeight)
            .clip(shapes.pill)
            .background(colors.recessed)
            .border(spacing.hairline, colors.borderHairline, shapes.pill)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = CadrinIcons.Refresh,
            contentDescription = "Refresh installed watch apps",
            tint = colors.inkPrimary,
            modifier = Modifier.size(spacing.iconSmall),
        )
    }
}

@Composable
private fun PresetPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    Box(
        modifier = modifier
            .defaultMinSize(minHeight = spacing.chipHeight)
            .clip(shapes.pill)
            .background(if (selected) colors.inkPrimary else colors.panel)
            .border(
                width = spacing.hairline,
                color = if (selected) colors.inkPrimary else colors.borderHairline,
                shape = shapes.pill,
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = spacing.xs, vertical = spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = typography.labelEngraved,
            color = if (selected) colors.canvas else colors.inkSecondary,
            maxLines = 1,
        )
    }
}

@Composable
private fun ThemeQuickToggleButton(
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = spacing.chipHeight, minHeight = spacing.chipHeight)
            .clip(shapes.pill)
            .background(colors.recessed)
            .border(spacing.hairline, colors.borderHairline, shapes.pill)
            .clickable(role = Role.Switch, onClick = onClick)
            .padding(spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isDark) CadrinIcons.Sun else CadrinIcons.Moon,
            contentDescription = if (isDark) "Switch to Light Mode" else "Switch to Dark Mode",
            tint = colors.inkPrimary,
            modifier = Modifier.size(spacing.iconSmall),
        )
    }
}

@Composable
private fun GridInspectorButton(
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = spacing.chipHeight, minHeight = spacing.chipHeight)
            .clip(shapes.pill)
            .background(if (active) colors.signalPrimary else colors.recessed)
            .border(spacing.hairline, if (active) colors.signalPrimary else colors.borderHairline, shapes.pill)
            .clickable(role = Role.Switch, onClick = onClick)
            .padding(spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = CadrinIcons.Grid,
            contentDescription = "Toggle 466px safe-zone grid",
            tint = if (active) colors.signalOnPrimary else colors.inkSecondary,
            modifier = Modifier.size(spacing.iconSmall),
        )
    }
}

private fun ringModeFor(conn: ConnectionState): PulseRingMode = when (conn) {
    is ConnectionState.Connected -> PulseRingMode.LockedIn
    is ConnectionState.Connecting, is ConnectionState.Handshaking, is ConnectionState.Reconnecting -> PulseRingMode.Thinking
    is ConnectionState.Scanning -> PulseRingMode.Scanning
    is ConnectionState.Failed -> PulseRingMode.Error
    ConnectionState.Disconnected -> PulseRingMode.Idle
}

private fun connectionChipLabel(conn: ConnectionState): String = when (conn) {
    is ConnectionState.Connected -> if (conn.isDemoMode) "DEMO" else "ONLINE"
    is ConnectionState.Connecting -> "LINKING"
    is ConnectionState.Handshaking -> "HANDSHAKE"
    is ConnectionState.Scanning -> "SCAN"
    is ConnectionState.Reconnecting -> "RETRY ${conn.attempt}"
    is ConnectionState.Failed -> "ERROR"
    ConnectionState.Disconnected -> "OFFLINE"
}

private fun connectionChipStatus(conn: ConnectionState): TelemetryStatus = when (conn) {
    is ConnectionState.Connected -> TelemetryStatus.ONLINE
    is ConnectionState.Connecting, is ConnectionState.Handshaking, is ConnectionState.Scanning -> TelemetryStatus.ACTIVE
    is ConnectionState.Reconnecting -> TelemetryStatus.WARNING
    is ConnectionState.Failed -> TelemetryStatus.ERROR
    ConnectionState.Disconnected -> TelemetryStatus.IDLE
}
