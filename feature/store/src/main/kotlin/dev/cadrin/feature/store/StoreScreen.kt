package dev.cadrin.feature.store

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import dev.cadrin.core.model.ConnectionState
import dev.cadrin.core.model.CuratedStoreCatalog
import dev.cadrin.core.model.CuratedWatchApp
import dev.cadrin.core.model.EssentialFeatureKey
import dev.cadrin.core.model.InstalledAppSlot
import dev.cadrin.core.model.StoreCategory
import dev.cadrin.core.model.WatchStorageAnalyzer
import dev.cadrin.core.model.WeatherPresets

@Composable
fun StoreScreen(
    modifier: Modifier = Modifier,
    viewModel: StoreViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val motion = CadrinTheme.motion

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshBridges()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val inspected = state.inspectedApp
    BackHandler(enabled = inspected != null) {
        viewModel.dismissDetail()
    }

    Box(modifier = modifier.fillMaxSize()) {
        StoreCatalogList(
            state = state,
            onSelectCategory = viewModel::selectCategory,
            onInspectApp = viewModel::inspectApp,
            onQuickInstall = viewModel::installApp,
            onRemoveSlot = viewModel::removeWatchSlot,
            onRefreshWatch = viewModel::refreshWatchApps,
            onReconnectWatch = viewModel::reconnectWatch,
            onConnectDemo = viewModel::connectDemoWatch,
            onClearStatus = viewModel::clearStatusReadout,
        )

        AnimatedVisibility(
            visible = inspected != null,
            enter = fadeIn(motion.panelSpring()) + slideInVertically(motion.panelSpring()) { it / 6 },
            exit = fadeOut(motion.snapSpring()) + slideOutVertically(motion.snapSpring()) { it / 6 },
        ) {
            if (inspected != null) {
                AppDetailSheet(
                    app = inspected,
                    state = state,
                    viewModel = viewModel,
                    onBack = viewModel::dismissDetail,
                )
            }
        }
    }
}

