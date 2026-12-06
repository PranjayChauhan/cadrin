package dev.cadrin.feature.onboarding

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cadrin.core.design.component.DotMatrixCanvas
import dev.cadrin.core.design.component.DotMatrixPattern
import dev.cadrin.core.design.component.HairlineDivider
import dev.cadrin.core.design.component.InstrumentCard
import dev.cadrin.core.design.component.MetricColumn
import dev.cadrin.core.design.component.PulseRingMode
import dev.cadrin.core.design.component.TactileActionButton
import dev.cadrin.core.design.component.TactileButtonTone
import dev.cadrin.core.design.component.TelemetryChip
import dev.cadrin.core.design.component.TelemetryStatus
import dev.cadrin.core.design.component.WatchBezelStage
import dev.cadrin.core.design.haptic.LocalCadrinHaptics
import dev.cadrin.core.design.icon.CadrinIcons
import dev.cadrin.core.design.theme.CadrinTheme
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.WatchIdentity

@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val haptics = LocalCadrinHaptics.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onPermissionsResult()
    }

    val companionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.onCompanionChooserResult(result.data)
        } else {
            viewModel.startScanning()
        }
    }

    val enableBtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshPermissions()
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is OnboardingEffect.LaunchCompanionChooser -> {
                    companionLauncher.launch(IntentSenderRequest.Builder(effect.intentSender).build())
                }
            }
        }
    }

    LaunchedEffect(state.step) {
        if (state.step == OnboardingStep.LOCKED_IN) {
            haptics?.lockInChord()
        }
    }

    LaunchedEffect(state.connectionState) {
        if (state.connectionState is ConnectionState.Failed) {
            haptics?.refusalDoubleTap()
        }
    }

    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val motion = CadrinTheme.motion

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.lg, vertical = spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top instrument header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "CADRIN // 01",
                style = typography.labelEngraved,
                color = colors.inkSecondary,
            )
            TelemetryChip(
                text = stepTag(state.step),
                status = when (state.step) {
                    OnboardingStep.LOCKED_IN -> TelemetryStatus.ONLINE
                    OnboardingStep.PAIRING -> TelemetryStatus.ACTIVE
                    else -> TelemetryStatus.IDLE
                },
            )
        }

        Spacer(Modifier.height(spacing.lg))

        // Shared Hero Bezel Stage
        WatchBezelStage(
            ringMode = ringModeFor(state.step, state.connectionState),
        ) {
            BezelStageContent(state = state)
        }

        Spacer(Modifier.height(spacing.lg))

        // Stage body with interruptible spring transition
        AnimatedContent(
            targetState = state.step,
            transitionSpec = {
                (fadeIn(motion.panelSpring()) + slideInVertically(motion.panelSpring()) { it / 12 })
                    .togetherWith(fadeOut(motion.snapSpring()) + slideOutVertically(motion.snapSpring()) { -it / 16 })
            },
            label = "onboarding_step",
            modifier = Modifier.fillMaxWidth(),
        ) { step ->
            when (step) {
                OnboardingStep.WELCOME -> WelcomeStage(
                    onBegin = viewModel::onBeginSetup,
                    onDemo = viewModel::launchDemoMode,
                )

                OnboardingStep.PERMISSIONS -> PermissionsStage(
                    notice = state.statusNotice,
                    onGrant = { permissionLauncher.launch(viewModel.requiredPermissions()) },
                    onDemo = viewModel::launchDemoMode,
                )

                OnboardingStep.PAIRING -> PairingStage(
                    state = state,
                    onSelectSystemChooser = {
                        viewModel.launchSystemWatchChooser(ContextCompat.getMainExecutor(context))
                    },
                    onRescan = viewModel::startScanning,
                    onConnectWatch = viewModel::connectWatch,
                    onTurnOnBluetooth = {
                        runCatching { enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                    },
                    onDemo = viewModel::launchDemoMode,
                )

                OnboardingStep.LOCKED_IN -> LockedInStage(
                    connection = state.connectionState as? ConnectionState.Connected,
                    onContinue = { viewModel.finishOnboarding(onFinished) },
                    onSwitchWatch = viewModel::switchWatchAndRescan,
                )
            }
        }
    }
}

@Composable
private fun BezelStageContent(state: OnboardingUiState) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography

    val pattern = when {
        state.connectionState is ConnectionState.Connected -> DotMatrixPattern.CONNECTED
        state.connectionState is ConnectionState.Failed -> DotMatrixPattern.ERROR
        state.connectionState is ConnectionState.Connecting ||
            state.connectionState is ConnectionState.Handshaking -> DotMatrixPattern.THINKING
        state.step == OnboardingStep.PAIRING -> DotMatrixPattern.SCANNING
        else -> DotMatrixPattern.DIAL
    }

    val caption = when (val conn = state.connectionState) {
        is ConnectionState.Connected -> if (conn.isDemoMode) "SIMULATED" else "LOCKED"
        is ConnectionState.Handshaking -> "HANDSHAKE"
        is ConnectionState.Connecting -> "LINKING"
        is ConnectionState.Scanning -> "SCANNING"
        is ConnectionState.Failed -> "RETRY"
        else -> when (state.step) {
            OnboardingStep.PERMISSIONS -> "ACCESS"
            else -> "READY"
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        DotMatrixCanvas(
            pattern = pattern,
            size = spacing.xxl + spacing.md,
        )
        Text(
            text = caption,
            style = typography.labelEngraved,
            color = colors.inkSecondary,
        )
    }
}

