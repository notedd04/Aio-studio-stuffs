package com.example.network

import java.net.URI

object TrafficClassifier {

    private val authHosts = listOf(
        "accounts.google.com",
        "accounts.youtube.com",
        "accounts.spotify.com",
        "myaccount.google.com",
        "oauth2.googleapis.com",
        "signin.google.com",
        "auth.openai.com",
        "github.com/login",
        "github.com/session"
    )

    private val authPathHints = listOf(
        "/gsi/",
        "/oauth",
        "/servicelogin",
        "/accounts/",
        "/webauthn",
        "/recaptcha",
        "/login",
        "/authorize"
    )

    private val aiGenerationHints = listOf(
        "generativelanguage",
        "generatecontent",
        "streamgeneratecontent",
        "makersuite",
        "alkali",
        "batchexecute",
        "runprompt",
        "backend-api/conversation",
        "/api/append_message",
        "/$" + "rpc",
        "/rpc/"
    )

    private val mediaHosts = listOf(
        "googlevideo.com",
        "videoplayback",
        "audio-fa.scdn.co",
        "audio4-fa.scdn.co",
        "akamaized.net",
        "vimeo.com/video",
        "v16-webapp",
        "v19-webapp",
        "tiktokcdn.com"
    )

    private val mediaExtensions = listOf(
        ".m3u8", ".mpd", ".ts", ".m4s", ".mp4", ".webm", ".mkv", ".mov",
        ".avi", ".flv", ".mp3", ".aac", ".ogg", ".wav", ".flac"
    )

    private val imageExtensions = listOf(
        ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".avif", ".heic"
    )

    private val fontExtensions = listOf(
        ".woff2", ".woff", ".ttf", ".otf", ".eot"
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
        "pagead2.",
        "sentry.io",
        "pixel.spotify.com",
        "adeventtracker.spotify.com",
        "browser-intake-datadoghq.com"
    )

    private val telemetryPathHints = listOf(
        "/log?",
        "/log_event",
        "/api/stats/",
        "/ptracking",
        "/gen_204",
        "/clientmetrics",
        "/csp-report",
        "/collect?",
        "/beacon",
        "/telemetry",
        "/jserror",
        ".map"
    )

    private val pollingPathHints = listOf(
        "heartbeat",
        "keepalive",
        "presence",
        "/ping",
        "/poll",
        "checkstatus",
        "activitylog",
        "qoe?",
        "playback_telemetry",
        "melody"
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
        if (authHosts.any { host.contains(it) || lower.contains(it) } ||
            authPathHints.any { lower.contains(it) }
        ) {
            return TrafficCategory.AUTH_CORE
        }

        // 2. Telemetry / Analytics / Ad beacons
        if (telemetryHosts.any { host.contains(it) } || telemetryPathHints.any { lower.contains(it) }) {
            return TrafficCategory.TELEMETRY
        }

        val mime = mimeHint?.lowercase().orEmpty()
        val accept = acceptHeader?.lowercase().orEmpty()

        // 3. Video / Audio / Media streams
        if (mime.startsWith("video/") || mime.startsWith("audio/") ||
            mime.contains("mpegurl") || mime.contains("dash+xml") ||
            accept.startsWith("video/") || accept.startsWith("audio/") ||
            mediaHosts.any { lower.contains(it) } ||
            mediaExtensions.any { ext -> path.endsWith(ext) || lower.contains("$ext?") }
        ) {
            return TrafficCategory.MEDIA_STREAM
        }

        // 4. WebFonts
        if (mime.startsWith("font/") || mime.contains("font-woff") ||
            fontExtensions.any { path.endsWith(it) } ||
            host.contains("fonts.gstatic.com")
        ) {
            return TrafficCategory.FONT
        }

        // 5. Images & Thumbnails
        if (mime.startsWith("image/") || imageExtensions.any { path.endsWith(it) } ||
            host.contains("i.ytimg.com") || host.contains("i.scdn.co")
        ) {
            return TrafficCategory.IMAGE
        }

        // 6. AI Generation RPC / SSE streams
        if (aiGenerationHints.any { lower.contains(it) } ||
            (host.contains("aistudio.google.com") && method.equals("POST", ignoreCase = true))
        ) {
            return TrafficCategory.AI_GENERATION
        }

        // 7. Heartbeat / Polling / QoE
        if (pollingPathHints.any { lower.contains(it) }) {
            return TrafficCategory.POLLING
        }

        // 8. Core SPA shell scripts/styles/wasm/document across any CDN host
        if (shellExtensions.any { path.endsWith(it) } ||
            ((host.contains("aistudio.google.com") ||
                host.contains("gstatic.com") ||
                host.contains("youtube.com") ||
                host.contains("spotify.com") ||
                host.contains("github.com") ||
                host.contains("chatgpt.com") ||
                host.contains("gemini.google.com")) &&
                (path == "/" || path.isEmpty() || !path.contains('.')))
        ) {
            return TrafficCategory.APP_SHELL
        }

        return TrafficCategory.GENERAL
    }

    fun estimateSavedBytes(category: TrafficCategory, contentLengthHeader: Long = -1L): Long {
        if (contentLengthHeader > 0L) return contentLengthHeader
        return when (category) {
            TrafficCategory.MEDIA_STREAM -> 2_100_000L
            TrafficCategory.IMAGE -> 185_000L
            TrafficCategory.FONT -> 95_000L
            TrafficCategory.TELEMETRY -> 14_000L
            TrafficCategory.POLLING -> 10_000L
            TrafficCategory.GENERAL -> 65_000L
            else -> 18_000L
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
