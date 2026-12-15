package com.example.network

import java.net.URI

object TrafficClassifier {

    private val authHosts = listOf(
        "accounts.google.com",
        "accounts.youtube.com",
        "myaccount.google.com",
        "oauth2.googleapis.com",
        "signin.google.com"
    )

    private val authPathHints = listOf(
        "/gsi/",
        "/oauth",
        "/servicelogin",
        "/accounts/",
        "/webauthn",
        "/recaptcha"
    )

    private val aiGenerationHints = listOf(
        "generativelanguage",
        "generatecontent",
        "streamgeneratecontent",
        "makersuite",
        "alkali",
        "batchexecute",
        "runprompt",
        "/$" + "rpc",
        "/rpc/"
    )

    private val mediaHosts = listOf(
        "googlevideo.com",
        "youtube.com/embed",
        "youtu.be",
        "vimeo.com",
        "twitch.tv",
        "cloudfront.net/video",
        "akamaized.net"
    )

    private val mediaExtensions = listOf(
        ".m3u8", ".mpd", ".ts", ".m4s", ".mp4", ".webm", ".mkv", ".mov",
        ".avi", ".flv", ".mp3", ".aac", ".ogg", ".wav", ".flac"
    )

    private val telemetryHosts = listOf(
        "google-analytics.com",
        "analytics.google.com",
        "googletagmanager.com",
        "doubleclick.net",
        "googlesyndication.com",
        "adservice.google.",
        "play.google.com",
        "firebaselogging",
        "crashlytics",
        "clarity.ms",
        "pagead2."
    )

    private val telemetryPathHints = listOf(
        "/log?",
        "/gen_204",
        "/clientmetrics",
        "/csp-report",
        "/collect?",
        "/beacon",
        "/telemetry",
        "/jserror"
    )

    private val pollingPathHints = listOf(
        "heartbeat",
        "keepalive",
        "presence",
        "/ping",
        "/poll",
        "checkstatus",
        "activitylog"
    )

    private val shellExtensions = listOf(
        ".js", ".mjs", ".css", ".wasm", ".html"
    )

    fun classify(
        url: String,
        method: String = "GET",
        acceptHeader: String? = null,
        mimeHint: String? = null
    ): TrafficCategory {
        val lower = url.lowercase()
        val uri = runCatching { URI(lower) }.getOrNull()
        val host = uri?.host.orEmpty().ifBlank { extractHost(lower) }
        val path = uri?.path.orEmpty().ifBlank {
            lower.substringAfter("://", "").substringAfter('/', "").substringBefore('?')
        }

        // 1. Auth & Identity must never be broken
        if (authHosts.any { host.contains(it) } || authPathHints.any { lower.contains(it) }) {
            return TrafficCategory.AUTH_CORE
        }

        // 2. Telemetry / Analytics / Ad beacons
        if (telemetryHosts.any { host.contains(it) } || telemetryPathHints.any { lower.contains(it) }) {
            return TrafficCategory.TELEMETRY
        }

        // 3. Video / Audio / Media streams
        val mime = mimeHint?.lowercase().orEmpty()
        val accept = acceptHeader?.lowercase().orEmpty()
        if (mime.startsWith("video/") || mime.startsWith("audio/") ||
            mime.contains("mpegurl") || mime.contains("dash+xml") ||
            accept.startsWith("video/") || accept.startsWith("audio/") ||
            mediaHosts.any { lower.contains(it) } ||
            mediaExtensions.any { ext -> path.endsWith(ext) || lower.contains("$ext?") } ||
            lower.contains("videoplayback")
        ) {
            return TrafficCategory.MEDIA_STREAM
        }

        // 4. AI Studio RPC / Generation streams
        if (aiGenerationHints.any { lower.contains(it) } ||
            (host.contains("aistudio.google.com") && method.equals("POST", ignoreCase = true))
        ) {
            return TrafficCategory.AI_GENERATION
        }

        // 5. Heartbeat / Polling
        if (pollingPathHints.any { lower.contains(it) }) {
            return TrafficCategory.POLLING
        }

        // 6. Core SPA shell scripts/styles/document
        if ((host.contains("aistudio.google.com") || host.contains("gstatic.com")) &&
            (shellExtensions.any { path.endsWith(it) } || path == "/" || path.isEmpty() || !path.contains('.'))
        ) {
            return TrafficCategory.APP_SHELL
        }

        return TrafficCategory.GENERAL
    }

    fun estimateSavedBytes(category: TrafficCategory, contentLengthHeader: Long = -1L): Long {
        if (contentLengthHeader > 0L) return contentLengthHeader
        return when (category) {
            TrafficCategory.MEDIA_STREAM -> 1_850_000L // typical video/media chunk
            TrafficCategory.TELEMETRY -> 12_000L
            TrafficCategory.POLLING -> 8_500L
            TrafficCategory.GENERAL -> 65_000L
            else -> 16_000L
        }
    }

    fun extractHost(url: String): String {
        val parsed = runCatching { URI(url).host.orEmpty() }.getOrDefault("")
        if (parsed.isNotBlank()) return parsed
        return url.substringAfter("://", url)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore(':')
            .ifBlank { url.take(40) }
    }
}
