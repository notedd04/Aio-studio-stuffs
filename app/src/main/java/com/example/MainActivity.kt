package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.NotificationHelper
import com.example.service.RunMonitorService
import com.example.ui.StudioPulseUiState
import com.example.ui.StudioPulseViewModel
import com.example.ui.components.AuthPopupDialog
import com.example.ui.components.FloatingPulseOrb
import com.example.ui.components.StudioPulseSheet
import com.example.ui.components.ZeroDataCompletionBanner
import com.example.ui.theme.AccentPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StudioPulseTheme

class MainActivity : ComponentActivity() {

    private val viewModel: StudioPulseViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntentExtras(intent)

        setContent {
            StudioPulseTheme {
                StudioPulseRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentExtras(intent)
    }

    private fun handleIntentExtras(intent: Intent?) {
        if (intent?.getBooleanExtra(NotificationHelper.EXTRA_FROM_COMPLETION_NOTIF, false) == true) {
            viewModel.onCompletionNotificationOpened()
        }
    }
}

@Composable
fun StudioPulseRoot(viewModel: StudioPulseViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.handleFileChooserResult(
            if (uris.isNullOrEmpty()) null else uris.toTypedArray()
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        viewModel.onRequestFilePicker = { acceptTypes ->
            filePickerLauncher.launch(
                if (acceptTypes.isEmpty()) arrayOf("*/*") else acceptTypes
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    AppLifecycleTracker.setBackgrounded(false)
                    viewModel.onForegroundChanged(false)
                    RunMonitorService.stop(context)
                }
                Lifecycle.Event.ON_STOP -> {
                    AppLifecycleTracker.setBackgrounded(true)
                    viewModel.onForegroundChanged(true)
                    if (viewModel.uiState.value.aiRunStatus.isRunning &&
                        viewModel.uiState.value.settings.notifyOnCompletion
                    ) {
                        RunMonitorService.startIfRunning(context)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler(enabled = state.isSheetOpen || state.browser.authPopupWebView != null || state.browser.canGoBack) {
        when {
            state.browser.authPopupWebView != null -> viewModel.browserController.closeAuthPopup()
            state.isSheetOpen -> viewModel.setSheetOpen(false)
            else -> viewModel.browserController.goBack()
        }
    }

    StudioPulseWorkspace(
        state = state,
        viewModel = viewModel
    )
}

@Composable
fun StudioPulseWorkspace(
    state: StudioPulseUiState,
    viewModel: StudioPulseViewModel
) {
    Scaffold(
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                val activeTabId = state.browser.activeTabId
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).also { host ->
                            viewModel.browserController.attachActiveWebView(host)
                        }
                    },
                    update = { host ->
                        // Ensure tab switches re-attach cleanly without reloading
                        if (activeTabId.isNotEmpty()) {
                            viewModel.browserController.attachActiveWebView(host)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (state.browser.isLoading && state.browser.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { state.browser.progress / 100f },
                    color = AccentPrimary,
                    trackColor = ObsidianBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .height(2.dp)
                        .align(Alignment.TopCenter)
                )
            }

            ZeroDataCompletionBanner(
                visible = state.showCompletionBanner,
                alert = state.latestUnreadAlert,
                onDismiss = { viewModel.dismissUnreadAlerts() },
                modifier = Modifier.align(Alignment.TopCenter)
            )

            val cellularMb = state.telemetry.cellularBytesConsumed / (1024f * 1024f)
            val capMb = state.settings.dataBudgetMb + state.settings.graceBonusMb
            val budgetExceeded = state.networkType.isMetered && cellularMb >= capMb
            val activeDownloads = state.downloads.count { it.status == "DOWNLOADING" }

            if (!state.isSheetOpen) {
                FloatingPulseOrb(
                    xFraction = state.settings.handleXFraction,
                    yFraction = state.settings.handleYFraction,
                    networkType = state.networkType,
                    isAiRunning = state.aiRunStatus.isRunning,
                    frozenCount = state.queuedRequests.size,
                    activeDownloadCount = activeDownloads,
                    budgetExceeded = budgetExceeded,
                    isPageFrozen = state.isPageFrozen,
                    onPositionCommitted = viewModel::saveHandlePosition,
                    onOpenSheet = { viewModel.setSheetOpen(true) },
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                )
            }

            StudioPulseSheet(
                state = state,
                onDismiss = { viewModel.setSheetOpen(false) },
                onSelectTab = viewModel::selectTab,
                onSelectToolsSubTab = viewModel::selectToolsSubTab,
                onBack = { viewModel.browserController.goBack() },
                onForward = { viewModel.browserController.goForward() },
                onReload = { viewModel.browserController.reload() },
                onNavigateUrl = viewModel::openUrl,
                onCutStreams = viewModel::cutActiveStreams,
                onToggleFreeze = viewModel::toggleManualFreeze,
                onBudgetMbChanged = viewModel::setBudgetMb,
                onCooldownSecChanged = viewModel::setCooldownSeconds,
                onModeSelected = viewModel::setGovernorMode,
                onUpdateSettings = viewModel::updateSettings,
                onToggleDesktopUa = viewModel::toggleDesktopUa,
                onSetCompressionRelayUrl = viewModel::setCompressionRelayUrl,
                onTestCompressionRelay = viewModel::testCompressionRelay,
                onApplyUltraLite = viewModel::applyUltraLitePreset,
                onApplyBalanced = viewModel::applyBalancedPreset,
                onGrantGraceBurst = viewModel::grantGraceBurst,
                onResetCounters = viewModel::resetSessionCounters,
                onClearCacheKeepAuth = { viewModel.browserController.clearCacheKeepAuth() },
                onReleaseQueued = viewModel::releaseQueued,
                onCancelQueued = viewModel::cancelQueued,
                onReleaseAllQueued = viewModel::releaseAllQueued,
                onCancelAllQueued = viewModel::cancelAllQueued,
                onAddDomainRule = viewModel::addDomainRule,
                onDeleteDomainRule = viewModel::deleteDomainRule,
                onNewTab = viewModel::createNewTab,
                onSwitchTab = viewModel::switchTab,
                onCloseTab = viewModel::closeTab,
                onEnqueueDownload = viewModel::enqueueDownload,
                onPauseDownload = viewModel::pauseDownload,
                onResumeDownload = viewModel::resumeDownload,
                onDeleteDownload = viewModel::deleteDownload,
                onFetchCompareSlot = viewModel::fetchIntoCompareSlot,
                onExportCompareReport = viewModel::exportCompareReport,
                onClearAlerts = viewModel::clearAlertHistory
            )

            AuthPopupDialog(
                popupWebView = state.browser.authPopupWebView,
                onClose = { viewModel.browserController.closeAuthPopup() }
            )
        }
    }
}
