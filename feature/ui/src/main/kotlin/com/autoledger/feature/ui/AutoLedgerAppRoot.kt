package com.autoledger.feature.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.autoledger.feature.ui.components.HyperGlassSurface
import com.autoledger.feature.ui.components.HyperOsBackdrop
import com.autoledger.feature.ui.components.TranStarPanelCard
import com.autoledger.feature.ui.components.hyperGlassContainerColor
import com.autoledger.feature.ui.onboarding.AppSection
import com.autoledger.feature.ui.onboarding.LedgerWalkthroughOverlay
import com.autoledger.feature.ui.onboarding.OnboardingRepository
import com.autoledger.feature.ui.onboarding.SectionCoachDialog
import com.autoledger.feature.ui.onboarding.WelcomeOnboardingDialog
import com.autoledger.feature.ui.overlay.QuickConfirmBannerState
import com.autoledger.feature.ui.overlay.QuickConfirmNotifier
import com.autoledger.feature.ui.screen.DraftBoxScreen
import com.autoledger.feature.ui.screen.HealthAndBackupScreen
import com.autoledger.feature.ui.screen.LedgerScreen
import com.autoledger.feature.ui.screen.PersonalizationScreen
import com.autoledger.feature.ui.theme.AppearanceRepository
import com.autoledger.feature.ui.theme.AutoLedgerTheme