@Composable
private fun WelcomeStage(
    onBegin: () -> Unit,
    onDemo: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "CONTROL ROOM\nFOR YOUR WRIST",
            style = typography.displaySection,
            color = colors.inkPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Precision BLE link, live mirror, and calm instrumentation built for the 466 px circular display.",
            style = typography.bodyDefault,
            color = colors.inkSecondary,
            textAlign = TextAlign.Center,
        )

        InstrumentCard(indexLabel = "SPEC", title = "HARDWARE ENVELOPE") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricColumn(label = "DISPLAY", value = "466 × 466")
                MetricColumn(label = "REFRESH", value = "60 HZ")
                MetricColumn(label = "FLASH", value = "9.0 MB")
            }
        }

        Spacer(Modifier.height(spacing.xs))

        TactileActionButton(
            label = "Pair Watch",
            onClick = onBegin,
            tone = TactileButtonTone.SIGNAL,
        )
        TactileActionButton(
            label = "Explore Demo Watch",
            onClick = onDemo,
            tone = TactileButtonTone.GHOST,
        )
    }
}

@Composable
private fun PermissionsStage(
    notice: String?,
    onGrant: () -> Unit,
    onDemo: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Text(
            text = "MINIMAL PERMISSIONS",
            style = typography.displaySection,
            color = colors.inkPrimary,
        )
        Text(
            text = "Cadrin only asks for Bluetooth access to talk to your watch. Location is never requested.",
            style = typography.bodyDefault,
            color = colors.inkSecondary,
        )

        InstrumentCard(indexLabel = "01", title = "REQUIRED CAPABILITIES") {
            PermissionRow(
                icon = CadrinIcons.Bluetooth,
                title = "Nearby Devices",
                subtitle = "Discovers and opens a direct Bluetooth LE link to your watch.",
            )
            HairlineDivider()
            PermissionRow(
                icon = CadrinIcons.Shield,
                title = "Silent Link Notification",
                subtitle = "Keeps the persistent watch connection alive cleanly under Android 14+.",
            )
        }

        if (notice != null) {
            Text(
                text = notice,
                style = typography.bodyCompact,
                color = colors.statusWarn,
            )
        }

        TactileActionButton(
            label = "Allow Bluetooth Link",
            onClick = onGrant,
            tone = TactileButtonTone.SIGNAL,
        )
        TactileActionButton(
            label = "Try Demo Mode Instead",
            onClick = onDemo,
            tone = TactileButtonTone.GHOST,
        )
    }
}

@Composable
private fun PermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.inkPrimary,
            modifier = Modifier.size(spacing.iconSize),
        )
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(text = title, style = typography.titleCard, color = colors.inkPrimary)
            Text(text = subtitle, style = typography.bodyCompact, color = colors.inkSecondary)
        }
    }
}

