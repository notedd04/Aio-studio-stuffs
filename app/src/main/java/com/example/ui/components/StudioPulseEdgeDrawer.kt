package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Tab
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BrowserTabEntity
import com.example.data.DomainRuleEntity
import com.example.data.RunAlertEntity
import com.example.network.CornerAnchor
import com.example.network.GovernorMode
import com.example.network.QueuedRequestItem
import com.example.network.RequestAction
import com.example.network.TrafficEvent
import com.example.ui.DrawerSection
import com.example.ui.StudioPulseUiState
import com.example.ui.theme.AmberGuard
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedCarbon
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.MintVerified
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PulseViolet
import com.example.ui.theme.SignalCoral
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun StudioPulseEdgeDrawer(
    state: StudioPulseUiState,
    onClose: () -> Unit,
    onSelectSection: (DrawerSection) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onNavigateUrl: (String) -> Unit,
    onCutStreams: () -> Unit,
    onBudgetMbChanged: (Float) -> Unit,
    onCooldownSecChanged: (Float) -> Unit,
    onModeSelected: (GovernorMode) -> Unit,
    onToggleBlockMedia: (Boolean) -> Unit,
    onToggleBlockTelemetry: (Boolean) -> Unit,
    onToggleDeduplicate: (Boolean) -> Unit,
    onToggleBackgroundHold: (Boolean) -> Unit,
    onToggleNotifyCompletion: (Boolean) -> Unit,
    onToggleDesktopUa: (Boolean) -> Unit,
    onCornerAnchorSelected: (CornerAnchor) -> Unit,
    onGrantGraceBurst: () -> Unit,
    onResetCounters: () -> Unit,
    onReleaseQueued: (String) -> Unit,
    onCancelQueued: (String) -> Unit,
    onReleaseAllQueued: () -> Unit,
    onAddDomainRule: (String, String) -> Unit,
    onDeleteDomainRule: (String) -> Unit,
    onNewTab: (String, String) -> Unit,
    onSwitchTab: (BrowserTabEntity) -> Unit,
    onCloseTab: (String) -> Unit,
    onClearCacheKeepAuth: () -> Unit,
    onClearAlerts: () -> Unit
) {
    val openFromLeft = state.settings.cornerAnchor == CornerAnchor.BOTTOM_LEFT

    AnimatedVisibility(
        visible = state.isDrawerOpen,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg.copy(alpha = 0.62f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose
                )
        )
    }

    Box(
        contentAlignment = if (openFromLeft) Alignment.CenterStart else Alignment.CenterEnd,
        modifier = Modifier.fillMaxSize()
    ) {
        AnimatedVisibility(
            visible = state.isDrawerOpen,
            enter = slideInHorizontally(
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                initialOffsetX = { fullWidth -> if (openFromLeft) -fullWidth else fullWidth }
            ),
            exit = slideOutHorizontally(
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
                targetOffsetX = { fullWidth -> if (openFromLeft) -fullWidth else fullWidth }
            )
        ) {
            val panelShape = if (openFromLeft) {
                RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
            } else {
                RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
            }

            Column(
                modifier = Modifier
                    .testTag("studio_pulse_edge_drawer")
                    .fillMaxHeight()
                    .fillMaxWidth(0.90f)
                    .widthIn(max = 430.dp)
                    .clip(panelShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(CarbonSurface, ObsidianBg)
                        )
                    )
                    .border(1.dp, GlassBorder, panelShape)
                    .systemBarsPadding()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(16.dp)
            ) {
                DrawerHeader(
                    state = state,
                    onClose = onClose,
                    onBack = onBack,
                    onForward = onForward,
                    onReload = onReload,
                    onNavigateUrl = onNavigateUrl,
                    onCutStreams = onCutStreams
                )

                Spacer(modifier = Modifier.height(12.dp))

                DrawerSectionTabs(
                    activeSection = state.activeSection,
                    queuedCount = state.queuedRequests.size,
                    alertCount = state.alerts.count { it.isUnread },
                    onSelect = onSelectSection
                )

                Spacer(modifier = Modifier.height(12.dp))

                when (state.activeSection) {
                    DrawerSection.GUARD -> GuardSection(
                        state = state,
                        onBudgetMbChanged = onBudgetMbChanged,
                        onCooldownSecChanged = onCooldownSecChanged,
                        onModeSelected = onModeSelected,
                        onToggleBlockMedia = onToggleBlockMedia,
                        onToggleBlockTelemetry = onToggleBlockTelemetry,
                        onToggleDeduplicate = onToggleDeduplicate,
                        onToggleBackgroundHold = onToggleBackgroundHold,
                        onToggleNotifyCompletion = onToggleNotifyCompletion,
                        onToggleDesktopUa = onToggleDesktopUa,
                        onCornerAnchorSelected = onCornerAnchorSelected,
                        onGrantGraceBurst = onGrantGraceBurst,
                        onResetCounters = onResetCounters
                    )

                    DrawerSection.QUEUE -> QueueAndInspectorSection(
                        queued = state.queuedRequests,
                        events = state.recentEvents,
                        rules = state.domainRules,
                        onReleaseQueued = onReleaseQueued,
                        onCancelQueued = onCancelQueued,
                        onReleaseAllQueued = onReleaseAllQueued,
                        onAddDomainRule = onAddDomainRule,
                        onDeleteDomainRule = onDeleteDomainRule
                    )

                    DrawerSection.BROWSER -> BrowserTabsSection(
                        tabs = state.tabs,
                        activeTabId = state.browser.activeTabId,
                        onNewTab = onNewTab,
                        onSwitchTab = onSwitchTab,
                        onCloseTab = onCloseTab,
                        onClearCacheKeepAuth = onClearCacheKeepAuth
                    )

                    DrawerSection.ALERTS -> AlertsHistorySection(
                        alerts = state.alerts,
                        onClearAlerts = onClearAlerts
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerHeader(
    state: StudioPulseUiState,
    onClose: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onNavigateUrl: (String) -> Unit,
    onCutStreams: () -> Unit
) {
    var addressInput by remember(state.browser.currentUrl) {
        mutableStateOf(state.browser.currentUrl)
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.networkType.isMetered) AmberGuard else MintVerified
                        )
                )
                Text(
                    text = "StudioPulse",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Text(
                    text = state.networkType.label.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.networkType.isMetered) AmberGuard else ElectricCyan,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ElevatedCarbon)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("close_drawer_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close_drawer),
                    tint = TextSecondary
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = addressInput,
                onValueChange = { addressInput = it },
                singleLine = true,
                placeholder = { Text("Enter URL or search", style = MaterialTheme.typography.bodySmall) },
                textStyle = MaterialTheme.typography.labelSmall.copy(color = TextPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onNavigateUrl(addressInput) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ElectricCyan,
                    unfocusedBorderColor = GlassBorder,
                    focusedContainerColor = ElevatedCarbon,
                    unfocusedContainerColor = ElevatedCarbon
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("url_address_input")
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onBack, enabled = state.browser.canGoBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = if (state.browser.canGoBack) TextPrimary else TextMuted
                    )
                }
                IconButton(onClick = onForward, enabled = state.browser.canGoForward) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = stringResource(R.string.cd_forward),
                        tint = if (state.browser.canGoForward) TextPrimary else TextMuted
                    )
                }
                IconButton(onClick = onReload) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_reload),
                        tint = TextPrimary
                    )
                }
            }

            Button(
                onClick = onCutStreams,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalCoral.copy(alpha = 0.18f),
                    contentColor = SignalCoral
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("cut_active_streams_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.StopCircle,
                    contentDescription = stringResource(R.string.cd_cut_streams),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Cut Streams", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun DrawerSectionTabs(
    activeSection: DrawerSection,
    queuedCount: Int,
    alertCount: Int,
    onSelect: (DrawerSection) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ElevatedCarbon)
            .padding(4.dp)
    ) {
        DrawerSection.entries.forEach { section ->
            val selected = section == activeSection
            val badge = when (section) {
                DrawerSection.QUEUE -> if (queuedCount > 0) " ($queuedCount)" else ""
                DrawerSection.ALERTS -> if (alertCount > 0) " ($alertCount)" else ""
                else -> ""
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) ElectricCyan.copy(alpha = 0.18f) else Color.Transparent)
                    .border(
                        width = if (selected) 1.dp else 0.dp,
                        color = if (selected) ElectricCyan.copy(alpha = 0.55f) else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelect(section) }
                    .padding(vertical = 10.dp)
            ) {
                Text(
                    text = "${section.label}$badge",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) ElectricCyan else TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuardSection(
    state: StudioPulseUiState,
    onBudgetMbChanged: (Float) -> Unit,
    onCooldownSecChanged: (Float) -> Unit,
    onModeSelected: (GovernorMode) -> Unit,
    onToggleBlockMedia: (Boolean) -> Unit,
    onToggleBlockTelemetry: (Boolean) -> Unit,
    onToggleDeduplicate: (Boolean) -> Unit,
    onToggleBackgroundHold: (Boolean) -> Unit,
    onToggleNotifyCompletion: (Boolean) -> Unit,
    onToggleDesktopUa: (Boolean) -> Unit,
    onCornerAnchorSelected: (CornerAnchor) -> Unit,
    onGrantGraceBurst: () -> Unit,
    onResetCounters: () -> Unit
) {
    val cellularMb = state.telemetry.cellularBytesConsumed / (1024f * 1024f)
    val savedMb = state.telemetry.estimatedBytesSaved / (1024f * 1024f)
    val effectiveCapMb = state.settings.dataBudgetMb + state.settings.graceBonusMb
    val progress = (cellularMb / effectiveCapMb).coerceIn(0f, 1f)
    val isCapHit = state.networkType.isMetered && cellularMb >= effectiveCapMb

    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ElevatedCarbon)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Text(
                            text = "Cellular Data Plan Goal",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = String.format(
                                "%.2f MB used / %.0f MB cap",
                                cellularMb,
                                effectiveCapMb
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isCapHit) SignalCoral else ElectricCyan
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = String.format("%.1f MB", savedMb),
                            style = MaterialTheme.typography.titleMedium,
                            color = MintVerified
                        )
                        Text(
                            text = "Estimated Saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { progress },
                    color = if (isCapHit) SignalCoral else ElectricCyan,
                    trackColor = ObsidianBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )

                Slider(
                    value = state.settings.dataBudgetMb,
                    onValueChange = { raw ->
                        val snapped = ((raw / 10f).roundToInt() * 10f).coerceIn(10f, 2048f)
                        onBudgetMbChanged(snapped)
                    },
                    valueRange = 10f..2048f,
                    colors = SliderDefaults.colors(
                        thumbColor = ElectricCyan,
                        activeTrackColor = ElectricCyan
                    ),
                    modifier = Modifier.testTag("data_budget_slider")
                )

                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = onResetCounters) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = TextSecondary
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reset Counters", color = TextSecondary)
                    }
                    if (isCapHit) {
                        OutlinedButton(onClick = onGrantGraceBurst) {
                            Text("+25 MB Burst", color = AmberGuard)
                        }
                    }
                }
            }
        }

        item {
            val cooldownSec = state.settings.cooldownIntervalMs / 1000f
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ElevatedCarbon)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = PulseViolet,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Request Cooldown Interval",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = String.format("%.1fs", cooldownSec),
                        style = MaterialTheme.typography.labelMedium,
                        color = PulseViolet
                    )
                }
                Text(
                    text = "Delays eligible non-auth requests & polling in queue before transmit",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Slider(
                    value = cooldownSec,
                    onValueChange = { raw ->
                        val snapped = ((raw * 2f).roundToInt() / 2f).coerceIn(0f, 30f)
                        onCooldownSecChanged(snapped)
                    },
                    valueRange = 0f..30f,
                    colors = SliderDefaults.colors(
                        thumbColor = PulseViolet,
                        activeTrackColor = PulseViolet
                    ),
                    modifier = Modifier.testTag("cooldown_interval_slider")
                )
            }
        }

        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ElevatedCarbon)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = "Governor Mode",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GovernorMode.entries.forEach { mode ->
                        val selected = mode == state.settings.mode
                        FilterChip(
                            selected = selected,
                            onClick = { onModeSelected(mode) },
                            label = {
                                Text(mode.label, style = MaterialTheme.typography.labelSmall)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                                selectedLabelColor = ElectricCyan
                            )
                        )
                    }
                }
                Text(
                    text = state.settings.mode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ElevatedCarbon)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = "Stream & Background Protections",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                SettingToggleRow(
                    title = "Cut Video & Audio Streams",
                    subtitle = "Blocks HLS, MP4, WebM & media playback buffers",
                    checked = state.settings.blockMediaStreams,
                    onCheckedChange = onToggleBlockMedia,
                    tag = "toggle_block_media"
                )
                HorizontalDivider(color = GlassBorder)
                SettingToggleRow(
                    title = "Block Telemetry & Analytics",
                    subtitle = "Stops sendBeacon & tracking pings silently",
                    checked = state.settings.blockTelemetry,
                    onCheckedChange = onToggleBlockTelemetry,
                    tag = "toggle_block_telemetry"
                )
                HorizontalDivider(color = GlassBorder)
                SettingToggleRow(
                    title = "Deduplicate Rapid Polling",
                    subtitle = "Collapses duplicate status/heartbeat bursts",
                    checked = state.settings.deduplicatePolling,
                    onCheckedChange = onToggleDeduplicate,
                    tag = "toggle_dedupe_polling"
                )
                HorizontalDivider(color = GlassBorder)
                SettingToggleRow(
                    title = "Background Cooldown Hold",
                    subtitle = "Holds new requests when leaving app, allows AI completion",
                    checked = state.settings.backgroundHoldEnabled,
                    onCheckedChange = onToggleBackgroundHold,
                    tag = "toggle_background_hold"
                )
                HorizontalDivider(color = GlassBorder)
                SettingToggleRow(
                    title = "Completion Notifications",
                    subtitle = "Alert with zero-data summary when AI Studio finishes",
                    checked = state.settings.notifyOnCompletion,
                    onCheckedChange = onToggleNotifyCompletion,
                    tag = "toggle_notify_completion"
                )
                HorizontalDivider(color = GlassBorder)
                SettingToggleRow(
                    title = "Desktop Workspace UA",
                    subtitle = "Request desktop AI Studio layout & controls",
                    checked = state.settings.desktopUserAgent,
                    onCheckedChange = onToggleDesktopUa,
                    tag = "toggle_desktop_ua"
                )
            }
        }

        item {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(ElevatedCarbon)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text(
                    text = "Corner Handle Placement",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CornerAnchor.entries.forEach { anchor ->
                        FilterChip(
                            selected = anchor == state.settings.cornerAnchor,
                            onClick = { onCornerAnchorSelected(anchor) },
                            label = {
                                Text(anchor.label, style = MaterialTheme.typography.labelSmall)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = ElectricCyan
            ),
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun QueueAndInspectorSection(
    queued: List<QueuedRequestItem>,
    events: List<TrafficEvent>,
    rules: List<DomainRuleEntity>,
    onReleaseQueued: (String) -> Unit,
    onCancelQueued: (String) -> Unit,
    onReleaseAllQueued: () -> Unit,
    onAddDomainRule: (String, String) -> Unit,
    onDeleteDomainRule: (String) -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Cooldown & Hold Queue (${queued.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = AmberGuard
                )
                if (queued.isNotEmpty()) {
                    TextButton(onClick = onReleaseAllQueued) {
                        Text("Release All", color = ElectricCyan)
                    }
                }
            }
        }

        if (queued.isEmpty()) {
            item {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ElevatedCarbon)
                        .padding(16.dp)
                ) {
                    Text(
                        text = "No requests waiting in cooldown queue.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(queued, key = { it.id }) { item ->
                val progress = if (item.totalWaitMs > 0L) {
                    1f - (item.remainingMs.toFloat() / item.totalWaitMs.toFloat()).coerceIn(0f, 1f)
                } else 1f

                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ElevatedCarbon)
                        .border(1.dp, AmberGuard.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = item.host,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format("%.1fs", item.remainingMs / 1000f),
                            style = MaterialTheme.typography.labelMedium,
                            color = AmberGuard
                        )
                    }
                    Text(
                        text = "${item.category.label} • ${item.reason}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    LinearProgressIndicator(
                        progress = { progress },
                        color = AmberGuard,
                        trackColor = ObsidianBg,
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                    )
                    Row(
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(onClick = { onCancelQueued(item.id) }) {
                            Text("Cancel", color = SignalCoral)
                        }
                        TextButton(onClick = { onReleaseQueued(item.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_release_request),
                                modifier = Modifier.size(16.dp),
                                tint = ElectricCyan
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Release", color = ElectricCyan)
                        }
                    }
                }
            }
        }

        if (rules.isNotEmpty()) {
            item {
                Text(
                    text = "Custom Domain Rules (${rules.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = ElectricCyan,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            items(rules, key = { it.hostPattern }) { rule ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedCarbon)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "${rule.policy}: ${rule.hostPattern}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (rule.policy == "BLOCK") SignalCoral else MintVerified,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onDeleteDomainRule(rule.hostPattern) }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove rule",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "Live Traffic Inspector (${events.size})",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        if (events.isEmpty()) {
            item {
                Text(
                    text = "Requests will appear here as AI Studio communicates.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        } else {
            items(events, key = { it.id }) { ev ->
                val actionColor = when (ev.action) {
                    RequestAction.ALLOWED, RequestAction.RELEASED_AFTER_COOLDOWN -> MintVerified
                    RequestAction.QUEUED_COOLDOWN, RequestAction.HELD_BACKGROUND -> AmberGuard
                    RequestAction.DEDUPLICATED -> PulseViolet
                    else -> SignalCoral
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedCarbon.copy(alpha = 0.85f))
                        .padding(10.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "${ev.method} • ${ev.host}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = ev.action.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = actionColor
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val sizeText = if (ev.bytesSavedEstimate > 0L) {
                            "Saved ~${formatBytes(ev.bytesSavedEstimate)}"
                        } else {
                            formatBytes(ev.bytesTransferred)
                        }
                        Text(
                            text = "${ev.category.label} • $sizeText",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Block",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalCoral,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onAddDomainRule(ev.host, "BLOCK") }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                            Text(
                                text = "Allow",
                                style = MaterialTheme.typography.labelSmall,
                                color = MintVerified,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onAddDomainRule(ev.host, "ALLOW") }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowserTabsSection(
    tabs: List<BrowserTabEntity>,
    activeTabId: String,
    onNewTab: (String, String) -> Unit,
    onSwitchTab: (BrowserTabEntity) -> Unit,
    onCloseTab: (String) -> Unit,
    onClearCacheKeepAuth: () -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Text(
                text = "Quick Launch AI Studio",
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickLinkChip("AI Studio", "https://aistudio.google.com/", onNewTab)
                QuickLinkChip("Prompts", "https://aistudio.google.com/prompts/new_chat", onNewTab)
                QuickLinkChip("API Keys", "https://aistudio.google.com/apikey", onNewTab)
                QuickLinkChip("Gemini Docs", "https://ai.google.dev/gemini-api/docs", onNewTab)
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Text(
                    text = "Persistent Tabs (${tabs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary
                )
                TextButton(onClick = { onNewTab("https://aistudio.google.com/", "AI Studio") }) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.cd_new_tab), tint = ElectricCyan)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Tab", color = ElectricCyan)
                }
            }
        }

        items(tabs, key = { it.id }) { tab ->
            val active = tab.id == activeTabId
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (active) ElectricCyan.copy(alpha = 0.14f) else ElevatedCarbon)
                    .border(
                        1.dp,
                        if (active) ElectricCyan.copy(alpha = 0.6f) else GlassBorder,
                        RoundedCornerShape(14.dp)
                    )
                    .clickable { onSwitchTab(tab) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tab,
                    contentDescription = null,
                    tint = if (active) ElectricCyan else TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(
                        text = tab.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = tab.url,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onCloseTab(tab.id) }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_close_tab),
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onClearCacheKeepAuth,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = MintVerified, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Clear Cache (Keep Google Sign-In)", color = TextPrimary)
            }
        }
    }
}

@Composable
private fun QuickLinkChip(
    title: String,
    url: String,
    onNewTab: (String, String) -> Unit
) {
    FilterChip(
        selected = false,
        onClick = { onNewTab(url, title) },
        label = { Text(title, style = MaterialTheme.typography.labelSmall, color = ElectricCyan) }
    )
}

@Composable
private fun AlertsHistorySection(
    alerts: List<RunAlertEntity>,
    onClearAlerts: () -> Unit
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Zero-Data Completion Log",
                    style = MaterialTheme.typography.titleSmall,
                    color = MintVerified
                )
                if (alerts.isNotEmpty()) {
                    TextButton(onClick = onClearAlerts) {
                        Text("Clear", color = TextSecondary)
                    }
                }
            }
        }

        if (alerts.isEmpty()) {
            item {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(ElevatedCarbon)
                        .padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = PulseViolet,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "Completed AI Studio runs will appear here offline so you can read statuses without extra data fetches.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(alerts, key = { it.id }) { alert ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(ElevatedCarbon)
                        .border(1.dp, MintVerified.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = MintVerified,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = alert.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                        }
                        if (alert.durationMs > 0L) {
                            Text(
                                text = String.format("%.1fs", alert.durationMs / 1000.0),
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricCyan
                            )
                        }
                    }
                    if (alert.promptPreview.isNotBlank()) {
                        Text(
                            text = "Prompt: ${alert.promptPreview}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = alert.responseSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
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
