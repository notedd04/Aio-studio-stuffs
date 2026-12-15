package com.example.network

enum class GovernorMode(val label: String, val subtitle: String) {
    ADAPTIVE_CELLULAR(
        label = "Adaptive",
        subtitle = "Strict guard on cellular, relaxed on Wi-Fi"
    ),
    STRICT_ALL(
        label = "Strict Guard",
        subtitle = "Enforce cooldowns & stream cuts on all networks"
    ),
    MONITOR_ONLY(
        label = "Monitor",
        subtitle = "Meter bytes & log traffic without blocking"
    )
}

enum class CornerAnchor(val label: String) {
    BOTTOM_RIGHT("Bottom Right"),
    BOTTOM_LEFT("Bottom Left"),
    TOP_RIGHT("Top Right")
}

enum class NetworkType(val label: String, val isMetered: Boolean) {
    WIFI_UNMETERED("Wi-Fi", false),
    CELLULAR_METERED("Cellular", true),
    OFFLINE("Offline", true)
}

enum class TrafficCategory(val label: String) {
    AI_GENERATION("AI Run"),
    AUTH_CORE("Auth"),
    APP_SHELL("App Core"),
    MEDIA_STREAM("Media Stream"),
    TELEMETRY("Telemetry"),
    POLLING("Polling"),
    GENERAL("Asset")
}

enum class RequestAction(val label: String, val isBlockedOrHeld: Boolean) {
    ALLOWED("Allowed", false),
    QUEUED_COOLDOWN("Queued", true),
    RELEASED_AFTER_COOLDOWN("Released", false),
    DEDUPLICATED("Deduplicated", true),
    BLOCKED_STREAM("Stream Cut", true),
    BLOCKED_BUDGET("Budget Cap", true),
    HELD_BACKGROUND("BG Hold", true),
    CANCELLED("Cancelled", true)
}

data class GovernorSettings(
    val dataBudgetMb: Float = 150f,
    val graceBonusMb: Float = 0f,
    val cooldownIntervalMs: Long = 5_000L,
    val mode: GovernorMode = GovernorMode.ADAPTIVE_CELLULAR,
    val blockMediaStreams: Boolean = true,
    val blockTelemetry: Boolean = true,
    val deduplicatePolling: Boolean = true,
    val backgroundHoldEnabled: Boolean = true,
    val cornerAnchor: CornerAnchor = CornerAnchor.BOTTOM_RIGHT,
    val desktopUserAgent: Boolean = false,
    val notifyOnCompletion: Boolean = true
) {
    val effectiveBudgetBytes: Long
        get() = ((dataBudgetMb + graceBonusMb) * 1024f * 1024f).toLong().coerceAtLeast(1_048_576L)
}

data class QueuedRequestItem(
    val id: String,
    val url: String,
    val host: String,
    val category: TrafficCategory,
    val reason: String,
    val totalWaitMs: Long,
    val remainingMs: Long,
    val isBackgroundHold: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class TrafficEvent(
    val id: String,
    val url: String,
    val host: String,
    val method: String,
    val category: TrafficCategory,
    val action: RequestAction,
    val bytesTransferred: Long = 0L,
    val bytesSavedEstimate: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AiRunStatus(
    val isRunning: Boolean = false,
    val startedAtMs: Long = 0L,
    val lastCompletedAtMs: Long = 0L,
    val promptPreview: String = "",
    val responsePreview: String = "",
    val lastDurationMs: Long = 0L,
    val activeStreamCount: Int = 0
)

data class TelemetrySnapshot(
    val sessionBytesConsumed: Long = 0L,
    val cellularBytesConsumed: Long = 0L,
    val estimatedBytesSaved: Long = 0L,
    val blockedCount: Int = 0,
    val queuedCount: Int = 0,
    val deduplicatedCount: Int = 0,
    val activeConnections: Int = 0
)
