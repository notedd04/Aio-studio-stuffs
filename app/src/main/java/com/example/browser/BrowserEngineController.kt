package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.data.BrowserTabEntity
import com.example.data.DownloadManagerEngine
import com.example.data.StudioPulseRepository
import com.example.network.GovernorMode
import com.example.network.NetworkGovernor
import com.example.network.NetworkType
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowserUiState(
    val activeTabId: String = DEFAULT_TAB_ID,
    val currentUrl: String = AI_STUDIO_URL,
    val pageTitle: String = "Google AI Studio",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val authPopupWebView: WebView? = null
) {
    companion object {
        const val DEFAULT_TAB_ID = "tab_aistudio_main"
        const val AI_STUDIO_URL = "https://aistudio.google.com/"
    }
}

class BrowserEngineController(
    private val context: Context,
    private val governor: NetworkGovernor,
    private val repository: StudioPulseRepository,
    private val downloadManager: DownloadManagerEngine,
    private val scope: CoroutineScope,
    private val onLaunchFileChooser: (ValueCallback<Array<Uri>>, Array<String>) -> Unit,
    private val onDownloadEnqueued: (String) -> Unit
) {
    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    private val webViews = mutableMapOf<String, WebView>()
    private val stateDir = File(context.filesDir, "tab_states").apply { mkdirs() }
    private var serviceWorkerHooked = false
    private var freezeTimerJob: kotlinx.coroutines.Job? = null
    private var activeContainerRef: android.widget.FrameLayout? = null

    private val jsBridge = PulseJsBridge(
        context = context,
        webViewProvider = { getActiveWebView() },
        governor = governor,
        repository = repository,
        scope = scope,
        onInteractionCallback = { onUserInteractionThaw() },
        onStillwaterStateChanged = { active -> governor.setStillwaterHoldActive(active) }
    )

    fun attachActiveWebView(host: android.widget.FrameLayout) {
        activeContainerRef = host
        val tabId = _state.value.activeTabId
        val target = getOrCreateWebView(tabId, _state.value.currentUrl)
        if (host.childCount == 1 && host.getChildAt(0) === target) return
        host.removeAllViews()
        (target.parent as? ViewGroup)?.removeView(target)
        host.addView(
            target,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    fun onUserInteractionThaw() {
        governor.setPageFrozen(false)
        getActiveWebView()?.post {
            getActiveWebView()?.evaluateJavascript(
                "if(window.__setPulseFrozen){window.__setPulseFrozen(false);}",
                null
            )
        }
        scheduleIdleFreeze(4_500L)
    }

    fun toggleManualFreeze(freeze: Boolean) {
        freezeTimerJob?.cancel()
        governor.setPageFrozen(freeze)
        getActiveWebView()?.post {
            getActiveWebView()?.evaluateJavascript(
                "if(window.__setPulseFrozen){window.__setPulseFrozen($freeze);}",
                null
            )
        }
        if (freeze) {
            // Hard 8s safety auto-thaw for Stillwater consistency
            freezeTimerJob = scope.launch {
                delay(8_000L)
                toggleManualFreeze(false)
            }
        }
    }

    private fun scheduleIdleFreeze(delayMs: Long = 3_000L) {
        freezeTimerJob?.cancel()
        if (!governor.settings.value.autoFreezeAfterLoad) return
        freezeTimerJob = scope.launch {
            delay(delayMs)
            if (!governor.aiRunStatus.value.isRunning && governor.settings.value.autoFreezeAfterLoad) {
                governor.setPageFrozen(true)
                getActiveWebView()?.post {
                    getActiveWebView()?.evaluateJavascript(
                        "if(window.__setPulseFrozen){window.__setPulseFrozen(true);}",
                        null
                    )
                }
            }
        }
    }

    init {
        hookServiceWorkerController()
        scope.launch {
            governor.cutStreamSignal.collect {
                getActiveWebView()?.post {
                    getActiveWebView()?.evaluateJavascript(
                        "if(window.__studioPulseCutStreams){window.__studioPulseCutStreams();}",
                        null
                    )
                }
            }
        }
        scope.launch {
            governor.networkType.collect {
                syncWebViewImageBlocking()
            }
        }
    }

    private fun hookServiceWorkerController() {
        if (serviceWorkerHooked) return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)
        ) {
            serviceWorkerHooked = true
            runCatching {
                ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(
                    object : ServiceWorkerClientCompat() {
                        override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                            return governor.interceptWebRequest(request)
                        }
                    }
                )
            }
        }
    }

    fun getActiveWebView(): WebView? = webViews[_state.value.activeTabId]

    fun getOrCreateWebView(tabId: String, initialUrl: String = BrowserUiState.AI_STUDIO_URL): WebView {
        webViews[tabId]?.let { existing ->
            syncNavState(existing)
            return existing
        }

        val wv = createConfiguredWebView(tabId)
        webViews[tabId] = wv

        val restored = restoreTabState(tabId, wv)
        if (!restored || wv.url.isNullOrBlank()) {
            wv.loadUrl(initialUrl)
        }
        return wv
    }

    fun switchToTab(tab: BrowserTabEntity) {
        val prevWv = getActiveWebView()
        if (prevWv != null && tab.id != _state.value.activeTabId) {
            prevWv.onPause()
        }
        _state.update {
            it.copy(
                activeTabId = tab.id,
                currentUrl = tab.url,
                pageTitle = tab.title
            )
        }
        scope.launch(Dispatchers.IO) {
            repository.setActiveTab(tab.id)
        }
        val wv = getOrCreateWebView(tab.id, tab.url)
        wv.onResume()
        syncNavState(wv)
    }

    fun loadUrl(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return
        val normalized = when {
            trimmed.startsWith("https://") || trimmed.startsWith("http://") -> trimmed
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://duckduckgo.com/?q=${Uri.encode(trimmed)}"
        }
        getActiveWebView()?.loadUrl(normalized)
    }

    fun goBack(): Boolean {
        val wv = getActiveWebView() ?: return false
        return if (wv.canGoBack()) {
            wv.goBack()
            true
        } else {
            false
        }
    }

    fun goForward() {
        val wv = getActiveWebView() ?: return
        if (wv.canGoForward()) wv.goForward()
    }

    fun reload() {
        getActiveWebView()?.reload()
    }

    fun clearCacheKeepAuth() {
        getActiveWebView()?.clearCache(true)
        governor.clearBundleCache()
    }

    fun applyDesktopUserAgent(enabled: Boolean) {
        webViews.values.forEach { wv ->
            configureUserAgent(wv.settings, enabled)
        }
        getActiveWebView()?.reload()
    }

    fun syncJsPolicy(blockMedia: Boolean, blockTelemetry: Boolean, saveData: Boolean) {
        syncWebViewImageBlocking()
        webViews.values.forEach { wv ->
            wv.post {
                wv.evaluateJavascript(
                    "if(window.__updatePulsePolicy){window.__updatePulsePolicy($blockMedia,$blockTelemetry,$saveData);}",
                    null
                )
            }
        }
    }

    private fun syncWebViewImageBlocking() {
        val settings = governor.settings.value
        val netType = governor.networkType.value
        val strict = settings.mode == GovernorMode.STRICT_ALL ||
            (settings.mode == GovernorMode.ADAPTIVE_CELLULAR && netType.isMetered)
        val blockImages = strict && settings.blockImages
        val targetCacheMode = if (netType == NetworkType.OFFLINE) {
            WebSettings.LOAD_CACHE_ONLY
        } else {
            WebSettings.LOAD_CACHE_ELSE_NETWORK
        }
        webViews.values.forEach { wv ->
            wv.post {
                wv.settings.blockNetworkImage = blockImages
                wv.settings.cacheMode = targetCacheMode
            }
        }
    }

    fun onForegroundChanged(isBackgrounded: Boolean) {
        val wv = getActiveWebView()
        if (isBackgrounded) {
            CookieManager.getInstance().flush()
            saveTabState(_state.value.activeTabId, wv)
            if (!governor.aiRunStatus.value.isRunning) {
                wv?.onPause()
            }
        } else {
            wv?.onResume()
        }
    }

    fun closeTab(tabId: String) {
        val removed = webViews.remove(tabId)
        removed?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        File(stateDir, "$tabId.bin").delete()
    }

    fun closeAuthPopup() {
        _state.value.authPopupWebView?.let { popup ->
            (popup.parent as? ViewGroup)?.removeView(popup)
            popup.destroy()
        }
        _state.update { it.copy(authPopupWebView = null) }
    }

    fun destroyAll() {
        CookieManager.getInstance().flush()
        saveTabState(_state.value.activeTabId, getActiveWebView())
        closeAuthPopup()
        webViews.values.forEach { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        webViews.clear()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tabId: String): WebView {
        return WebView(context).apply {
            val webViewInstance = this
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webViewInstance, true)
            }

            val cur = governor.settings.value
            val strict = cur.mode == GovernorMode.STRICT_ALL ||
                (cur.mode == GovernorMode.ADAPTIVE_CELLULAR && governor.networkType.value.isMetered)

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
                allowFileAccess = false
                allowContentAccess = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                mediaPlaybackRequiresUserGesture = true
                blockNetworkImage = strict && cur.blockImages
                cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
                configureUserAgent(this, cur.desktopUserAgent)
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
                runCatching {
                    WebSettingsCompat.setWebAuthenticationSupport(
                        settings,
                        WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
                    )
                }
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                runCatching {
                    WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, true)
                }
            }

            setDownloadListener { url, _, contentDisposition, mimetype, _ ->
                val guessed = URLUtil.guessFileName(url, contentDisposition, mimetype)
                downloadManager.enqueueDownload(
                    url = url,
                    suggestedFileName = guessed,
                    mimeType = mimetype
                )
                onDownloadEnqueued(guessed)
            }

            addJavascriptInterface(jsBridge, "StudioPulseBridge")

            val startScript = PulseBridgeScript.buildDocumentStartScript(
                blockMediaInitially = cur.blockMediaStreams,
                blockTelemetryInitially = cur.blockTelemetry,
                saveDataInitially = cur.saveDataHeaders
            )
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                runCatching {
                    WebViewCompat.addDocumentStartJavaScript(this, startScript, setOf("*"))
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val req = request ?: return null
                    return governor.interceptWebRequest(req)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("https://") || url.startsWith("http://")) {
                        return false
                    }
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    }
                    return true
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    val activeUrl = url ?: return
                    freezeTimerJob?.cancel()
                    governor.beginFastBoot(3_500L)
                    if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        view?.evaluateJavascript(startScript, null)
                    }
                    if (tabId == _state.value.activeTabId) {
                        _state.update {
                            it.copy(
                                currentUrl = activeUrl,
                                isLoading = true,
                                canGoBack = view?.canGoBack() ?: false,
                                canGoForward = view?.canGoForward() ?: false
                            )
                        }
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    CookieManager.getInstance().flush()
                    val finishedUrl = url ?: _state.value.currentUrl
                    val finishedTitle = view?.title?.takeIf { it.isNotBlank() } ?: "HALO"
                    if (tabId == _state.value.activeTabId) {
                        _state.update {
                            it.copy(
                                currentUrl = finishedUrl,
                                pageTitle = finishedTitle,
                                isLoading = false,
                                progress = 100,
                                canGoBack = view?.canGoBack() ?: false,
                                canGoForward = view?.canGoForward() ?: false
                            )
                        }
                    }
                    saveTabState(tabId, view)
                    scheduleIdleFreeze(3_000L)
                    scope.launch(Dispatchers.IO) {
                        repository.upsertTab(
                            BrowserTabEntity(
                                id = tabId,
                                title = finishedTitle,
                                url = finishedUrl,
                                lastVisitedAt = System.currentTimeMillis(),
                                isActive = tabId == _state.value.activeTabId
                            )
                        )
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    val crashed = webViews.remove(tabId)
                    crashed?.let {
                        (it.parent as? ViewGroup)?.removeView(it)
                        it.destroy()
                    }
                    // Auto-recover renderer seamlessly for the active tab without losing URL/session
                    if (tabId == _state.value.activeTabId) {
                        activeContainerRef?.post {
                            activeContainerRef?.let { host ->
                                attachActiveWebView(host)
                            }
                        }
                    }
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tabId == _state.value.activeTabId) {
                        _state.update {
                            it.copy(
                                progress = newProgress,
                                isLoading = newProgress in 1..99
                            )
                        }
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank() && tabId == _state.value.activeTabId) {
                        _state.update { it.copy(pageTitle = title) }
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    val cb = filePathCallback ?: return false
                    val acceptTypes = fileChooserParams?.acceptTypes
                        ?.filter { it.isNotBlank() }
                        ?.toTypedArray()
                        ?: arrayOf("*/*")
                    onLaunchFileChooser(cb, acceptTypes)
                    return true
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val popupWebView = createAuthPopupWebView()
                    _state.update { it.copy(authPopupWebView = popupWebView) }
                    transport.webView = popupWebView
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onCloseWindow(window: WebView?) {
                    closeAuthPopup()
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createAuthPopupWebView(): WebView {
        return WebView(context).apply {
            val popupInstance = this
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(popupInstance, true)
            }
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                setSupportMultipleWindows(true)
                javaScriptCanOpenWindowsAutomatically = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    CookieManager.getInstance().flush()
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onCloseWindow(window: WebView?) {
                    closeAuthPopup()
                }
            }
        }
    }

    private fun configureUserAgent(settings: WebSettings, desktop: Boolean) {
        if (desktop) {
            settings.userAgentString =
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        } else {
            settings.userAgentString = WebSettings.getDefaultUserAgent(context)
        }
    }

    private fun syncNavState(wv: WebView) {
        _state.update {
            it.copy(
                currentUrl = wv.url ?: it.currentUrl,
                pageTitle = wv.title?.takeIf { t -> t.isNotBlank() } ?: it.pageTitle,
                canGoBack = wv.canGoBack(),
                canGoForward = wv.canGoForward()
            )
        }
    }

    private fun saveTabState(tabId: String, webView: WebView?) {
        val wv = webView ?: return
        runCatching {
            val bundle = Bundle()
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAVE_STATE)) {
                WebViewCompat.saveState(wv, bundle, 512 * 1024, true)
            } else {
                wv.saveState(bundle)
            }
            val parcel = android.os.Parcel.obtain()
            try {
                bundle.writeToParcel(parcel, 0)
                val bytes = parcel.marshall()
                if (bytes.size <= 512 * 1024) {
                    FileOutputStream(File(stateDir, "$tabId.bin")).use { it.write(bytes) }
                }
            } finally {
                parcel.recycle()
            }
        }
    }

    private fun restoreTabState(tabId: String, webView: WebView): Boolean {
        val file = File(stateDir, "$tabId.bin")
        if (!file.exists()) return false
        return runCatching {
            val bytes = FileInputStream(file).use { it.readBytes() }
            val parcel = android.os.Parcel.obtain()
            try {
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                val bundle = Bundle.CREATOR.createFromParcel(parcel)
                webView.restoreState(bundle) != null
            } finally {
                parcel.recycle()
            }
        }.getOrDefault(false)
    }
}