@Composable
private fun PairingStage(
    state: OnboardingUiState,
    onSelectSystemChooser: () -> Unit,
    onRescan: () -> Unit,
    onConnectWatch: (WatchIdentity) -> Unit,
    onTurnOnBluetooth: () -> Unit,
    onDemo: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val conn = state.connectionState
    val isBusy = conn is ConnectionState.Connecting || conn is ConnectionState.Handshaking

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Text(
            text = when (conn) {
                is ConnectionState.Connecting -> "OPENING GATT LINK"
                is ConnectionState.Handshaking -> "NEGOTIATING CHANNEL"
                else -> "SELECT YOUR WATCH"
            },
            style = typography.displaySection,
            color = colors.inkPrimary,
        )

        if (!state.permissionState.isBluetoothEnabled) {
            InstrumentCard(indexLabel = "OFF", title = "BLUETOOTH DISABLED") {
                Text(
                    text = "Bluetooth is turned off. Enable it to discover your watch.",
                    style = typography.bodyDefault,
                    color = colors.inkSecondary,
                )
                TactileActionButton(
                    label = "Enable Bluetooth",
                    onClick = onTurnOnBluetooth,
                    tone = TactileButtonTone.SIGNAL,
                )
            }
        } else {
            if (conn is ConnectionState.Failed) {
                InstrumentCard(indexLabel = "ERR", title = conn.error.kind.name.replace('_', ' ')) {
                    Text(
                        text = conn.error.detail ?: "Connection attempt did not complete.",
                        style = typography.bodyCompact,
                        color = colors.statusError,
                    )
                }
            }

            if (state.statusNotice != null) {
                Text(
                    text = state.statusNotice,
                    style = typography.bodyCompact,
                    color = colors.inkSecondary,
                )
            }

            if (state.discoveredWatches.isNotEmpty()) {
                InstrumentCard(
                    indexLabel = "BLE",
                    title = "DETECTED WATCHES (${state.discoveredWatches.size})",
                ) {
                    state.discoveredWatches.forEachIndexed { idx, watch ->
                        if (idx > 0) HairlineDivider()
                        WatchCandidateRow(
                            watch = watch,
                            enabled = !isBusy,
                            onClick = { onConnectWatch(watch) },
                        )
                    }
                }
            } else {
                InstrumentCard(indexLabel = "SCAN", title = "LISTENING FOR ADVERTISEMENTS") {
                    Text(
                        text = "Keep your watch awake nearby, or open Android's system watch picker below.",
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
            }

            if (state.supportsCompanionChooser) {
                TactileActionButton(
                    label = if (isBusy) "Linking Watch…" else "Open System Watch Picker",
                    onClick = onSelectSystemChooser,
                    busy = isBusy,
                    enabled = !isBusy,
                    tone = TactileButtonTone.SIGNAL,
                )
            }

            TactileActionButton(
                label = if (conn is ConnectionState.Scanning) "Scanning Nearby…" else "Scan Again",
                onClick = onRescan,
                busy = conn is ConnectionState.Scanning,
                enabled = !isBusy && conn !is ConnectionState.Scanning,
                tone = TactileButtonTone.MONOCHROME,
            )
        }

        TactileActionButton(
            label = "Explore Demo Watch",
            onClick = onDemo,
            enabled = !isBusy,
            tone = TactileButtonTone.GHOST,
        )
    }
}

@Composable
private fun WatchCandidateRow(
    watch: WatchIdentity,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = spacing.minTouchTarget)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptics?.detentTick()
                    onClick()
                },
            ),
        color = colors.recessed,
        shape = shapes.control,
        border = BorderStroke(spacing.hairline, colors.borderHairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
            ) {
                Text(
                    text = watch.displayName,
                    style = typography.titleCard,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${watch.hardwareModel.label.uppercase()} · ${if (watch.isBonded) "BONDED" else "NEARBY"}",
                    style = typography.labelEngraved,
                    color = colors.inkSecondary,
                )
            }
            Icon(
                imageVector = CadrinIcons.Bluetooth,
                contentDescription = "Connect ${watch.displayName}",
                tint = colors.signalPrimary,
                modifier = Modifier.size(spacing.iconSize),
            )
        }
    }
}

@Composable
private fun LockedInStage(
    connection: ConnectionState.Connected?,
    onContinue: () -> Unit,
    onSwitchWatch: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "INSTRUMENT LOCKED",
            style = typography.displaySection,
            color = colors.inkPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = connection?.watch?.displayName ?: "Watch Connected",
            style = typography.bodyDefault,
            color = colors.inkSecondary,
            textAlign = TextAlign.Center,
        )

        if (connection != null) {
            InstrumentCard(
                indexLabel = "LINK",
                title = if (connection.isDemoMode) "DEMO TELEMETRY" else "ENCRYPTED BLE SESSION",
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MetricColumn(label = "MODEL", value = connection.watch.hardwareModel.label)
                    MetricColumn(label = "MTU", value = "${connection.mtu} B")
                    MetricColumn(
                        label = "SLOTS",
                        value = connection.loader?.let { "${it.apps.size}/${it.totalAppSlots}" } ?: "STOCK",
                    )
                }
            }
        }

        TactileActionButton(
            label = "Enter Control Room",
            onClick = onContinue,
            tone = TactileButtonTone.SIGNAL,
        )

        TactileActionButton(
            label = "Pair Different Watch",
            onClick = onSwitchWatch,
            tone = TactileButtonTone.GHOST,
        )
    }
}

private fun stepTag(step: OnboardingStep): String = when (step) {
    OnboardingStep.WELCOME -> "UNBOX"
    OnboardingStep.PERMISSIONS -> "PRIVACY"
    OnboardingStep.PAIRING -> "LINK"
    OnboardingStep.LOCKED_IN -> "ONLINE"
}

private fun ringModeFor(step: OnboardingStep, conn: ConnectionState): PulseRingMode = when {
    conn is ConnectionState.Connected -> PulseRingMode.LockedIn
    conn is ConnectionState.Failed -> PulseRingMode.Error
    conn is ConnectionState.Connecting || conn is ConnectionState.Handshaking -> PulseRingMode.Thinking
    step == OnboardingStep.PAIRING -> PulseRingMode.Scanning
    else -> PulseRingMode.Idle
}
