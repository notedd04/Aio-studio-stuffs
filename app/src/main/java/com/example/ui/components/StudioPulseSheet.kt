package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BrowserTabEntity
import com.example.data.DomainRuleEntity
import com.example.data.DownloadItemEntity
import com.example.data.RunAlertEntity
import com.example.network.GovernorMode
import com.example.network.QueuedRequestItem
import com.example.network.RequestAction
import com.example.network.TrafficEvent
import com.example.ui.CompareUiState
import com.example.ui.CuratedQuickSites
import com.example.ui.QuickSite
import com.example.ui.SheetTab
import com.example.ui.StudioPulseUiState
import com.example.ui.ToolsSubTab
import com.example.ui.theme.AccentMuted
import com.example.ui.theme.AccentPrimary
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElevatedCarbon
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SubtleContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun StudioPulseSheet(
    state: StudioPulseUiState,
    orbOrigin: Offset = Offset.Unspecified,
    onDismiss: () -> Unit,
    onSelectTab: (SheetTab) -> Unit,
    onSelectToolsSubTab: (ToolsSubTab) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onNavigateUrl: (String) -> Unit,
    onCutStreams: () -> Unit,
    onToggleFreeze: (Boolean) -> Unit,
    onBudgetMbChanged: (Float) -> Unit,
    onCooldownSecChanged: (Float) -> Unit,
    onModeSelected: (GovernorMode) -> Unit,
    onUpdateSettings: ((com.example.network.GovernorSettings) -> com.example.network.GovernorSettings) -> Unit,
    onToggleDesktopUa: (Boolean) -> Unit,
    onSetCompressionRelayUrl: (String) -> Unit,
    onTestCompressionRelay: (String) -> Unit,
    onApplyUltraLite: () -> Unit,
    onApplyBalanced: () -> Unit,
    onGrantGraceBurst: () -> Unit,
    onResetCounters: () -> Unit,
    onClearCacheKeepAuth: () -> Unit,
    onReleaseQueued: (String) -> Unit,
    onCancelQueued: (String) -> Unit,
    onReleaseAllQueued: () -> Unit,
    onCancelAllQueued: () -> Unit,
    onAddDomainRule: (String, String) -> Unit,
    onDeleteDomainRule: (String) -> Unit,
    onNewTab: (String, String) -> Unit,
    onSwitchTab: (BrowserTabEntity) -> Unit,
    onCloseTab: (String) -> Unit,
    onEnqueueDownload: (String) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onFetchCompareSlot: (String, Boolean) -> Unit,
    onExportCompareReport: () -> Unit,
    onClearAlerts: () -> Unit
) {
    val revealProgress by animateFloatAsState(
        targetValue = if (state.isSheetOpen) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
        label = "circular_sheet_reveal"
    )

    if (!state.isSheetOpen && revealProgress <= 0.02f) return

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize()
    ) {
        val fullW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val fullH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val cx = if (orbOrigin != Offset.Unspecified) orbOrigin.x else fullW * 0.88f
        val cy = if (orbOrigin != Offset.Unspecified) orbOrigin.y else fullH * 0.78f
        val maxRadius = hypot(maxOf(cx, fullW - cx), maxOf(cy, fullH - cy)) * 1.15f

        val circularShape = remember(revealProgress, cx, cy, maxRadius) {
            GenericShape { size, _ ->
                val radius = (maxRadius * revealProgress).coerceAtLeast(1f)
                addOval(
                    Rect(
                        left = cx - radius,
                        top = cy - radius,
                        right = cx + radius,
                        bottom = cy + radius
                    )
                )
            }
        }

        // Frosted circular-reveal backdrop scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(circularShape)
                .background(ObsidianBg.copy(alpha = 0.72f * revealProgress))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )

        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier
                .fillMaxSize()
                .clip(circularShape)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 640.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(CarbonSurface.copy(alpha = 0.94f))
                    .border(1.dp, GlassBorder, RoundedCornerShape(26.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("studio_pulse_sheet")
            ) {
                CompactBrowserBar(
                    state = state,
                    onBack = onBack,
                    onForward = onForward,
                    onReload = onReload,
                    onNavigateUrl = onNavigateUrl,
                    onCutStreams = onCutStreams,
                    onToggleFreeze = onToggleFreeze,
                    onDismiss = onDismiss
                )

                Spacer(modifier = Modifier.height(10.dp))

                SheetTabBar(
                    activeTab = state.activeTab,
                    frozenCount = state.queuedRequests.size,
                    downloadsCount = state.downloads.count { it.status == "DOWNLOADING" || it.status == "HELD_DATA" },
                    onSelect = onSelectTab
                )

                Spacer(modifier = Modifier.height(12.dp))

                when (state.activeTab) {
                    SheetTab.EXPLORE -> ExploreSection(
                        tabs = state.tabs,
                        activeTabId = state.browser.activeTabId,
                        onOpenSite = { site -> onNavigateUrl(site.url) },
                        onNewTab = onNewTab,
                        onSwitchTab = onSwitchTab,
                        onCloseTab = onCloseTab
                    )

                    SheetTab.SHIELD -> ShieldSection(
                        state = state,
                        onBudgetMbChanged = onBudgetMbChanged,
                        onCooldownSecChanged = onCooldownSecChanged,
                        onModeSelected = onModeSelected,
                        onUpdateSettings = onUpdateSettings,
                        onToggleDesktopUa = onToggleDesktopUa,
                        onSetCompressionRelayUrl = onSetCompressionRelayUrl,
                        onTestCompressionRelay = onTestCompressionRelay,
                        onApplyUltraLite = onApplyUltraLite,
                        onApplyBalanced = onApplyBalanced,
                        onGrantGraceBurst = onGrantGraceBurst,
                        onResetCounters = onResetCounters,
                        onClearCacheKeepAuth = onClearCacheKeepAuth
                    )

                    SheetTab.QUEUE -> QueueSection(
                        queued = state.queuedRequests,
                        events = state.recentEvents,
                        domainRules = state.domainRules,
                        onReleaseQueued = onReleaseQueued,
                        onCancelQueued = onCancelQueued,
                        onReleaseAllQueued = onReleaseAllQueued,
                        onCancelAllQueued = onCancelAllQueued,
                        onAddDomainRule = onAddDomainRule,
                        onDeleteDomainRule = onDeleteDomainRule
                    )

                    SheetTab.TOOLS -> ToolsSection(
                        subTab = state.toolsSubTab,
                        currentUrl = state.browser.currentUrl,
                        downloads = state.downloads,
                        compare = state.compare,
                        alerts = state.alerts,
                        onSelectSubTab = onSelectToolsSubTab,
                        onEnqueueDownload = onEnqueueDownload,
                        onPauseDownload = onPauseDownload,
                        onResumeDownload = onResumeDownload,
                        onDeleteDownload = onDeleteDownload,
                        onFetchCompareSlot = onFetchCompareSlot,
                        onExportCompareReport = onExportCompareReport,
                        onClearAlerts = onClearAlerts
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactBrowserBar(
    state: StudioPulseUiState,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onNavigateUrl: (String) -> Unit,
    onCutStreams: () -> Unit,
    onToggleFreeze: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var urlInput by remember(state.browser.currentUrl) {
        mutableStateOf(state.browser.currentUrl)
    }

    val suggestions = remember(urlInput) {
        if (urlInput.isBlank() || urlInput.startsWith("https://aistudio")) {
            CuratedQuickSites.take(4)
        } else {
            CuratedQuickSites.filter {
                it.name.contains(urlInput, ignoreCase = true) ||
                    it.url.contains(urlInput, ignoreCase = true)
            }.take(4)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            // Minimal profile pill at top (tap -> Google Account management)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(SubtleContainer)
                    .border(1.dp, GlassBorder, CircleShape)
                    .clickable { onNavigateUrl("https://myaccount.google.com/") }
            ) {
                Text("G", style = MaterialTheme.typography.titleSmall, color = AccentPrimary)
            }

            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                placeholder = { Text("Search or URL", style = MaterialTheme.typography.bodySmall) },
                textStyle = MaterialTheme.typography.labelSmall.copy(color = TextPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onNavigateUrl(urlInput) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentPrimary,
                    unfocusedBorderColor = GlassBorder,
                    focusedContainerColor = ElevatedCarbon,
                    unfocusedContainerColor = ElevatedCarbon
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("url_address_input")
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close_drawer),
                    tint = TextSecondary
                )
            }
        }

        // Staggered kinetic suggestion strip
        AnimatedVisibility(
            visible = suggestions.isNotEmpty(),
            enter = fadeIn(tween(220)) + slideInVertically { -it / 2 },
            exit = fadeOut(tween(150))
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                itemsIndexed(suggestions, key = { _, s -> s.url }) { _, site ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(ElevatedCarbon)
                            .border(1.dp, GlassBorder, RoundedCornerShape(10.dp))
                            .clickable { onNavigateUrl(site.url) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(site.name, style = MaterialTheme.typography.labelSmall, color = AccentMuted)
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, enabled = state.browser.canGoBack) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = if (state.browser.canGoBack) TextPrimary else TextMuted
                    )
                }
                IconButton(onClick = onForward, enabled = state.browser.canGoForward) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = stringResource(R.string.cd_forward),
                        tint = if (state.browser.canGoForward) TextPrimary else TextMuted
                    )
                }
                IconButton(onClick = onReload) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_reload),
                        tint = TextPrimary
                    )
                }
                IconButton(onClick = onCutStreams) {
                    Icon(
                        Icons.Rounded.StopCircle,
                        contentDescription = stringResource(R.string.cd_cut_streams),
                        tint = TextPrimary
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (state.isPageFrozen) SubtleContainer else ElevatedCarbon)
                    .border(
                        1.dp,
                        if (state.isPageFrozen) AccentPrimary else GlassBorder,
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { onToggleFreeze(!state.isPageFrozen) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("freeze_toggle_chip")
            ) {
                Text(
                    text = if (state.isPageFrozen) "Stillwater • Thaw" else "Live • Freeze 8s",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.isPageFrozen) AccentPrimary else TextSecondary
                )
            }
        }
    }
}