private data class NavTab(
    val label: String,
    val section: AppSection,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

@Composable
fun AutoLedgerAppRoot(
    quickConfirmNotifier: QuickConfirmNotifier,
    appearanceRepository: AppearanceRepository,
    onboardingRepository: OnboardingRepository,
    ocrBannerMessage: String? = null,
    onDismissOcrBanner: () -> Unit = {},
    pendingOpenTxId: String? = null,
    onConsumedOpenTx: () -> Unit = {},
) {
    val tabs = listOf(
        NavTab("账单", AppSection.LEDGER, Icons.AutoMirrored.Rounded.ReceiptLong, Icons.AutoMirrored.Outlined.ReceiptLong),
        NavTab("预授权", AppSection.DRAFT_BOX, Icons.Rounded.Inbox, Icons.Outlined.Inbox),
        NavTab("个性化", AppSection.PERSONALIZATION, Icons.Rounded.Palette, Icons.Outlined.Palette),
        NavTab("设置", AppSection.SETTINGS, Icons.Rounded.Tune, Icons.Outlined.Tune),
    )
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var bannerOpenTxId by remember { mutableStateOf<String?>(null) }
    var ledgerToolbarBounds by remember { mutableStateOf<Map<Int, Rect>>(emptyMap()) }
    var csvImportTrigger by remember { mutableIntStateOf(0) }
    val effectiveOpenTxId = pendingOpenTxId ?: bannerOpenTxId
    val activeBanner by quickConfirmNotifier.activeBanner.collectAsState()
    val appearance by appearanceRepository.config.collectAsState()
    val onboardingState by onboardingRepository.state.collectAsState()

    LaunchedEffect(effectiveOpenTxId) {
        if (!effectiveOpenTxId.isNullOrBlank()) {
            selectedTab = 0
        }
    }

    AutoLedgerTheme(appearance = appearance) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 全屏 HyperOS 弥散光感 / 自定义壁纸背景
            HyperOsBackdrop(appearance = appearance)

            Scaffold(
                containerColor = Color.Transparent,
                bottomBar = {
                    if (appearance.glassEnabled && appearance.floatingGlassNavBar) {
                        HyperOsFloatingGlassNavBar(
                            tabs = tabs,
                            selectedTab = selectedTab,
                            onSelectTab = { selectedTab = it },
                        )
                    } else {
                        NavigationBar(
                            containerColor = hyperGlassContainerColor(
                                solidFallback = MaterialTheme.colorScheme.surfaceContainerLow,
                                elevated = true,
                            ),
                            tonalElevation = 0.dp,
                        ) {
                            tabs.forEachIndexed { idx, tab ->
                                val selected = selectedTab == idx
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { selectedTab = idx },
                                    icon = {
                                        Icon(
                                            if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label,
                                        )
                                    },
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    AnimatedVisibility(
                        visible = activeBanner != null,
                        enter = expandVertically() + fadeIn(tween(220)) + scaleIn(initialScale = 0.94f),
                        exit = shrinkVertically() + fadeOut(tween(160)) + scaleOut(targetScale = 0.94f),
                    ) {
                        activeBanner?.let { banner ->
                            FloatingQuickConfirmCard(
                                banner = banner,
                                onOpenCategory = {
                                    selectedTab = 0
                                    bannerOpenTxId = banner.transaction.id
                                    quickConfirmNotifier.dismissBanner()
                                },
                                onDismiss = quickConfirmNotifier::dismissBanner,
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = !ocrBannerMessage.isNullOrBlank(),
                        enter = expandVertically() + fadeIn(tween(220)) + scaleIn(initialScale = 0.94f),
                        exit = shrinkVertically() + fadeOut(tween(160)) + scaleOut(targetScale = 0.94f),
                    ) {
                        if (!ocrBannerMessage.isNullOrBlank()) {
                            TranStarPanelCard(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                                highlighted = true,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = ocrBannerMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = onDismissOcrBanner) { Text("关闭") }
                                }
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = selectedTab,
                        modifier = Modifier.weight(1f),
                        transitionSpec = {
                            val forward = targetState > initialState
                            val enterSlide = slideInHorizontally(
                                animationSpec = tween(durationMillis = 260),
                                initialOffsetX = { width -> if (forward) (width * 0.08f).toInt() else -(width * 0.08f).toInt() },
                            )
                            val exitSlide = slideOutHorizontally(
                                animationSpec = tween(durationMillis = 180),
                                targetOffsetX = { width -> if (forward) -(width * 0.06f).toInt() else (width * 0.06f).toInt() },
                            )
                            (enterSlide + fadeIn(tween(240)) + scaleIn(initialScale = 0.975f, animationSpec = tween(260))) togetherWith
                                (exitSlide + fadeOut(tween(160)) + scaleOut(targetScale = 0.985f, animationSpec = tween(180)))
                        },
                        label = "tabPageTransition",
                    ) { tab ->
                        when (tab) {
                            0 -> LedgerScreen(
                                onOpenDraftBox = { selectedTab = 1 },
                                focusTransactionId = effectiveOpenTxId,
                                onConsumedFocusTransaction = {
                                    onConsumedOpenTx()
                                    bannerOpenTxId = null
                                },
                                onToolbarButtonBoundsChanged = { idx, rect ->
                                    if (ledgerToolbarBounds[idx] != rect) {
                                        ledgerToolbarBounds = ledgerToolbarBounds + (idx to rect)
                                    }
                                },
                                triggerCsvImportToken = csvImportTrigger,
                            )
                            1 -> DraftBoxScreen()
                            2 -> PersonalizationScreen()
                            3 -> HealthAndBackupScreen(
                                onReplayOnboarding = {
                                    onboardingRepository.resetAllGuides()
                                    selectedTab = 0
                                },
                            )
                        }
                    }
                }
            }

            if (!onboardingState.welcomeCompleted) {
                WelcomeOnboardingDialog(
                    onGoToSettings = {
                        onboardingRepository.completeWelcome()
                        selectedTab = 3
                    },
                    onStartBrowsing = {
                        onboardingRepository.completeWelcome()
                    },
                )
            } else {
                val activeSection = tabs.getOrNull(selectedTab)?.section
                if (activeSection != null && activeSection !in onboardingState.seenSections) {
                    if (activeSection == AppSection.LEDGER) {
                        LedgerWalkthroughOverlay(
                            toolbarButtonBounds = ledgerToolbarBounds,
                            onDismiss = { onboardingRepository.markSectionSeen(AppSection.LEDGER) },
                            onStartBillImport = {
                                onboardingRepository.markSectionSeen(AppSection.LEDGER)
                                csvImportTrigger += 1
                            },
                        )
                    } else {
                        SectionCoachDialog(
                            section = activeSection,
                            onDismiss = { onboardingRepository.markSectionSeen(activeSection) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 仿 HyperOS 悬浮胶囊毛玻璃底部导航栏。
 */
@Composable
private fun HyperOsFloatingGlassNavBar(
    tabs: List<NavTab>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        HyperGlassSurface(
            shape = RoundedCornerShape(30.dp),
            solidFallbackColor = colors.surfaceContainerLow,
            elevated = true,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val selected = selectedTab == idx
                    val pillColor by animateColorAsState(
                        targetValue = if (selected) {
                            colors.primaryContainer.copy(alpha = 0.78f)
                        } else {
                            Color.Transparent
                        },
                        label = "navPill",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                        label = "navContent",
                    )
                    val capsuleScale by animateFloatAsState(
                        targetValue = if (selected) 1.04f else 0.96f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        label = "navCapsuleScale",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer {
                                scaleX = capsuleScale
                                scaleY = capsuleScale
                            }
                            .clip(RoundedCornerShape(22.dp))
                            .background(pillColor)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelectTab(idx) },
                            )
                            .padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = tab.label,
                            tint = contentColor,
                            modifier = Modifier.size(21.dp),
                        )
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingQuickConfirmCard(
    banner: QuickConfirmBannerState,
    onOpenCategory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tx = banner.transaction
    TranStarPanelCard(
        modifier = Modifier
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .clickable(onClick = onOpenCategory),
        highlighted = true,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    banner.badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${tx.merchantName.ifBlank { "未命名商户" }} · ${tx.originalAmount.toPlainString()}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    }
}
