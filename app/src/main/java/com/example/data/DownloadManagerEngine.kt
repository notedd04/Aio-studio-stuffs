package com.example.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.URLUtil
import com.example.network.GovernorMode
import com.example.network.NetworkGovernor
import com.example.network.TrafficCategory
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

class DownloadManagerEngine(
    private val context: Context,
    private val governor: NetworkGovernor,
    private val repository: StudioPulseRepository,
    private val scope: CoroutineScope
) {
    private val activeJobs = ConcurrentHashMap<String, Job>()

    fun enqueueDownload(
        url: String,
        suggestedFileName: String? = null,
        mimeType: String? = null,
        forceCellularOverride: Boolean = false
    ) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return

        scope.launch(Dispatchers.IO) {
            val existing = repository.findDownloadByUrl(url)
            if (existing != null && (existing.status == "COMPLETED" || existing.status == "DOWNLOADING")) {
                // Deduplicated: avoid burning bundle re-downloading the exact same file!
                return@launch
            }

            val id = existing?.id ?: UUID.randomUUID().toString()
            val guessedName = sanitizeFileName(
                suggestedFileName?.takeIf { it.isNotBlank() }
                    ?: URLUtil.guessFileName(url, null, mimeType)
            )
            val resolvedMime = mimeType?.takeIf { it.isNotBlank() } ?: "application/octet-stream"

            val probe = probeHead(url)
            val totalBytes = probe.first
            val finalMime = probe.second ?: resolvedMime

            val isMetered = governor.networkType.value.isMetered
            val mode = governor.settings.value.mode
            val remainingBudget = governor.remainingBudgetBytes()

            val shouldHoldForDataPlan = !forceCellularOverride &&
                isMetered &&
                mode != GovernorMode.MONITOR_ONLY &&
                (totalBytes > remainingBudget || totalBytes < 0L)

            val entity = DownloadItemEntity(
                id = id,
                url = url,
                fileName = guessedName,
                mimeType = finalMime,
                totalBytes = totalBytes,
                downloadedBytes = existing?.downloadedBytes ?: 0L,
                status = if (shouldHoldForDataPlan) "HELD_DATA" else "QUEUED",
                errorNote = if (shouldHoldForDataPlan) {
                    if (totalBytes > 0L) {
                        "Held: ${totalBytes / 1024} KB exceeds remaining cellular cap"
                    } else {
                        "Held: Unknown size on cellular plan"
                    }
                } else ""
            )
            repository.upsertDownload(entity)

            if (!shouldHoldForDataPlan) {
                startDownloadJob(entity)
            }
        }
    }

    fun resumeDownload(id: String) {
        scope.launch(Dispatchers.IO) {
            val item = repository.findDownloadById(id) ?: return@launch
            if (item.status == "COMPLETED" || item.status == "DOWNLOADING") return@launch
            startDownloadJob(item.copy(status = "QUEUED", errorNote = ""))
        }
    }

    fun pauseDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        scope.launch(Dispatchers.IO) {
            val item = repository.findDownloadById(id) ?: return@launch
            if (item.status == "DOWNLOADING" || item.status == "QUEUED") {
                repository.upsertDownload(item.copy(status = "PAUSED"))
            }
        }
    }

    fun deleteDownload(id: String) {
        activeJobs.remove(id)?.cancel()
        scope.launch(Dispatchers.IO) {
            repository.deleteDownload(id)
        }
    }

    suspend fun saveTextExport(fileName: String, content: String): Uri? = withContext(Dispatchers.IO) {
        val cleanName = sanitizeFileName(fileName)
        runCatching {
            val (uri, stream) = openOutputTarget(cleanName, "text/plain")
            stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            repository.upsertDownload(
                DownloadItemEntity(
                    id = UUID.randomUUID().toString(),
                    url = "local://export/$cleanName",
                    fileName = cleanName,
                    mimeType = "text/plain",
                    totalBytes = content.length.toLong(),
                    downloadedBytes = content.length.toLong(),
                    status = "COMPLETED",
                    localUri = uri.toString()
                )
            )
            uri
        }.getOrNull()
    }

    private fun startDownloadJob(item: DownloadItemEntity) {
        activeJobs[item.id]?.cancel()
        val job = scope.launch(Dispatchers.IO) {
            val tempFile = File(context.cacheDir, "dl_${item.id}.part")
            var downloaded = if (tempFile.exists()) tempFile.length() else 0L

            repository.upsertDownload(
                item.copy(status = "DOWNLOADING", downloadedBytes = downloaded, errorNote = "")
            )

            try {
                val reqBuilder = Request.Builder().url(item.url)
                if (downloaded > 0L) {
                    reqBuilder.header("Range", "bytes=$downloaded-")
                }
                val response = governor.okHttpClient.newCall(reqBuilder.build()).execute()

                if (!response.isSuccessful && response.code != 206) {
                    response.close()
                    repository.upsertDownload(
                        item.copy(status = "FAILED", errorNote = "HTTP ${response.code}")
                    )
                    return@launch
                }

                if (response.code == 200 && downloaded > 0L) {
                    // Server ignored Range; restart from 0
                    downloaded = 0L
                    tempFile.delete()
                }

                val headerLen = response.header("Content-Length")?.toLongOrNull() ?: -1L
                val totalBytes = when {
                    response.code == 206 && headerLen > 0L -> downloaded + headerLen
                    headerLen > 0L -> headerLen
                    else -> item.totalBytes
                }

                val body = response.body
                if (body == null) {
                    response.close()
                    repository.upsertDownload(item.copy(status = "FAILED", errorNote = "Empty response"))
                    return@launch
                }

                val buffer = ByteArray(16_384)
                var lastPersistBytes = downloaded
                var lastPersistMs = System.currentTimeMillis()

                body.byteStream().use { input ->
                    FileOutputStream(tempFile, downloaded > 0L).use { out ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            governor.recordExternalBytesConsumed(
                                url = item.url,
                                method = "GET",
                                bytes = read.toLong(),
                                category = TrafficCategory.GENERAL
                            )
                            val now = System.currentTimeMillis()
                            if (now - lastPersistMs >= 450L || downloaded - lastPersistBytes >= 65_536L) {
                                lastPersistMs = now
                                lastPersistBytes = downloaded
                                repository.upsertDownload(
                                    item.copy(
                                        status = "DOWNLOADING",
                                        totalBytes = totalBytes,
                                        downloadedBytes = downloaded
                                    )
                                )
                            }
                        }
                    }
                }
                response.close()

                val (destUri, outStream) = openOutputTarget(item.fileName, item.mimeType)
                outStream.use { dest ->
                    tempFile.inputStream().use { src ->
                        src.copyTo(dest)
                    }
                }
                tempFile.delete()

                repository.upsertDownload(
                    item.copy(
                        status = "COMPLETED",
                        totalBytes = downloaded,
                        downloadedBytes = downloaded,
                        localUri = destUri.toString(),
                        errorNote = ""
                    )
                )
            } catch (_: kotlinx.coroutines.CancellationException) {
                repository.upsertDownload(
                    item.copy(status = "PAUSED", downloadedBytes = downloaded)
                )
            } catch (e: Exception) {
                repository.upsertDownload(
                    item.copy(
                        status = "FAILED",
                        downloadedBytes = downloaded,
                        errorNote = e.message?.take(80) ?: "Network error"
                    )
                )
            } finally {
                activeJobs.remove(item.id)
            }
        }
        activeJobs[item.id] = job
    }

    private fun probeHead(url: String): Pair<Long, String?> {
        return runCatching {
            val req = Request.Builder().url(url).head().build()
            governor.okHttpClient.newCall(req).execute().use { resp ->
                val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val mime = resp.header("Content-Type")?.substringBefore(';')?.trim()
                len to mime
            }
        }.getOrDefault(-1L to null)
    }

    private fun openOutputTarget(fileName: String, mimeType: String): Pair<Uri, OutputStream> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/StudioPulse")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore insert failed")
            val stream = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("MediaStore openOutputStream failed")
            return uri to stream
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: File(context.filesDir, "downloads")
            dir.mkdirs()
            val file = File(dir, fileName)
            return Uri.fromFile(file) to FileOutputStream(file)
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
        return cleaned.ifBlank { "download_${System.currentTimeMillis()}.bin" }
    }
}
