package com.example.network

import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class MediaTrackSummary(
    val title: String,
    val artist: String,
    val durationLabel: String = ""
)

data class MediaCollectionMetadata(
    val source: String, // "Spotify" | "YouTube" | "Web"
    val url: String,
    val title: String,
    val author: String,
    val bytesFetched: Long,
    val tracks: List<MediaTrackSummary>
)

data class MediaComparisonResult(
    val onlyInA: List<MediaTrackSummary>,
    val onlyInB: List<MediaTrackSummary>,
    val inBoth: List<MediaTrackSummary>
)

class MediaMetaComparator(private val governor: NetworkGovernor) {

    suspend fun fetchLightweightMetadata(rawUrl: String): Result<MediaCollectionMetadata> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = rawUrl.trim()
                require(url.startsWith("http://") || url.startsWith("https://")) {
                    "Enter a valid https:// URL"
                }

                val lower = url.lowercase()
                when {
                    lower.contains("open.spotify.com") -> fetchSpotifyLite(url)
                    lower.contains("youtube.com") || lower.contains("youtu.be") -> fetchYouTubeLite(url)
                    else -> fetchGenericPageMeta(url)
                }
            }
        }

    fun compareCollections(
        a: MediaCollectionMetadata,
        b: MediaCollectionMetadata
    ): MediaComparisonResult = Companion.compareCollections(a, b)

    companion object {
        fun compareCollections(
            a: MediaCollectionMetadata,
            b: MediaCollectionMetadata
        ): MediaComparisonResult {
            fun key(t: MediaTrackSummary): String =
                "${t.title.lowercase().trim()}|${t.artist.lowercase().trim()}"

            val mapA = a.tracks.associateBy { key(it) }
            val mapB = b.tracks.associateBy { key(it) }

            val inBoth = mapA.keys.intersect(mapB.keys).mapNotNull { mapA[it] }
            val onlyInA = (mapA.keys - mapB.keys).mapNotNull { mapA[it] }
            val onlyInB = (mapB.keys - mapA.keys).mapNotNull { mapB[it] }

            return MediaComparisonResult(
                onlyInA = onlyInA,
                onlyInB = onlyInB,
                inBoth = inBoth
            )
        }
    }

    private fun fetchSpotifyLite(url: String): MediaCollectionMetadata {
        val encoded = URLEncoder.encode(url, "UTF-8")
        var totalBytes = 0L
        var title = "Spotify Item"
        var author = "Spotify"

        // 1. Tiny ~600-byte oEmbed fetch (no media blobs)
        val oembedReq = Request.Builder()
            .url("https://open.spotify.com/oembed?url=$encoded")
            .header("Save-Data", "on")
            .build()
        governor.okHttpClient.newCall(oembedReq).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            totalBytes += text.toByteArray().size
            if (resp.isSuccessful && text.isNotBlank()) {
                val json = JSONObject(text)
                title = json.optString("title", title)
                author = json.optString("provider_name", author)
            }
        }

        // 2. Compact embed HTML parse for playlist/album tracklist (usually < 60 KB vs 15+ MB full SPA)
        val tracks = mutableListOf<MediaTrackSummary>()
        val embedUrl = url.replace("open.spotify.com/", "open.spotify.com/embed/")
        val embedReq = Request.Builder()
            .url(embedUrl)
            .header("Save-Data", "on")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .build()
        runCatching {
            governor.okHttpClient.newCall(embedReq).execute().use { resp ->
                val html = resp.body?.string().orEmpty().take(350_000)
                totalBytes += html.toByteArray().size
                tracks.addAll(parseSpotifyEmbedTracks(html))
            }
        }

        if (tracks.isEmpty()) {
            tracks.add(MediaTrackSummary(title = title, artist = author))
        }

        governor.recordExternalBytesConsumed(url, "GET", totalBytes, TrafficCategory.APP_SHELL)
        return MediaCollectionMetadata(
            source = "Spotify Lite",
            url = url,
            title = title,
            author = author,
            bytesFetched = totalBytes,
            tracks = tracks
        )
    }

    private fun parseSpotifyEmbedTracks(html: String): List<MediaTrackSummary> {
        val marker = "__NEXT_DATA__"
        val idx = html.indexOf(marker)
        if (idx == -1) return emptyList()
        val jsonStart = html.indexOf('>', idx) + 1
        val jsonEnd = html.indexOf("</script>", jsonStart)
        if (jsonStart <= 0 || jsonEnd <= jsonStart) return emptyList()

        return runCatching {
            val root = JSONObject(html.substring(jsonStart, jsonEnd))
            val trackList = root
                .optJSONObject("props")
                ?.optJSONObject("pageProps")
                ?.optJSONObject("state")
                ?.optJSONObject("data")
                ?.optJSONObject("entity")
                ?.optJSONArray("trackList") ?: JSONArray()

            buildList {
                for (i in 0 until trackList.length()) {
                    val item = trackList.optJSONObject(i) ?: continue
                    val trackTitle = item.optString("title", "").trim()
                    val subtitle = item.optString("subtitle", "").trim()
                    val durationMs = item.optLong("duration", 0L)
                    val durLabel = if (durationMs > 0L) {
                        val secs = durationMs / 1000
                        String.format("%d:%02d", secs / 60, secs % 60)
                    } else ""
                    if (trackTitle.isNotBlank()) {
                        add(MediaTrackSummary(trackTitle, subtitle, durLabel))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchYouTubeLite(url: String): MediaCollectionMetadata {
        val encoded = URLEncoder.encode(url, "UTF-8")
        val req = Request.Builder()
            .url("https://www.youtube.com/oembed?url=$encoded&format=json")
            .header("Save-Data", "on")
            .build()
        var totalBytes = 0L
        var title = "YouTube Video"
        var author = "YouTube"
        governor.okHttpClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            totalBytes += text.toByteArray().size
            if (resp.isSuccessful && text.isNotBlank()) {
                val json = JSONObject(text)
                title = json.optString("title", title)
                author = json.optString("author_name", author)
            }
        }
        governor.recordExternalBytesConsumed(url, "GET", totalBytes, TrafficCategory.APP_SHELL)
        return MediaCollectionMetadata(
            source = "YouTube Lite",
            url = url,
            title = title,
            author = author,
            bytesFetched = totalBytes,
            tracks = listOf(MediaTrackSummary(title = title, artist = author))
        )
    }

    private fun fetchGenericPageMeta(url: String): MediaCollectionMetadata {
        val req = Request.Builder()
            .url(url)
            .header("Save-Data", "on")
            .build()
        var bytes = 0L
        var title = TrafficClassifier.extractHost(url)
        governor.okHttpClient.newCall(req).execute().use { resp ->
            val snippet = resp.body?.string().orEmpty().take(32_000)
            bytes = snippet.toByteArray().size.toLong()
            val match = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(snippet)
            if (match != null) {
                title = match.groupValues[1].replace(Regex("\\s+"), " ").trim()
            }
        }
        governor.recordExternalBytesConsumed(url, "GET", bytes, TrafficCategory.APP_SHELL)
        return MediaCollectionMetadata(
            source = "Web Meta",
            url = url,
            title = title,
            author = TrafficClassifier.extractHost(url),
            bytesFetched = bytes,
            tracks = listOf(MediaTrackSummary(title = title, artist = TrafficClassifier.extractHost(url)))
        )
    }
}
