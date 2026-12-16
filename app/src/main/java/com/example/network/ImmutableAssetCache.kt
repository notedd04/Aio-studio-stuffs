package com.example.network

import android.content.Context
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

class ImmutableAssetCache(
    context: Context,
    private val maxCacheBytes: Long = 80L * 1024L * 1024L
) {
    private val cacheDir = File(context.cacheDir, "immutable_assets").apply { mkdirs() }

    data class CachedAsset(
        val bytes: ByteArray,
        val mimeType: String,
        val charset: String
    )

    private val excludedAuthFragments = listOf(
        "accounts.google",
        "accounts.spotify",
        "accounts.youtube",
        "oauth",
        "/login",
        "/session",
        "/signin",
        "token"
    )

    fun isCacheableCandidate(url: String, method: String, mimeType: String? = null): Boolean {
        if (!method.equals("GET", ignoreCase = true)) return false
        val lower = url.lowercase().substringBefore('?')
        if (excludedAuthFragments.any { lower.contains(it) }) return false

        val extMatch = lower.endsWith(".js") ||
            lower.endsWith(".mjs") ||
            lower.endsWith(".css") ||
            lower.endsWith(".wasm") ||
            lower.endsWith(".svg")
        val mimeMatch = mimeType?.lowercase()?.let { m ->
            m.contains("javascript") || m.contains("text/css") || m.contains("wasm") || m.contains("image/svg")
        } ?: false
        return extMatch || mimeMatch
    }

    fun get(url: String): CachedAsset? {
        val key = sha256(url)
        val dataFile = File(cacheDir, "$key.bin")
        val metaFile = File(cacheDir, "$key.meta")
        if (!dataFile.exists() || !metaFile.exists()) return null

        return runCatching {
            val meta = JSONObject(metaFile.readText())
            val expiresAt = meta.optLong("expiresAt", 0L)
            if (System.currentTimeMillis() > expiresAt) {
                dataFile.delete()
                metaFile.delete()
                return null
            }
            val mime = meta.optString("mime", "application/javascript")
            val charset = meta.optString("charset", "UTF-8")
            val bytes = dataFile.readBytes()
            dataFile.setLastModified(System.currentTimeMillis())
            CachedAsset(bytes, mime, charset)
        }.getOrNull()
    }

    fun put(url: String, bytes: ByteArray, mimeType: String, charset: String) {
        if (bytes.isEmpty() || bytes.size > 12 * 1024 * 1024) return
        runCatching {
            val key = sha256(url)
            val dataFile = File(cacheDir, "$key.bin")
            val metaFile = File(cacheDir, "$key.meta")
            dataFile.writeBytes(bytes)
            val meta = JSONObject().apply {
                put("url", url)
                put("mime", mimeType)
                put("charset", charset)
                put("expiresAt", System.currentTimeMillis() + FOURTEEN_DAYS_MS)
            }
            metaFile.writeText(meta.toString())
            trimIfNeeded()
        }
    }

    fun clear() {
        runCatching {
            cacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    fun totalSizeBytes(): Long {
        return cacheDir.listFiles()?.filter { it.name.endsWith(".bin") }?.sumOf { it.length() } ?: 0L
    }

    private fun trimIfNeeded() {
        val bins = cacheDir.listFiles()?.filter { it.name.endsWith(".bin") }?.sortedBy { it.lastModified() }
            ?: return
        var total = bins.sumOf { it.length() }
        for (file in bins) {
            if (total <= maxCacheBytes) break
            val len = file.length()
            val meta = File(cacheDir, file.name.removeSuffix(".bin") + ".meta")
            if (file.delete()) {
                meta.delete()
                total -= len
            }
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    companion object {
        private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L
    }
}
