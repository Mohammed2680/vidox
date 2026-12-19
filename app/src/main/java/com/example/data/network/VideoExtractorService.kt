package com.example.data.network

import android.util.Patterns
import com.example.data.network.extractors.CobaltAndHtmlExtractor
import com.example.data.network.extractors.MetaPlatformsExtractor
import com.example.data.network.extractors.SocialShortLinksExtractor
import com.example.data.network.extractors.YouTubeExtractor
import com.example.domain.model.BatchExtractionItem
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.SocialPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class VideoExtractorService(
    private val client: OkHttpClient = defaultOkHttpClient()
) {
    private val youTubeExtractor = YouTubeExtractor(client)
    private val metaExtractor = MetaPlatformsExtractor(client)
    private val shortLinksExtractor = SocialShortLinksExtractor(client)
    private val cobaltAndHtmlExtractor = CobaltAndHtmlExtractor(client)

    sealed class ExtractionResult {
        data class Success(val video: ExtractedVideo) : ExtractionResult()
        data class Error(val message: String, val suggestion: String? = null) : ExtractionResult()
    }

    suspend fun extractVideo(
        rawInput: String,
        cobaltBaseUrl: String = DEFAULT_COBALT_ENDPOINT
    ): ExtractionResult = withContext(Dispatchers.IO) {
        val cleanUrl = extractFirstUrl(rawInput)
            ?: return@withContext ExtractionResult.Error(
                message = "الرابط المدخل غير صالح أو غير مكتمل.",
                suggestion = "تأكد من نسخ الرابط كاملاً يبدأ بـ https:// من زر المشاركة في التطبيق."
            )

        val resolvedUrl = resolveRedirects(cleanUrl)
        val platform = SocialPlatform.detectFromUrl(resolvedUrl)

        if (isDirectMediaUrl(resolvedUrl)) {
            val ext = guessExtension(resolvedUrl)
            val mType = when (ext) {
                "mp3", "m4a" -> MediaType.AUDIO
                "jpg", "jpeg", "png", "webp" -> MediaType.IMAGE
                else -> MediaType.VIDEO
            }
            val directVideo = ExtractedVideo(
                sourceUrl = resolvedUrl,
                platform = platform,
                title = "ملف وسائط مباشر",
                author = "رابط مباشر",
                formats = listOf(
                    MediaFormatOption(
                        id = "direct_$ext",
                        label = "النسخة الأصلية (${ext.uppercase()})",
                        qualityBadge = ext.uppercase(),
                        extension = ext,
                        mediaType = mType,
                        isAudioOnly = mType == MediaType.AUDIO,
                        downloadUrl = resolvedUrl
                    )
                )
            )
            return@withContext ExtractionResult.Success(populateMissingSizes(directVideo))
        }

        // 1. Native platform-specific extractors
        val nativeResult: Result<ExtractedVideo>? = when (platform) {
            SocialPlatform.TIKTOK -> shortLinksExtractor.extractTikTok(resolvedUrl)
            SocialPlatform.X_TWITTER -> shortLinksExtractor.extractXTwitter(resolvedUrl)
            SocialPlatform.REDDIT -> shortLinksExtractor.extractReddit(resolvedUrl)
            SocialPlatform.YOUTUBE -> youTubeExtractor.extract(resolvedUrl)
            SocialPlatform.INSTAGRAM -> metaExtractor.extractInstagram(resolvedUrl)
            SocialPlatform.FACEBOOK -> metaExtractor.extractFacebook(resolvedUrl)
            SocialPlatform.THREADS -> metaExtractor.extractThreads(resolvedUrl)
            SocialPlatform.PINTEREST -> shortLinksExtractor.extractPinterest(resolvedUrl)
            SocialPlatform.SNAPCHAT -> shortLinksExtractor.extractSnapchat(resolvedUrl)
            SocialPlatform.DIRECT -> null
        }

        if (nativeResult != null && nativeResult.isSuccess) {
            return@withContext ExtractionResult.Success(populateMissingSizes(nativeResult.getOrThrow()))
        }

        // 2. Optional custom Cobalt endpoint
        val customEndpoint = cobaltBaseUrl.trim()
        val hasCustomCobalt = customEndpoint.isNotBlank() &&
            !customEndpoint.contains("api.cobalt.tools", ignoreCase = true)

        if (hasCustomCobalt) {
            val cobaltResult = cobaltAndHtmlExtractor.extractViaCobalt(resolvedUrl, platform, customEndpoint)
            if (cobaltResult.isSuccess) {
                return@withContext ExtractionResult.Success(populateMissingSizes(cobaltResult.getOrThrow()))
            }
        }

        // 3. OpenGraph / HTML5 video tag fallback for general pages
        if (platform == SocialPlatform.DIRECT || platform == SocialPlatform.FACEBOOK || platform == SocialPlatform.THREADS) {
            val ogResult = cobaltAndHtmlExtractor.extractViaOpenGraph(resolvedUrl, platform)
            if (ogResult.isSuccess) {
                return@withContext ExtractionResult.Success(populateMissingSizes(ogResult.getOrThrow()))
            }
        }

        val errorMsg = nativeResult?.exceptionOrNull()?.message
            ?: if (platform == SocialPlatform.DIRECT) {
                "الرابط غير مدعوم أو لا يحتوي على فيديو/صورة مباشرة."
            } else {
                "تعذر استخراج الوسائط من هذا الرابط. تأكد أن المنشور عام وليس خاصاً."
            }

        val suggestion = when {
            errorMsg.contains("خاص") || errorMsg.contains("Private") ->
                "المنشورات الخاصة تتطلب صلاحية وصول ولا يمكن تحميلها خارجياً."
            errorMsg.contains("الاتصال") || errorMsg.contains("الشبكة") ->
                "تحقق من اتصال الإنترنت ثم اضغط على «إعادة»."
            platform == SocialPlatform.DIRECT ->
                "جرّب نسخ رابط من تيك توك أو إنستغرام أو يوتيوب أو X أو رابط مباشر ينتهي بـ .mp4."
            else ->
                "تأكد من نسخ الرابط مباشرة من خيار المشاركة في المنصة وحاول مجدداً."
        }

        ExtractionResult.Error(errorMsg, suggestion)
    }

    suspend fun extractBatch(
        urls: List<String>,
        cobaltBaseUrl: String = DEFAULT_COBALT_ENDPOINT
    ): List<BatchExtractionItem> = coroutineScope {
        urls.distinct().take(10).map { rawUrl ->
            async {
                val platform = SocialPlatform.detectFromUrl(rawUrl)
                when (val result = extractVideo(rawUrl, cobaltBaseUrl)) {
                    is ExtractionResult.Success -> BatchExtractionItem(
                        rawUrl = rawUrl,
                        platform = result.video.platform,
                        extracted = result.video
                    )
                    is ExtractionResult.Error -> BatchExtractionItem(
                        rawUrl = rawUrl,
                        platform = platform,
                        errorMessage = result.message
                    )
                }
            }
        }.awaitAll()
    }

    private suspend fun populateMissingSizes(video: ExtractedVideo): ExtractedVideo = coroutineScope {
        // Probe each distinct paired audio URL at most once in parallel
        val missingAudioUrls = video.formats
            .filter { it.requiresAudioMerge && !it.audioDownloadUrl.isNullOrBlank() && (it.audioSizeBytes ?: 0L) <= 0L }
            .mapNotNull { it.audioDownloadUrl }
            .distinct()

        val probedAudioSizes = missingAudioUrls.map { aUrl ->
            async { aUrl to probeContentLength(aUrl) }
        }.awaitAll().toMap()

        val updated = video.formats.map { fmt ->
            async {
                val resolvedAudioSize = fmt.audioSizeBytes?.takeIf { it > 0L }
                    ?: fmt.audioDownloadUrl?.let { probedAudioSizes[it] }
                val videoSize = if (fmt.estimatedSizeBytes != null && fmt.estimatedSizeBytes > 0L) {
                    if (fmt.requiresAudioMerge && fmt.audioSizeBytes != null && fmt.audioSizeBytes > 0L) {
                        fmt.estimatedSizeBytes // Already combined
                    } else {
                        fmt.estimatedSizeBytes
                    }
                } else {
                    probeContentLength(fmt.downloadUrl)
                }

                if (fmt.requiresAudioMerge) {
                    val alreadyCombined = fmt.estimatedSizeBytes != null && fmt.estimatedSizeBytes > 0L &&
                        (fmt.audioSizeBytes ?: 0L) > 0L
                    if (alreadyCombined) {
                        fmt
                    } else if (videoSize != null && videoSize > 0L && resolvedAudioSize != null && resolvedAudioSize > 0L) {
                        fmt.copy(
                            estimatedSizeBytes = videoSize + resolvedAudioSize,
                            isSizeEstimated = fmt.isSizeEstimated,
                            audioSizeBytes = resolvedAudioSize
                        )
                    } else {
                        fmt.copy(
                            estimatedSizeBytes = videoSize,
                            isSizeEstimated = videoSize != null && fmt.isSizeEstimated || (videoSize != null && resolvedAudioSize == null),
                            audioSizeBytes = resolvedAudioSize
                        )
                    }
                } else {
                    val sizeChanged = fmt.estimatedSizeBytes == null && videoSize != null
                    fmt.copy(
                        estimatedSizeBytes = videoSize,
                        isSizeEstimated = if (sizeChanged) false else fmt.isSizeEstimated
                    )
                }
            }
        }.awaitAll()
        video.copy(formats = updated)
    }

    private fun probeContentLength(url: String): Long? {
        return try {
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            client.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull()
                    if (len != null && len > 0L) return len
                }
            }
            val rangeReq = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-0")
                .header("User-Agent", DESKTOP_USER_AGENT)
                .build()
            client.newCall(rangeReq).execute().use { resp ->
                val contentRange = resp.header("Content-Range")
                val total = contentRange?.substringAfterLast("/")?.toLongOrNull()
                if (total != null && total > 0L) return total
                resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 1L }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveRedirects(url: String): String {
        val headResult = tryResolveWithMethod(url, useHead = true)
        if (headResult != null) return headResult
        return tryResolveWithMethod(url, useHead = false) ?: url
    }

    private fun tryResolveWithMethod(url: String, useHead: Boolean): String? {
        return try {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_USER_AGENT)
            if (useHead) builder.head() else builder.get()
            client.newCall(builder.build()).execute().use { response ->
                if (response.isSuccessful || response.isRedirect) {
                    response.request.url.toString()
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun extractAllUrls(input: String): List<String> {
        val matcher = Patterns.WEB_URL.matcher(input)
        val urls = mutableListOf<String>()
        while (matcher.find()) {
            val found = matcher.group()
            val normalized = if (found.startsWith("http://", ignoreCase = true) ||
                found.startsWith("https://", ignoreCase = true)
            ) {
                found
            } else {
                "https://$found"
            }
            urls.add(normalized)
        }
        return urls.distinct()
    }

    private fun extractFirstUrl(input: String): String? = extractAllUrls(input).firstOrNull()

    private fun isDirectMediaUrl(url: String): Boolean {
        val path = url.substringBefore("?").lowercase()
        return path.endsWith(".mp4") ||
            path.endsWith(".webm") ||
            path.endsWith(".mov") ||
            path.endsWith(".mp3") ||
            path.endsWith(".m4a") ||
            path.endsWith(".jpg") ||
            path.endsWith(".jpeg") ||
            path.endsWith(".png") ||
            path.endsWith(".webp")
    }

    private fun guessExtension(url: String): String {
        val path = url.substringBefore("?").lowercase()
        return when {
            path.endsWith(".mp3") -> "mp3"
            path.endsWith(".m4a") -> "m4a"
            path.endsWith(".webm") -> "webm"
            path.endsWith(".mov") -> "mov"
            path.endsWith(".jpg") || path.endsWith(".jpeg") -> "jpg"
            path.endsWith(".png") -> "png"
            path.endsWith(".webp") -> "webp"
            else -> "mp4"
        }
    }

    companion object {
        const val DEFAULT_COBALT_ENDPOINT = ""
        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        fun defaultOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }
    }
}
