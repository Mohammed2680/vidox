package com.example.data.network

import android.content.Context
import com.example.data.network.extractors.YouTubeExtractor
import com.example.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class MediaDownloader(
    private val context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) {
    private val activeCalls = ConcurrentHashMap<Long, Call>()
    private val pauseRequested = ConcurrentHashMap.newKeySet<Long>()
    private val cancelRequested = ConcurrentHashMap.newKeySet<Long>()

    data class DownloadSuccess(
        val contentUri: String,
        val fileSizeBytes: Long,
        val contentHash: String,
        val savedFileName: String = ""
    )

    class DownloadPausedException(
        val partialFilePath: String,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : CancellationException("Paused by user")

    suspend fun downloadMedia(
        recordId: Long,
        url: String,
        fileNamePrefix: String,
        extension: String,
        mediaType: MediaType,
        folderName: String = DownloadStorageHelper.VIDOX_FOLDER_NAME,
        customTreeUri: String? = null,
        extractAudioFromVideo: Boolean,
        existingPartialPath: String?,
        requiresAudioMerge: Boolean = false,
        audioUrl: String? = null,
        audioExtension: String? = null,
        onProgress: suspend (
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            etaSeconds: Long?,
            partialPath: String
        ) -> Unit
    ): DownloadSuccess = withContext(Dispatchers.IO) {
        pauseRequested.remove(recordId)
        cancelRequested.remove(recordId)

        val partialDir = File(context.filesDir, "partial").apply { mkdirs() }
        val partFile = existingPartialPath
            ?.let { File(it) }
            ?.takeIf { it.parentFile?.absolutePath == partialDir.absolutePath }
            ?: File(partialDir, "dl_${recordId}.${if (extractAudioFromVideo) "mp4" else extension}.part")

        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        var outputTarget: DownloadStorageHelper.OutputTarget? = null
        var tempAudioFile: File? = null
        var tempMergeVideoAudioFile: File? = null
        var tempMergedOutputFile: File? = null

        try {
            var totalBytes = 0L
            executeWithDownloadHeaders(recordId, url, existingBytes).use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    if (response.code == 416 && partFile.exists() && partFile.length() > 0L) {
                        existingBytes = partFile.length()
                        totalBytes = existingBytes
                    } else {
                        throw IllegalStateException("تعذر تحميل الملف (${response.code})")
                    }
                } else {
                    val body = response.body ?: throw IllegalStateException("استجابة التحميل فارغة")
                    val appendMode = response.code == 206 && existingBytes > 0L
                    if (!appendMode) {
                        existingBytes = 0L
                    }

                    val contentLength = body.contentLength()
                    val contentRangeTotal = response.header("Content-Range")
                        ?.substringAfterLast("/")
                        ?.toLongOrNull()
                    totalBytes = when {
                        contentRangeTotal != null && contentRangeTotal > 0L -> contentRangeTotal
                        contentLength > 0L -> existingBytes + contentLength
                        else -> -1L
                    }

                    var downloadedBytes = existingBytes
                    val buffer = ByteArray(16 * 1024)
                    var lastSpeedTick = System.currentTimeMillis()
                    var bytesSinceTick = 0L
                    var currentSpeed = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(partFile, appendMode).use { output ->
                            while (true) {
                                if (pauseRequested.contains(recordId)) {
                                    output.flush()
                                    throw DownloadPausedException(
                                        partialFilePath = partFile.absolutePath,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = totalBytes.coerceAtLeast(downloadedBytes)
                                    )
                                }
                                if (cancelRequested.contains(recordId)) {
                                    throw CancellationException("Cancelled by user")
                                }
                                coroutineContext.ensureActive()

                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read
                                bytesSinceTick += read

                                val now = System.currentTimeMillis()
                                val elapsed = now - lastSpeedTick
                                if (elapsed >= 350L) {
                                    currentSpeed = (bytesSinceTick * 1000L) / elapsed.coerceAtLeast(1L)
                                    lastSpeedTick = now
                                    bytesSinceTick = 0L
                                    val eta = if (totalBytes > downloadedBytes && currentSpeed > 0L) {
                                        (totalBytes - downloadedBytes) / currentSpeed
                                    } else null
                                    onProgress(
                                        downloadedBytes,
                                        totalBytes,
                                        currentSpeed,
                                        eta,
                                        partFile.absolutePath
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    onProgress(
                        downloadedBytes,
                        if (totalBytes > 0L) totalBytes else downloadedBytes,
                        currentSpeed,
                        0L,
                        partFile.absolutePath
                    )
                }
            }

            if (pauseRequested.contains(recordId)) {
                throw DownloadPausedException(
                    partialFilePath = partFile.absolutePath,
                    downloadedBytes = partFile.length(),
                    totalBytes = totalBytes.coerceAtLeast(partFile.length())
                )
            }
            coroutineContext.ensureActive()

            val targetExtension: String
            val targetMediaType: MediaType
            val sourceFileForSave: File

            if (extractAudioFromVideo) {
                val outAudio = File(context.cacheDir, "tmp_aud_${recordId}_${System.currentTimeMillis()}.m4a")
                tempAudioFile = outAudio
                AudioExtractorHelper.extractAudioTrackToM4a(partFile, outAudio)
                targetExtension = "m4a"
                targetMediaType = MediaType.AUDIO
                sourceFileForSave = outAudio
            } else if (requiresAudioMerge && !audioUrl.isNullOrBlank()) {
                val audExt = audioExtension?.lowercase()?.ifBlank { "m4a" } ?: "m4a"
                val audTemp = File(partialDir, "dl_${recordId}_aud.$audExt.part")
                tempMergeVideoAudioFile = audTemp
                downloadAuxiliaryStream(recordId, audioUrl, audTemp)
                coroutineContext.ensureActive()

                val mergedOut = File(context.cacheDir, "tmp_mux_${recordId}_${System.currentTimeMillis()}.$extension")
                tempMergedOutputFile = mergedOut
                MediaMuxerHelper.mergeVideoAndAudio(
                    videoFile = partFile,
                    audioFile = audTemp,
                    outputFile = mergedOut,
                    outputExtension = extension
                )
                targetExtension = extension
                targetMediaType = mediaType
                sourceFileForSave = mergedOut
            } else if (requiresAudioMerge && audioUrl.isNullOrBlank()) {
                throw IllegalStateException("لا يتوفر مسار صوتي متوافق لدمجه مع الدقة المختارة.")
            } else {
                targetExtension = extension
                targetMediaType = mediaType
                sourceFileForSave = partFile
            }

            val mimeType = DownloadStorageHelper.mimeTypeFor(targetExtension, targetMediaType)
            val createdTarget = DownloadStorageHelper.createVidoxOutputTarget(
                context = context,
                rawTitle = fileNamePrefix,
                extension = targetExtension,
                mediaType = targetMediaType,
                customTreeUri = customTreeUri
            )
            outputTarget = createdTarget

            val digest = MessageDigest.getInstance("SHA-256")
            var writtenBytes = 0L
            FileInputStream(sourceFileForSave).use { input ->
                createdTarget.outputStream.use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        writtenBytes += read
                    }
                    output.flush()
                }
            }

            val resultUri = DownloadStorageHelper.finalizeVidoxOutput(context, createdTarget, mimeType)
            partFile.delete()
            tempAudioFile?.delete()
            tempMergeVideoAudioFile?.delete()
            tempMergedOutputFile?.delete()

            val hashHex = digest.digest().take(8).joinToString("") { "%02x".format(it) }
            DownloadSuccess(
                contentUri = resultUri.toString(),
                fileSizeBytes = writtenBytes,
                contentHash = hashHex,
                savedFileName = createdTarget.resolvedFileName
            )
        } catch (paused: DownloadPausedException) {
            DownloadStorageHelper.cleanupFailedOutput(context, outputTarget)
            throw paused
        } catch (cancelled: CancellationException) {
            DownloadStorageHelper.cleanupFailedOutput(context, outputTarget)
            if (!pauseRequested.contains(recordId)) {
                partFile.delete()
                tempMergeVideoAudioFile?.delete()
            }
            tempAudioFile?.delete()
            tempMergedOutputFile?.delete()
            throw cancelled
        } catch (e: Exception) {
            DownloadStorageHelper.cleanupFailedOutput(context, outputTarget)
            tempAudioFile?.delete()
            tempMergeVideoAudioFile?.delete()
            tempMergedOutputFile?.delete()
            throw e
        } finally {
            activeCalls.remove(recordId)
            pauseRequested.remove(recordId)
            cancelRequested.remove(recordId)
        }
    }

    internal fun executeWithDownloadHeaders(
        recordId: Long,
        url: String,
        existingBytes: Long
    ): Response {
        val isYtStream = YouTubeExtractor.isYouTubeStreamUrl(url)
        val attempts: List<Pair<Map<String, String>, Boolean>> = if (isYtStream) {
            val primary = YouTubeExtractor.downloadHeadersForUrl(url)
            buildList {
                // 1. Exact matching InnerTube client headers + Range (including bytes=0-)
                add(primary to true)
                // 2. Fresh download fallback: same client headers without Range header
                if (existingBytes == 0L) {
                    add(primary to false)
                }
                // 3. Alternate YouTube client header profiles if googlevideo returns 403
                YouTubeExtractor.alternateDownloadHeadersForUrl(url).forEach { altHeaders ->
                    add(altHeaders to (existingBytes > 0L))
                }
            }
        } else {
            listOf(mapOf("User-Agent" to MOBILE_UA) to (existingBytes > 0L))
        }

        var lastResponse: Response? = null
        for ((index, attempt) in attempts.withIndex()) {
            if (pauseRequested.contains(recordId) || cancelRequested.contains(recordId)) {
                lastResponse?.close()
                throw CancellationException("Cancelled by user")
            }
            val (headers, sendRange) = attempt
            val reqBuilder = Request.Builder().url(url)
            headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            reqBuilder.header("Accept", "*/*")
            if (isYtStream) {
                reqBuilder.header("Accept-Encoding", "identity")
            }
            if (sendRange) {
                reqBuilder.header("Range", "bytes=$existingBytes-")
            }

            val call = client.newCall(reqBuilder.build())
            activeCalls[recordId] = call
            val response = call.execute()
            if (response.isSuccessful || response.code == 206 || response.code != 403 || index == attempts.lastIndex) {
                return response
            }
            lastResponse = response
            response.close()
        }
        return lastResponse ?: throw IllegalStateException("تعذر تحميل الملف")
    }

    private suspend fun downloadAuxiliaryStream(recordId: Long, url: String, targetFile: File) {
        executeWithDownloadHeaders(recordId, url, existingBytes = 0L).use { response ->
            if (!response.isSuccessful && response.code != 206) {
                throw IllegalStateException("تعذر تحميل مسار الصوت المرافق (${response.code}).")
            }
            val body = response.body ?: throw IllegalStateException("استجابة الصوت المرافق فارغة.")
            body.byteStream().use { input ->
                FileOutputStream(targetFile, false).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        if (pauseRequested.contains(recordId) || cancelRequested.contains(recordId)) {
                            throw CancellationException("Cancelled by user")
                        }
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
        }
        if (!targetFile.exists() || targetFile.length() <= 0L) {
            throw IllegalStateException("ملف الصوت المرافق فارغ.")
        }
    }

    fun pause(recordId: Long) {
        pauseRequested.add(recordId)
        activeCalls[recordId]?.cancel()
        activeCalls.remove(recordId)
    }

    fun cancel(recordId: Long) {
        cancelRequested.add(recordId)
        pauseRequested.remove(recordId)
        activeCalls[recordId]?.cancel()
        activeCalls.remove(recordId)
    }

    fun deletePartialFile(partialPath: String?) {
        if (partialPath.isNullOrBlank()) return
        try {
            File(partialPath).takeIf { it.exists() }?.delete()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
