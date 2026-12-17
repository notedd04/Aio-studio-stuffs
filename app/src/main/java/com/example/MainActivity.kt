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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.example.ui.theme.AccentMuted
import com.example.ui.theme.AccentPrimary
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StudioPulseTheme
import kotlinx.coroutines.delay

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
        NotificationHelper.clearStaleTrayNotifications(context)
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
                    // Ensure zero ongoing tray notification clutter in background
                    NotificationHelper.clearStaleTrayNotifications(context)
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
    // First-Breath Launch sequence: empty black -> ring draws -> 4 lines -> breath -> page wipes in
    var splashStage by remember { mutableStateOf(0) }
    var orbRevealCenter by remember { mutableStateOf(Offset.Unspecified) }

    LaunchedEffect(Unit) {
        splashStage = 1
        delay(520L)
        splashStage = 2
        delay(420L)
        splashStage = 3
    }

    val pageAlpha by animateFloatAsState(
        targetValue = if (splashStage >= 2) 1f else 0f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "page_reveal"
    )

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
                    .alpha(pageAlpha)
            ) {
                val activeTabId = state.browser.activeTabId
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).also { host ->
                            viewModel.browserController.attachActiveWebView(host)
                        }
                    },
                    update = { host ->
                        if (activeTabId.isNotEmpty()) {
                            viewModel.browserController.attachActiveWebView(host)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Stillwater Veil & Thin Shimmer Sweep while frozen/paused (non-blocking)
            StillwaterVeilOverlay(
                visible = (state.isStillwaterActive || state.isPageFrozen) && !state.isSheetOpen
            )

            if (state.browser.isLoading && state.browser.progress in 1..99 && splashStage >= 2) {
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
            val savedMb = state.telemetry.estimatedBytesSaved / (1024f * 1024f)
            val capMb = state.settings.dataBudgetMb + state.settings.graceBonusMb
            val budgetExceeded = state.networkType.isMetered && cellularMb >= capMb
            val activeDownloads = state.downloads.count { it.status == "DOWNLOADING" }
            val savedRatio = (savedMb / 25f).coerceIn(0.12f, 1f)

            if (splashStage >= 2) {
                FloatingPulseOrb(
                    xFraction = state.settings.handleXFraction,
                    yFraction = state.settings.handleYFraction,
                    networkType = state.networkType,
                    isAiRunning = state.aiRunStatus.isRunning,
                    frozenCount = state.queuedRequests.size,
                    activeDownloadCount = activeDownloads,
                    budgetExceeded = budgetExceeded,
                    isPageFrozen = state.isPageFrozen,
                    isStillwaterActive = state.isStillwaterActive,
                    savedBytesRatio = savedRatio,
                    hushPulseSeq = state.telemetry.hushCutPulseSeq,
                    isSheetOpen = state.isSheetOpen,
                    onPositionCommitted = viewModel::saveHandlePosition,
                    onOpenSheet = { center ->
                        orbRevealCenter = center
                        viewModel.setSheetOpen(!state.isSheetOpen)
                    },
                    onFlickPrevTab = { viewModel.switchRelativeTab(-1) },
                    onFlickNextTab = { viewModel.switchRelativeTab(1) },
                    onFlickNewTab = { viewModel.createNewTab() },
                    onQuickBack = { viewModel.browserController.goBack() },
                    onQuickReload = { viewModel.browserController.reload() },
                    onQuickToggleFreeze = { viewModel.toggleManualFreeze(!state.isPageFrozen) },
                    onQuickCutStreams = viewModel::cutActiveStreams,
                    modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                )
            }

            StudioPulseSheet(
                state = state,
                orbOrigin = orbRevealCenter,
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

            // First-Breath Launch Overlay
            AnimatedVisibility(
                visible = splashStage < 3,
                exit = fadeOut(tween(420, easing = FastOutSlowInEasing))
            ) {
                FirstBreathIntroOverlay(stage = splashStage)
            }
        }
    }
}

@Composable
private fun FirstBreathIntroOverlay(stage: Int) {
    val ringSweep by animateFloatAsState(
        targetValue = if (stage >= 1) 360f else 0f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "intro_ring"
    )
    val lineInward by animateFloatAsState(
        targetValue = if (stage >= 1) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
        label = "intro_lines"
    )
    val breath by animateFloatAsState(
        targetValue = if (stage == 2) 1.12f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "intro_breath"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg)
    ) {
        Canvas(modifier = Modifier.size(64.dp)) {
            val r = (size.minDimension / 2f) * breath
            val stroke = 1.6.dp.toPx()
            drawArc(
                color = AccentPrimary,
                startAngle = -90f,
                sweepAngle = ringSweep,
                useCenter = false,
                topLeft = Offset(size.width / 2f - r, size.height / 2f - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )

            val cx = size.width / 2f
            val cy = size.height / 2f
            val outer = r * 0.62f
            val inner = outer * (1f - 0.68f * lineInward)
            for (i in 0 until 4) {
                val rad = Math.toRadians((i * 90.0))
                val c = kotlin.math.cos(rad).toFloat()
                val s = kotlin.math.sin(rad).toFloat()
                drawLine(
                    color = if (i % 2 == 0) AccentPrimary else AccentMuted,
                    start = Offset(cx + c * outer, cy + s * outer),
                    end = Offset(cx + c * inner, cy + s * inner),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun StillwaterVeilOverlay(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(320))
    ) {
        val shimmerTransition = rememberInfiniteTransition(label = "stillwater_shimmer")
        val sweepFrac by shimmerTransition.animateFloat(
            initialValue = -0.35f,
            targetValue = 1.35f,
            animationSpec = infiniteRepeatable(
                animation = tween(1750, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "veil_sweep"
        )
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = Color.White.copy(alpha = 0.05f))
            val x = size.width * sweepFrac
            val bandW = size.width * 0.28f
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    startX = x - bandW,
                    endX = x + bandW
                ),
                topLeft = Offset.Zero,
                size = size
            )
        }
    }
}
