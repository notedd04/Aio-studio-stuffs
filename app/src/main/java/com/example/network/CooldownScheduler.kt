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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed class GateDecision {
    data class Proceed(val action: RequestAction, val decisionId: String) : GateDecision()
    data class Reject(val action: RequestAction, val reason: String, val estimatedSavedBytes: Long) : GateDecision()
}

private class PendingGate(
    val item: QueuedRequestItem,
    val deferred: CompletableDeferred<Boolean> // true = release, false = cancel
)

class CooldownScheduler(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private val _queuedItems = MutableStateFlow<List<QueuedRequestItem>>(emptyList())
    val queuedItems: StateFlow<List<QueuedRequestItem>> = _queuedItems.asStateFlow()

    private val _isAppBackgrounded = MutableStateFlow(false)
    val isAppBackgrounded: StateFlow<Boolean> = _isAppBackgrounded.asStateFlow()

    private val pendingGates = ConcurrentHashMap<String, PendingGate>()
    private val recentDispatches = ConcurrentHashMap<String, Long>()
    private val lastHostDispatchMs = ConcurrentHashMap<String, Long>()

    fun setAppBackgrounded(backgrounded: Boolean) {
        _isAppBackgrounded.value = backgrounded
        if (!backgrounded) {
            // Release background-held requests smoothly when user returns if they aren't cancelled
            pendingGates.values
                .filter { it.item.isBackgroundHold }
                .forEach { gate ->
                    gate.deferred.complete(true)
                }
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
        val strictActive = when (settings.mode) {
            GovernorMode.MONITOR_ONLY -> false
            GovernorMode.STRICT_ALL -> true
            GovernorMode.ADAPTIVE_CELLULAR -> networkType.isMetered
        }

        if (settings.mode == GovernorMode.MONITOR_ONLY) {
            return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        }

        // Never break user login / OAuth core endpoints
        if (category == TrafficCategory.AUTH_CORE) {
            return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
        }

        // 1. Cut Telemetry / Analytics
        if (category == TrafficCategory.TELEMETRY && settings.blockTelemetry) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Telemetry tracker blocked",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // 2. Cut Video / Audio Media Streams
        if (category == TrafficCategory.MEDIA_STREAM && settings.blockMediaStreams &&
            (strictActive || settings.mode == GovernorMode.ADAPTIVE_CELLULAR)
        ) {
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_STREAM,
                reason = "Media stream blocked to protect data plan",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        val budgetExceeded = networkType.isMetered &&
            cellularBytesUsed >= settings.effectiveBudgetBytes

        // 3. Budget Cap Enforcement (preserve AI completion & core shell recognition)
        if (budgetExceeded && category != TrafficCategory.AI_GENERATION) {
            if (_isAppBackgrounded.value && category == TrafficCategory.POLLING) {
                return holdInQueue(
                    url = url,
                    category = category,
                    reason = "Data cap reached while away",
                    waitMs = maxOf(settings.cooldownIntervalMs, 10_000L),
                    isBackgroundHold = true,
                    failOnTimeout = true
                )
            }
            return GateDecision.Reject(
                action = RequestAction.BLOCKED_BUDGET,
                reason = "Cellular data plan threshold reached",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // 4. Duplicate Elimination for polling and repeated rapid asset requests
        val fingerprint = "${method.uppercase()}|${url.substringBefore('#')}"
        val dedupeWindowMs = if (category == TrafficCategory.POLLING) {
            maxOf(3_000L, settings.cooldownIntervalMs)
        } else {
            1_200L
        }
        val prevDispatch = recentDispatches[fingerprint]
        if (settings.deduplicatePolling && strictActive && prevDispatch != null &&
            (nowMs - prevDispatch) < dedupeWindowMs &&
            (category == TrafficCategory.POLLING || category == TrafficCategory.GENERAL)
        ) {
            return GateDecision.Reject(
                action = RequestAction.DEDUPLICATED,
                reason = "Duplicate request suppressed (${(nowMs - prevDispatch)}ms)",
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }

        // 5. Background Hold when user leaves the app
        val backgrounded = _isAppBackgrounded.value
        if (backgrounded && settings.backgroundHoldEnabled && strictActive &&
            category != TrafficCategory.AI_GENERATION
        ) {
            val holdDuration = maxOf(settings.cooldownIntervalMs, 8_000L)
            val released = awaitInQueue(
                url = url,
                category = category,
                reason = "Background hold (awaiting foreground or cooldown)",
                waitMs = holdDuration,
                isBackgroundHold = true,
                failOnTimeout = category == TrafficCategory.POLLING
            )
            return if (released) {
                recordDispatch(fingerprint, TrafficClassifier.extractHost(url))
                GateDecision.Proceed(RequestAction.RELEASED_AFTER_COOLDOWN, UUID.randomUUID().toString())
            } else {
                GateDecision.Reject(
                    action = RequestAction.HELD_BACKGROUND,
                    reason = "Held & cancelled in background to save data",
                    estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
                )
            }
        }

        // 6. Configurable Cooldown Scheduling (e.g., 5s interval) for polling & non-core fetches
        val host = TrafficClassifier.extractHost(url)
        val cooldownKey = "$host:${category.name}"
        val cooldownMs = settings.cooldownIntervalMs
        if (strictActive && cooldownMs > 0L &&
            (category == TrafficCategory.POLLING || category == TrafficCategory.GENERAL)
        ) {
            val lastHostTime = lastHostDispatchMs[cooldownKey]
            if (lastHostTime != null) {
                val elapsed = nowMs - lastHostTime
                val waitRemaining = cooldownMs - elapsed
                if (waitRemaining > 150L) {
                    val released = awaitInQueue(
                        url = url,
                        category = category,
                        reason = "Cooldown pacing (${waitRemaining / 1000.0}s)",
                        waitMs = waitRemaining,
                        isBackgroundHold = false,
                        failOnTimeout = false
                    )
                    return if (released) {
                        recordDispatch(fingerprint, cooldownKey)
                        GateDecision.Proceed(
                            RequestAction.RELEASED_AFTER_COOLDOWN,
                            UUID.randomUUID().toString()
                        )
                    } else {
                        GateDecision.Reject(
                            action = RequestAction.CANCELLED,
                            reason = "Cancelled from cooldown queue",
                            estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
                        )
                    }
                }
            }
        }

        recordDispatch(fingerprint, cooldownKey)
        return GateDecision.Proceed(RequestAction.ALLOWED, UUID.randomUUID().toString())
    }

    private suspend fun holdInQueue(
        url: String,
        category: TrafficCategory,
        reason: String,
        waitMs: Long,
        isBackgroundHold: Boolean,
        failOnTimeout: Boolean
    ): GateDecision {
        val released = awaitInQueue(url, category, reason, waitMs, isBackgroundHold, failOnTimeout)
        return if (released) {
            GateDecision.Proceed(RequestAction.RELEASED_AFTER_COOLDOWN, UUID.randomUUID().toString())
        } else {
            GateDecision.Reject(
                action = RequestAction.BLOCKED_BUDGET,
                reason = reason,
                estimatedSavedBytes = TrafficClassifier.estimateSavedBytes(category)
            )
        }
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
