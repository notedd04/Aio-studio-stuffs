package com.example.browser

import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.example.AppLifecycleTracker
import com.example.data.StudioPulseRepository
import com.example.network.GateDecision
import com.example.network.NetworkGovernor
import com.example.network.NetworkType
import com.example.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

class PulseJsBridge(
    private val context: Context,
    private val webViewProvider: () -> WebView?,
    private val governor: NetworkGovernor,
    private val repository: StudioPulseRepository,
    private val scope: CoroutineScope,
    private val onInteractionCallback: () -> Unit = {},
    private val onStillwaterStateChanged: (Boolean) -> Unit = {}
) {

    private var idleWatchdogJob: Job? = null

    @JavascriptInterface
    fun requestGate(gateId: String, url: String, method: String, kind: String) {
        scope.launch(Dispatchers.Default) {
            val decision = governor.evaluateJsRequestGate(url, method, kind)
            val allowed = decision is GateDecision.Proceed
            val reason = (decision as? GateDecision.Reject)?.reason.orEmpty()
            val safeId = JSONObject.quote(gateId)
            val safeReason = JSONObject.quote(reason)

            val wv = webViewProvider() ?: return@launch
            wv.post {
                wv.evaluateJavascript(
                    "if(window.__resolvePulseGate){window.__resolvePulseGate($safeId,$allowed,$safeReason);}",
                    null
                )
            }
        }
    }

    @JavascriptInterface
    fun onBytesTransferred(url: String, method: String, bytes: Long) {
        governor.reportJsTransferBytes(url, method, bytes)
    }

    @JavascriptInterface
    fun onStillwaterHoldChanged(active: Boolean) {
        onStillwaterStateChanged(active)
    }

    @JavascriptInterface
    fun onAiRunStarted(promptPreview: String) {
        governor.updateAiRunStarted(promptPreview)
        startIdleTimeoutWatchdog()
    }

    @JavascriptInterface
    fun onAiRunCompleted(responsePreview: String) {
        idleWatchdogJob?.cancel()
        val prev = governor.aiRunStatus.value
        // Debounce duplicate DOM + fetch completion signals within 1.5 seconds
        val now = System.currentTimeMillis()
        if (!prev.isRunning && (now - prev.lastCompletedAtMs) < 1_500L) {
            return
        }

        val status = governor.updateAiRunCompleted(responsePreview)
        val totalBytes = governor.telemetry.value.sessionBytesConsumed
        val summary = status.responsePreview.ifBlank {
            "Generation finished cleanly under HALO Stillwater guard."
        }

        scope.launch(Dispatchers.IO) {
            repository.recordCompletionAlert(
                title = "AI Response Ready",
                promptPreview = status.promptPreview,
                responseSummary = summary,
                durationMs = status.lastDurationMs,
                bytesUsed = totalBytes
            )
        }

        if (governor.settings.value.notifyOnCompletion &&
            governor.networkType.value != NetworkType.OFFLINE &&
            AppLifecycleTracker.isBackgrounded
        ) {
            NotificationHelper.showCompletionNotification(
                context = context,
                summaryText = summary,
                durationMs = status.lastDurationMs,
                sourceTitle = "AI Response Ready"
            )
        }
    }

    @JavascriptInterface
    fun onActiveStreamCountChanged(count: Int) {
        governor.updateActiveStreamCount(count)
    }

    @JavascriptInterface
    fun onHushBlocked(kind: String) {
        governor.recordHushCut(kind)
    }

    @JavascriptInterface
    fun onUserInteraction() {
        onInteractionCallback()
    }

    private fun startIdleTimeoutWatchdog() {
        idleWatchdogJob?.cancel()
        idleWatchdogJob = scope.launch(Dispatchers.Default) {
            val timeoutMs = 180_000L // 3-minute background idle safety timeout
            delay(timeoutMs)
            val current = governor.aiRunStatus.value
            if (current.isRunning && AppLifecycleTracker.isBackgrounded && governor.settings.value.notifyOnCompletion) {
                val elapsed = (System.currentTimeMillis() - current.startedAtMs).coerceAtLeast(timeoutMs)
                val updated = governor.updateAiRunCompleted(
                    "Timed out after ${elapsed / 60_000L}m idle in background."
                )
                repository.recordCompletionAlert(
                    title = "AI Run Idle Timeout",
                    promptPreview = updated.promptPreview,
                    responseSummary = updated.responsePreview,
                    durationMs = elapsed,
                    bytesUsed = governor.telemetry.value.sessionBytesConsumed
                )
                NotificationHelper.showIdleTimeoutNotification(
                    context = context,
                    promptPreview = updated.promptPreview,
                    elapsedMs = elapsed
                )
            }
        }
    }
}
