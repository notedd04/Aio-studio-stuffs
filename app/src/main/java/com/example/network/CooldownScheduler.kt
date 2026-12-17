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
    val deferred: CompletableDeferred<Boolean> // true = thaw/allow, false = drop/freeze-reject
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

    fun isFastBootActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        return nowMs < fastBootUntilMs
    }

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
            // Do NOT blindly flush background-frozen requests on resume if they are stale polling;
            // cancel stale background holds so they don't pile up and waste data!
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

    suspend fun evaluate(
        url: String,
        method: String,
        category: TrafficCategory,
        settings: GovernorSettings,
        networkType: NetworkType,
        cellularBytesUsed: Long,
        nowMs: Long = System.currentTimeMillis()
    ): GateDecision {
        if (settings.mode == GovernorMode.MONITOR_ONLY) {
            return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        }

        // Auth & Identity must always work cleanly
        if (category == TrafficCategory.AUTH_CORE) {
            return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        }

        val strictActive = when (settings.mode) {
            GovernorMode.MONITOR_ONLY -> false
            GovernorMode.STRICT_ALL -> true
            GovernorMode.ADAPTIVE_CELLULAR -> networkType.isMetered
        }

        // 1. Cut Telemetry / Analytics / Tracking immediately (0 bytes)
        if (category == TrafficCategory.TELEMETRY && settings.blockTelemetry) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Tracker blocked",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // 2. Cut Video / Audio Media Streams immediately when protected
        if (category == TrafficCategory.MEDIA_STREAM && settings.blockMediaStreams && strictActive) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Media stream cut on data plan",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // 3. Cut WebFonts immediately when protected
        if (category == TrafficCategory.FONT && settings.blockFonts && strictActive) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Font blocked (system font used)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // 4. Cut Images / Thumbnails immediately when Image Blocker is enabled
        if (category == TrafficCategory.IMAGE && settings.blockImages && strictActive) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Image blocked in Lite mode",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        val budgetExceeded = networkType.isMetered &&
            cellularBytesUsed >= settings.effectiveBudgetBytes

        // 5. Hard Data Cap Enforcement
        if (budgetExceeded && category != TrafficCategory.AI_GENERATION) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_BUDGET,
                reason = "Data cap reached",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // 6. Duplicate Suppression (prevents SPA retry loops from piling up)
        val fingerprint = "${method.uppercase()}|${url.substringBefore('#')}"
        val dedupeWindowMs = maxOf(2_500L, settings.cooldownIntervalMs)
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

        // 7. Page Freeze / Background Freeze:
        // Drop idle POLLING heartbeats at 0B, while holding genuine GENERAL requests until thaw so sites never break.
        val frozenActive = (_isAppBackgrounded.value && settings.backgroundHoldEnabled) ||
            (_isPageFrozen.value && settings.autoFreezeAfterLoad)
        if (frozenActive && strictActive &&
            category != TrafficCategory.AI_GENERATION &&
            category != TrafficCategory.APP_SHELL
        ) {
            val isBg = _isAppBackgrounded.value
            val isHeartbeat = category == TrafficCategory.POLLING
            val released = awaitInQueue(
                url = url,
                category = category,
                reason = if (isBg) "Frozen in background" else "Frozen until response/tap",
                waitMs = if (isHeartbeat) maxOf(settings.cooldownIntervalMs, 4_000L) else settings.cooldownIntervalMs.coerceAtLeast(1_500L),
                isBackgroundHold = isBg,
                failOnTimeout = isHeartbeat
            )
            return if (released) {
                recordDispatch(fingerprint, TrafficClassifier.extractHost(url))
                GateDecision.Proceed(RequestAction.RELEASED_AFTER_COOLDOWN, UUID.randomUUID().toString())
            } else {
                GateDecision.Reject(
                    action = if (isBg) RequestAction.HELD_BACKGROUND else RequestAction.FROZEN,
                    reason = "Heartbeat frozen at 0 B",
                    estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
                )
            }
        }

        // 8. Serialized Pacing Gate: space out non-essential requests calmly during cooldown,
        // holding JS execution cleanly and releasing when ready (never crashing real requests!).
        val host = TrafficClassifier.extractHost(url)
        val cooldownKey = "$host:${category.name}"
        val cooldownMs = settings.cooldownIntervalMs
        val fastBooting = isFastBootActive(nowMs)
        if (strictActive && settings.freezeNonEssential && cooldownMs > 0L &&
            (category == TrafficCategory.POLLING || (category == TrafficCategory.GENERAL && !fastBooting))
        ) {
            val lastHostTime = lastHostDispatchMs[cooldownKey]
            if (lastHostTime != null && (nowMs - lastHostTime) < cooldownMs) {
                val waitWindow = (cooldownMs - (nowMs - lastHostTime)).coerceAtLeast(250L)
                val released = awaitInQueue(
                    url = url,
                    category = category,
                    reason = "Serialized (${String.format("%.1f", waitWindow / 1000.0)}s)",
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
        val id = UUID.randomUUID().toString()
        val host = TrafficClassifier.extractHost(url)
        val deferred = CompletableDeferred<Boolean>()
        val initialItem = QueuedRequestItem(
            id = id,
            url = url,
            host = host,
            category = category,
            reason = reason,
            totalWaitMs = waitMs,
            remainingMs = waitMs,
            isBackgroundHold = isBackgroundHold
        )
        pendingGates[id] = PendingGate(initialItem, deferred)
        syncQueueSnapshot()

        val tickerJob = scope.launch {
            val start = System.currentTimeMillis()
            while (!deferred.isCompleted) {
                val elapsed = System.currentTimeMillis() - start
                val remaining = (waitMs - elapsed).coerceAtLeast(0L)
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

        val result = withTimeoutOrNull(waitMs) {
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
}
