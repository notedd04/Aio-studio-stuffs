package com.example.network

enum class GovernorMode(val label: String, val subtitle: String) {
    ADAPTIVE_CELLULAR(
        label = "Adaptive",
        subtitle = "Freeze & cut streams on cellular, unthrottled on Wi-Fi"
    ),
    STRICT_ALL(
        label = "Max Shield",
        subtitle = "Enforce Stillwater & Hush on every network"
    ),
    MONITOR_ONLY(
        label = "Monitor",
        subtitle = "Measure UID traffic without blocking"
    )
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
    MEDIA_STREAM("Media"),
    IMAGE("Image"),
    FONT("Font"),
    TELEMETRY("Tracker"),
    POLLING("Polling"),
    GENERAL("Asset")
}

enum class RequestAction(val label: String, val isBlockedOrHeld: Boolean) {
    ALLOWED("Allowed", false),
    SERVED_FROM_CACHE("Cached 0B", false),
    DOWNSCALED("Lite Img", false),
    FROZEN("Frozen", true),
    RELEASED_AFTER_COOLDOWN("Thawed", false),
    DEDUPLICATED("Deduped", true),
    BLOCKED_STREAM("Hush Cut", true),
    BLOCKED_BUDGET("Cap Cut", true),
    HELD_BACKGROUND("BG Cut", true),
    CANCELLED("Dropped", true)
}

data class GovernorSettings(
    val dataBudgetMb: Float = 100f,
    val graceBonusMb: Float = 0f,
    val cooldownIntervalMs: Long = 5_000L,
    val mode: GovernorMode = GovernorMode.ADAPTIVE_CELLULAR,
    val freezeNonEssential: Boolean = true,
    val autoFreezeAfterLoad: Boolean = true,
    val lowQualityGate: Boolean = true,
    val blockMediaStreams: Boolean = true,
    val blockImages: Boolean = false,
    val blockFonts: Boolean = true,
    val blockTelemetry: Boolean = true,
    val deduplicatePolling: Boolean = true,
    val backgroundHoldEnabled: Boolean = true,
    val cacheStaticBundles: Boolean = true,
    val saveDataHeaders: Boolean = true,
    val desktopUserAgent: Boolean = false,
    val notifyOnCompletion: Boolean = true,
    val compressionRelayUrl: String = "",
    val handleXFraction: Float = 0.94f,
    val handleYFraction: Float = 0.78f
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
    val videoBytesSaved: Long = 0L,
    val imageBytesSaved: Long = 0L,
    val trackerBytesSaved: Long = 0L,
    val cacheBytesSaved: Long = 0L,
    val hushCutPulseSeq: Int = 0,
    val blockedCount: Int = 0,
    val frozenCount: Int = 0,
    val cacheHitCount: Int = 0,
    val deduplicatedCount: Int = 0,
    val activeConnections: Int = 0
)
