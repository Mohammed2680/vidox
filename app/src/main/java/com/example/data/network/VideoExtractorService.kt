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
import com.example.domain.model.YouTubeUrlPolicy
import com.example.protection.ProtectionScanStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Collections
import java.util.LinkedHashMap
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class VideoExtractorService(
    private val client: OkHttpClient = defaultOkHttpClient(),
    private val probeClient: OkHttpClient = defaultProbeClient(client)
) {
    private val youTubeExtractor = YouTubeExtractor(client)
    private val metaExtractor = MetaPlatformsExtractor(client)
    private val shortLinksExtractor = SocialShortLinksExtractor(client)
    private val cobaltAndHtmlExtractor = CobaltAndHtmlExtractor(client)
    private val redirectClient: OkHttpClient = client.newBuilder()
        .connectTimeout(REDIRECT_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(REDIRECT_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .writeTimeout(REDIRECT_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .callTimeout(REDIRECT_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightExtractions = ConcurrentHashMap<String, Deferred<ExtractionResult>>()
    private val extractionCache: MutableMap<String, CachedExtraction> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedExtraction>(MAX_CACHE_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedExtraction>?): Boolean {
                return size > MAX_CACHE_ENTRIES
            }
        }
    )

    private data class CachedExtraction(
        val video: ExtractedVideo,
        val storedAtMs: Long
    )

    sealed class ExtractionResult {
        data class Success(val video: ExtractedVideo) : ExtractionResult()
        data class Error(val message: String, val suggestion: String? = null) : ExtractionResult()
    }

    suspend fun extractVideo(
        rawInput: String,
        cobaltBaseUrl: String = DEFAULT_COBALT_ENDPOINT,
        resolvedUrlHint: String? = null,
        forceRefresh: Boolean = false,
        onStageUpdate: (ProtectionScanStage) -> Unit = {},
        onProgress: (Float) -> Unit = {}
    ): ExtractionResult = withContext(Dispatchers.IO) {
        if (YouTubeUrlPolicy.containsYouTubeUrl(rawInput) ||
            (!resolvedUrlHint.isNullOrBlank() && YouTubeUrlPolicy.containsYouTubeUrl(resolvedUrlHint))
        ) {
            return@withContext ExtractionResult.Error(
                message = YouTubeUrlPolicy.UNSUPPORTED_MESSAGE_AR,
                suggestion = null
            )
        }

        val cleanUrl = extractFirstUrl(rawInput)
            ?: return@withContext ExtractionResult.Error(
                message = "الرابط المدخل غير صالح أو غير مكتمل.",
                suggestion = "تأكد من نسخ الرابط كاملاً يبدأ بـ https:// من زر المشاركة في التطبيق."
            )

        val effectiveHint = resolvedUrlHint?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        val cacheKey = buildCacheKey(effectiveHint ?: cleanUrl, cobaltBaseUrl)
        val rawCacheKey = buildCacheKey(cleanUrl, cobaltBaseUrl)
        onProgress(0.12f)

        if (forceRefresh) {
            // Fresh sockets ensure toggling VPN on/off or switching servers does not reuse stale tunnels
            client.connectionPool.evictAll()
            redirectClient.connectionPool.evictAll()
        } else {
            getCached(cacheKey)?.let { cached ->
                onProgress(0.78f)
                return@withContext ExtractionResult.Success(cached)
            }
            if (rawCacheKey != cacheKey) {
                getCached(rawCacheKey)?.let { cached ->
                    onProgress(0.78f)
                    return@withContext ExtractionResult.Success(cached)
                }
            }
        }

        // Reuse an active in-flight extraction for the exact same canonical link unless forcing refresh
        if (!forceRefresh) {
            inFlightExtractions[cacheKey]?.takeIf { it.isActive }?.let { existing ->
                val result = existing.await()
                if (result is ExtractionResult.Success) {
                    onProgress(0.78f)
                }
                return@withContext result
            }
        }

        val deferred = sharedScope.async(start = CoroutineStart.LAZY) {
            performExtraction(
                cleanUrl = cleanUrl,
                resolvedUrlHint = effectiveHint,
                cobaltBaseUrl = cobaltBaseUrl,
                onStageUpdate = onStageUpdate,
                onProgress = onProgress
            )
        }

        if (!forceRefresh) {
            val raced = inFlightExtractions.putIfAbsent(cacheKey, deferred)
            if (raced != null && raced.isActive) {
                deferred.cancel()
                val result = raced.await()
                if (result is ExtractionResult.Success) {
                    onProgress(0.78f)
                }
                return@withContext result
            }
        }

        deferred.invokeOnCompletion {
            inFlightExtractions.remove(cacheKey, deferred)
        }
        deferred.start()

        try {
            val result = deferred.await()
            if (result is ExtractionResult.Success) {
                putCached(rawCacheKey, result.video)
                putCached(cacheKey, result.video)
                putCached(buildCacheKey(result.video.sourceUrl, cobaltBaseUrl), result.video)
            }
            result
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        }
    }

    private suspend fun performExtraction(
        cleanUrl: String,
        resolvedUrlHint: String?,
        cobaltBaseUrl: String,
        onStageUpdate: (ProtectionScanStage) -> Unit,
        onProgress: (Float) -> Unit
    ): ExtractionResult {
        val resolvedUrl = when {
            !resolvedUrlHint.isNullOrBlank() && resolvedUrlHint != cleanUrl -> resolvedUrlHint
            !resolvedUrlHint.isNullOrBlank() && !needsRedirectResolution(resolvedUrlHint) -> resolvedUrlHint
            needsRedirectResolution(cleanUrl) -> {
                onStageUpdate(ProtectionScanStage.RESOLVING_SHORT_LINK)
                onProgress(0.22f)
                resolveRedirectsFast(cleanUrl)
            }
            else -> cleanUrl
        }

        val platform = SocialPlatform.detectFromUrl(resolvedUrl)
        if (platform == SocialPlatform.YOUTUBE || YouTubeUrlPolicy.containsYouTubeUrl(resolvedUrl)) {
            return ExtractionResult.Error(
                message = YouTubeUrlPolicy.UNSUPPORTED_MESSAGE_AR,
                suggestion = null
            )
        }
        onStageUpdate(ProtectionScanStage.EXTRACTING_MEDIA)
        onProgress(0.40f)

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
            onProgress(0.78f)
            return ExtractionResult.Success(directVideo)
        }

        // 1. Native platform-specific extractors (return immediately once streams are parsed)
        val nativeResult: Result<ExtractedVideo>? = when (platform) {
            SocialPlatform.TIKTOK -> shortLinksExtractor.extractTikTok(resolvedUrl)
            SocialPlatform.X_TWITTER -> shortLinksExtractor.extractXTwitter(resolvedUrl)
            SocialPlatform.REDDIT -> shortLinksExtractor.extractReddit(resolvedUrl)
            SocialPlatform.YOUTUBE -> null
            SocialPlatform.INSTAGRAM -> metaExtractor.extractInstagram(resolvedUrl)
            SocialPlatform.FACEBOOK -> metaExtractor.extractFacebook(resolvedUrl)
            SocialPlatform.THREADS -> metaExtractor.extractThreads(resolvedUrl)
            SocialPlatform.PINTEREST -> shortLinksExtractor.extractPinterest(resolvedUrl)
            SocialPlatform.SNAPCHAT -> shortLinksExtractor.extractSnapchat(resolvedUrl)
            SocialPlatform.DIRECT -> null
        }

        if (nativeResult != null && nativeResult.isSuccess) {
            onProgress(0.78f)
            return ExtractionResult.Success(nativeResult.getOrThrow())
        }

        // 2. Optional custom Cobalt endpoint
        val customEndpoint = cobaltBaseUrl.trim()
        val hasCustomCobalt = customEndpoint.isNotBlank() &&
            !customEndpoint.contains("api.cobalt.tools", ignoreCase = true)

        if (hasCustomCobalt) {
            onProgress(0.60f)
            val cobaltResult = cobaltAndHtmlExtractor.extractViaCobalt(resolvedUrl, platform, customEndpoint)
            if (cobaltResult.isSuccess) {
                onProgress(0.78f)
                return ExtractionResult.Success(cobaltResult.getOrThrow())
            }
        }

        // 3. OpenGraph / HTML5 video tag fallback for general pages
        if (platform == SocialPlatform.DIRECT || platform == SocialPlatform.FACEBOOK || platform == SocialPlatform.THREADS) {
            onProgress(0.68f)
            val ogResult = cobaltAndHtmlExtractor.extractViaOpenGraph(resolvedUrl, platform)
            if (ogResult.isSuccess) {
                onProgress(0.78f)
                return ExtractionResult.Success(ogResult.getOrThrow())
            }
        }

        val errorMsg = nativeResult?.exceptionOrNull()?.message
            ?: if (platform == SocialPlatform.DIRECT) {
                "الرابط غير مدعوم أو لا يحتوي على فيديو/صورة مباشرة."
            } else {
                "تعذر استخراج الوسائط من هذا الرابط. تأكد أن المنشور عام وليس خاصاً."
            }

        val isRateLimited429 = errorMsg.contains("(429)") ||
            errorMsg.contains(" 429") ||
            errorMsg.contains("قيوداً مؤقتة")
        val isForbidden403 = errorMsg.contains("(403)") ||
            errorMsg.contains(" 403") ||
            errorMsg.contains("403 Forbidden", ignoreCase = true)

        val suggestion = when {
            isForbidden403 ->
                "الخادم رفض الطلب (403)، وغالباً يحدث ذلك بسبب تشغيل VPN أو جدار حماية مؤقت. جرّب إيقاف الـ VPN أو تغيير السيرفر ثم اضغط على «إعادة»."
            isRateLimited429 ->
                "الخادم يفرض قيوداً مؤقتة على عدد الطلبات (429)، وقد يكون بسبب عنوان VPN مشترك. انتظر قليلاً أو غيّر سيرفر الـ VPN ثم اضغط على «إعادة»."
            errorMsg.contains("خاص") || errorMsg.contains("Private") ->
                "المنشورات الخاصة تتطلب صلاحية وصول ولا يمكن تحميلها خارجياً."
            errorMsg.contains("الاتصال") || errorMsg.contains("الشبكة") ->
                "تحقق من اتصال الإنترنت ثم اضغط على «إعادة»."
            platform == SocialPlatform.DIRECT ->
                "جرّب نسخ رابط من تيك توك أو إنستغرام أو فيسبوك أو X أو رابط مباشر ينتهي بـ .mp4."
            else ->
                "تأكد من نسخ الرابط مباشرة من خيار المشاركة في المنصة وحاول مجدداً."
        }

        return ExtractionResult.Error(errorMsg, suggestion)
    }

    /**
     * Asynchronously fills missing format/audio byte sizes using fast HEAD/Range probes.
     * Call this AFTER displaying extraction results so the UI never waits on slow CDNs.
     */
    suspend fun enrichMissingSizes(video: ExtractedVideo): ExtractedVideo = withContext(Dispatchers.IO) {
        val needsProbe = video.formats.any { fmt ->
            (fmt.estimatedSizeBytes == null || fmt.estimatedSizeBytes <= 0L) ||
                (fmt.requiresAudioMerge && !fmt.audioDownloadUrl.isNullOrBlank() && (fmt.audioSizeBytes ?: 0L) <= 0L)
        }
        if (!needsProbe) return@withContext video

        val enriched = populateMissingSizes(video)
        if (enriched != video) {
            putCached(buildCacheKey(video.sourceUrl, DEFAULT_COBALT_ENDPOINT), enriched)
        }
        enriched
    }

    fun clearCache() {
        extractionCache.clear()
    }

    suspend fun refreshYouTubeStream(
        sourceUrl: String,
        excludedClients: Set<String> = emptySet()
    ): ExtractionResult = ExtractionResult.Error(
        message = YouTubeUrlPolicy.UNSUPPORTED_MESSAGE_AR,
        suggestion = null
    )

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
                    fmt.estimatedSizeBytes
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

    private suspend fun validateOrSwitchYouTubeStream(
        resolvedUrl: String,
        initialVideo: ExtractedVideo
    ): ExtractionResult {
        val primaryUrl = initialVideo.formats.firstOrNull { !it.isAudioOnly }?.downloadUrl
            ?: initialVideo.formats.firstOrNull()?.downloadUrl
            ?: return ExtractionResult.Success(initialVideo)

        var currentVideo = initialVideo
        var currentUrl = primaryUrl
        val excluded = mutableSetOf<String>()

        repeat(3) {
            if (!isExplicitlyForbiddenStream(currentUrl)) {
                return ExtractionResult.Success(currentVideo)
            }
            val failedClient = YouTubeExtractor.extractClientParamFromStreamUrl(currentUrl)
            if (failedClient == null || !excluded.add(failedClient)) {
                return ExtractionResult.Error(
                    message = "رفض خادم يوتيوب تشغيل أو تحميل هذا البث مباشرة (403).",
                    suggestion = "يفرض يوتيوب قيوداً من الخادم على الروابط المباشرة غير الموثّقة (وقد يتفاقم الأمر مع VPN). جرّب إيقاف/تغيير VPN أو مشاهدة الفيديو وحفظه عبر تطبيق يوتيوب الرسمي."
                )
            }
            val retryResult = youTubeExtractor.extract(resolvedUrl, excludedClients = excluded)
            if (retryResult.isFailure) {
                return ExtractionResult.Error(
                    message = "رفض خادم يوتيوب تشغيل أو تحميل هذا البث مباشرة (403).",
                    suggestion = "يفرض يوتيوب قيوداً من الخادم على الروابط المباشرة غير الموثّقة (وقد يتفاقم الأمر مع VPN). جرّب إيقاف/تغيير VPN أو مشاهدة الفيديو وحفظه عبر تطبيق يوتيوب الرسمي."
                )
            }
            currentVideo = retryResult.getOrThrow()
            currentUrl = currentVideo.formats.firstOrNull { !it.isAudioOnly }?.downloadUrl
                ?: currentVideo.formats.firstOrNull()?.downloadUrl
                ?: return ExtractionResult.Success(currentVideo)
        }

        return ExtractionResult.Error(
            message = "رفض خادم يوتيوب تشغيل أو تحميل هذا البث مباشرة (403).",
            suggestion = "يفرض يوتيوب قيوداً من الخادم على الروابط المباشرة غير الموثّقة (وقد يتفاقم الأمر مع VPN). جرّب إيقاف/تغيير VPN أو مشاهدة الفيديو وحفظه عبر تطبيق يوتيوب الرسمي."
        )
    }

    internal fun isExplicitlyForbiddenStream(streamUrl: String): Boolean {
        if (!YouTubeExtractor.isYouTubeStreamUrl(streamUrl)) return false
        return try {
            val reqBuilder = Request.Builder()
                .url(streamUrl)
                .get()
                .header("Range", "bytes=0-0")
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
            YouTubeExtractor.downloadHeadersForUrl(streamUrl).forEach { (k, v) ->
                reqBuilder.header(k, v)
            }
            probeClient.newCall(reqBuilder.build()).execute().use { resp ->
                resp.code == 403
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun probeContentLength(url: String): Long? {
        val isYt = YouTubeExtractor.isYouTubeStreamUrl(url)
        val headers = if (isYt) {
            YouTubeExtractor.downloadHeadersForUrl(url)
        } else {
            mapOf("User-Agent" to DESKTOP_USER_AGENT)
        }
        return try {
            val headBuilder = Request.Builder().url(url).head()
            headers.forEach { (k, v) -> headBuilder.header(k, v) }
            if (isYt) headBuilder.header("Accept-Encoding", "identity")
            probeClient.newCall(headBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull()
                    if (len != null && len > 0L) return len
                }
            }
            val rangeBuilder = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-0")
            headers.forEach { (k, v) -> rangeBuilder.header(k, v) }
            if (isYt) rangeBuilder.header("Accept-Encoding", "identity")
            probeClient.newCall(rangeBuilder.build()).execute().use { resp ->
                val contentRange = resp.header("Content-Range")
                val total = contentRange?.substringAfterLast("/")?.toLongOrNull()
                if (total != null && total > 0L) return total
                resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 1L }
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves HTTP redirects for shortened links using manual hop traversal without ever
     * downloading the destination HTML body.
     */
    private fun resolveRedirectsFast(url: String): String {
        var current = url
        repeat(MAX_REDIRECT_HOPS) {
            val next = resolveSingleHop(current, useHead = true)
                ?: resolveSingleHop(current, useHead = false)
                ?: return current
            if (next == current) return current
            current = next
            if (!needsRedirectResolution(current)) return current
        }
        return current
    }

    private fun resolveSingleHop(url: String, useHead: Boolean): String? {
        return try {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_USER_AGENT)
            if (useHead) builder.head() else builder.get()
            redirectClient.newCall(builder.build()).execute().use { response ->
                val location = response.header("Location")?.trim()
                if (response.isRedirect && !location.isNullOrBlank()) {
                    return response.request.url.resolve(location)?.toString() ?: location
                }
                if (useHead && response.code in listOf(400, 403, 405, 501)) {
                    return null
                }
                // Reached final response without redirect
                url
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun needsRedirectResolution(url: String): Boolean {
        val host = extractNormalizedHost(url) ?: return false
        if (host in KNOWN_SHORTENER_HOSTS) return true
        // fb.com/share/... or facebook.com/share/... redirects to the actual video/reel URL
        val path = runCatching { URI(url).path?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        if ((host == "facebook.com" || host == "www.facebook.com" || host == "m.facebook.com" || host == "fb.com") &&
            (path.startsWith("/share/") || path.startsWith("/watch/?"))
        ) {
            return true
        }
        if ((host == "tiktok.com" || host == "www.tiktok.com") && path.startsWith("/t/")) {
            return true
        }
        return false
    }

    private fun getCached(key: String): ExtractedVideo? {
        val entry = extractionCache[key] ?: return null
        if (System.currentTimeMillis() - entry.storedAtMs > CACHE_TTL_MS) {
            extractionCache.remove(key)
            return null
        }
        return entry.video
    }

    private fun putCached(key: String, video: ExtractedVideo) {
        extractionCache[key] = CachedExtraction(video, System.currentTimeMillis())
    }

    internal fun buildCacheKey(rawUrl: String, cobaltBaseUrl: String): String {
        val trimmed = rawUrl.trim()
        val normalizedUrl = try {
            val uri = URI(trimmed)
            val scheme = (uri.scheme ?: "https").lowercase(Locale.ROOT)
            val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return "$trimmed|${cobaltBaseUrl.trim()}"
            val path = uri.rawPath.orEmpty().trimEnd('/')
            val query = uri.rawQuery
                ?.split("&")
                ?.filter { pair ->
                    val name = pair.substringBefore("=").lowercase(Locale.ROOT)
                    name.isNotBlank() && name !in TRACKING_QUERY_PARAMS && !name.startsWith("utm_")
                }
                ?.sorted()
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            buildString {
                append(scheme).append("://").append(host).append(path)
                if (query != null) append("?").append(query)
            }
        } catch (_: Exception) {
            trimmed.substringBefore("#")
        }
        return "$normalizedUrl|${cobaltBaseUrl.trim()}"
    }

    private fun extractNormalizedHost(url: String): String? {
        return try {
            URI(url.trim()).host?.lowercase(Locale.ROOT)?.removePrefix("www.")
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
        private const val CACHE_TTL_MS = 5L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 64
        private const val MAX_REDIRECT_HOPS = 5
        private const val REDIRECT_CONNECT_TIMEOUT_SEC = 4L
        private const val REDIRECT_READ_TIMEOUT_SEC = 5L
        private const val REDIRECT_CALL_TIMEOUT_SEC = 7L

        private const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        private val KNOWN_SHORTENER_HOSTS = setOf(
            "vm.tiktok.com", "vt.tiktok.com",
            "instagr.am",
            "fb.watch", "fb.com",
            "redd.it",
            "pin.it",
            "t.snapchat.com",
            "t.co",
            "bit.ly", "tinyurl.com", "rb.gy", "is.gd", "ow.ly", "shorturl.at",
            "cutt.ly", "buff.ly", "goo.gl", "t.ly", "rebrand.ly", "lnkd.in",
            "s.id", "x.gd", "v.gd", "tiny.cc", "bl.ink", "short.io", "adf.ly"
        )

        private val TRACKING_QUERY_PARAMS = setOf(
            "fbclid", "igshid", "igsh", "si", "ref", "ref_src", "ref_url",
            "feature", "share_id", "is_from_webapp", "sender_device", "_r",
            "_t", "checksum", "sec_uid", "u_code"
        )

        fun defaultOkHttpClient(): OkHttpClient {
            val dispatcher = Dispatcher().apply {
                maxRequests = 24
                maxRequestsPerHost = 12
            }
            return OkHttpClient.Builder()
                .connectionPool(ConnectionPool(12, 3, TimeUnit.MINUTES))
                .dispatcher(dispatcher)
                .connectTimeout(7, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .callTimeout(15, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        fun defaultProbeClient(baseClient: OkHttpClient): OkHttpClient {
            return baseClient.newBuilder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .writeTimeout(4, TimeUnit.SECONDS)
                .callTimeout(5, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build()
        }
    }
}
