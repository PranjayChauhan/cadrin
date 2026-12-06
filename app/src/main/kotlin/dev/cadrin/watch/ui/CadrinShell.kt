package dev.cadrin.watch.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cadrin.core.design.component.DotMatrixCanvas
import dev.cadrin.core.design.component.DotMatrixPattern
import dev.cadrin.core.design.component.HairlineDivider
import dev.cadrin.core.design.haptic.LocalCadrinHaptics
import dev.cadrin.core.design.icon.CadrinIcons
import dev.cadrin.core.design.theme.CadrinTheme
import dev.cadrin.core.model.JankSnapshot
import dev.cadrin.feature.ai.AiHubScreen
import dev.cadrin.feature.mirror.ControlRoomScreen
import dev.cadrin.feature.onboarding.OnboardingScreen
import dev.cadrin.feature.store.StoreScreen
import dev.cadrin.watch.MainViewModel

private enum class CadrinTab(
    val label: String,
    val icon: ImageVector,
) {
    WATCH(label = "Watch", icon = CadrinIcons.Watch),
    STORE(label = "Store", icon = CadrinIcons.Store),
    AI(label = "AI Hub", icon = CadrinIcons.AiHub),
}

@Composable
fun CadrinRoot(
    jankSnapshot: JankSnapshot,
    viewModel: MainViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val colors = CadrinTheme.colors

    if (!state.settingsLoaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas),
            contentAlignment = Alignment.Center,
        ) {
            DotMatrixCanvas(pattern = DotMatrixPattern.DIAL)
        }
        return
    }

    if (state.showPairingFlow) {
        OnboardingScreen(
            onFinished = viewModel::closePairingFlow,
        )
    } else {
        ControlRoomShell(
            jankSnapshot = jankSnapshot,
            onPairNew = viewModel::openPairingFlow,
        )
    }
}

@Composable
private fun ControlRoomShell(
    jankSnapshot: JankSnapshot,
    onPairNew: () -> Unit,
) {
    val colors = CadrinTheme.colors
    val motion = CadrinTheme.motion
    var selectedTab by rememberSaveable { mutableStateOf(CadrinTab.WATCH) }
    val mainViewModel: MainViewModel = hiltViewModel()
    val pendingDeepLink by mainViewModel.pendingDeepLinkAppId.collectAsStateWithLifecycle()

    LaunchedEffect(pendingDeepLink) {
        if (pendingDeepLink != null) {
            selectedTab = CadrinTab.STORE
        }
    }

    Scaffold(
        containerColor = colors.canvas,
        contentColor = colors.inkPrimary,
        bottomBar = {
            InstrumentBottomBar(
                selected = selectedTab,
                onSelect = { selectedTab = it },
            )
        },
    ) { innerPadding ->
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                fadeIn(motion.snapSpring()) togetherWith fadeOut(motion.snapSpring())
            },
            label = "cadrin_tab",
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) { tab ->
            when (tab) {
                CadrinTab.WATCH -> ControlRoomScreen(
                    jankSnapshot = jankSnapshot,
                    onOpenPairing = onPairNew,
                )

                CadrinTab.STORE -> StoreScreen()

                CadrinTab.AI -> AiHubScreen()
            }
        }
    }
}

@Composable
private fun InstrumentBottomBar(
    selected: CadrinTab,
    onSelect: (CadrinTab) -> Unit,
) {
    val colors = CadrinTheme.colors
    val spacing = CadrinTheme.spacing
    val shapes = CadrinTheme.shapes
    val typography = CadrinTheme.typography
    val haptics = LocalCadrinHaptics.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.panel)
            .navigationBarsPadding(),
    ) {
        HairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = spacing.barHeight)
                .padding(horizontal = spacing.xs, vertical = spacing.xs),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CadrinTab.entries.forEach { tab ->
                val isSelected = tab == selected
                val interactionSource = remember { MutableInteractionSource() }
                val iconTint by animateColorAsState(
                    targetValue = if (isSelected) colors.signalPrimary else colors.inkTertiary,
                    label = "tab_icon_tint",
                )
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) colors.inkPrimary else colors.inkTertiary,
                    label = "tab_label_color",
                )
                val pillBg by animateColorAsState(
                    targetValue = if (isSelected) colors.signalPrimary.copy(alpha = 0.14f) else colors.panel,
                    label = "tab_pill_bg",
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = spacing.minTouchTarget)
                        .clickable(
                            role = Role.Tab,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = {
                                if (!isSelected) {
                                    haptics?.detentTick()
                                    onSelect(tab)
                                }
                            },
                        )
                        .padding(vertical = spacing.xxs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(shapes.pill)
                            .background(pillBg)
                            .padding(horizontal = spacing.md, vertical = spacing.xxs + spacing.hairline),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = iconTint,
                            modifier = Modifier.size(spacing.iconSize),
                        )
                    }
                    Text(
                        text = tab.label,
                        style = typography.labelEngraved,
                        color = labelColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
