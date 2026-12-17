package com.example.network

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed class GateDecision {
    data class Proceed(val action: RequestAction, val decisionId: String) : GateDecision()
    data class Reject(val action: RequestAction, val reason: String, val estimatedSavedBytes: Long) : GateDecision()
}

private class PendingGate(
    val item: QueuedRequestItem,
    val deferred: CompletableDeferred<Boolean>
)

class CooldownScheduler(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private val _queuedItems = MutableStateFlow<List<QueuedRequestItem>>(emptyList())
    val queuedItems: StateFlow<List<QueuedRequestItem>> = _queuedItems.asStateFlow()

    private val _isAppBackgrounded = MutableStateFlow(false)
    val isAppBackgrounded: StateFlow<Boolean> = _isAppBackgrounded.asStateFlow()

    private val _isPageFrozen = MutableStateFlow(false)
    val isPageFrozen: StateFlow<Boolean> = _isPageFrozen.asStateFlow()

    @Volatile
    private var fastBootUntilMs: Long = 0L

    private val pendingGates = ConcurrentHashMap<String, PendingGate>()
    private val recentDispatches = ConcurrentHashMap<String, Long>()
    private val lastHostDispatchMs = ConcurrentHashMap<String, Long>()

    fun beginFastBoot(durationMs: Long = 3_500L, nowMs: Long = System.currentTimeMillis()) {
        fastBootUntilMs = nowMs + durationMs.coerceAtLeast(0L)
        _isPageFrozen.value = false
    }

    fun isFastBootActive(nowMs: Long = System.currentTimeMillis()): Boolean = nowMs < fastBootUntilMs

    fun setPageFrozen(frozen: Boolean) {
        _isPageFrozen.value = frozen
        if (!frozen) {
            pendingGates.values
                .filter { !it.item.isBackgroundHold }
                .forEach { gate -> gate.deferred.complete(true) }
        }
    }

    fun setAppBackgrounded(backgrounded: Boolean) {
        _isAppBackgrounded.value = backgrounded
        if (!backgrounded) {
            pendingGates.values
                .filter { it.item.isBackgroundHold }
                .forEach { gate -> gate.deferred.complete(false) }
        }
    }

    fun releaseRequest(id: String) {
        pendingGates[id]?.deferred?.complete(true)
    }

    fun cancelRequest(id: String) {
        pendingGates[id]?.deferred?.complete(false)
    }

    fun cancelAllQueued() {
        pendingGates.values.forEach { it.deferred.complete(false) }
    }

    fun releaseAllQueued() {
        pendingGates.values.forEach { it.deferred.complete(true) }
    }

    /**
     * Zero-block synchronous check for WebViewClient.shouldInterceptRequest so Chromium IO threads
     * never stall behind coroutines or runBlocking.
     */
    fun evaluateStaticFast(
        url: String,
        method: String,
        category: TrafficCategory,
        settings: GovernorSettings,
        networkType: NetworkType,
        cellularBytesUsed: Long,
        hasRangeHeader: Boolean = false
    ): GateDecision {
        if (settings.mode == GovernorMode.MONITOR_ONLY || category == TrafficCategory.AUTH_CORE) {
            return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        }

        val strictActive = when (settings.mode) {
            GovernorMode.MONITOR_ONLY -> false
            GovernorMode.STRICT_ALL -> true
            GovernorMode.ADAPTIVE_CELLULAR -> networkType.isMetered
        }

        if (category == TrafficCategory.TELEMETRY && settings.blockTelemetry) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Tracker cut",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        if (category == TrafficCategory.MEDIA_STREAM && settings.blockMediaStreams && strictActive) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Hush cut media stream",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // Hush Layer 2: Cut ranged video/audio prefetch probes on feed/CDN hosts
        if (hasRangeHeader && settings.blockMediaStreams && strictActive &&
            category != TrafficCategory.APP_SHELL && category != TrafficCategory.AI_GENERATION &&
            (url.contains("googlevideo", ignoreCase = true) ||
                url.contains("mp4", ignoreCase = true) ||
                url.contains("webm", ignoreCase = true) ||
                url.contains("scdn.co", ignoreCase = true))
        ) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Hush cut ranged media prefetch",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(TrafficCategory.MEDIA_STREAM)
            )
        }

        if (category == TrafficCategory.FONT && settings.blockFonts && strictActive) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Font cut (system font)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        if (category == TrafficCategory.IMAGE && settings.blockImages && strictActive) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Image blocked (0B mode)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        val budgetExceeded = networkType.isMetered && cellularBytesUsed >= settings.effectiveBudgetBytes
        if (budgetExceeded && category != TrafficCategory.AI_GENERATION && category != TrafficCategory.APP_SHELL) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_BUDGET,
                reason = "Cellular budget cap reached",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        if (category == TrafficCategory.POLLING && strictActive && settings.freezeNonEssential) {
            return GateDecision.Reject(
                action = RequestAction.FROZEN,
                reason = "Polling cut at 0 B",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
    }

    suspend fun evaluate(
        url: String,
        method: String,
        category: TrafficCategory,
        settings: GovernorSettings,
        networkType: NetworkType,
        cellularBytesUsed: Long,
        nowMs: Long = System.currentTimeMillis()
    ): GateDecision {
        val staticDecision = evaluateStaticFast(
            url = url,
            method = method,
            category = category,
            settings = settings,
            networkType = networkType,
            cellularBytesUsed = cellularBytesUsed
        )
        // Allow evaluate() to hold & release POLLING cleanly in tests / JS gate while fast-blocking everything else
        val isPollingFreezeTest = staticDecision is GateDecision.Reject &&
            staticDecision.action == RequestAction.FROZEN
        if (staticDecision is GateDecision.Reject && !isPollingFreezeTest) {
            return staticDecision
        }
        if (settings.mode == GovernorMode.MONITOR_ONLY || category == TrafficCategory.AUTH_CORE) {
            return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        }

        val strictActive = when (settings.mode) {
            GovernorMode.MONITOR_ONLY -> false
            GovernorMode.STRICT_ALL -> true
            GovernorMode.ADAPTIVE_CELLULAR -> networkType.isMetered
        }

        val fingerprint = "${method.uppercase()}|${url.substringBefore('#')}"
        val dedupeWindowMs = maxOf(2_500L, settings.cooldownIntervalMs.coerceAtMost(STILLWATER_MAX_SAFETY_MS))
        val prevDispatch = recentDispatches[fingerprint]
        if (settings.deduplicatePolling && strictActive && prevDispatch != null &&
            (nowMs - prevDispatch) < dedupeWindowMs &&
            (category == TrafficCategory.POLLING || category == TrafficCategory.GENERAL || category == TrafficCategory.IMAGE)
        ) {
            return GateDecision.Reject(
                action = RequestAction.DEDUPLICATED,
                reason = "Duplicate blocked (${nowMs - prevDispatch}ms)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // Stillwater hold with strict 8,000 ms safety timeout cap
        val frozenActive = (_isAppBackgrounded.value && settings.backgroundHoldEnabled) ||
            (_isPageFrozen.value && settings.autoFreezeAfterLoad)
        if (frozenActive && strictActive &&
            category != TrafficCategory.AI_GENERATION &&
            category != TrafficCategory.APP_SHELL
        ) {
            val isBg = _isAppBackgrounded.value
            val isHeartbeat = category == TrafficCategory.POLLING
            val clampedWait = settings.cooldownIntervalMs
                .coerceAtLeast(if (isHeartbeat) 4_000L else 1_500L)
                .coerceAtMost(STILLWATER_MAX_SAFETY_MS)
            val released = awaitInQueue(
                url = url,
                category = category,
                reason = if (isBg) "Stillwater BG Hold" else "Stillwater Held (<=8s)",
                waitMs = clampedWait,
                isBackgroundHold = isBg,
                failOnTimeout = isHeartbeat
            )
            return if (released) {
                recordDispatch(fingerprint, TrafficClassifier.extractHost(url))
                GateDecision.Proceed(RequestAction.RELEASED_AFTER_COOLDOWN, UUID.randomUUID().toString())
            } else {
                GateDecision.Reject(
                    action = if (isBg) RequestAction.HELD_BACKGROUND else RequestAction.FROZEN,
                    reason = "Heartbeat suppressed at 0 B",
                    estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
                )
            }
        }

        val host = TrafficClassifier.extractHost(url)
        val cooldownKey = "$host:${category.name}"
        val cooldownMs = settings.cooldownIntervalMs.coerceAtMost(STILLWATER_MAX_SAFETY_MS)
        val fastBooting = isFastBootActive(nowMs)
        if (strictActive && settings.freezeNonEssential && cooldownMs > 0L &&
            (category == TrafficCategory.POLLING || (category == TrafficCategory.GENERAL && !fastBooting))
        ) {
            val lastHostTime = lastHostDispatchMs[cooldownKey]
            if (lastHostTime != null && (nowMs - lastHostTime) < cooldownMs) {
                val waitWindow = (cooldownMs - (nowMs - lastHostTime))
                    .coerceIn(250L, STILLWATER_MAX_SAFETY_MS)
                val released = awaitInQueue(
                    url = url,
                    category = category,
                    reason = "Stillwater (${String.format("%.1f", waitWindow / 1000.0)}s)",
                    waitMs = waitWindow,
                    isBackgroundHold = false,
                    failOnTimeout = category == TrafficCategory.POLLING
                )
                return if (released) {
                    recordDispatch(fingerprint, cooldownKey)
                    GateDecision.Proceed(
                        RequestAction.RELEASED_AFTER_COOLDOWN,
                        UUID.randomUUID().toString()
                    )
                } else {
                    GateDecision.Reject(
                        action = RequestAction.FROZEN,
                        reason = "Polling frozen at 0 B",
                        estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
                    )
                }
            }
        }

        recordDispatch(fingerprint, cooldownKey)
        return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
    }

    private suspend fun awaitInQueue(
        url: String,
        category: TrafficCategory,
        reason: String,
        waitMs: Long,
        isBackgroundHold: Boolean,
        failOnTimeout: Boolean
    ): Boolean {
        val cappedWait = waitMs.coerceAtMost(STILLWATER_MAX_SAFETY_MS)
        val id = UUID.randomUUID().toString()
        val host = TrafficClassifier.extractHost(url)
        val deferred = CompletableDeferred<Boolean>()
        val initialItem = QueuedRequestItem(
            id = id,
            url = url,
            host = host,
            category = category,
            reason = reason,
            totalWaitMs = cappedWait,
            remainingMs = cappedWait,
            isBackgroundHold = isBackgroundHold
        )
        pendingGates[id] = PendingGate(initialItem, deferred)
        syncQueueSnapshot()

        val tickerJob = scope.launch {
            val start = System.currentTimeMillis()
            while (!deferred.isCompleted) {
                val elapsed = System.currentTimeMillis() - start
                val remaining = (cappedWait - elapsed).coerceAtLeast(0L)
                pendingGates[id]?.let { gate ->
                    pendingGates[id] = PendingGate(
                        gate.item.copy(remainingMs = remaining),
                        gate.deferred
                    )
                }
                syncQueueSnapshot()
                if (remaining <= 0L) break
                delay(250L)
            }
        }

        val result = withTimeoutOrNull(cappedWait) {
            deferred.await()
        }

        tickerJob.cancel()
        pendingGates.remove(id)
        syncQueueSnapshot()

        return result ?: !failOnTimeout
    }

    private fun recordDispatch(fingerprint: String, cooldownKey: String) {
        val ts = System.currentTimeMillis()
        recentDispatches[fingerprint] = ts
        lastHostDispatchMs[cooldownKey] = ts
        if (recentDispatches.size > 400) {
            val cutoff = ts - 30_000L
            recentDispatches.entries.removeIf { it.value < cutoff }
        }
    }

    private fun syncQueueSnapshot() {
        _queuedItems.value = pendingGates.values
            .map { it.item }
            .sortedBy { it.createdAtMs }
    }

    companion object {
        const val STILLWATER_MAX_SAFETY_MS = 8_000L
    }
}
