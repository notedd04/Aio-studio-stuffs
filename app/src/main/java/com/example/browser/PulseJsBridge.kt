package com.example.browser

import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.example.data.StudioPulseRepository
import com.example.network.GateDecision
import com.example.network.NetworkGovernor
import com.example.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

class PulseJsBridge(
    private val context: Context,
    private val webViewProvider: () -> WebView?,
    private val governor: NetworkGovernor,
    private val repository: StudioPulseRepository,
    private val scope: CoroutineScope,
    private val onInteractionCallback: () -> Unit = {}
) {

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
    fun onAiRunStarted(promptPreview: String) {
        governor.updateAiRunStarted(promptPreview)
    }

    @JavascriptInterface
    fun onAiRunCompleted(responsePreview: String) {
        val status = governor.updateAiRunCompleted(responsePreview)
        val totalBytes = governor.telemetry.value.sessionBytesConsumed

        scope.launch(Dispatchers.IO) {
            repository.recordCompletionAlert(
                title = "AI Studio Run Complete",
                promptPreview = status.promptPreview,
                responseSummary = status.responsePreview.ifBlank {
                    "Generation finished cleanly under StudioPulse guard."
                },
                durationMs = status.lastDurationMs,
                bytesUsed = totalBytes
            )
        }

        if (governor.settings.value.notifyOnCompletion &&
            governor.networkType.value != com.example.network.NetworkType.OFFLINE
        ) {
            // If app is backgrounded, RunMonitorService handles it; if service wasn't started, post directly
            if (com.example.AppLifecycleTracker.isBackgrounded) {
                NotificationHelper.showCompletionNotification(
                    context = context,
                    summaryText = status.responsePreview,
                    durationMs = status.lastDurationMs
                )
            }
        }
    }

    @JavascriptInterface
    fun onActiveStreamCountChanged(count: Int) {
        governor.updateActiveStreamCount(count)
    }

    @JavascriptInterface
    fun onUserInteraction() {
        onInteractionCallback()
    }
}
