package com.example.network

import android.net.TrafficStats
import android.os.Process
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class NetworkGovernor(
    private val connectivityObserver: ConnectivityObserver,
    private val scheduler: CooldownScheduler = CooldownScheduler(),
    private val assetCache: ImmutableAssetCache? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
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
    val isPageFrozen: StateFlow<Boolean> = scheduler.isPageFrozen

    private val _isStillwaterActive = MutableStateFlow(false)
    val isStillwaterActive: StateFlow<Boolean> = _isStillwaterActive.asStateFlow()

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
    private val videoSavedBytes = AtomicLong(0L)
    private val imageSavedBytes = AtomicLong(0L)
    private val trackerSavedBytes = AtomicLong(0L)
    private val cacheSavedBytes = AtomicLong(0L)
    private val hushPulseSeq = AtomicInteger(0)
    private val blockedCounter = AtomicInteger(0)
    private val cacheHitCounter = AtomicInteger(0)
    private val dedupeCounter = AtomicInteger(0)

    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val domainRules = ConcurrentHashMap<String, String>()

    private var lastUidTotalBytes: Long = readUidBytesSafe()

    init {
        scope.launch {
            scheduler.queuedItems.collect {
                syncTelemetry()
            }
        }
        // Calibrate real OS socket bytes via UID TrafficStats without double-counting WebView + JS callbacks
        scope.launch {
            while (true) {
                delay(2_000L)
                sampleUidTrafficStats()
            }
        }
    }

    private fun readUidBytesSafe(): Long {
        return runCatching {
            val uid = Process.myUid()
            val rx = TrafficStats.getUidRxBytes(uid)
            val tx = TrafficStats.getUidTxBytes(uid)
            if (rx == TrafficStats.UNSUPPORTED.toLong() || tx == TrafficStats.UNSUPPORTED.toLong()) {
                -1L
            } else {
                (rx + tx).coerceAtLeast(0L)
            }
        }.getOrDefault(-1L)
    }

    private fun sampleUidTrafficStats() {
        val currentTotal = readUidBytesSafe()
        if (currentTotal < 0L) return
        if (lastUidTotalBytes < 0L) {
            lastUidTotalBytes = currentTotal
            return
        }
        val delta = (currentTotal - lastUidTotalBytes).coerceAtLeast(0L)
        lastUidTotalBytes = currentTotal
        if (delta > 0L) {
            sessionBytes.addAndGet(delta)
            if (networkType.value.isMetered) {
                cellularBytes.addAndGet(delta)
            }
            syncTelemetry()
        }
    }

    fun seedPersistedUsage(cellularBytesUsed: Long, savedBytesUsed: Long) {
        if (cellularBytesUsed > cellularBytes.get()) cellularBytes.set(cellularBytesUsed)
        if (savedBytesUsed > savedBytes.get()) savedBytes.set(savedBytesUsed)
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

    fun setPageFrozen(frozen: Boolean) {
        scheduler.setPageFrozen(frozen)
        if (!frozen) _isStillwaterActive.value = false
    }

    fun setStillwaterHoldActive(active: Boolean) {
        _isStillwaterActive.value = active
    }

    fun beginFastBoot(durationMs: Long = 3_500L) {
        scheduler.beginFastBoot(durationMs)
    }

    suspend fun testCompressionRelay(rawUrl: String): Result<String> =
        kotlinx.coroutines.withContext(Dispatchers.IO) {
            runCatching {
                val base = rawUrl.trim().trimEnd('/')
                require(base.startsWith("https://") || base.startsWith("http://")) {
                    "Relay URL must start with https://"
                }
                val req = Request.Builder().url("$base/health").get().build()
                okHttpClient.newCall(req).execute().use { resp ->
                    require(resp.isSuccessful) { "HTTP ${resp.code}" }
                    "Relay Ready (HTTP ${resp.code})"
                }
            }
        }

    fun releaseQueuedRequest(id: String) = scheduler.releaseRequest(id)
    fun cancelQueuedRequest(id: String) = scheduler.cancelRequest(id)
    fun releaseAllQueued() = scheduler.releaseAllQueued()
    fun cancelAllQueued() = scheduler.cancelAllQueued()

    fun grantGraceBurst(bonusMb: Float = 25f) {
        _settings.update { it.copy(graceBonusMb = it.graceBonusMb + bonusMb) }
    }

    fun clearBundleCache() {
        assetCache?.clear()
    }

    fun resetSessionCounters() {
        sessionBytes.set(0L)
        cellularBytes.set(0L)
        savedBytes.set(0L)
        videoSavedBytes.set(0L)
        imageSavedBytes.set(0L)
        trackerSavedBytes.set(0L)
        cacheSavedBytes.set(0L)
        blockedCounter.set(0)
        cacheHitCounter.set(0)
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
        recordHushCut("manual_cut", count.coerceAtLeast(1) * 1_200_000L)
    }

    fun recordHushCut(kind: String, bytesOverride: Long = 350_000L) {
        val delta = bytesOverride.coerceAtLeast(50_000L)
        savedBytes.addAndGet(delta)
        videoSavedBytes.addAndGet(delta)
        blockedCounter.incrementAndGet()
        hushPulseSeq.incrementAndGet()
        recordEvent(
            TrafficEvent(
                id = UUID.randomUUID().toString(),
                url = "hush://$kind",
                host = "Hush Engine",
                method = "CUT",
                category = TrafficCategory.MEDIA_STREAM,
                action = RequestAction.BLOCKED_STREAM,
                bytesSavedEstimate = delta
            )
        )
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

    fun recordExternalBytesConsumed(
        url: String,
        method: String,
        bytes: Long,
        category: TrafficCategory = TrafficCategory.GENERAL
    ) {
        if (bytes <= 0L) return
        // If TrafficStats UID metering is unavailable (e.g. JVM unit tests), accumulate explicitly
        if (lastUidTotalBytes < 0L) {
            sessionBytes.addAndGet(bytes)
            if (networkType.value.isMetered) {
                cellularBytes.addAndGet(bytes)
            }
        }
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

    fun remainingBudgetBytes(): Long {
        return (_settings.value.effectiveBudgetBytes - cellularBytes.get()).coerceAtLeast(0L)
    }

    suspend fun evaluateJsRequestGate(
        url: String,
        method: String,
        kind: String
    ): GateDecision {
        val category = when {
            kind.equals("media", ignoreCase = true) -> TrafficCategory.MEDIA_STREAM
            kind.equals("beacon", ignoreCase = true) -> TrafficCategory.TELEMETRY
            kind.equals("image", ignoreCase = true) -> TrafficCategory.IMAGE
            else -> TrafficClassifier.classify(url, method)
        }
        val host = TrafficClassifier.extractHost(url).lowercase()
        val ruleOverride = findDomainRule(host)
        if (ruleOverride == "BLOCK") {
            val reject = GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Blocked by Room rule ($host)",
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
            is GateDecision.Reject -> recordRejection(url, method, category, decision)
            is GateDecision.Proceed -> {
                recordEvent(
                    TrafficEvent(
                        id = decision.decisionId,
                        url = url,
                        host = host,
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
        val category = TrafficClassifier.classify(url, method)
        // Log per-host feed metadata without double-adding bytes when OS TrafficStats is active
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
    }

    fun interceptWebRequest(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url?.toString() ?: return null
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null

        val method = request.method ?: "GET"
        if (!method.equals("GET", ignoreCase = true) && !method.equals("HEAD", ignoreCase = true)) {
            return null
        }

        val acceptHeader = request.requestHeaders["Accept"]
        val hasRangeHeader = request.requestHeaders.keys.any { it.equals("Range", ignoreCase = true) }
        val category = TrafficClassifier.classify(url, method, acceptHeader)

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
                reason = "Blocked by Room rule ($host)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
            recordRejection(url, method, category, reject)
            return buildBlockedResponse(RequestAction.BLOCKED_STREAM, category)
        }

        // 0-byte local disk cache hit for hashed/immutable JS/CSS/WASM bundles
        if (currentSettings.cacheStaticBundles &&
            assetCache != null &&
            ruleOverride != "BYPASS_CACHE" &&
            assetCache.isCacheableCandidate(url, method)
        ) {
            val cached = assetCache.get(url)
            if (cached != null) {
                val saved = cached.bytes.size.toLong()
                savedBytes.addAndGet(saved)
                cacheSavedBytes.addAndGet(saved)
                cacheHitCounter.incrementAndGet()
                recordEvent(
                    TrafficEvent(
                        id = UUID.randomUUID().toString(),
                        url = url,
                        host = host,
                        method = method,
                        category = category,
                        action = RequestAction.SERVED_FROM_CACHE,
                        bytesTransferred = 0L,
                        bytesSavedEstimate = saved
                    )
                )
                syncTelemetry()
                return WebResourceResponse(
                    cached.mimeType,
                    cached.charset,
                    200,
                    "OK",
                    mapOf(
                        "X-Halo-Cache" to "HIT",
                        "Access-Control-Allow-Origin" to "*"
                    ),
                    ByteArrayInputStream(cached.bytes)
                )
            }
        }

        // Zero-block synchronous gate (prevents Chromium IO thread deadlocks!)
        val gateDecision = if (ruleOverride == "ALLOW") {
            GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        } else {
            scheduler.evaluateStaticFast(
                url = url,
                method = method,
                category = category,
                settings = currentSettings,
                networkType = currentNet,
                cellularBytesUsed = cellularBytes.get(),
                hasRangeHeader = hasRangeHeader
            )
        }

        if (gateDecision is GateDecision.Reject) {
            recordRejection(url, method, category, gateDecision)
            return buildBlockedResponse(gateDecision.action, category)
        }

        val actionUsed = (gateDecision as GateDecision.Proceed).action
        if (currentSettings.mode == GovernorMode.MONITOR_ONLY) {
            return null
        }

        val strictActive = currentSettings.mode == GovernorMode.STRICT_ALL ||
            (currentSettings.mode == GovernorMode.ADAPTIVE_CELLULAR && currentNet.isMetered)

        val relayConfigured = currentSettings.compressionRelayUrl.trim().startsWith("https://")
        val imageRewritten = strictActive && currentSettings.lowQualityGate &&
            category == TrafficCategory.IMAGE && LowQualityGate.rewriteImageUrl(url) != url

        val isStaticCacheWrite = currentSettings.cacheStaticBundles &&
            assetCache != null &&
            !request.isForMainFrame &&
            assetCache.isCacheableCandidate(url, method) &&
            isHashedStaticBundle(url)

        val needsOkHttpProxy = imageRewritten || isStaticCacheWrite ||
            (relayConfigured && (request.isForMainFrame || category == TrafficCategory.IMAGE) && category != TrafficCategory.AUTH_CORE)

        if (!needsOkHttpProxy) {
            return null
        }

        return executeMeteredOkHttp(request, url, method, category, actionUsed, currentSettings, currentNet)
    }

    private fun isHashedStaticBundle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains(".min.") ||
            lower.contains("chunk") ||
            lower.contains("bundle") ||
            lower.contains("immutable") ||
            lower.contains("_next/static") ||
            lower.contains("/static/js/") ||
            lower.contains("/static/css/")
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
        val strictActive = currentSettings.mode == GovernorMode.STRICT_ALL ||
            (currentSettings.mode == GovernorMode.ADAPTIVE_CELLULAR && currentNet.isMetered)

        var targetUrl = url
        var wasDownscaled = false
        if (strictActive && currentSettings.lowQualityGate && category == TrafficCategory.IMAGE) {
            val rewritten = LowQualityGate.rewriteImageUrl(url)
            if (rewritten != url) {
                targetUrl = rewritten
                wasDownscaled = true
            }
        }

        val relayBase = currentSettings.compressionRelayUrl.trim().trimEnd('/')
        val useRelay = relayBase.startsWith("https://") &&
            !url.startsWith(relayBase) &&
            (webRequest.isForMainFrame || category == TrafficCategory.IMAGE)
        if (useRelay) {
            val encodedTarget = java.net.URLEncoder.encode(targetUrl, "UTF-8")
            val sep = if (relayBase.contains("?")) "&" else "?"
            val path = if (relayBase.endsWith("/proxy")) relayBase else "$relayBase/proxy"
            targetUrl = "${path}${sep}strip=1&img_w=200&img_q=35&url=$encodedTarget"
        }

        val builder = Request.Builder().url(targetUrl).method(method, null)

        webRequest.requestHeaders.forEach { (key, value) ->
            if (!key.equals("Accept-Encoding", ignoreCase = true)) {
                builder.header(key, value)
            }
        }

        if (currentSettings.saveDataHeaders && currentSettings.mode != GovernorMode.MONITOR_ONLY) {
            builder.header("Save-Data", "on")
            builder.header("DPR", "1")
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

            if (response.code !in 200..299) {
                response.close()
                activeCalls.remove(callId)
                syncTelemetry()
                return null
            }

            val originalHost = TrafficClassifier.extractHost(url)
            val finalHost = response.request.url.host
            if (webRequest.isForMainFrame && !useRelay && !originalHost.equals(finalHost, ignoreCase = true)) {
                response.close()
                activeCalls.remove(callId)
                syncTelemetry()
                return null
            }

            response.headers("Set-Cookie").forEach { setCookie ->
                cookieManager?.setCookie(url, setCookie)
            }

            val contentType = response.header("Content-Type") ?: "application/octet-stream"
            val mimeType = contentType.substringBefore(';').trim().ifBlank { "application/octet-stream" }
            val charset = parseCharset(contentType) ?: "UTF-8"
            val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val refinedCategory = TrafficClassifier.classify(url, method, mimeHint = mimeType)

            val shouldBlockByMime = when {
                refinedCategory == TrafficCategory.MEDIA_STREAM && currentSettings.blockMediaStreams && strictActive -> true
                refinedCategory == TrafficCategory.FONT && currentSettings.blockFonts && strictActive -> true
                refinedCategory == TrafficCategory.IMAGE && currentSettings.blockImages && strictActive -> true
                else -> false
            }

            if (shouldBlockByMime) {
                response.close()
                activeCalls.remove(callId)
                val reject = GateDecision.Reject(
                    action = RequestAction.BLOCKED_STREAM,
                    reason = "MIME $mimeType cut by Hush",
                    estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(refinedCategory, contentLength)
                )
                recordRejection(url, method, refinedCategory, reject)
                return buildBlockedResponse(RequestAction.BLOCKED_STREAM, refinedCategory)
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
                    !name.equals("Transfer-Encoding", ignoreCase = true) &&
                    !name.equals("Content-Length", ignoreCase = true)
                ) {
                    responseHeaders[name] = response.headers.value(i)
                }
            }

            if (strictActive && currentSettings.lowQualityGate &&
                refinedCategory == TrafficCategory.IMAGE &&
                contentLength in 24_577L..4_194_304L
            ) {
                val rawBytes = body.bytes()
                response.close()
                activeCalls.remove(callId)
                val compressed = LowQualityGate.downscaleRasterImage(rawBytes, mimeType)
                val finalBytes = compressed?.first ?: rawBytes
                val finalMime = compressed?.second ?: mimeType
                val savedDelta = (rawBytes.size - finalBytes.size).coerceAtLeast(0).toLong() +
                    if (wasDownscaled) 120_000L else 0L
                if (savedDelta > 0L) {
                    savedBytes.addAndGet(savedDelta)
                    imageSavedBytes.addAndGet(savedDelta)
                }
                recordEvent(
                    TrafficEvent(
                        id = callId,
                        url = url,
                        host = TrafficClassifier.extractHost(url),
                        method = method,
                        category = refinedCategory,
                        action = if (wasDownscaled || compressed != null) RequestAction.DOWNSCALED else actionUsed,
                        bytesTransferred = rawBytes.size.toLong(),
                        bytesSavedEstimate = savedDelta
                    )
                )
                syncTelemetry()
                return WebResourceResponse(
                    finalMime,
                    charset,
                    200,
                    "OK",
                    responseHeaders,
                    ByteArrayInputStream(finalBytes)
                )
            }

            val cache = assetCache
            val shouldCacheBundle = currentSettings.cacheStaticBundles &&
                cache != null &&
                response.code == 200 &&
                cache.isCacheableCandidate(url, method, mimeType)

            val effectiveAction = if (wasDownscaled) RequestAction.DOWNSCALED else actionUsed

            val meteredStream = MeteredInputStream(
                delegate = body.byteStream(),
                captureForCache = shouldCacheBundle,
                onChunk = { delta ->
                    if (lastUidTotalBytes < 0L) {
                        sessionBytes.addAndGet(delta)
                        if (currentNet.isMetered) cellularBytes.addAndGet(delta)
                    }
                },
                onClose = { totalRead, capturedBytes ->
                    activeCalls.remove(callId)
                    runCatching { response.close() }
                    if (cache != null && shouldCacheBundle && capturedBytes != null && capturedBytes.isNotEmpty()) {
                        cache.put(url, capturedBytes, mimeType, charset)
                    }
                    if (wasDownscaled) {
                        savedBytes.addAndGet(120_000L)
                        imageSavedBytes.addAndGet(120_000L)
                    }
                    recordEvent(
                        TrafficEvent(
                            id = callId,
                            url = url,
                            host = TrafficClassifier.extractHost(url),
                            method = method,
                            category = refinedCategory,
                            action = effectiveAction,
                            bytesTransferred = totalRead,
                            bytesSavedEstimate = if (wasDownscaled) 120_000L else 0L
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
            null
        }
    }

    private fun buildBlockedResponse(
        action: RequestAction,
        category: TrafficCategory = TrafficCategory.GENERAL
    ): WebResourceResponse {
        if (category == TrafficCategory.IMAGE) {
            return WebResourceResponse(
                "image/gif",
                "binary",
                200,
                "OK",
                mapOf("X-Halo-Guard" to action.name, "Access-Control-Allow-Origin" to "*"),
                ByteArrayInputStream(TRANSPARENT_GIF_1X1)
            )
        }
        if (category == TrafficCategory.TELEMETRY) {
            return WebResourceResponse(
                "application/json",
                "UTF-8",
                200,
                "OK",
                mapOf("X-Halo-Guard" to action.name, "Access-Control-Allow-Origin" to "*"),
                ByteArrayInputStream("{}".toByteArray())
            )
        }
        val code = if (action == RequestAction.BLOCKED_STREAM) 204 else 429
        val reason = if (action == RequestAction.BLOCKED_STREAM) "No Content" else "Frozen"
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            code,
            reason,
            mapOf("X-Halo-Guard" to action.name, "Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    companion object {
        private val TRANSPARENT_GIF_1X1 = byteArrayOf(
            0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 0x01, 0x00, 0x01, 0x00,
            0x80.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x21,
            0xF9.toByte(), 0x04, 0x01, 0x00, 0x00, 0x00, 0x00, 0x2C, 0x00, 0x00,
            0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0x02, 0x02, 0x44,
            0x01, 0x00, 0x3B
        )
    }

    private fun recordRejection(
        url: String,
        method: String,
        category: TrafficCategory,
        reject: GateDecision.Reject
    ) {
        val est = reject.estimatedSavedBytes
        savedBytes.addAndGet(est)
        when (category) {
            TrafficCategory.MEDIA_STREAM -> {
                videoSavedBytes.addAndGet(est)
                hushPulseSeq.incrementAndGet()
            }
            TrafficCategory.IMAGE -> imageSavedBytes.addAndGet(est)
            TrafficCategory.TELEMETRY, TrafficCategory.FONT, TrafficCategory.POLLING -> {
                trackerSavedBytes.addAndGet(est)
            }
            else -> trackerSavedBytes.addAndGet(est)
        }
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
                bytesSavedEstimate = est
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
            videoBytesSaved = videoSavedBytes.get(),
            imageBytesSaved = imageSavedBytes.get(),
            trackerBytesSaved = trackerSavedBytes.get(),
            cacheBytesSaved = cacheSavedBytes.get(),
            hushCutPulseSeq = hushPulseSeq.get(),
            blockedCount = blockedCounter.get(),
            frozenCount = scheduler.queuedItems.value.size,
            cacheHitCount = cacheHitCounter.get(),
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
        private val captureForCache: Boolean,
        private val onChunk: (Long) -> Unit,
        private val onClose: (Long, ByteArray?) -> Unit
    ) : FilterInputStream(delegate) {
        private var totalBytes = 0L
        private var closed = false
        private val buffer = if (captureForCache) ByteArrayOutputStream(16_384) else null

        override fun read(): Int {
            val b = delegate.read()
            if (b != -1) {
                totalBytes++
                if (buffer != null && totalBytes <= 8 * 1024 * 1024) {
                    buffer.write(b)
                }
                onChunk(1L)
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                totalBytes += count
                if (buffer != null && totalBytes <= 8 * 1024 * 1024) {
                    buffer.write(b, off, count)
                }
                onChunk(count.toLong())
            }
            return count
        }

        override fun close() {
            if (!closed) {
                closed = true
                runCatching { delegate.close() }
                onClose(totalBytes, buffer?.toByteArray())
            }
        }
    }
}
