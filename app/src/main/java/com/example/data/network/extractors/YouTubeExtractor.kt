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

    suspend fun extract(
        url: String,
        excludedClients: Set<String> = emptySet()
    ): Result<ExtractedVideo> {
        val videoId = extractVideoId(url)
            ?: return Result.failure(IllegalArgumentException("تعذر قراءة معرّف فيديو يوتيوب من الرابط."))

        val allPrimaryClients = listOf(
            InnerTubeClient(
                name = "ANDROID_VR",
                clientNameId = "28",
                version = ANDROID_VR_VERSION,
                userAgent = ANDROID_VR_UA,
                extraContext = mapOf(
                    "deviceMake" to "Oculus",
                    "deviceModel" to "Quest 3",
                    "osName" to "Android",
                    "osVersion" to "12L",
                    "androidSdkVersion" to 32
                )
            ),
            InnerTubeClient(
                name = "IOS",
                clientNameId = "5",
                version = IOS_VERSION,
                userAgent = IOS_UA,
                extraContext = mapOf(
                    "deviceMake" to "Apple",
                    "deviceModel" to "iPhone16,2",
                    "osName" to "iPhone",
                    "osVersion" to "18.3.2.22D82"
                )
            )
        )
        val allFallbackClients = listOf(
            InnerTubeClient(
                name = "ANDROID",
                clientNameId = "3",
                version = ANDROID_VERSION,
                userAgent = ANDROID_UA,
                extraContext = mapOf(
                    "osName" to "Android",
                    "osVersion" to "11",
                    "androidSdkVersion" to 30
                )
            ),
            InnerTubeClient(
                name = "ANDROID_VR",
                clientNameId = "28",
                version = ANDROID_VR_LEGACY_VERSION,
                userAgent = ANDROID_VR_LEGACY_UA,
                extraContext = mapOf(
                    "deviceMake" to "Oculus",
                    "deviceModel" to "Quest 3",
                    "osName" to "Android",
                    "osVersion" to "12L",
                    "androidSdkVersion" to 32
                )
            )
        )

        val excludedUpper = excludedClients.map { it.uppercase() }.toSet()
        val primaryClients = allPrimaryClients.filterNot { it.name.uppercase() in excludedUpper }
        val fallbackClients = allFallbackClients.filterNot { it.name.uppercase() in excludedUpper }

        var lastError = "تعذر استخراج فيديو يوتيوب."
        var bestFallback: ExtractedVideo? = null

        val primaryWinner: ExtractedVideo? = if (primaryClients.isEmpty()) {
            null
        } else {
            coroutineScope {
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
        }

        if (primaryWinner != null) {
            return Result.success(primaryWinner)
        }

        // Only query fallback clients when neither primary client returned a strong 1080p+ result
        for ((index, fallbackClient) in fallbackClients.withIndex()) {
            // Skip legacy ANDROID_VR fallback if we already have a working result from another client
            if (index > 0 && bestFallback != null) break
            val fallbackAttempt = tryInnerTubeClient(url, videoId, fallbackClient)
            if (fallbackAttempt.isSuccess) {
                val candidate = fallbackAttempt.getOrThrow()
                if (isStrongCandidate(candidate)) {
                    return Result.success(candidate)
                }
                val currentBest = bestFallback
                if (currentBest == null ||
                    candidate.formats.count { !it.isAudioOnly } > currentBest.formats.count { !it.isAudioOnly }
                ) {
                    bestFallback = candidate
                }
            } else {
                lastError = fallbackAttempt.exceptionOrNull()?.message ?: lastError
            }
        }

        // Final resilient fallback: scrape watch page for direct ytInitialPlayerResponse streams or visitorData retry
        if (bestFallback == null) {
            val watchFallback = tryWatchPageFallback(
                sourceUrl = url,
                videoId = videoId,
                retryClients = primaryClients
            )
            if (watchFallback.isSuccess) {
                return watchFallback
            } else {
                val fallbackMsg = watchFallback.exceptionOrNull()?.message
                if (!fallbackMsg.isNullOrBlank() && (fallbackMsg.contains(":") || !lastError.contains(":"))) {
                    lastError = fallbackMsg
                }
            }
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
        cfg: InnerTubeClient,
        visitorData: String? = null
    ): Result<ExtractedVideo> {
        return try {
            val clientJson = JSONObject().apply {
                put("clientName", cfg.name)
                put("clientVersion", cfg.version)
                put("hl", "ar")
                put("gl", "SA")
                put("timeZone", "UTC")
                put("utcOffsetMinutes", 0)
                put("userAgent", cfg.userAgent)
                if (!visitorData.isNullOrBlank()) {
                    put("visitorData", visitorData)
                }
                cfg.extraContext.forEach { (k, v) -> put(k, v) }
            }
            val payload = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().put("client", clientJson))
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val reqBuilder = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", cfg.userAgent)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-YouTube-Client-Name", cfg.clientNameId)
                .header("X-YouTube-Client-Version", cfg.version)

            if (cfg.sendOriginHeader) {
                reqBuilder.header("Origin", "https://www.youtube.com")
            }
            if (!visitorData.isNullOrBlank()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData)
            }

            executeCancellable(reqBuilder.build()).use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = parseInnerTubeErrorDetail(rawBody)
                    val message = if (detail != null) {
                        "يوتيوب أرجع خطأ (${response.code}): $detail"
                    } else {
                        "يوتيوب أرجع خطأ (${response.code})"
                    }
                    return Result.failure(IllegalStateException(message))
                }
                val root = JSONObject(rawBody)
                parsePlayerResponse(sourceUrl, root)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException("تعذر الاتصال بيوتيوب: ${e.localizedMessage ?: "خطأ غير معروف"}"))
        }
    }

    private suspend fun tryWatchPageFallback(
        sourceUrl: String,
        videoId: String,
        retryClients: List<InnerTubeClient>
    ): Result<ExtractedVideo> {
        var lastErr = "تعذر استخراج فيديو يوتيوب."
        return try {
            val watchUrl = "https://www.youtube.com/watch?v=$videoId&hl=en&bpctr=9999999999&has_verified=1"
            val request = Request.Builder()
                .url(watchUrl)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
                )
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9,ar;q=0.8")
                .build()

            val html = executeCancellable(request).use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("يوتيوب أرجع خطأ (${response.code})"))
                }
                response.body?.string().orEmpty()
            }

            // 1. Try direct streams embedded in ytInitialPlayerResponse (if unencrypted)
            val playerJsonStr = extractJsonObjectAfterMarker(html, "ytInitialPlayerResponse =")
                ?: extractJsonObjectAfterMarker(html, "var ytInitialPlayerResponse =")
            if (playerJsonStr != null) {
                val parsed = runCatching {
                    parsePlayerResponse(sourceUrl, JSONObject(playerJsonStr))
                }.getOrElse { Result.failure(it) }
                if (parsed.isSuccess) {
                    return parsed
                }
                parsed.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }?.let { lastErr = it }
            }

            // 2. If watch page only had encrypted streams, retry primary InnerTube clients with fresh visitorData
            val visitorData = extractVisitorData(html)
            if (!visitorData.isNullOrBlank()) {
                for (cfg in retryClients) {
                    val retry = tryInnerTubeClient(sourceUrl, videoId, cfg, visitorData = visitorData)
                    if (retry.isSuccess) {
                        return retry
                    }
                    retry.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }?.let { lastErr = it }
                }
            }

            Result.failure(IllegalStateException(lastErr))
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(IllegalStateException("تعذر الاتصال بيوتيوب: ${e.localizedMessage ?: "خطأ غير معروف"}"))
        }
    }

    private fun parsePlayerResponse(
        sourceUrl: String,
        root: JSONObject
    ): Result<ExtractedVideo> {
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

        return Result.success(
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

    private fun parseInnerTubeErrorDetail(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        return runCatching {
            val errorObj = JSONObject(rawBody).optJSONObject("error") ?: return@runCatching null
            val message = errorObj.optString("message").trim()
            val status = errorObj.optString("status").trim()
            val chosen = message.ifBlank { status }
            chosen.takeIf { it.isNotBlank() }?.take(120)
        }.getOrNull()
    }

    private fun extractVisitorData(html: String): String? {
        val patterns = listOf(
            Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)""""),
            Regex(""""visitorData"\s*:\s*"([^"]+)"""")
        )
        for (pattern in patterns) {
            val value = pattern.find(html)?.groupValues?.getOrNull(1)?.trim()
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    private fun extractJsonObjectAfterMarker(html: String, marker: String): String? {
        val markerIdx = html.indexOf(marker)
        if (markerIdx < 0) return null
        val start = html.indexOf('{', markerIdx + marker.length)
        if (start < 0) return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val ch = html[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return html.substring(start, i + 1)
                        }
                    }
                }
            }
        }
        return null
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
        val clientNameId: String,
        val version: String,
        val userAgent: String,
        val extraContext: Map<String, Any>,
        val sendOriginHeader: Boolean = false
    )

    companion object {
        const val ANDROID_VR_VERSION = "1.71.26"
        const val ANDROID_VR_LEGACY_VERSION = "1.65.10"
        const val IOS_VERSION = "21.26.4"
        const val ANDROID_VERSION = "21.26.364"

        const val ANDROID_VR_UA =
            "com.google.android.apps.youtube.vr.oculus/$ANDROID_VR_VERSION (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        const val ANDROID_VR_LEGACY_UA =
            "com.google.android.apps.youtube.vr.oculus/$ANDROID_VR_LEGACY_VERSION (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        const val IOS_UA =
            "com.google.ios.youtube/$IOS_VERSION (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        const val ANDROID_UA =
            "com.google.android.youtube/$ANDROID_VERSION (Linux; U; Android 11) gzip"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"
        const val TV_UA =
            "Mozilla/5.0 (SMART-TV; Linux; Tizen 6.5) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/5.0 TV Safari/537.36"

        fun isYouTubeStreamUrl(url: String): Boolean {
            return try {
                val host = java.net.URI(url.trim()).host?.lowercase().orEmpty()
                host.endsWith("googlevideo.com") || host.endsWith("youtube.com")
            } catch (_: Exception) {
                url.contains("googlevideo.com", ignoreCase = true)
            }
        }

        fun extractClientParamFromStreamUrl(url: String): String? {
            return Regex("""[?&]c=([A-Za-z0-9_]+)""", RegexOption.IGNORE_CASE)
                .find(url)
                ?.groupValues
                ?.getOrNull(1)
                ?.uppercase()
        }

        fun downloadHeadersForUrl(streamUrl: String): Map<String, String> {
            return when (extractClientParamFromStreamUrl(streamUrl)) {
                "ANDROID_VR" -> mapOf("User-Agent" to ANDROID_VR_UA)
                "IOS" -> mapOf("User-Agent" to IOS_UA)
                "ANDROID" -> mapOf("User-Agent" to ANDROID_UA)
                "WEB", "MWEB", "WEB_EMBEDDED_PLAYER", "WEB_CREATOR" -> mapOf(
                    "User-Agent" to DESKTOP_UA,
                    "Origin" to "https://www.youtube.com",
                    "Referer" to "https://www.youtube.com/"
                )
                "TVHTML5", "TVHTML5_SIMPLY_EMBEDDED_PLAYER" -> mapOf(
                    "User-Agent" to TV_UA,
                    "Origin" to "https://www.youtube.com",
                    "Referer" to "https://www.youtube.com/"
                )
                else -> mapOf("User-Agent" to ANDROID_VR_UA)
            }
        }

        fun alternateDownloadHeadersForUrl(streamUrl: String): List<Map<String, String>> {
            val client = extractClientParamFromStreamUrl(streamUrl)
            return buildList {
                if (client != "ANDROID") {
                    add(mapOf("User-Agent" to ANDROID_UA))
                }
                if (client != "IOS") {
                    add(mapOf("User-Agent" to IOS_UA))
                }
                add(
                    mapOf(
                        "User-Agent" to DESKTOP_UA,
                        "Origin" to "https://www.youtube.com",
                        "Referer" to "https://www.youtube.com/"
                    )
                )
            }
        }
    }
}
