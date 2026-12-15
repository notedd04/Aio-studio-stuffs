package com.example.network

import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class NetworkGovernor(
    private val connectivityObserver: ConnectivityObserver,
    private val scheduler: CooldownScheduler = CooldownScheduler(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _settings = MutableStateFlow(GovernorSettings())
    val settings: StateFlow<GovernorSettings> = _settings.asStateFlow()

    val networkType: StateFlow<NetworkType> = connectivityObserver.networkType
    val queuedRequests: StateFlow<List<QueuedRequestItem>> = scheduler.queuedItems

    private val _telemetry = MutableStateFlow(TelemetrySnapshot())
    val telemetry: StateFlow<TelemetrySnapshot> = _telemetry.asStateFlow()

    private val _recentEvents = MutableStateFlow<List<TrafficEvent>>(emptyList())
    val recentEvents: StateFlow<List<TrafficEvent>> = _recentEvents.asStateFlow()

    private val _aiRunStatus = MutableStateFlow(AiRunStatus())
    val aiRunStatus: StateFlow<AiRunStatus> = _aiRunStatus.asStateFlow()

    private val _persistedEvents = MutableSharedFlow<TrafficEvent>(extraBufferCapacity = 64)
    val persistedEvents: SharedFlow<TrafficEvent> = _persistedEvents.asSharedFlow()

    private val _cutStreamSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val cutStreamSignal: SharedFlow<Unit> = _cutStreamSignal.asSharedFlow()

    private val sessionBytes = AtomicLong(0L)
    private val cellularBytes = AtomicLong(0L)
    private val savedBytes = AtomicLong(0L)
    private val blockedCounter = AtomicInteger(0)
    private val dedupeCounter = AtomicInteger(0)

    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val domainRules = ConcurrentHashMap<String, String>()

    init {
        scope.launch {
            scheduler.queuedItems.collect {
                syncTelemetry()
            }
        }
    }

    fun seedPersistedUsage(cellularBytesUsed: Long, savedBytesUsed: Long) {
        if (cellularBytesUsed > cellularBytes.get()) {
            cellularBytes.set(cellularBytesUsed)
        }
        if (savedBytesUsed > savedBytes.get()) {
            savedBytes.set(savedBytesUsed)
        }
        syncTelemetry()
    }

    fun updateDomainRules(rules: Map<String, String>) {
        domainRules.clear()
        domainRules.putAll(rules)
    }

    fun updateSettings(newSettings: GovernorSettings) {
        _settings.value = newSettings
    }

    fun setAppBackgrounded(backgrounded: Boolean) {
        scheduler.setAppBackgrounded(backgrounded)
    }

    fun releaseQueuedRequest(id: String) = scheduler.releaseRequest(id)

    fun cancelQueuedRequest(id: String) = scheduler.cancelRequest(id)

    fun releaseAllQueued() = scheduler.releaseAllQueued()

    fun grantGraceBurst(bonusMb: Float = 25f) {
        _settings.update { it.copy(graceBonusMb = it.graceBonusMb + bonusMb) }
    }

    fun resetSessionCounters() {
        sessionBytes.set(0L)
        cellularBytes.set(0L)
        savedBytes.set(0L)
        blockedCounter.set(0)
        dedupeCounter.set(0)
        _recentEvents.value = emptyList()
        syncTelemetry()
    }

    fun abortAllActiveStreams() {
        val count = activeCalls.size
        activeCalls.values.forEach { call ->
            runCatching { call.cancel() }
        }
        activeCalls.clear()
        scheduler.cancelAllQueued()
        _cutStreamSignal.tryEmit(Unit)
        if (count > 0) {
            recordEvent(
                TrafficEvent(
                    id = UUID.randomUUID().toString(),
                    url = "active-streams://cut-all",
                    host = "StudioPulse Guard",
                    method = "ABORT",
                    category = TrafficCategory.MEDIA_STREAM,
                    action = RequestAction.BLOCKED_STREAM,
                    bytesSavedEstimate = count * 1_200_000L
                )
            )
        }
        syncTelemetry()
    }

    fun updateAiRunStarted(promptPreview: String) {
        _aiRunStatus.update {
            it.copy(
                isRunning = true,
                startedAtMs = System.currentTimeMillis(),
                promptPreview = promptPreview.take(140)
            )
        }
    }

    fun updateAiRunCompleted(responsePreview: String): AiRunStatus {
        val now = System.currentTimeMillis()
        val prev = _aiRunStatus.value
        val duration = if (prev.startedAtMs > 0L) (now - prev.startedAtMs).coerceAtLeast(100L) else 0L
        val updated = prev.copy(
            isRunning = false,
            lastCompletedAtMs = now,
            responsePreview = responsePreview.take(220),
            lastDurationMs = duration,
            activeStreamCount = 0
        )
        _aiRunStatus.value = updated
        return updated
    }

    fun updateActiveStreamCount(count: Int) {
        _aiRunStatus.update { it.copy(activeStreamCount = count.coerceAtLeast(0)) }
    }

    suspend fun evaluateJsRequestGate(
        url: String,
        method: String,
        kind: String
    ): GateDecision {
        val category = when {
            kind.equals("media", ignoreCase = true) -> TrafficCategory.MEDIA_STREAM
            kind.equals("beacon", ignoreCase = true) -> TrafficCategory.TELEMETRY
            else -> TrafficClassifier.classify(url, method)
        }
        val host = TrafficClassifier.extractHost(url).lowercase()
        val ruleOverride = findDomainRule(host)
        if (ruleOverride == "BLOCK") {
            val reject = GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Blocked by custom domain rule ($host)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
            recordRejection(url, method, category, reject)
            return reject
        }
        val decision = if (ruleOverride == "ALLOW") {
            GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        } else {
            scheduler.evaluate(
                url = url,
                method = method,
                category = category,
                settings = _settings.value,
                networkType = networkType.value,
                cellularBytesUsed = cellularBytes.get()
            )
        }
        when (decision) {
            is GateDecision.Reject -> {
                recordRejection(url, method, category, decision)
            }
            is GateDecision.Proceed -> {
                recordEvent(
                    TrafficEvent(
                        id = decision.decisionId,
                        url = url,
                        host = TrafficClassifier.extractHost(url),
                        method = method,
                        category = category,
                        action = decision.action,
                        bytesTransferred = 0L
                    )
                )
            }
        }
        return decision
    }

    fun reportJsTransferBytes(url: String, method: String, bytes: Long) {
        if (bytes <= 0L) return
        val isMetered = networkType.value.isMetered
        sessionBytes.addAndGet(bytes)
        if (isMetered) {
            cellularBytes.addAndGet(bytes)
        }
        val category = TrafficClassifier.classify(url, method)
        recordEvent(
            TrafficEvent(
                id = UUID.randomUUID().toString(),
                url = url,
                host = TrafficClassifier.extractHost(url),
                method = method,
                category = category,
                action = RequestAction.ALLOWED,
                bytesTransferred = bytes
            )
        )
        syncTelemetry()
    }

    /**
     * Intercepts HTTP GET/HEAD subresource and document requests via OkHttp.
     * Returns null to let WebView handle POST/PUT/PATCH (preserving request bodies)
     * and top-level Google Auth redirects directly while Layer 2 JS Bridge governs fetch/XHR.
     */
    fun interceptWebRequest(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url?.toString() ?: return null
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null

        val method = request.method ?: "GET"
        // WebResourceRequest does not expose request body; delegate non-GET/HEAD to Chromium + JS bridge
        if (!method.equals("GET", ignoreCase = true) && !method.equals("HEAD", ignoreCase = true)) {
            return null
        }

        val acceptHeader = request.requestHeaders["Accept"]
        val category = TrafficClassifier.classify(url, method, acceptHeader)

        // Never risk breaking top-level interactive Google Auth main-frame redirects
        if (category == TrafficCategory.AUTH_CORE && request.isForMainFrame) {
            return null
        }

        val currentSettings = _settings.value
        val currentNet = networkType.value
        val host = TrafficClassifier.extractHost(url).lowercase()
        val ruleOverride = findDomainRule(host)

        if (ruleOverride == "BLOCK") {
            val reject = GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Blocked by custom domain rule ($host)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
            recordRejection(url, method, category, reject)
            return buildBlockedResponse(RequestAction.BLOCKED_STREAM)
        }

        val gateDecision = if (ruleOverride == "ALLOW") {
            GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        } else {
            runBlocking {
                scheduler.evaluate(
                    url = url,
                    method = method,
                    category = category,
                    settings = currentSettings,
                    networkType = currentNet,
                    cellularBytesUsed = cellularBytes.get()
                )
            }
        }

        if (gateDecision is GateDecision.Reject) {
            recordRejection(url, method, category, gateDecision)
            return buildBlockedResponse(gateDecision.action)
        }

        val actionUsed = (gateDecision as GateDecision.Proceed).action

        // If in Monitor Only and main frame, delegating directly avoids breaking complex HTML CSP/redirects,
        // otherwise execute through metered OkHttp for true byte accounting & stream inspection.
        if (request.isForMainFrame && currentSettings.mode == GovernorMode.MONITOR_ONLY) {
            return null
        }

        return executeMeteredOkHttp(request, url, method, category, actionUsed, currentSettings, currentNet)
    }

    private fun executeMeteredOkHttp(
        webRequest: WebResourceRequest,
        url: String,
        method: String,
        category: TrafficCategory,
        actionUsed: RequestAction,
        currentSettings: GovernorSettings,
        currentNet: NetworkType
    ): WebResourceResponse? {
        val callId = UUID.randomUUID().toString()
        val builder = Request.Builder().url(url).method(method, null)

        webRequest.requestHeaders.forEach { (key, value) ->
            if (!key.equals("Accept-Encoding", ignoreCase = true)) {
                builder.header(key, value)
            }
        }

        val cookieManager = runCatching { CookieManager.getInstance() }.getOrNull()
        val cookies = cookieManager?.getCookie(url)
        if (!cookies.isNullOrBlank()) {
            builder.header("Cookie", cookies)
        }

        val call = okHttpClient.newCall(builder.build())
        activeCalls[callId] = call
        syncTelemetry()

        return try {
            val response: Response = call.execute()

            // Sync Set-Cookie headers back to WebView CookieManager
            response.headers("Set-Cookie").forEach { setCookie ->
                cookieManager?.setCookie(url, setCookie)
            }

            val contentType = response.header("Content-Type") ?: "application/octet-stream"
            val mimeType = contentType.substringBefore(';').trim().ifBlank { "application/octet-stream" }
            val charset = parseCharset(contentType) ?: "UTF-8"
            val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L

            // Header-level stream & budget guard BEFORE reading response payload
            val refinedCategory = TrafficClassifier.classify(url, method, mimeHint = mimeType)
            val strictActive = currentSettings.mode == GovernorMode.STRICT_ALL ||
                (currentSettings.mode == GovernorMode.ADAPTIVE_CELLULAR && currentNet.isMetered)

            if (refinedCategory == TrafficCategory.MEDIA_STREAM &&
                currentSettings.blockMediaStreams &&
                (strictActive || currentSettings.mode == GovernorMode.ADAPTIVE_CELLULAR)
            ) {
                response.close()
                activeCalls.remove(callId)
                val reject = GateDecision.Reject(
                    action = RequestAction.BLOCKED_STREAM,
                    reason = "MIME $mimeType blocked before download",
                    estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(refinedCategory, contentLength)
                )
                recordRejection(url, method, refinedCategory, reject)
                return buildBlockedResponse(RequestAction.BLOCKED_STREAM)
            }

            if (currentNet.isMetered &&
                currentSettings.mode != GovernorMode.MONITOR_ONLY &&
                refinedCategory != TrafficCategory.AUTH_CORE &&
                refinedCategory != TrafficCategory.AI_GENERATION &&
                contentLength > 0L &&
                (cellularBytes.get() + contentLength) > currentSettings.effectiveBudgetBytes
            ) {
                response.close()
                activeCalls.remove(callId)
                val reject = GateDecision.Reject(
                    action = RequestAction.BLOCKED_BUDGET,
                    reason = "Response (${contentLength / 1024} KB) exceeds data budget",
                    estimatedSavedBytes = contentLength
                )
                recordRejection(url, method, refinedCategory, reject)
                return buildBlockedResponse(RequestAction.BLOCKED_BUDGET)
            }

            val body = response.body
            if (body == null) {
                response.close()
                activeCalls.remove(callId)
                return null
            }

            val responseHeaders = mutableMapOf<String, String>()
            for (i in 0 until response.headers.size) {
                val name = response.headers.name(i)
                if (!name.equals("Content-Encoding", ignoreCase = true) &&
                    !name.equals("Transfer-Encoding", ignoreCase = true)
                ) {
                    responseHeaders[name] = response.headers.value(i)
                }
            }

            val meteredStream = MeteredInputStream(
                delegate = body.byteStream(),
                isMetered = currentNet.isMetered,
                onChunk = { delta ->
                    sessionBytes.addAndGet(delta)
                    if (currentNet.isMetered) {
                        cellularBytes.addAndGet(delta)
                    }
                },
                onClose = { totalRead ->
                    activeCalls.remove(callId)
                    runCatching { response.close() }
                    recordEvent(
                        TrafficEvent(
                            id = callId,
                            url = url,
                            host = TrafficClassifier.extractHost(url),
                            method = method,
                            category = refinedCategory,
                            action = actionUsed,
                            bytesTransferred = totalRead
                        )
                    )
                    syncTelemetry()
                }
            )

            WebResourceResponse(
                mimeType,
                charset,
                response.code.coerceIn(200, 599),
                response.message.ifBlank { "OK" },
                responseHeaders,
                meteredStream
            )
        } catch (_: Exception) {
            activeCalls.remove(callId)
            syncTelemetry()
            null // Gracefully fall back or fail cleanly if cancelled
        }
    }

    private fun buildBlockedResponse(action: RequestAction): WebResourceResponse {
        val code = if (action == RequestAction.BLOCKED_STREAM) 204 else 429
        val reason = if (action == RequestAction.BLOCKED_STREAM) "No Content" else "Too Many Requests"
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            code,
            reason,
            mapOf("X-StudioPulse-Guard" to action.name),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    private fun recordRejection(
        url: String,
        method: String,
        category: TrafficCategory,
        reject: GateDecision.Reject
    ) {
        savedBytes.addAndGet(reject.estimatedSavedBytes)
        if (reject.action == RequestAction.DEDUPLICATED) {
            dedupeCounter.incrementAndGet()
        } else {
            blockedCounter.incrementAndGet()
        }
        recordEvent(
            TrafficEvent(
                id = UUID.randomUUID().toString(),
                url = url,
                host = TrafficClassifier.extractHost(url),
                method = method,
                category = category,
                action = reject.action,
                bytesSavedEstimate = reject.estimatedSavedBytes
            )
        )
        syncTelemetry()
    }

    private fun recordEvent(event: TrafficEvent) {
        _recentEvents.update { current ->
            (listOf(event) + current).take(80)
        }
        _persistedEvents.tryEmit(event)
    }

    private fun syncTelemetry() {
        _telemetry.value = TelemetrySnapshot(
            sessionBytesConsumed = sessionBytes.get(),
            cellularBytesConsumed = cellularBytes.get(),
            estimatedBytesSaved = savedBytes.get(),
            blockedCount = blockedCounter.get(),
            queuedCount = scheduler.queuedItems.value.size,
            deduplicatedCount = dedupeCounter.get(),
            activeConnections = activeCalls.size
        )
    }

    private fun findDomainRule(host: String): String? {
        if (host.isBlank()) return null
        domainRules[host]?.let { return it }
        return domainRules.entries.firstOrNull { (pattern, _) ->
            host.endsWith(".$pattern") || host == pattern
        }?.value
    }

    private fun parseCharset(contentType: String): String? {
        val parts = contentType.split(';')
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.startsWith("charset=", ignoreCase = true)) {
                return trimmed.substringAfter('=').trim().trim('"')
            }
        }
        return null
    }

    private class MeteredInputStream(
        private val delegate: InputStream,
        private val isMetered: Boolean,
        private val onChunk: (Long) -> Unit,
        private val onClose: (Long) -> Unit
    ) : FilterInputStream(delegate) {
        private var totalBytes = 0L
        private var closed = false

        override fun read(): Int {
            val b = delegate.read()
            if (b != -1) {
                totalBytes++
                onChunk(1L)
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                totalBytes += count
                onChunk(count.toLong())
            }
            return count
        }

        override fun close() {
            if (!closed) {
                closed = true
                runCatching { delegate.close() }
                onClose(totalBytes)
            }
        }
    }
}
