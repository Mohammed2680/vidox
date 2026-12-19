package com.example.data.network.extractors

import com.example.domain.model.CarouselMediaItem
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.QualityUtils
import com.example.domain.model.SocialPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SocialShortLinksExtractor(private val client: OkHttpClient) {

    fun extractTikTok(url: String): Result<ExtractedVideo> {
        return try {
            val encoded = URLEncoder.encode(url, "UTF-8")
            val apiUrl = "https://www.tikwm.com/api/?url=$encoded&hd=1"
            val request = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "application/json")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("فشل الاتصال بخادم تيك توك (${response.code})."))
                }
                val body = response.body?.string().orEmpty()
                val root = JSONObject(body)
                if (root.optInt("code", -1) != 0) {
                    val msg = root.optString("msg", "تعذر قراءة فيديو تيك توك")
                    return Result.failure(IllegalStateException("تيك توك: $msg"))
                }
                val data = root.optJSONObject("data")
                    ?: return Result.failure(IllegalStateException("لم يتم العثور على بيانات الفيديو."))

                val title = data.optString("title").ifBlank { "فيديو تيك توك بدون علامة مائية" }
                val authorObj = data.optJSONObject("author")
                val author = authorObj?.optString("nickname")?.takeIf { it.isNotBlank() }
                    ?: authorObj?.optString("unique_id")?.let { "@$it" }
                    ?: "مستخدم تيك توك"
                val cover = data.optString("cover").takeIf { it.startsWith("http") }
                val duration = data.optInt("duration", 0).takeIf { it > 0 }

                val formats = mutableListOf<MediaFormatOption>()
                val hdPlay = data.optString("hdplay").takeIf { it.startsWith("http") }
                val sdPlay = data.optString("play").takeIf { it.startsWith("http") }
                val music = data.optString("music").takeIf { it.startsWith("http") }
                val hdSize = data.optLong("hd_size", 0L).takeIf { it > 0 }
                val sdSize = data.optLong("size", 0L).takeIf { it > 0 }

                if (hdPlay != null) {
                    val dims = QualityUtils.parseDimensionsFromUrl(hdPlay)
                    val w = data.optInt("hd_width", 0).takeIf { it > 0 } ?: dims?.first?.takeIf { it > 0 }
                    val h = data.optInt("hd_height", 0).takeIf { it > 0 } ?: dims?.second?.takeIf { it > 0 }
                    val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "HD"
                    formats.add(
                        MediaFormatOption(
                            id = "tiktok_hd",
                            label = "HD ($badge)",
                            qualityBadge = badge,
                            extension = "mp4",
                            isAudioOnly = false,
                            downloadUrl = hdPlay,
                            estimatedSizeBytes = hdSize,
                            isSizeEstimated = false,
                            resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                            width = w,
                            height = h
                        )
                    )
                }
                if (sdPlay != null && sdPlay != hdPlay) {
                    val dims = QualityUtils.parseDimensionsFromUrl(sdPlay)
                    val w = data.optInt("width", 0).takeIf { it > 0 } ?: dims?.first?.takeIf { it > 0 }
                    val h = data.optInt("height", 0).takeIf { it > 0 } ?: dims?.second?.takeIf { it > 0 }
                    val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "SD"
                    formats.add(
                        MediaFormatOption(
                            id = "tiktok_sd",
                            label = "SD ($badge)",
                            qualityBadge = badge,
                            extension = "mp4",
                            isAudioOnly = false,
                            downloadUrl = sdPlay,
                            estimatedSizeBytes = sdSize,
                            isSizeEstimated = false,
                            resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                            width = w,
                            height = h
                        )
                    )
                }
                if (music != null) {
                    formats.add(
                        MediaFormatOption(
                            id = "tiktok_mp3",
                            label = "MP3",
                            qualityBadge = "MP3",
                            extension = "mp3",
                            isAudioOnly = true,
                            downloadUrl = music
                        )
                    )
                }

                val carouselList = mutableListOf<CarouselMediaItem>()
                val images = data.optJSONArray("images")
                if (images != null && images.length() > 0) {
                    for (idx in 0 until images.length()) {
                        val imgUrl = images.optString(idx).takeIf { it.startsWith("http") } ?: continue
                        carouselList.add(
                            CarouselMediaItem(
                                id = "tt_img_$idx",
                                index = idx,
                                mediaType = MediaType.IMAGE,
                                downloadUrl = imgUrl,
                                thumbnailUrl = imgUrl,
                                qualityBadge = "HD IMG",
                                extension = "jpg"
                            )
                        )
                    }
                }

                if (formats.isEmpty() && carouselList.isEmpty()) {
                    return Result.failure(IllegalStateException("لم يتم العثور على رابط فيديو أو صور لهذا المقطع."))
                }

                if (formats.none { !it.isAudioOnly } && carouselList.isNotEmpty()) {
                    formats.add(
                        0,
                        MediaFormatOption(
                            id = "tiktok_img_cover",
                            label = "HD JPG",
                            qualityBadge = "HD JPG",
                            extension = "jpg",
                            mediaType = MediaType.IMAGE,
                            isAudioOnly = false,
                            downloadUrl = carouselList.first().downloadUrl
                        )
                    )
                }

                Result.success(
                    ExtractedVideo(
                        sourceUrl = url,
                        platform = SocialPlatform.TIKTOK,
                        title = title,
                        author = author,
                        durationSeconds = duration,
                        thumbnailUrl = cover ?: carouselList.firstOrNull()?.thumbnailUrl,
                        formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                        carouselItems = carouselList,
                        extractorNote = "تمت إزالة العلامة المائية بنجاح"
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("حدث خطأ أثناء معالجة رابط تيك توك: ${e.localizedMessage ?: "خطأ غير معروف"}")
            )
        }
    }

    suspend fun extractXTwitter(url: String): Result<ExtractedVideo> {
        val statusRegex = Regex("""(?:twitter\.com|x\.com)/([^/]+)/status/(\d+)""", RegexOption.IGNORE_CASE)
        val match = statusRegex.find(url)
            ?: return Result.failure(IllegalArgumentException("رابط منصة X لا يحتوي على معرّف تغريدة صالح."))

        val user = match.groupValues[1]
        val statusId = match.groupValues[2]

        // Prefer fxtwitter (exposes all MP4 bitrate/resolution variants), but launch vxtwitter
        // immediately on failure OR after a short stagger delay if fxtwitter is slow.
        val winner = coroutineScope {
            val channel = Channel<Pair<String, ExtractedVideo?>>(capacity = Channel.UNLIMITED)
            val fxFailed = CompletableDeferred<Unit>()

            val fxJob = launch {
                val res = tryFxTwitter(url, user, statusId)
                if (res == null) fxFailed.complete(Unit)
                channel.trySend("fx" to res)
            }
            val vxJob = launch {
                withTimeoutOrNull(X_FALLBACK_STAGGER_MS) { fxFailed.await() }
                val res = tryVxTwitter(url, user, statusId)
                channel.trySend("vx" to res)
            }

            var chosen: ExtractedVideo? = null
            repeat(2) {
                val (source, candidate) = channel.receive()
                if (candidate != null) {
                    chosen = candidate
                    if (source == "fx") vxJob.cancel() else fxJob.cancel()
                    channel.close()
                    return@coroutineScope chosen
                }
            }
            channel.close()
            chosen
        }

        return winner?.let { Result.success(it) }
            ?: Result.failure(IllegalStateException("تعذر العثور على فيديو في هذه التغريدة أو أنها خاصة."))
    }

    suspend fun extractReddit(url: String): Result<ExtractedVideo> {
        return try {
            val cleanBase = url.substringBefore("?").trimEnd('/')
            val jsonUrl = if (cleanBase.endsWith(".json")) cleanBase else "$cleanBase.json"
            val request = Request.Builder()
                .url(jsonUrl)
                .header("User-Agent", "android:com.vidox.android:v1.0")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("تعذر جلب منشور ريديت (${response.code})."))
                }
                val listings = JSONArray(response.body?.string().orEmpty())
                val postData = listings.optJSONObject(0)
                    ?.optJSONObject("data")
                    ?.optJSONArray("children")
                    ?.optJSONObject(0)
                    ?.optJSONObject("data")
                    ?: return Result.failure(IllegalStateException("لم يتم العثور على بيانات منشور ريديت."))

                val title = postData.optString("title").ifBlank { "فيديو ريديت" }
                val selftext = postData.optString("selftext").takeIf { it.isNotBlank() }
                val author = postData.optString("author").let { if (it.isNotBlank()) "u/$it" else "ريديت" }
                val thumb = postData.optString("thumbnail").takeIf { it.startsWith("http") }

                val redditVideo = postData.optJSONObject("secure_media")?.optJSONObject("reddit_video")
                    ?: postData.optJSONObject("media")?.optJSONObject("reddit_video")
                    ?: return Result.failure(IllegalStateException("هذا المنشور لا يحتوي على فيديو ريديت مباشر."))

                val duration = redditVideo.optInt("duration", 0).takeIf { it > 0 }
                val fallbackUrl = redditVideo.optString("fallback_url").takeIf { it.startsWith("http") }
                val dashUrl = redditVideo.optString("dash_url").takeIf { it.startsWith("http") }
                val isGif = redditVideo.optBoolean("is_gif", false)

                val formats = mutableListOf<MediaFormatOption>()

                // 1. Parse DASH manifest when available to discover ALL actual resolutions + audio streams!
                if (!dashUrl.isNullOrBlank()) {
                    val dashParsed = fetchAndParseDash(dashUrl, "reddit", duration)
                    if (dashParsed != null) {
                        formats.addAll(dashParsed.videoFormats)
                        formats.addAll(dashParsed.audioFormats)
                    }
                }

                // 2. Fallback to direct fallback_url if DASH wasn't available/parsed
                if (formats.none { !it.isAudioOnly } && !fallbackUrl.isNullOrBlank()) {
                    val width = redditVideo.optInt("width", 0).takeIf { it > 0 }
                    val height = redditVideo.optInt("height", 0).takeIf { it > 0 }
                        ?: QualityUtils.parseDimensionsFromUrl(fallbackUrl)?.second
                    val badge = QualityUtils.formatQualityBadge(height, width)
                    val resLabel = QualityUtils.formatResolutionDimensions(width, height)
                    val pairedAudio = if (!isGif) probeRedditAudioUrl(fallbackUrl) else null
                    formats.add(
                        MediaFormatOption(
                            id = "reddit_$badge",
                            label = badge,
                            qualityBadge = badge,
                            extension = "mp4",
                            isAudioOnly = false,
                            downloadUrl = fallbackUrl,
                            resolutionLabel = resLabel,
                            width = width,
                            height = height,
                            requiresAudioMerge = pairedAudio != null,
                            audioDownloadUrl = pairedAudio,
                            audioExtension = if (pairedAudio != null) "m4a" else null
                        )
                    )
                }

                if (formats.isEmpty()) {
                    return Result.failure(IllegalStateException("رابط الفيديو غير متاح."))
                }

                Result.success(
                    ExtractedVideo(
                        sourceUrl = url,
                        platform = SocialPlatform.REDDIT,
                        title = title,
                        author = author,
                        durationSeconds = duration,
                        thumbnailUrl = thumb,
                        formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                        extractorNote = "نسخة ريديت مباشرة",
                        description = selftext
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("تعذر معالجة رابط ريديت: ${e.localizedMessage ?: "خطأ غير معروف"}")
            )
        }
    }

    private fun fetchAndParseDash(
        dashUrl: String,
        prefix: String,
        durationSeconds: Int?
    ): DashManifestParser.ParsedDashStreams? {
        return try {
            val req = Request.Builder()
                .url(dashUrl)
                .header("User-Agent", DESKTOP_UA)
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val xml = resp.body?.string().orEmpty()
                val baseUrl = dashUrl.substringBefore("?").substringBeforeLast("/") + "/"
                val parsed = DashManifestParser.parse(xml, baseUrl, prefix, durationSeconds)
                if (parsed.videoFormats.isEmpty()) null else parsed
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun probeRedditAudioUrl(fallbackUrl: String): String? = coroutineScope {
        val base = fallbackUrl.substringBefore("?").substringBeforeLast("/")
        val candidates = listOf(
            "$base/DASH_AUDIO_128.mp4",
            "$base/DASH_AUDIO_64.mp4",
            "$base/DASH_audio.mp4"
        )
        // Probe all audio bitrates in parallel and return the highest-quality candidate that succeeds
        val results = candidates.map { candidate ->
            async {
                val ok = try {
                    val head = Request.Builder()
                        .url(candidate)
                        .head()
                        .header("User-Agent", DESKTOP_UA)
                        .build()
                    executeCancellable(head).use { resp -> resp.isSuccessful }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    false
                }
                if (ok) candidate else null
            }
        }.awaitAll()
        results.firstOrNull { it != null }
    }

    fun extractPinterest(url: String): Result<ExtractedVideo> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("تعذر فتح منشور بنترست (${response.code})."))
                }
                val html = response.body?.string().orEmpty()
                val mp4Matches = Regex("""https://v\d*\.pinimg\.com/videos/[^"'\s\\]+\.mp4""")
                    .findAll(html)
                    .map { it.value.replace("\\/", "/") }
                    .distinct()
                    .toList()

                if (mp4Matches.isEmpty()) {
                    return Result.failure(IllegalStateException("هذا المنشور في بنترست لا يحتوي على فيديو MP4."))
                }

                val formats = mp4Matches.mapIndexed { idx, mp4Url ->
                    val dims = QualityUtils.parseDimensionsFromUrl(mp4Url)
                    val w = dims?.first?.takeIf { it > 0 }
                    val h = dims?.second?.takeIf { it > 0 }
                    val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "MP4"
                    MediaFormatOption(
                        id = "pin_${idx}_${h ?: "orig"}",
                        label = badge,
                        qualityBadge = badge,
                        extension = "mp4",
                        isAudioOnly = false,
                        downloadUrl = mp4Url,
                        resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                        width = w,
                        height = h
                    )
                }

                val title = extractMeta(html, "og:title") ?: "فيديو بنترست"
                val desc = extractMeta(html, "og:description")
                val thumb = extractMeta(html, "og:image")

                Result.success(
                    ExtractedVideo(
                        sourceUrl = url,
                        platform = SocialPlatform.PINTEREST,
                        title = title.take(120),
                        author = "بنترست",
                        thumbnailUrl = thumb,
                        formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                        extractorNote = "استخراج مباشر من بنترست",
                        description = desc
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("تعذر معالجة رابط بنترست: ${e.localizedMessage ?: "خطأ غير معروف"}")
            )
        }
    }

    fun extractSnapchat(url: String): Result<ExtractedVideo> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("تعذر تحميل رابط سناب شات (${response.code})."))
                }
                val html = response.body?.string().orEmpty()
                val foundUrls = mutableListOf<String>()
                Regex("""["'](?:contentUrl|videoUrl|snapMediaUrl)["']\s*:\s*["'](https?:[^"']+)["']""")
                    .findAll(html)
                    .forEach { m ->
                        val u = m.groupValues[1].replace("\\/", "/")
                        if (u.startsWith("http")) foundUrls.add(u)
                    }
                extractMeta(html, "og:video:secure_url")?.takeIf { it.startsWith("http") }?.let { foundUrls.add(it) }
                extractMeta(html, "og:video")?.takeIf { it.startsWith("http") }?.let { foundUrls.add(it) }

                val distinctUrls = foundUrls.distinct()
                if (distinctUrls.isEmpty()) {
                    return Result.failure(IllegalStateException("لم يتم العثور على فيديو عام في رابط سناب شات."))
                }

                val formats = distinctUrls.mapIndexed { idx, vUrl ->
                    val dims = QualityUtils.parseDimensionsFromUrl(vUrl)
                    val w = dims?.first?.takeIf { it > 0 }
                    val h = dims?.second?.takeIf { it > 0 }
                    val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "MP4"
                    MediaFormatOption(
                        id = "snap_$idx",
                        label = badge,
                        qualityBadge = badge,
                        extension = "mp4",
                        isAudioOnly = false,
                        downloadUrl = vUrl,
                        resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                        width = w,
                        height = h
                    )
                }

                val title = extractMeta(html, "og:title") ?: "فيديو سناب شات"
                val desc = extractMeta(html, "og:description")
                val thumb = extractMeta(html, "og:image")

                Result.success(
                    ExtractedVideo(
                        sourceUrl = url,
                        platform = SocialPlatform.SNAPCHAT,
                        title = title.take(120),
                        author = "سناب شات",
                        thumbnailUrl = thumb,
                        formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                        extractorNote = "استخراج مباشر من سناب شات",
                        description = desc
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("تعذر معالجة رابط سناب شات: ${e.localizedMessage ?: "خطأ غير معروف"}")
            )
        }
    }

    private suspend fun tryFxTwitter(sourceUrl: String, user: String, statusId: String): ExtractedVideo? {
        return try {
            val request = Request.Builder()
                .url("https://api.fxtwitter.com/$user/status/$statusId")
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "application/json")
                .build()
            executeCancellable(request).use { response ->
                if (!response.isSuccessful) return null
                val tweet = JSONObject(response.body?.string().orEmpty()).optJSONObject("tweet") ?: return null
                val text = tweet.optString("text").ifBlank { "فيديو من منصة X" }
                val author = tweet.optJSONObject("author")?.optString("name")?.ifBlank { null } ?: "@$user"
                val videos = tweet.optJSONObject("media")?.optJSONArray("videos") ?: JSONArray()
                val formats = mutableListOf<MediaFormatOption>()
                var thumbUrl: String? = null
                var duration: Int? = null

                for (i in 0 until videos.length()) {
                    val v = videos.optJSONObject(i) ?: continue
                    if (thumbUrl == null) thumbUrl = v.optString("thumbnail_url").takeIf { it.startsWith("http") }
                    if (duration == null) duration = v.optDouble("duration", 0.0).toInt().takeIf { it > 0 }

                    val variantArray = v.optJSONArray("formats")
                    val addedFromVariants = mutableListOf<MediaFormatOption>()
                    if (variantArray != null && variantArray.length() > 0) {
                        for (j in 0 until variantArray.length()) {
                            val fmt = variantArray.optJSONObject(j) ?: continue
                            val container = fmt.optString("container").lowercase()
                            val fmtUrl = fmt.optString("url").takeIf { it.startsWith("http") } ?: continue
                            if (container == "mp4" || fmtUrl.contains(".mp4", ignoreCase = true)) {
                                val bitrate = fmt.optLong("bitrate", 0L).takeIf { it > 0L }
                                val urlDims = QualityUtils.parseDimensionsFromUrl(fmtUrl)
                                val w = fmt.optInt("width", 0).takeIf { it > 0 } ?: urlDims?.first?.takeIf { it > 0 }
                                val h = fmt.optInt("height", 0).takeIf { it > 0 } ?: urlDims?.second?.takeIf { it > 0 }
                                val badge = if (h != null) {
                                    QualityUtils.formatQualityBadge(h, w)
                                } else if (bitrate != null) {
                                    "${bitrate / 1000} kbps"
                                } else {
                                    "MP4"
                                }
                                val resLabel = QualityUtils.formatResolutionDimensions(w, h)
                                val estSize = QualityUtils.estimateSizeFromBitrate(bitrate, duration)
                                addedFromVariants.add(
                                    MediaFormatOption(
                                        id = "x_fx_${i}_${j}_${h ?: bitrate ?: j}",
                                        label = badge,
                                        qualityBadge = badge,
                                        extension = "mp4",
                                        isAudioOnly = false,
                                        downloadUrl = fmtUrl,
                                        estimatedSizeBytes = estSize,
                                        isSizeEstimated = estSize != null,
                                        resolutionLabel = resLabel,
                                        width = w,
                                        height = h,
                                        bitrateBps = bitrate
                                    )
                                )
                            }
                        }
                    }

                    if (addedFromVariants.isNotEmpty()) {
                        formats.addAll(addedFromVariants)
                    } else {
                        val vUrl = v.optString("url").takeIf { it.startsWith("http") } ?: continue
                        val urlDims = QualityUtils.parseDimensionsFromUrl(vUrl)
                        val w = v.optInt("width", 0).takeIf { it > 0 } ?: urlDims?.first?.takeIf { it > 0 }
                        val h = v.optInt("height", 0).takeIf { it > 0 } ?: urlDims?.second?.takeIf { it > 0 }
                        val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "MP4"
                        formats.add(
                            MediaFormatOption(
                                id = "x_fx_$i",
                                label = badge,
                                qualityBadge = badge,
                                extension = "mp4",
                                isAudioOnly = false,
                                downloadUrl = vUrl,
                                resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                                width = w,
                                height = h
                            )
                        )
                    }
                }
                if (formats.isEmpty()) return null
                ExtractedVideo(
                    sourceUrl = sourceUrl,
                    platform = SocialPlatform.X_TWITTER,
                    title = text.take(120),
                    author = author,
                    durationSeconds = duration,
                    thumbnailUrl = thumbUrl,
                    formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                    extractorNote = "نسخة أصلية مباشرة من X"
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun tryVxTwitter(sourceUrl: String, user: String, statusId: String): ExtractedVideo? {
        return try {
            val request = Request.Builder()
                .url("https://api.vxtwitter.com/$user/status/$statusId")
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "application/json")
                .build()

            executeCancellable(request).use { response ->
                if (!response.isSuccessful) return null
                val root = JSONObject(response.body?.string().orEmpty())
                val text = root.optString("text").ifBlank { "فيديو من منصة X" }
                val author = root.optString("user_name").ifBlank { "@$user" }
                val mediaExtended = root.optJSONArray("media_extended") ?: JSONArray()

                val formats = mutableListOf<MediaFormatOption>()
                var thumbUrl: String? = null
                var duration: Int? = null

                for (i in 0 until mediaExtended.length()) {
                    val item = mediaExtended.optJSONObject(i) ?: continue
                    val type = item.optString("type")
                    if (type == "video" || type == "gif") {
                        val videoUrl = item.optString("url").takeIf { it.startsWith("http") } ?: continue
                        if (thumbUrl == null) {
                            thumbUrl = item.optString("thumbnail_url").takeIf { it.startsWith("http") }
                        }
                        if (duration == null) {
                            val durMs = item.optInt("duration_millis", 0)
                            if (durMs > 0) duration = durMs / 1000
                        }
                        val sizeObj = item.optJSONObject("size")
                        val urlDims = QualityUtils.parseDimensionsFromUrl(videoUrl)
                        val w = sizeObj?.optInt("width", 0)?.takeIf { it > 0 } ?: urlDims?.first?.takeIf { it > 0 }
                        val h = sizeObj?.optInt("height", 0)?.takeIf { it > 0 } ?: urlDims?.second?.takeIf { it > 0 }
                        val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "MP4"
                        formats.add(
                            MediaFormatOption(
                                id = "x_vx_$i",
                                label = badge,
                                qualityBadge = badge,
                                extension = "mp4",
                                isAudioOnly = false,
                                downloadUrl = videoUrl,
                                resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                                width = w,
                                height = h
                            )
                        )
                    }
                }
                if (formats.isEmpty()) return null
                ExtractedVideo(
                    sourceUrl = sourceUrl,
                    platform = SocialPlatform.X_TWITTER,
                    title = text.take(120),
                    author = author,
                    durationSeconds = duration,
                    thumbnailUrl = thumbUrl,
                    formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                    extractorNote = "نسخة أصلية مباشرة من X"
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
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

    private fun extractMeta(html: String, propertyName: String): String? {
        val escaped = Regex.escape(propertyName)
        val regex1 = Regex(
            """<meta[^>]+(?:property|name)=["']$escaped["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val regex2 = Regex(
            """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']$escaped["']""",
            RegexOption.IGNORE_CASE
        )
        return (regex1.find(html)?.groupValues?.getOrNull(1)
            ?: regex2.find(html)?.groupValues?.getOrNull(1))
            ?.replace("&amp;", "&")
    }

    companion object {
        private const val X_FALLBACK_STAGGER_MS = 700L
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