@Composable
private fun StoreCatalogList(
    state: StoreUiState,
    onSelectCategory: (StoreCategory) -> Unit,
    onInspectApp: (CuratedWatchApp) -> Unit,
    onQuickInstall: (CuratedWatchApp) -> Unit,
    onRemoveSlot: (Int, String) -> Unit,
    onRefreshWatch: () -> Unit,
    onReconnectWatch: () -> Unit,
    onConnectDemo: () -> Unit,
    onClearStatus: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    val connectedState = state.connectionState as? ConnectionState.Connected
    val isConnected = connectedState != null
    val isInstalledTab = state.selectedCategory == StoreCategory.INSTALLED
    val featuredApp = if (isInstalledTab) null else state.visibleApps.firstOrNull()
    val remainingApps = if (isInstalledTab) state.visibleApps else state.visibleApps.drop(1)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = spacing.md),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        item(key = "store_header") {
            Spacer(Modifier.height(spacing.xs))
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
                        text = "Store",
                        style = typography.displaySection,
                        color = colors.inkPrimary,
                    )
                    Text(
                        text = "Curated watch apps · < 250 KB",
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
                TelemetryChip(
                    text = if (isConnected) {
                        "${WatchStorageAnalyzer.formatBytes(state.storageBreakdown.freeBytes)} FREE"
                    } else {
                        "OFFLINE"
                    },
                    status = if (isConnected) TelemetryStatus.ONLINE else TelemetryStatus.IDLE,
                )
            }
        }

        item(key = "category_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xxs),
            ) {
                StoreCategory.entries.forEach { category ->
                    val selected = category == state.selectedCategory
                    val label = if (category == StoreCategory.INSTALLED && state.installedSlots.isNotEmpty()) {
                        "${category.label} (${state.installedSlots.size})"
                    } else {
                        category.label
                    }
                    CategoryPill(
                        label = label,
                        selected = selected,
                        onClick = {
                            haptics?.detentTick()
                            onSelectCategory(category)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        state.statusReadout?.let { readout ->
            item(key = "store_status_banner") {
                InstallStatusBanner(
                    readout = readout,
                    onDismiss = onClearStatus,
                )
            }
        }

        if (!isConnected) {
            item(key = "offline_banner") {
                InstrumentCard(
                    indexLabel = "LINK",
                    title = "NO WATCH CONNECTED",
                ) {
                    Text(
                        text = if (state.hasPairedWatch) {
                            "Connect your paired watch to see apps installed on your wrist, or test installs with Demo Watch."
                        } else {
                            "Preview every watch app live below, or start Demo Watch to test 9.0 MB slot installs immediately."
                        },
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                    if (state.hasPairedWatch) {
                        TactileActionButton(
                            label = "Connect Paired Watch",
                            onClick = onReconnectWatch,
                            tone = TactileButtonTone.SIGNAL,
                        )
                    }
                    TactileActionButton(
                        label = "Link Demo Watch",
                        onClick = onConnectDemo,
                        tone = TactileButtonTone.MONOCHROME,
                    )
                }
            }
        } else if (isInstalledTab || state.selectedCategory == StoreCategory.ALL) {
            item(key = "installed_on_watch_card") {
                InstalledOnWatchCard(
                    slots = state.installedSlots,
                    totalSlots = state.storageBreakdown.totalSlots,
                    isDemoMode = connectedState.isDemoMode,
                    hasLoader = connectedState.loader != null,
                    onInspectApp = onInspectApp,
                    onRemoveSlot = onRemoveSlot,
                    onRefresh = onRefreshWatch,
                )
            }
        }

        if (featuredApp != null) {
            item(key = "featured_${featuredApp.id}") {
                FeaturedSpotlightCard(
                    app = featuredApp,
                    isInstalled = featuredApp.id in state.installedCuratedIds,
                    progress = state.installProgress[featuredApp.id],
                    state = state,
                    onInspect = { onInspectApp(featuredApp) },
                    onInstall = { onQuickInstall(featuredApp) },
                )
            }
        }

        if (!isInstalledTab || remainingApps.isNotEmpty()) {
            item(key = "catalog_label") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isInstalledTab) "INSTALLED CATALOG APPS" else "VERIFIED 60 HZ CATALOG",
                        style = typography.labelEngraved,
                        color = colors.inkSecondary,
                    )
                    Text(
                        text = "${state.visibleApps.size} APPS · < ${CuratedStoreCatalog.MAX_CURATED_SIZE_KB}KB",
                        style = typography.labelEngraved,
                        color = colors.inkTertiary,
                    )
                }
            }
        }

        items(items = remainingApps, key = { it.id }) { app ->
            CuratedAppRowCard(
                app = app,
                isInstalled = app.id in state.installedCuratedIds,
                progress = state.installProgress[app.id],
                state = state,
                onClick = { onInspectApp(app) },
            )
        }

        item(key = "store_footer_space") {
            Spacer(Modifier.height(spacing.md))
        }
    }
}