@Composable
private fun SheetTabBar(
    activeTab: SheetTab,
    frozenCount: Int,
    downloadsCount: Int,
    onSelect: (SheetTab) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianBg)
            .padding(4.dp)
    ) {
        SheetTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val badge = when (tab) {
                SheetTab.QUEUE -> if (frozenCount > 0) " $frozenCount" else ""
                SheetTab.TOOLS -> if (downloadsCount > 0) " $downloadsCount" else ""
                else -> ""
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) ElevatedCarbon else Color.Transparent)
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) GlassBorder else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelect(tab) }
                    .padding(vertical = 9.dp)
            ) {
                Text(
                    text = "${tab.label}$badge",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) TextPrimary else TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ExploreSection(
    tabs: List<BrowserTabEntity>,
    activeTabId: String,
    onOpenSite: (QuickSite) -> Unit,
    onNewTab: (String, String) -> Unit,
    onSwitchTab: (BrowserTabEntity) -> Unit,
    onCloseTab: (String) -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Tab Constellation (${tabs.size})", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                TextButton(onClick = { onNewTab("https://aistudio.google.com/", "AI Studio") }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = AccentPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New Tab", color = AccentPrimary)
                }
            }
        }

        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val active = tab.id == activeTabId
                    Column(
                        verticalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .width(148.dp)
                            .height(78.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) SubtleContainer else ElevatedCarbon)
                            .border(
                                1.dp,
                                if (active) AccentPrimary else GlassBorder,
                                RoundedCornerShape(16.dp)
                            )
                            .clickable { onSwitchTab(tab) }
                            .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = tab.title.take(14),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) AccentPrimary else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onCloseTab(tab.id) }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.cd_close_tab),
                                    tint = TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Text(
                            text = tab.url.removePrefix("https://").substringBefore('/'),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            ) {
                Text("Apps & Rooms", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text("Stillwater + Hush Active", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CuratedQuickSites.chunked(4).forEach { rowSites ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        rowSites.forEach { site ->
                            QuickSiteTile(
                                site = site,
                                onClick = { onOpenSite(site) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickSiteTile(
    site: QuickSite,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val icon = when (site.name) {
        "YouTube" -> Icons.Rounded.PlayCircle
        "Spotify" -> Icons.Rounded.LibraryMusic
        "GitHub" -> Icons.Rounded.Terminal
        "DuckDuckGo" -> Icons.Rounded.Search
        else -> Icons.Rounded.Language
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ElevatedCarbon)
            .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = site.name,
            tint = AccentPrimary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = site.name,
            style = MaterialTheme.typography.labelSmall,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShieldSection(
    state: StudioPulseUiState,
    onBudgetMbChanged: (Float) -> Unit,
    onCooldownSecChanged: (Float) -> Unit,
    onModeSelected: (GovernorMode) -> Unit,
    onUpdateSettings: ((com.example.network.GovernorSettings) -> com.example.network.GovernorSettings) -> Unit,
    onToggleDesktopUa: (Boolean) -> Unit,
    onSetCompressionRelayUrl: (String) -> Unit,
    onTestCompressionRelay: (String) -> Unit,
    onApplyUltraLite: () -> Unit,
    onApplyBalanced: () -> Unit,
    onGrantGraceBurst: () -> Unit,
    onResetCounters: () -> Unit,
    onClearCacheKeepAuth: () -> Unit
) {
    val cellularMb = state.telemetry.cellularBytesConsumed / (1024f * 1024f)
    val savedMb = state.telemetry.estimatedBytesSaved / (1024f * 1024f)
    val animatedSavedMb by animateFloatAsState(
        targetValue = savedMb,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "ledger_countup"
    )
    val capMb = state.settings.dataBudgetMb + state.settings.graceBonusMb
    val isCapHit = state.networkType.isMetered && cellularMb >= capMb

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Living Orb Ledger Art Card
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ElevatedCarbon)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                LedgerOrbArt(
                    videoSaved = state.telemetry.videoBytesSaved,
                    imageSaved = state.telemetry.imageBytesSaved,
                    trackerAndCacheSaved = state.telemetry.trackerBytesSaved + state.telemetry.cacheBytesSaved,
                    savedMb = animatedSavedMb
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "${String.format("%.1f", animatedSavedMb)} MB SAVED",
                        style = MaterialTheme.typography.titleMedium,
                        color = AccentPrimary
                    )
                    Text(
                        text = "Hush Video: ${formatBytes(state.telemetry.videoBytesSaved)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentMuted
                    )
                    Text(
                        text = "Lite Img: ${formatBytes(state.telemetry.imageBytesSaved)} • Trackers/0B: ${formatBytes(state.telemetry.trackerBytesSaved + state.telemetry.cacheBytesSaved)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "OS Cellular Used (${state.networkType.label}): ${String.format("%.2f", cellularMb)} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary
                    )
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onApplyUltraLite,
                    modifier = Modifier.weight(1f).testTag("preset_ultra_lite")
                ) {
                    Text("Extreme 4MB Mode", style = MaterialTheme.typography.labelSmall, color = AccentPrimary)
                }
                OutlinedButton(
                    onClick = onApplyBalanced,
                    modifier = Modifier.weight(1f).testTag("preset_balanced")
                ) {
                    Text("Balanced Mode", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ElevatedCarbon)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cellular Cap", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text("${capMb.roundToInt()} MB", style = MaterialTheme.typography.labelMedium, color = AccentPrimary)
                }
                Slider(
                    value = state.settings.dataBudgetMb,
                    onValueChange = { raw ->
                        onBudgetMbChanged(((raw / 10f).roundToInt() * 10f).coerceIn(10f, 2048f))
                    },
                    valueRange = 10f..2048f,
                    colors = SliderDefaults.colors(thumbColor = AccentPrimary, activeTrackColor = AccentPrimary),
                    modifier = Modifier.testTag("data_budget_slider")
                )

                val cooldownSec = (state.settings.cooldownIntervalMs / 1000f).coerceIn(0f, 8f)
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Stillwater Gate (8s max)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(String.format("%.1fs", cooldownSec), style = MaterialTheme.typography.labelMedium, color = AccentMuted)
                }
                Slider(
                    value = cooldownSec,
                    onValueChange = { raw ->
                        onCooldownSecChanged(((raw * 2f).roundToInt() / 2f).coerceIn(0f, 8f))
                    },
                    valueRange = 0f..8f,
                    colors = SliderDefaults.colors(thumbColor = AccentMuted, activeTrackColor = AccentMuted),
                    modifier = Modifier.testTag("cooldown_interval_slider")
                )
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                GovernorMode.entries.forEach { mode ->
                    val selected = mode == state.settings.mode
                    FilterChip(
                        selected = selected,
                        onClick = { onModeSelected(mode) },
                        label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = SubtleContainer,
                            selectedLabelColor = AccentPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ElevatedCarbon)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                CompactToggle("Stillwater Request Freeze", state.settings.freezeNonEssential) { v ->
                    onUpdateSettings { it.copy(freezeNonEssential = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Auto-Freeze After Load", state.settings.autoFreezeAfterLoad) { v ->
                    onUpdateSettings { it.copy(autoFreezeAfterLoad = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Hush 3-Layer Video Cut", state.settings.blockMediaStreams) { v ->
                    onUpdateSettings { it.copy(blockMediaStreams = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Low-Quality Asset Gate", state.settings.lowQualityGate) { v ->
                    onUpdateSettings { it.copy(lowQualityGate = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Block Images (0B Mode)", state.settings.blockImages) { v ->
                    onUpdateSettings { it.copy(blockImages = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Block Fonts & Trackers", state.settings.blockFonts && state.settings.blockTelemetry) { v ->
                    onUpdateSettings { it.copy(blockFonts = v, blockTelemetry = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("0B Bundle Disk Cache", state.settings.cacheStaticBundles) { v ->
                    onUpdateSettings { it.copy(cacheStaticBundles = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Save-Data Headers", state.settings.saveDataHeaders) { v ->
                    onUpdateSettings { it.copy(saveDataHeaders = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Quiet Completion & Idle Alerts", state.settings.notifyOnCompletion) { v ->
                    onUpdateSettings { it.copy(notifyOnCompletion = v) }
                }
                HorizontalDivider(color = GlassBorder)
                CompactToggle("Desktop Workspace UA", state.settings.desktopUserAgent, onToggleDesktopUa)
            }
        }

        item {
            var relayDraft by remember(state.settings.compressionRelayUrl) {
                mutableStateOf(state.settings.compressionRelayUrl)
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(ElevatedCarbon)
                    .padding(12.dp)
            ) {
                Text("Compression Relay (Optional)", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = relayDraft,
                        onValueChange = { relayDraft = it },
                        singleLine = true,
                        placeholder = { Text("https://your-codespace-relay/proxy", style = MaterialTheme.typography.bodySmall) },
                        textStyle = MaterialTheme.typography.labelSmall.copy(color = TextPrimary),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentPrimary,
                            unfocusedBorderColor = GlassBorder,
                            focusedContainerColor = ObsidianBg,
                            unfocusedContainerColor = ObsidianBg
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { onTestCompressionRelay(relayDraft) }) {
                        Text("Test", style = MaterialTheme.typography.labelSmall, color = AccentPrimary)
                    }
                }
                state.relayTestStatus?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.startsWith("Relay Ready")) AccentPrimary else TextSecondary
                    )
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(onClick = onClearCacheKeepAuth) {
                    Text("Clear Cache", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
                OutlinedButton(onClick = onResetCounters) {
                    Text("Reset Ledger", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
                if (isCapHit) {
                    OutlinedButton(onClick = onGrantGraceBurst) {
                        Text("+25 MB Burst", style = MaterialTheme.typography.labelSmall, color = AccentPrimary)
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerOrbArt(
    videoSaved: Long,
    imageSaved: Long,
    trackerAndCacheSaved: Long,
    savedMb: Float
) {
    val total = (videoSaved + imageSaved + trackerAndCacheSaved).coerceAtLeast(1L).toFloat()
    val videoFrac = (videoSaved / total).coerceIn(0f, 1f)
    val imgFrac = (imageSaved / total).coerceIn(0f, 1f)
    val trackerFrac = (trackerAndCacheSaved / total).coerceIn(0f, 1f)

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(66.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val s1 = 4.dp.toPx()
            val s2 = 3.dp.toPx()
            val s3 = 2.dp.toPx()
            val r1 = size.minDimension / 2f - s1
            val r2 = r1 - 7.dp.toPx()
            val r3 = r2 - 6.dp.toPx()

            // Outer ring: Hush Video savings
            drawCircle(color = GlassBorder, radius = r1, style = Stroke(s1))
            drawArc(
                color = AccentPrimary,
                startAngle = -90f,
                sweepAngle = (videoFrac * 360f).coerceAtLeast(16f),
                useCenter = false,
                topLeft = Offset(size.width / 2f - r1, size.height / 2f - r1),
                size = Size(r1 * 2f, r1 * 2f),
                style = Stroke(s1, cap = StrokeCap.Round)
            )
            // Middle ring: Lite Image savings
            drawCircle(color = GlassBorder.copy(alpha = 0.6f), radius = r2, style = Stroke(s2))
            drawArc(
                color = AccentMuted,
                startAngle = -90f,
                sweepAngle = (imgFrac * 360f).coerceAtLeast(16f),
                useCenter = false,
                topLeft = Offset(size.width / 2f - r2, size.height / 2f - r2),
                size = Size(r2 * 2f, r2 * 2f),
                style = Stroke(s2, cap = StrokeCap.Round)
            )
            // Inner ring: Trackers & 0B Cache
            drawCircle(color = GlassBorder.copy(alpha = 0.4f), radius = r3, style = Stroke(s3))
            drawArc(
                color = TextSecondary,
                startAngle = -90f,
                sweepAngle = (trackerFrac * 360f).coerceAtLeast(16f),
                useCenter = false,
                topLeft = Offset(size.width / 2f - r3, size.height / 2f - r3),
                size = Size(r3 * 2f, r3 * 2f),
                style = Stroke(s3, cap = StrokeCap.Round)
            )
        }
        Text(
            text = "${savedMb.roundToInt()}M",
            style = MaterialTheme.typography.labelSmall,
            color = AccentPrimary
        )
    }
}

@Composable
private fun CompactToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = AccentPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = ObsidianBg,
                uncheckedBorderColor = GlassBorder
            )
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QueueSection(
    queued: List<QueuedRequestItem>,
    events: List<TrafficEvent>,
    domainRules: List<DomainRuleEntity>,
    onReleaseQueued: (String) -> Unit,
    onCancelQueued: (String) -> Unit,
    onReleaseAllQueued: () -> Unit,
    onCancelAllQueued: () -> Unit,
    onAddDomainRule: (String, String) -> Unit,
    onDeleteDomainRule: (String) -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        if (domainRules.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Room Rules (${domainRules.size})",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        domainRules.forEach { rule ->
                            FilterChip(
                                selected = true,
                                onClick = { onDeleteDomainRule(rule.hostPattern) },
                                label = {
                                    Text(
                                        "${rule.policy}: ${rule.hostPattern}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                trailingIcon = {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Remove rule",
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SubtleContainer,
                                    selectedLabelColor = TextPrimary,
                                    selectedTrailingIconColor = TextSecondary
                                )
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Stillwater Holds (${queued.size})", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                if (queued.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = onCancelAllQueued) { Text("Drop All", color = TextSecondary) }
                        TextButton(onClick = onReleaseAllQueued) { Text("Thaw All", color = AccentPrimary) }
                    }
                }
            }
        }

        items(queued, key = { it.id }) { item ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ElevatedCarbon)
                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.host, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${item.category.label} • ${String.format("%.1fs", item.remainingMs / 1000f)}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                IconButton(onClick = { onCancelQueued(item.id) }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_cancel_request), tint = TextSecondary)
                }
                IconButton(onClick = { onReleaseQueued(item.id) }) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = stringResource(R.string.cd_release_request), tint = AccentPrimary)
                }
            }
        }

        item {
            Text(
                "Live Feed (${events.size})",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(events, key = { it.id }) { ev ->
            val color = when (ev.action) {
                RequestAction.SERVED_FROM_CACHE, RequestAction.DOWNSCALED -> AccentPrimary
                RequestAction.ALLOWED, RequestAction.RELEASED_AFTER_COOLDOWN -> AccentMuted
                else -> TextSecondary
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ElevatedCarbon.copy(alpha = 0.75f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(ev.host, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val bytesLabel = if (ev.bytesSavedEstimate > 0L) "Saved ${formatBytes(ev.bytesSavedEstimate)}" else formatBytes(ev.bytesTransferred)
                    Text("${ev.category.label} • $bytesLabel", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Text(ev.action.label, style = MaterialTheme.typography.labelSmall, color = color, modifier = Modifier.padding(horizontal = 4.dp))
                IconButton(onClick = { onAddDomainRule(ev.host, "BLOCK") }) {
                    Icon(Icons.Rounded.Block, contentDescription = "Block host", tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun ToolsSection(
    subTab: ToolsSubTab,
    currentUrl: String,
    downloads: List<DownloadItemEntity>,
    compare: CompareUiState,
    alerts: List<RunAlertEntity>,
    onSelectSubTab: (ToolsSubTab) -> Unit,
    onEnqueueDownload: (String) -> Unit,
    onPauseDownload: (String) -> Unit,
    onResumeDownload: (String) -> Unit,
    onDeleteDownload: (String) -> Unit,
    onFetchCompareSlot: (String, Boolean) -> Unit,
    onExportCompareReport: () -> Unit,
    onClearAlerts: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ToolsSubTab.entries.forEach { tab ->
                FilterChip(
                    selected = tab == subTab,
                    onClick = { onSelectSubTab(tab) },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        when (subTab) {
            ToolsSubTab.DOWNLOADS -> DownloadsView(
                downloads = downloads,
                onEnqueue = onEnqueueDownload,
                onPause = onPauseDownload,
                onResume = onResumeDownload,
                onDelete = onDeleteDownload
            )

            ToolsSubTab.COMPARE -> MediaCompareView(
                currentUrl = currentUrl,
                compare = compare,
                onFetchSlot = onFetchCompareSlot,
                onExportReport = onExportCompareReport
            )

            ToolsSubTab.ALERTS -> AlertsView(alerts = alerts, onClearAlerts = onClearAlerts)
        }
    }
}

@Composable
private fun DownloadsView(
    downloads: List<DownloadItemEntity>,
    onEnqueue: (String) -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    var dlUrl by remember { mutableStateOf("") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = dlUrl,
                    onValueChange = { dlUrl = it },
                    singleLine = true,
                    placeholder = { Text("Direct file URL (checks size first)", style = MaterialTheme.typography.bodySmall) },
                    textStyle = MaterialTheme.typography.labelSmall.copy(color = TextPrimary),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentPrimary,
                        unfocusedBorderColor = GlassBorder,
                        focusedContainerColor = ElevatedCarbon,
                        unfocusedContainerColor = ElevatedCarbon
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (dlUrl.isNotBlank()) {
                            onEnqueue(dlUrl)
                            dlUrl = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPrimary, contentColor = ObsidianBg),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = "Download", modifier = Modifier.size(18.dp))
                }
            }
        }

        if (downloads.isEmpty()) {
            item {
                Text(
                    "Downloads probe file size via HEAD before using cellular data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        } else {
            items(downloads, key = { it.id }) { item ->
                val progress = if (item.totalBytes > 0L) {
                    (item.downloadedBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedCarbon)
                        .padding(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.fileName, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sizeInfo = if (item.totalBytes > 0L) "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}" else formatBytes(item.downloadedBytes)
                            Text("${item.status} • $sizeInfo", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        if (item.status == "DOWNLOADING") {
                            IconButton(onClick = { onPause(item.id) }) {
                                Icon(Icons.Rounded.Pause, contentDescription = "Pause", tint = AccentPrimary)
                            }
                        } else if (item.status == "PAUSED" || item.status == "HELD_DATA" || item.status == "FAILED") {
                            IconButton(onClick = { onResume(item.id) }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Resume", tint = AccentPrimary)
                            }
                        }
                        IconButton(onClick = { onDelete(item.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TextSecondary)
                        }
                    }
                    if (item.status == "DOWNLOADING" || item.status == "PAUSED") {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = AccentPrimary,
                            trackColor = ObsidianBg,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                    if (item.errorNote.isNotBlank()) {
                        Text(item.errorNote, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaCompareView(
    currentUrl: String,
    compare: CompareUiState,
    onFetchSlot: (String, Boolean) -> Unit,
    onExportReport: () -> Unit
) {
    var inputUrl by remember { mutableStateOf("") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(
                value = inputUrl,
                onValueChange = { inputUrl = it },
                singleLine = true,
                placeholder = { Text("Paste Spotify playlist/track or YouTube URL", style = MaterialTheme.typography.bodySmall) },
                textStyle = MaterialTheme.typography.labelSmall.copy(color = TextPrimary),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentPrimary,
                    unfocusedBorderColor = GlassBorder,
                    focusedContainerColor = ElevatedCarbon,
                    unfocusedContainerColor = ElevatedCarbon
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { inputUrl = currentUrl }) {
                    Text("Use Tab", style = MaterialTheme.typography.labelSmall, color = AccentPrimary)
                }
                Button(
                    onClick = { onFetchSlot(inputUrl, true) },
                    enabled = !compare.isFetching && inputUrl.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = SubtleContainer, contentColor = TextPrimary),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Fetch A", style = MaterialTheme.typography.labelSmall)
                }
                Button(
                    onClick = { onFetchSlot(inputUrl, false) },
                    enabled = !compare.isFetching && inputUrl.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentPrimary, contentColor = ObsidianBg),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Fetch B", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        compare.statusNote?.let { note ->
            item {
                Text(note, style = MaterialTheme.typography.labelSmall, color = AccentPrimary)
            }
        }
        compare.error?.let { err ->
            item {
                Text(err, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }

        compare.diff?.let { diff ->
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedCarbon)
                        .padding(10.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.CompareArrows, contentDescription = null, tint = AccentPrimary, modifier = Modifier.size(16.dp))
                            Text(
                                "Match: ${diff.inBoth.size} • Only A: ${diff.onlyInA.size} • Only B: ${diff.onlyInB.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                        }
                        TextButton(onClick = onExportReport) {
                            Text("Export .txt", color = AccentPrimary)
                        }
                    }
                }
            }
            items(diff.onlyInA.take(15)) { track ->
                Text(
                    "+A ${track.title} — ${track.artist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            items(diff.onlyInB.take(15)) { track ->
                Text(
                    "-B ${track.title} — ${track.artist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            items(diff.inBoth.take(10)) { track ->
                Text(
                    "= ${track.title} — ${track.artist}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } ?: compare.slotA?.let { a ->
            item {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedCarbon)
                        .padding(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(a.title, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${a.tracks.size} items • ${a.bytesFetched / 1024} KB used", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    TextButton(onClick = onExportReport) {
                        Text("Save .txt", color = AccentPrimary)
                    }
                }
            }
            items(a.tracks.take(25)) { track ->
                Text(
                    "• ${track.title} — ${track.artist} ${track.durationLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun AlertsView(
    alerts: List<RunAlertEntity>,
    onClearAlerts: () -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("AI Completion & Timeout History", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                if (alerts.isNotEmpty()) {
                    TextButton(onClick = onClearAlerts) { Text("Clear", color = TextSecondary) }
                }
            }
        }
        if (alerts.isEmpty()) {
            item {
                Text("No background AI completion or timeout alerts saved yet.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        } else {
            items(alerts, key = { it.id }) { alert ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedCarbon)
                        .padding(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = AccentPrimary, modifier = Modifier.size(14.dp))
                        Text(alert.title, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    Text(alert.responseSummary, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes >= 1_048_576L -> String.format("%.2f MB", bytes / 1_048_576f)
        bytes >= 1024L -> String.format("%.1f KB", bytes / 1024f)
        else -> "$bytes B"
    }
}
