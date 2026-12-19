package com.example.data.network.extractors

import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.QualityUtils
import com.example.domain.model.SocialPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class YouTubeExtractor(private val client: OkHttpClient) {

    suspend fun extract(url: String): Result<ExtractedVideo> {
        val videoId = extractVideoId(url)
            ?: return Result.failure(IllegalArgumentException("تعذر قراءة معرّف فيديو يوتيوب من الرابط."))

        val primaryClients = listOf(
            InnerTubeClient(
                name = "ANDROID_VR",
                version = "1.60.19",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                extraContext = mapOf("androidSdkVersion" to 32)
            ),
            InnerTubeClient(
                name = "IOS",
                version = "19.29.1",
                userAgent = "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)",
                extraContext = mapOf("deviceModel" to "iPhone16,2")
            )
        )
        val fallbackClient = InnerTubeClient(
            name = "ANDROID",
            version = "19.29.37",
            userAgent = "com.google.android.youtube/19.29.37 (Linux; U; Android 14) gzip",
            extraContext = mapOf("androidSdkVersion" to 34)
        )

        var lastError = "تعذر استخراج فيديو يوتيوب."
        var bestFallback: ExtractedVideo? = null

        val primaryWinner: ExtractedVideo? = coroutineScope {
            val channel = Channel<Result<ExtractedVideo>>(capacity = Channel.UNLIMITED)
            val jobs = primaryClients.map { cfg ->
                launch {
                    val result = tryInnerTubeClient(url, videoId, cfg)
                    channel.trySend(result)
                }
            }

            var winner: ExtractedVideo? = null
            repeat(primaryClients.size) {
                val attempt = channel.receive()
                if (attempt.isSuccess) {
                    val candidate = attempt.getOrThrow()
                    if (isStrongCandidate(candidate)) {
                        winner = candidate
                        jobs.forEach { it.cancel() }
                        channel.close()
                        return@coroutineScope winner
                    }
                    val currentBest = bestFallback
                    if (currentBest == null ||
                        candidate.formats.count { !it.isAudioOnly } > currentBest.formats.count { !it.isAudioOnly }
                    ) {
                        bestFallback = candidate
                    }
                } else {
                    lastError = attempt.exceptionOrNull()?.message ?: lastError
                }
            }
            channel.close()
            winner
        }

        if (primaryWinner != null) {
            return Result.success(primaryWinner)
        }

        // Only query the slower ANDROID fallback when neither primary client returned a strong 1080p+ result
        val fallbackAttempt = tryInnerTubeClient(url, videoId, fallbackClient)
        if (fallbackAttempt.isSuccess) {
            val candidate = fallbackAttempt.getOrThrow()
            if (isStrongCandidate(candidate)) {
                return Result.success(candidate)
            }
            if (bestFallback == null ||
                candidate.formats.count { !it.isAudioOnly } > bestFallback!!.formats.count { !it.isAudioOnly }
            ) {
                bestFallback = candidate
            }
        } else {
            lastError = fallbackAttempt.exceptionOrNull()?.message ?: lastError
        }

        return bestFallback?.let { Result.success(it) }
            ?: Result.failure(IllegalStateException(lastError))
    }

    private fun isStrongCandidate(video: ExtractedVideo): Boolean {
        val videoCount = video.formats.count { !it.isAudioOnly }
        val hasHighRes = video.formats.any {
            !it.isAudioOnly && QualityUtils.resolvedHeightFor(it) >= 1080
        }
        return hasHighRes && videoCount >= 2
    }

    private suspend fun tryInnerTubeClient(
        sourceUrl: String,
        videoId: String,
        cfg: InnerTubeClient
    ): Result<ExtractedVideo> {
        return try {
            val clientJson = JSONObject().apply {
                put("clientName", cfg.name)
                put("clientVersion", cfg.version)
                put("hl", "ar")
                put("gl", "SA")
                cfg.extraContext.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().put("client", clientJson))
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val request = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", cfg.userAgent)
                .header("Content-Type", "application/json")
                .header("Origin", "https://www.youtube.com")
                .build()

            executeCancellable(request).use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("يوتيوب أرجع خطأ (${response.code})"))
                }
                val root = JSONObject(response.body?.string().orEmpty())
                val playability = root.optJSONObject("playabilityStatus")
                val status = playability?.optString("status").orEmpty()
                if (status != "OK" && status.isNotBlank()) {
                    val reason = playability?.optString("reason").orEmpty()
                    return Result.failure(
                        IllegalStateException(reason.ifBlank { "الفيديو غير متاح ($status)" })
                    )
                }

                val details = root.optJSONObject("videoDetails")
                val title = details?.optString("title")?.ifBlank { null } ?: "فيديو يوتيوب"
                val author = details?.optString("author")?.ifBlank { null } ?: "يوتيوب"
                val shortDescription = details?.optString("shortDescription")?.takeIf { it.isNotBlank() }
                val duration = details?.optString("lengthSeconds")?.toIntOrNull()
                val thumbnails = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val thumbUrl = thumbnails?.let { arr ->
                    if (arr.length() > 0) arr.optJSONObject(arr.length() - 1)?.optString("url") else null
                }

                val streamingData = root.optJSONObject("streamingData")
                    ?: return Result.failure(IllegalStateException("بيانات البث غير متوفرة لهذا الفيديو."))

                val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
                val combined = streamingData.optJSONArray("formats") ?: JSONArray()

                // 1. Collect compatible audio-only streams first (M4A for MP4 mux, WebM/Opus for WebM mux)
                var bestMp4Audio: ParsedAudioStream? = null
                var bestWebmAudio: ParsedAudioStream? = null
                val audioOptions = mutableListOf<MediaFormatOption>()

                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val streamUrl = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                    val mime = f.optString("mimeType").lowercase()
                    if (!mime.startsWith("audio/")) continue

                    val bitrate = f.optLong("bitrate", 0L)
                    val rawLength = f.optString("contentLength").toLongOrNull()?.takeIf { it > 0L }
                    val estSize = rawLength ?: QualityUtils.estimateSizeFromBitrate(bitrate, duration)
                    val isEst = rawLength == null && estSize != null
                    val ext = when {
                        mime.startsWith("audio/mp4") -> "m4a"
                        mime.startsWith("audio/webm") -> "webm"
                        else -> continue
                    }
                    val parsed = ParsedAudioStream(
                        itag = f.optInt("itag", i),
                        url = streamUrl,
                        extension = ext,
                        bitrate = bitrate,
                        sizeBytes = estSize,
                        isSizeEstimated = isEst,
                        codec = extractCodec(mime)
                    )
                    if (ext == "m4a") {
                        if (bestMp4Audio == null || parsed.bitrate > bestMp4Audio.bitrate) {
                            bestMp4Audio = parsed
                        }
                    } else if (ext == "webm") {
                        if (bestWebmAudio == null || parsed.bitrate > bestWebmAudio.bitrate) {
                            bestWebmAudio = parsed
                        }
                    }
                }

                bestMp4Audio?.let { aud ->
                    audioOptions.add(
                        MediaFormatOption(
                            id = "yt_audio_m4a_${aud.itag}",
                            label = "M4A",
                            qualityBadge = "AUDIO M4A",
                            extension = "m4a",
                            mediaType = MediaType.AUDIO,
                            isAudioOnly = true,
                            downloadUrl = aud.url,
                            estimatedSizeBytes = aud.sizeBytes,
                            isSizeEstimated = aud.isSizeEstimated,
                            bitrateBps = aud.bitrate.takeIf { it > 0L },
                            codec = aud.codec,
                            isWatermarkFree = true
                        )
                    )
                }
                bestWebmAudio?.let { aud ->
                    audioOptions.add(
                        MediaFormatOption(
                            id = "yt_audio_webm_${aud.itag}",
                            label = "WEBM",
                            qualityBadge = "AUDIO WEBM",
                            extension = "webm",
                            mediaType = MediaType.AUDIO,
                            isAudioOnly = true,
                            downloadUrl = aud.url,
                            estimatedSizeBytes = aud.sizeBytes,
                            isSizeEstimated = aud.isSizeEstimated,
                            bitrateBps = aud.bitrate.takeIf { it > 0L },
                            codec = aud.codec,
                            isWatermarkFree = true
                        )
                    )
                }

                val formatsList = mutableListOf<MediaFormatOption>()

                // 2. Collect ALL muxed streams (combined video + audio)
                for (i in 0 until combined.length()) {
                    val f = combined.optJSONObject(i) ?: continue
                    val streamUrl = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                    val mime = f.optString("mimeType").lowercase()
                    val ext = parseVideoExtension(mime) ?: continue
                    val width = f.optInt("width", 0).takeIf { it > 0 }
                    val height = f.optInt("height", 0).takeIf { it > 0 }
                    val fps = f.optInt("fps", 0).takeIf { it > 0 }
                    val bitrate = f.optLong("bitrate", 0L).takeIf { it > 0L }
                    val rawQuality = f.optString("qualityLabel").takeIf { it.isNotBlank() }
                    val badge = QualityUtils.formatQualityBadge(height, width, fps, rawQuality)
                    val resLabel = QualityUtils.formatResolutionDimensions(width, height)
                    val rawLength = f.optString("contentLength").toLongOrNull()?.takeIf { it > 0L }
                    val estSize = rawLength ?: QualityUtils.estimateSizeFromBitrate(bitrate, duration)
                    val isEst = rawLength == null && estSize != null
                    formatsList.add(
                        MediaFormatOption(
                            id = "yt_muxed_${f.optInt("itag", i)}",
                            label = badge,
                            qualityBadge = badge,
                            extension = ext,
                            mediaType = MediaType.VIDEO,
                            isAudioOnly = false,
                            downloadUrl = streamUrl,
                            estimatedSizeBytes = estSize,
                            isSizeEstimated = isEst,
                            resolutionLabel = resLabel,
                            width = width,
                            height = height,
                            fps = fps,
                            bitrateBps = bitrate,
                            codec = extractCodec(mime),
                            requiresAudioMerge = false,
                            isWatermarkFree = true
                        )
                    )
                }

                // 3. Collect ALL adaptive video-only streams (8K, 4K/2160p, 2K/1440p, 1080p, 720p, 480p, 360p, 240p, 144p, 60fps...)
                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val streamUrl = f.optString("url").takeIf { it.startsWith("http") } ?: continue
                    val mime = f.optString("mimeType").lowercase()
                    if (!mime.startsWith("video/")) continue
                    val ext = parseVideoExtension(mime) ?: continue
                    val width = f.optInt("width", 0).takeIf { it > 0 }
                    val height = f.optInt("height", 0).takeIf { it > 0 }
                    val fps = f.optInt("fps", 0).takeIf { it > 0 }
                    val bitrate = f.optLong("bitrate", 0L).takeIf { it > 0L }
                    val rawQuality = f.optString("qualityLabel").takeIf { it.isNotBlank() }
                    val badge = QualityUtils.formatQualityBadge(height, width, fps, rawQuality)
                    val resLabel = QualityUtils.formatResolutionDimensions(width, height)

                    // Pair with a compatible audio stream so downloaded video always has synchronized audio!
                    val pairedAudio = when (ext) {
                        "mp4" -> bestMp4Audio
                        "webm" -> bestWebmAudio
                        else -> null
                    }
                    // Skip adaptive video-only stream only if no compatible audio stream exists to mux with it
                    if (pairedAudio == null) continue

                    val rawVideoLength = f.optString("contentLength").toLongOrNull()?.takeIf { it > 0L }
                    val videoSize = rawVideoLength ?: QualityUtils.estimateSizeFromBitrate(bitrate, duration)
                    val videoIsEst = rawVideoLength == null && videoSize != null
                    val (combinedSize, combinedIsEst) = QualityUtils.combineStreamSizes(
                        videoSizeBytes = videoSize,
                        videoSizeIsEstimated = videoIsEst,
                        audioSizeBytes = pairedAudio.sizeBytes,
                        audioSizeIsEstimated = pairedAudio.isSizeEstimated
                    )

                    formatsList.add(
                        MediaFormatOption(
                            id = "yt_adaptive_${f.optInt("itag", i)}",
                            label = badge,
                            qualityBadge = badge,
                            extension = ext,
                            mediaType = MediaType.VIDEO,
                            isAudioOnly = false,
                            downloadUrl = streamUrl,
                            estimatedSizeBytes = combinedSize,
                            isSizeEstimated = combinedIsEst,
                            resolutionLabel = resLabel,
                            width = width,
                            height = height,
                            fps = fps,
                            bitrateBps = bitrate,
                            codec = extractCodec(mime),
                            requiresAudioMerge = true,
                            audioDownloadUrl = pairedAudio.url,
                            audioExtension = pairedAudio.extension,
                            audioSizeBytes = pairedAudio.sizeBytes,
                            isWatermarkFree = true
                        )
                    )
                }

                val sortedAndDeduped = QualityUtils.sortAndDeduplicateVideoFormats(formatsList) + audioOptions

                if (sortedAndDeduped.isEmpty()) {
                    return Result.failure(IllegalStateException("يتطلب هذا الفيديو فك تشفير متقدم غير متاح حالياً."))
                }

                Result.success(
                    ExtractedVideo(
                        sourceUrl = sourceUrl,
                        platform = SocialPlatform.YOUTUBE,
                        title = title,
                        author = author,
                        durationSeconds = duration,
                        thumbnailUrl = thumbUrl,
                        formats = sortedAndDeduped,
                        extractorNote = "استخراج مباشر من يوتيوب بدون علامة مائية",
                        description = shortDescription
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException("تعذر الاتصال بيوتيوب: ${e.localizedMessage ?: "خطأ غير معروف"}"))
        }
    }

    private suspend fun executeCancellable(request: Request): Response =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        response.close()
                    }
                }
            })
        }

    private fun parseVideoExtension(mime: String): String? {
        return when {
            mime.startsWith("video/mp4") -> "mp4"
            mime.startsWith("video/webm") -> "webm"
            else -> null
        }
    }

    private fun extractCodec(mime: String): String? {
        return Regex("""codecs="([^"]+)"""").find(mime)?.groupValues?.getOrNull(1)
            ?.substringBefore(".")
    }

    private fun extractVideoId(url: String): String? {
        val patterns = listOf(
            Regex("""(?:youtube\.com/watch\?(?:.*&)?v=|youtu\.be/|youtube\.com/shorts/|youtube\.com/embed/|youtube\.com/live/)([A-Za-z0-9_-]{11})""")
        )
        for (regex in patterns) {
            val match = regex.find(url)
            if (match != null) return match.groupValues[1]
        }
        return null
    }

    private data class ParsedAudioStream(
        val itag: Int,
        val url: String,
        val extension: String,
        val bitrate: Long,
        val sizeBytes: Long?,
        val isSizeEstimated: Boolean,
        val codec: String?
    )

    private data class InnerTubeClient(
        val name: String,
        val version: String,
        val userAgent: String,
        val extraContext: Map<String, Any>
    )
}