@Composable
private fun InstalledOnWatchCard(
    slots: List<InstalledAppSlot>,
    totalSlots: Int,
    isDemoMode: Boolean,
    hasLoader: Boolean,
    onInspectApp: (CuratedWatchApp) -> Unit,
    onRemoveSlot: (Int, String) -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    InstrumentCard(
        indexLabel = "WATCH",
        title = "ON YOUR WATCH (${slots.size}/$totalSlots)",
        trailing = if (!isDemoMode) {
            {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.chipHeight, minHeight = spacing.chipHeight)
                        .clip(shapes.pill)
                        .background(colors.recessed)
                        .border(spacing.hairline, colors.borderHairline, shapes.pill)
                        .clickable(role = Role.Button) {
                            haptics?.detentTick()
                            onRefresh()
                        }
                        .padding(spacing.xs),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = CadrinIcons.Refresh,
                        contentDescription = "Refresh watch slots",
                        tint = colors.inkPrimary,
                        modifier = Modifier.size(spacing.iconSmall),
                    )
                }
            }
        } else {
            null
        },
    ) {
        if (!hasLoader) {
            Text(
                text = "Stock firmware detected or loader probe timed out. Tap refresh to re-read slots.",
                style = typography.bodyCompact,
                color = colors.inkSecondary,
            )
        } else if (slots.isEmpty()) {
            Text(
                text = "No apps installed on your watch yet. Pick any WP2A app below to install.",
                style = typography.bodyCompact,
                color = colors.inkSecondary,
            )
        } else {
            slots.forEachIndexed { idx, slot ->
                if (idx > 0) HairlineDivider()
                val curated = CuratedStoreCatalog.findByPackage(slot.packageName)
                val displayTitle = curated?.name ?: slot.packageName
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (curated != null) {
                                Modifier.clickable(role = Role.Button) {
                                    haptics?.detentTick()
                                    onInspectApp(curated)
                                }
                            } else {
                                Modifier
                            },
                        )
                        .padding(vertical = spacing.xxs),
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
                                text = "SLOT %02d".format(slot.slot),
                                style = typography.labelEngraved,
                                color = colors.signalPrimary,
                            )
                            Text(
                                text = displayTitle,
                                style = typography.titleCard,
                                color = colors.inkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "v${slot.versionCode}",
                                style = typography.labelEngraved,
                                color = colors.inkTertiary,
                            )
                        }
                        if (!slot.packageName.equals(displayTitle, ignoreCase = true)) {
                            Text(
                                text = "PKG: ${slot.packageName} · Tap to update or inspect",
                                style = typography.labelEngraved,
                                color = colors.inkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = spacing.minTouchTarget, minHeight = spacing.minTouchTarget)
                            .clip(shapes.control)
                            .background(colors.recessed)
                            .border(spacing.hairline, colors.borderHairline, shapes.control)
                            .clickable(role = Role.Button) {
                                haptics?.mechanicalClick()
                                onRemoveSlot(slot.slot, displayTitle)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = CadrinIcons.Trash,
                            contentDescription = "Remove $displayTitle",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(spacing.iconSmall),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeaturedSpotlightCard(
    app: CuratedWatchApp,
    isInstalled: Boolean,
    progress: Float?,
    state: StoreUiState,
    onInspect: () -> Unit,
    onInstall: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    InstrumentCard(
        indexLabel = "FEATURED",
        title = app.accentTag,
        trailing = {
            Text(
                text = when {
                    isInstalled -> "Installed"
                    app.hasRealBinary -> "Ready · v${app.versionName}"
                    else -> "Coming soon"
                },
                style = typography.labelEngraved,
                color = when {
                    isInstalled -> colors.statusOk
                    app.hasRealBinary -> colors.signalPrimary
                    else -> colors.inkTertiary
                },
            )
        },
        modifier = Modifier.clickable(
            role = Role.Button,
            onClick = {
                haptics?.detentTick()
                onInspect()
            },
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            WatchBezelStage(
                ringMode = if (progress != null) PulseRingMode.Thinking else PulseRingMode.LockedIn,
                diameter = spacing.bezelStoreHeroSize,
            ) {
                StoreWatchPreviewCanvas(
                    previewKind = app.previewKind,
                    navState = state.navState,
                    mediaState = state.mediaState,
                    weatherState = state.weatherState,
                    storageBreakdown = state.storageBreakdown,
                    compact = false,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    text = app.name,
                    style = typography.displaySection,
                    color = colors.inkPrimary,
                )
                Text(
                    text = app.tagline,
                    style = typography.bodyCompact,
                    color = colors.inkSecondary,
                )
                QualityBadge(
                    fpsLabel = app.fpsLabel,
                    sizeLabel = app.sizeLabel,
                    batteryLabel = app.batteryImpact.label,
                )
            }

            if (progress != null) {
                EngravedMeter(fraction = progress, segments = 16)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                TactileActionButton(
                    label = "Live Preview",
                    onClick = onInspect,
                    tone = TactileButtonTone.GHOST,
                    modifier = Modifier.weight(1f),
                )
                TactileActionButton(
                    label = when {
                        progress != null -> "Installing ${(progress * 100f).toInt()}%…"
                        !app.hasRealBinary && !isInstalled -> "Coming Soon"
                        isInstalled -> "Re-Install"
                        else -> "Install"
                    },
                    onClick = onInstall,
                    enabled = (app.hasRealBinary || isInstalled) && progress == null,
                    busy = progress != null,
                    tone = when {
                        !app.hasRealBinary && !isInstalled -> TactileButtonTone.GHOST
                        isInstalled -> TactileButtonTone.MONOCHROME
                        else -> TactileButtonTone.SIGNAL
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CuratedAppRowCard(
    app: CuratedWatchApp,
    isInstalled: Boolean,
    progress: Float?,
    state: StoreUiState,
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
            .clickable(
                role = Role.Button,
                onClick = {
                    haptics?.detentTick()
                    onClick()
                },
            ),
        shape = shapes.module,
        color = colors.panel,
        border = BorderStroke(spacing.hairline, colors.borderHairline),
    ) {
        Column(
            modifier = Modifier.padding(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                WatchBezelStage(
                    ringMode = if (isInstalled) PulseRingMode.LockedIn else PulseRingMode.Idle,
                    diameter = spacing.bezelStoreThumbSize,
                ) {
                    StoreWatchPreviewCanvas(
                        previewKind = app.previewKind,
                        navState = state.navState,
                        mediaState = state.mediaState,
                        weatherState = state.weatherState,
                        storageBreakdown = state.storageBreakdown,
                        compact = true,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = app.accentTag,
                            style = typography.labelEngraved,
                            color = colors.signalPrimary,
                        )
                        Text(
                            text = when {
                                progress != null -> "${(progress * 100f).toInt()}%"
                                isInstalled -> "Installed"
                                app.hasRealBinary -> "Ready"
                                else -> "Soon"
                            },
                            style = typography.labelEngraved,
                            color = when {
                                progress != null -> colors.signalPrimary
                                isInstalled -> colors.statusOk
                                app.hasRealBinary -> colors.signalPrimary
                                else -> colors.inkTertiary
                            },
                        )
                    }
                    Text(
                        text = app.name,
                        style = typography.titleCard,
                        color = colors.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.tagline,
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    QualityBadge(
                        fpsLabel = app.fpsLabel,
                        sizeLabel = app.sizeLabel,
                        batteryLabel = app.batteryImpact.label,
                    )
                }
            }

            if (progress != null) {
                EngravedMeter(fraction = progress, segments = 16)
            }
        }
    }
}

@Composable
private fun AppDetailSheet(
    app: CuratedWatchApp,
    state: StoreUiState,
    viewModel: StoreViewModel,
    onBack: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    val isInstalled = app.id in state.installedCuratedIds
    val progress = state.installProgress[app.id]
    val canFit = CuratedStoreCatalog.canFitOnWatch(app, state.storageBreakdown)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.md, vertical = spacing.sm),
        verticalArrangement = Arrangement.spacedBy(spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Detail Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = spacing.minTouchTarget, minHeight = spacing.minTouchTarget)
                    .clip(shapes.control)
                    .background(colors.panel)
                    .border(spacing.hairline, colors.borderHairline, shapes.control)
                    .clickable(
                        role = Role.Button,
                        onClick = {
                            haptics?.detentTick()
                            onBack()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CadrinIcons.ArrowBack,
                    contentDescription = "Back to Store",
                    tint = colors.inkPrimary,
                    modifier = Modifier.size(spacing.iconSize),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.accentTag,
                    style = typography.labelEngraved,
                    color = colors.signalPrimary,
                )
                Text(
                    text = app.name,
                    style = typography.displaySection,
                    color = colors.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            TelemetryChip(
                text = when {
                    isInstalled -> "INSTALLED"
                    app.hasRealBinary -> "WP2A · v${app.versionName}"
                    else -> "COMING SOON"
                },
                status = when {
                    isInstalled -> TelemetryStatus.ONLINE
                    app.hasRealBinary -> TelemetryStatus.ACTIVE
                    else -> TelemetryStatus.WARNING
                },
            )
        }

        // Live 1:1 Circular Watch Preview
        WatchBezelStage(
            ringMode = when {
                progress != null -> PulseRingMode.Thinking
                isInstalled -> PulseRingMode.LockedIn
                else -> PulseRingMode.Idle
            },
            diameter = spacing.bezelDetailSize,
        ) {
            StoreWatchPreviewCanvas(
                previewKind = app.previewKind,
                navState = state.navState,
                mediaState = state.mediaState,
                weatherState = state.weatherState,
                storageBreakdown = state.storageBreakdown,
                compact = false,
            )
        }

        // Quality Scorecard & 9.0 MB Budget Impact
        InstrumentCard(
            indexLabel = "QUALITY",
            title = "MEASURED HARDWARE BUDGET",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricColumn(label = "FRAME RATE", value = "${app.measuredFps} HZ")
                MetricColumn(label = "FLASH SIZE", value = app.sizeLabel)
                MetricColumn(label = "BATTERY", value = app.batteryImpact.label)
                MetricColumn(
                    label = "FIT",
                    value = if (canFit) "OK" else "FULL",
                    highlight = !canFit,
                )
            }
            HairlineDivider()
            Text(
                text = app.description,
                style = typography.bodyCompact,
                color = colors.inkSecondary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                app.highlights.forEach { bullet ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = spacing.xs - spacing.xxs / 2)
                                .size(spacing.dotCellSmall)
                                .clip(shapes.pill)
                                .background(colors.signalPrimary),
                        )
                        Text(
                            text = bullet,
                            style = typography.bodyCompact,
                            color = colors.inkPrimary,
                        )
                    }
                }
            }
        }

        // Live Working Essential Runtime Panel (for all 5 Essentials)
        app.essentialKey?.let { key ->
            EssentialControlPanel(
                key = key,
                state = state,
                viewModel = viewModel,
            )
        }

        // Inline Status Readout & Install Action
        state.statusReadout?.let { readout ->
            InstallStatusBanner(
                readout = readout,
                onDismiss = viewModel::clearStatusReadout,
            )
        }

        if (progress != null) {
            EngravedMeter(fraction = progress, segments = 20)
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            if (isInstalled) {
                TactileActionButton(
                    label = if (progress != null) {
                        "Updating ${(progress * 100f).toInt()}%…"
                    } else if (app.hasRealBinary) {
                        "Re-Install WP2A · ${app.sizeLabel}"
                    } else {
                        "Binary Not Built"
                    },
                    onClick = { viewModel.installApp(app) },
                    busy = progress != null,
                    enabled = app.hasRealBinary && progress == null,
                    tone = TactileButtonTone.MONOCHROME,
                )
                TactileActionButton(
                    label = "Remove from Watch (${app.sizeLabel})",
                    onClick = {
                        haptics?.refusalDoubleTap()
                        viewModel.uninstallApp(app)
                    },
                    enabled = progress == null,
                    tone = TactileButtonTone.GHOST,
                )
            } else if (!app.hasRealBinary) {
                InstrumentCard(
                    indexLabel = "BINARY",
                    title = "COMING SOON · BINARY NOT BUILT",
                ) {
                    Text(
                        text = "${app.name} does not have a compiled .wp2app binary bundled in assets/watch-apps/ yet. Install is disabled until the native watch build is compiled.",
                        style = typography.bodyCompact,
                        color = colors.inkSecondary,
                    )
                }
                TactileActionButton(
                    label = "Coming Soon · Binary Not Built",
                    onClick = {},
                    enabled = false,
                    tone = TactileButtonTone.GHOST,
                )
            } else {
                TactileActionButton(
                    label = if (progress != null) {
                        "Installing ${(progress * 100f).toInt()}% · ${app.sizeLabel}"
                    } else {
                        "Install to Watch · ${app.sizeLabel}"
                    },
                    onClick = {
                        haptics?.lockInChord()
                        viewModel.installApp(app)
                    },
                    busy = progress != null,
                    enabled = canFit && progress == null,
                    tone = TactileButtonTone.SIGNAL,
                )
            }
        }

        Spacer(Modifier.height(spacing.md))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EssentialControlPanel(
    key: EssentialFeatureKey,
    state: StoreUiState,
    viewModel: StoreViewModel,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val context = LocalContext.current
    val haptics = LocalCadrinHaptics.current

    when (key) {
        EssentialFeatureKey.NAV -> InstrumentCard(
            indexLabel = "Maps",
            title = "Google Maps Turn-by-Turn",
            trailing = {
                TelemetryChip(
                    text = if (state.notificationAccessGranted) "Connected" else "Setup",
                    status = if (state.notificationAccessGranted) TelemetryStatus.ONLINE else TelemetryStatus.WARNING,
                )
            },
        ) {
            Text(
                text = if (state.navState.active) {
                    "${state.navState.maneuver.label} · ${state.navState.distanceLabel} · ${state.navState.instruction}"
                } else {
                    "Enable Notification Access once, then open Google Maps and start any route. Turns mirror cleanly below your watch clock."
                },
                style = typography.bodyCompact,
                color = colors.inkPrimary,
            )
            if (!state.notificationAccessGranted) {
                TactileActionButton(
                    label = "1. Enable Notification Access",
                    onClick = {
                        runCatching { context.startActivity(viewModel.notificationAccessSettingsIntent()) }
                    },
                    tone = TactileButtonTone.SIGNAL,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                TactileActionButton(
                    label = "Open Google Maps",
                    onClick = {
                        runCatching { context.startActivity(viewModel.openGoogleMapsIntent()) }
                    },
                    tone = TactileButtonTone.MONOCHROME,
                    modifier = Modifier.weight(1f),
                )
                TactileActionButton(
                    label = "Test Turn",
                    onClick = viewModel::simulateNavTurn,
                    tone = TactileButtonTone.GHOST,
                    modifier = Modifier.weight(0.8f),
                )
            }
        }

        EssentialFeatureKey.WHATSAPP,
        EssentialFeatureKey.TELEGRAM -> {
            val isWhatsApp = key == EssentialFeatureKey.WHATSAPP
            val appName = if (isWhatsApp) "WhatsApp" else "Telegram"
            val filteredThreads = state.quickReplyThreads.filter { thread ->
                val lbl = thread.appLabel.lowercase()
                if (isWhatsApp) lbl.startsWith("whatsapp") || lbl.startsWith("wa")
                else lbl.startsWith("telegram") || lbl.startsWith("tg")
            }.take(5)
            var selectedThreadKey by remember(filteredThreads) {
                mutableStateOf(filteredThreads.firstOrNull()?.key)
            }
            InstrumentCard(
                indexLabel = if (isWhatsApp) "WA" else "TG",
                title = "$appName Link & Inbox",
                trailing = {
                    TelemetryChip(
                        text = if (state.notificationAccessGranted) "Linked" else "Setup",
                        status = if (state.notificationAccessGranted) TelemetryStatus.ONLINE else TelemetryStatus.WARNING,
                    )
                },
            ) {
                Text(
                    text = if (state.notificationAccessGranted) {
                        "Up to 5 recent $appName chats sync to your watch automatically. Tap any chat on your wrist to read and quick-reply."
                    } else {
                        "Scan the QR code inside $appName on your watch, then enable Notification Access below to connect your $appName inbox."
                    },
                    style = typography.bodyCompact,
                    color = colors.inkSecondary,
                )
                if (!state.notificationAccessGranted) {
                    TactileActionButton(
                        label = "Enable Notification Access",
                        onClick = {
                            runCatching { context.startActivity(viewModel.notificationAccessSettingsIntent()) }
                        },
                        tone = TactileButtonTone.SIGNAL,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    TactileActionButton(
                        label = "Open $appName",
                        onClick = {
                            runCatching { context.startActivity(viewModel.openMessagingAppIntent(isWhatsApp)) }
                        },
                        tone = TactileButtonTone.MONOCHROME,
                        modifier = Modifier.weight(1f),
                    )
                    TactileActionButton(
                        label = "Sync Chats",
                        onClick = { viewModel.syncChatsToWatch(appName) },
                        tone = TactileButtonTone.GHOST,
                        modifier = Modifier.weight(0.9f),
                    )
                }

                if (filteredThreads.isNotEmpty()) {
                    Text(
                        text = "Active Chats (${filteredThreads.size})",
                        style = typography.labelEngraved,
                        color = colors.inkTertiary,
                    )
                    filteredThreads.forEach { thread ->
                        val active = thread.key == selectedThreadKey
                        Surface(
                            shape = shapes.control,
                            color = if (active) colors.elevated else colors.recessed,
                            border = BorderStroke(
                                spacing.hairline,
                                if (active) colors.signalPrimary else colors.borderHairline,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.RadioButton) {
                                    haptics?.detentTick()
                                    selectedThreadKey = thread.key
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(spacing.sm),
                                verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                            ) {
                                Text(
                                    text = "${thread.appLabel} · ${thread.sender}",
                                    style = typography.labelEngraved,
                                    color = colors.signalPrimary,
                                )
                                Text(
                                    text = thread.messagePreview,
                                    style = typography.bodyCompact,
                                    color = colors.inkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Quick Replies",
                    style = typography.labelEngraved,
                    color = colors.inkTertiary,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    state.quickReplyPresets.forEach { preset ->
                        PresetActionChip(
                            label = preset,
                            selected = false,
                            onClick = {
                                haptics?.mechanicalClick()
                                viewModel.sendQuickReply(selectedThreadKey, preset, targetAppLabel = appName)
                            },
                        )
                    }
                }
            }
        }

        EssentialFeatureKey.WEATHER -> InstrumentCard(
            indexLabel = "LIVE",
            title = "OPEN-METEO HTTPS FORECAST",
            trailing = {
                TelemetryChip(
                    text = if (state.weatherState.isLive) "LIVE" else "PRESET",
                    status = if (state.weatherState.isLive) TelemetryStatus.ONLINE else TelemetryStatus.IDLE,
                )
            },
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricColumn(label = "TEMP", value = "${state.weatherState.tempC}°C")
                MetricColumn(label = "FEELS", value = "${state.weatherState.feelsLikeC}°C")
                MetricColumn(label = "RAIN", value = "${state.weatherState.precipChancePct}%")
                MetricColumn(label = "WIND", value = "${state.weatherState.windKmh} KM/H")
            }
            HairlineDivider()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                WeatherPresets.cities.forEach { city ->
                    PresetActionChip(
                        label = city.shortCode,
                        selected = city.id == state.selectedWeatherCity.id,
                        onClick = {
                            haptics?.detentTick()
                            viewModel.selectWeatherCity(city)
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                TactileActionButton(
                    label = if (state.isFetchingWeather) "Fetching…" else "Fetch Live",
                    onClick = viewModel::fetchLiveWeather,
                    busy = state.isFetchingWeather,
                    tone = TactileButtonTone.MONOCHROME,
                    modifier = Modifier.weight(1f),
                )
                TactileActionButton(
                    label = "Push to Watch",
                    onClick = viewModel::pushWeatherToWatch,
                    tone = TactileButtonTone.GHOST,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        EssentialFeatureKey.STORAGE -> InstrumentCard(
            indexLabel = "9.0 MB",
            title = "LIVE FLASH AUDIT",
            trailing = {
                Text(
                    text = "${state.storageBreakdown.usedSlots}/${state.storageBreakdown.totalSlots} SLOTS",
                    style = typography.labelEngraved,
                    color = colors.statusOk,
                )
            },
        ) {
            EngravedMeter(fraction = state.storageBreakdown.usedFraction, segments = 20)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricColumn(
                    label = "USED",
                    value = WatchStorageAnalyzer.formatBytes(state.storageBreakdown.usedBytes),
                )
                MetricColumn(
                    label = "FREE",
                    value = WatchStorageAnalyzer.formatBytes(state.storageBreakdown.freeBytes),
                )
                MetricColumn(
                    label = "APPS",
                    value = WatchStorageAnalyzer.formatBytes(state.storageBreakdown.appsBytes),
                )
            }
            val suggestion = state.storageBreakdown.suggestion
            if (suggestion != null) {
                TactileActionButton(
                    label = "Reclaim ${WatchStorageAnalyzer.formatBytes(suggestion.reclaimableBytes)}",
                    onClick = viewModel::reclaimUnusedFlash,
                    tone = TactileButtonTone.SIGNAL,
                )
            }
        }
    }
}

@Composable
private fun CategoryPill(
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
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PresetActionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography

    Box(
        modifier = Modifier
            .defaultMinSize(minHeight = spacing.chipHeight)
            .clip(shapes.control)
            .background(if (selected) colors.signalPrimary else colors.recessed)
            .border(
                width = spacing.hairline,
                color = if (selected) colors.signalPrimary else colors.borderHairline,
                shape = shapes.control,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = spacing.sm, vertical = spacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = typography.labelEngraved,
            color = if (selected) colors.signalOnPrimary else colors.inkPrimary,
            maxLines = 1,
        )
    }
}

@Composable
private fun InstallStatusBanner(
    readout: String,
    onDismiss: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    val isError = readout.startsWith("[ERROR") ||
        readout.startsWith("[BLOCKED") ||
        readout.startsWith("[UNABLE") ||
        readout.startsWith("[CLEANUP FAILED") ||
        readout.startsWith("[PUSH FAILED")
    val isSuccess = readout.startsWith("[INSTALLED") ||
        readout.startsWith("[REMOVED") ||
        readout.startsWith("[RECLAIMED")

    val borderColor = when {
        isError -> colors.statusError
        isSuccess -> colors.statusOk
        else -> colors.borderActive
    }
    val chipStatus = when {
        isError -> TelemetryStatus.ERROR
        isSuccess -> TelemetryStatus.ONLINE
        else -> TelemetryStatus.ACTIVE
    }
    val chipLabel = when {
        isError -> "INSTALL ERROR"
        isSuccess -> "CONFIRMED"
        else -> "BLE TRANSFER"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shapes.module,
        color = colors.panel,
        border = BorderStroke(spacing.hairline, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TelemetryChip(text = chipLabel, status = chipStatus)
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.chipHeight, minHeight = spacing.chipHeight)
                        .clip(shapes.control)
                        .clickable(
                            role = Role.Button,
                            onClick = {
                                haptics?.detentTick()
                                onDismiss()
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = CadrinIcons.Close,
                        contentDescription = "Dismiss status",
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(spacing.iconSmall),
                    )
                }
            }
            Text(
                text = readout,
                style = typography.bodyCompact,
                color = if (isError) colors.statusError else colors.inkPrimary,
            )
        }
    }
}
