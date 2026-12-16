package com.example.network

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

object LowQualityGate {

    /**
     * Rewrites supported CDN image URLs to ultra-low-bandwidth thumbnails (cutting ~85-95% bytes)
     * before hitting the network, without breaking layout or triggering page reloads.
     */
    fun rewriteImageUrl(url: String): String {
        val lower = url.lowercase()

        // Google Photos / User Avatars / AI Studio images: force tiny width + WebP
        if (lower.contains("googleusercontent.com") || lower.contains("ggpht.com")) {
            val base = url.substringBefore('=')
            if (url.contains('=') && base.length > 20) {
                return "$base=w160-rw"
            }
        }

        // YouTube thumbnails: swap maxres/sd/hq to lightweight mqdefault
        if (lower.contains("i.ytimg.com/vi/")) {
            return url
                .replace("maxresdefault.jpg", "mqdefault.jpg")
                .replace("sddefault.jpg", "mqdefault.jpg")
                .replace("hq720.jpg", "mqdefault.jpg")
                .replace("hqdefault.jpg", "mqdefault.jpg")
        }

        // Spotify cover art: downgrade 640px (b273) / 300px (1e02) to compact 64px (4851) or 300px
        if (lower.contains("i.scdn.co/image/ab67616d0000b273")) {
            return url.replace("ab67616d0000b273", "ab67616d00004851")
        }

        // Wikipedia / Wikimedia thumbnails: cap rendered width to 220px
        if (lower.contains("upload.wikimedia.org/") && lower.contains("/thumb/")) {
            return url.replace(Regex("/\\d+px-"), "/220px-")
        }

        // GitHub avatars: cap to 64px
        if (lower.contains("avatars.githubusercontent.com")) {
            return if (url.contains('?')) {
                url.replace(Regex("s=\\d+"), "s=64")
            } else {
                "$url?s=64"
            }
        }

        // Generic width/quality params
        var out = url
        if (lower.contains("w=") || lower.contains("width=")) {
            out = out
                .replace(Regex("([?&])w=\\d+"), "$1w=200")
                .replace(Regex("([?&])width=\\d+"), "$1width=200")
        }
        if (lower.contains("q=") || lower.contains("quality=")) {
            out = out
                .replace(Regex("([?&])q=\\d+"), "$1q=35")
                .replace(Regex("([?&])quality=\\d+"), "$1quality=35")
        }

        return out
    }

    /**
     * Strips preload/prefetch hints, autoplay media elements, high-DPI srcset attributes,
     * and structured metadata bloat from HTML payloads.
     */
    fun stripHtmlBloat(html: String): String {
        var out = html
        out = out.replace(
            Regex("<link[^>]+rel=[\"']?(prefetch|preload|prerender|modulepreload)[\"']?[^>]*>", RegexOption.IGNORE_CASE),
            ""
        )
        out = out.replace(
            Regex("<video[^>]*>.*?</video>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            "<div data-sp-stripped='video' style='padding:8px;border:1px solid #28334A;color:#94A3B8;font-size:12px'>Video stripped by StudioPulse Lite</div>"
        )
        out = out.replace(
            Regex("<audio[^>]*>.*?</audio>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            "<div data-sp-stripped='audio' style='padding:6px;border:1px solid #28334A;color:#94A3B8;font-size:12px'>Audio stripped by StudioPulse Lite</div>"
        )
        out = out.replace(
            Regex("<script[^>]+type=[\"']application/ld\\+json[\"'][^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            ""
        )
        // Remove high-DPI srcset & imagesrcset so WebView falls back to lightweight 1x src
        out = out.replace(
            Regex("\\s+(image)?srcset=([\"']).*?\\2", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            ""
        )
        return out
    }

    /**
     * Re-encodes oversized raster images (>24 KB) into ultra-compact WebP on-device
     * to shrink memory/cache footprint.
     */
    @Suppress("DEPRECATION")
    fun downscaleRasterImage(rawBytes: ByteArray, mimeType: String): Pair<ByteArray, String>? {
        if (rawBytes.size <= 24_576) return null
        val lower = mimeType.lowercase()
        if (!lower.contains("jpeg") && !lower.contains("jpg") && !lower.contains("png") && !lower.contains("webp")) {
            return null
        }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            if (maxDim <= 0) return null

            var sample = 1
            while (maxDim / sample > 480) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) ?: return null
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.WEBP, 35, out)
            bmp.recycle()
            val compressed = out.toByteArray()
            if (compressed.size < rawBytes.size) {
                compressed to "image/webp"
            } else {
                null
            }
        }.getOrNull()
    }
}
