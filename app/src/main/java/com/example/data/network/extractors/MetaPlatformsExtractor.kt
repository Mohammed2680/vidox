package com.example.data.network.extractors

import com.example.domain.model.CarouselMediaItem
import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.MediaType
import com.example.domain.model.QualityUtils
import com.example.domain.model.SocialPlatform
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

class MetaPlatformsExtractor(private val client: OkHttpClient) {

    private enum class IgFailureReason {
        PRIVATE_OR_LOGIN,
        PHOTO_ONLY,
        NOT_FOUND,
        FORBIDDEN_OR_VPN,
        RATE_LIMITED,
        UNKNOWN
    }

    fun extractInstagram(url: String): Result<ExtractedVideo> {
        val shortcode = extractInstagramShortcode(url)
            ?: return Result.failure(
                IllegalArgumentException("رابط إنستغرام غير صالح. تأكد من نسخ رابط المنشور أو الريلز كاملاً.")
            )

        var detectedFailure = IgFailureReason.UNKNOWN

        // Strategy 1: Embed & Embed Captioned pages (handles both /reel/ and /p/)
        val embedAttempt = tryInstagramEmbedPages(url, shortcode)
        if (embedAttempt.video != null) return Result.success(embedAttempt.video)
        detectedFailure = pickHigherPriorityReason(detectedFailure, embedAttempt.reason)

        // Strategy 2: Instagram GraphQL with dynamic CSRF/LSD session
        val gqlAttempt = tryInstagramGraphQl(url, shortcode)
        if (gqlAttempt.video != null) return Result.success(gqlAttempt.video)
        detectedFailure = pickHigherPriorityReason(detectedFailure, gqlAttempt.reason)

        // Strategy 3: Social crawler User-Agents (WhatsApp / FacebookExternalHit) on canonical page
        val crawlerAttempt = tryInstagramCrawlerMeta(url, shortcode)
        if (crawlerAttempt.video != null) return Result.success(crawlerAttempt.video)
        detectedFailure = pickHigherPriorityReason(detectedFailure, crawlerAttempt.reason)

        // Strategy 4: Public Instagram embed proxy endpoints (ddinstagram / kkinstagram)
        val mirrorAttempt = tryInstagramEmbedMirrors(url, shortcode)
        if (mirrorAttempt.video != null) return Result.success(mirrorAttempt.video)

        val message = when (detectedFailure) {
            IgFailureReason.PHOTO_ONLY ->
                "هذا المنشور في إنستغرام عبارة عن صورة أو ألبوم صور ولا يحتوي على فيديو."
            IgFailureReason.NOT_FOUND ->
                "المنشور غير موجود أو تم حذفه من إنستغرام."
            IgFailureReason.PRIVATE_OR_LOGIN ->
                "هذا الفيديو يتطلب تسجيل الدخول في إنستغرام أو ينتمي لحساب خاص (Private)."
            IgFailureReason.RATE_LIMITED ->
                "خادم إنستغرام يفرض قيوداً مؤقتة على الطلبات (429). حاول مجدداً بعد قليل."
            IgFailureReason.FORBIDDEN_OR_VPN ->
                "خادم إنستغرام رفض الطلب (403)."
            IgFailureReason.UNKNOWN ->
                "تعذر استخراج فيديو إنستغرام حالياً. تأكد من صحة الرابط وأن المنشور عام وليس صورة فقط."
        }
        return Result.failure(IllegalStateException(message))
    }

    private fun pickHigherPriorityReason(
        current: IgFailureReason,
        candidate: IgFailureReason
    ): IgFailureReason {
        fun rank(r: IgFailureReason): Int = when (r) {
            IgFailureReason.PHOTO_ONLY -> 5
            IgFailureReason.NOT_FOUND -> 4
            IgFailureReason.RATE_LIMITED -> 3
            IgFailureReason.FORBIDDEN_OR_VPN -> 3
            IgFailureReason.PRIVATE_OR_LOGIN -> 2
            IgFailureReason.UNKNOWN -> 0
        }
        return if (rank(candidate) > rank(current)) candidate else current
    }

    private data class IgAttemptResult(
        val video: ExtractedVideo? = null,
        val reason: IgFailureReason = IgFailureReason.UNKNOWN
    )

    private fun tryInstagramEmbedPages(sourceUrl: String, shortcode: String): IgAttemptResult {
        val isPostOrTv = sourceUrl.contains("/p/", ignoreCase = true) ||
            sourceUrl.contains("/tv/", ignoreCase = true)
        val embedUrls = if (isPostOrTv) {
            listOf(
                "https://www.instagram.com/p/$shortcode/embed/captioned/",
                "https://www.instagram.com/p/$shortcode/embed/",
                "https://www.instagram.com/reel/$shortcode/embed/captioned/"
            )
        } else {
            listOf(
                "https://www.instagram.com/reel/$shortcode/embed/captioned/",
                "https://www.instagram.com/p/$shortcode/embed/captioned/",
                "https://www.instagram.com/reel/$shortcode/embed/"
            )
        }
        var reason = IgFailureReason.UNKNOWN

        for (embedUrl in embedUrls) {
            try {
                val request = Request.Builder()
                    .url(embedUrl)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.code == 404) {
                        reason = IgFailureReason.NOT_FOUND
                        return@use
                    }
                    if (response.code == 403) {
                        reason = IgFailureReason.FORBIDDEN_OR_VPN
                        return@use
                    }
                    if (response.code == 429) {
                        reason = IgFailureReason.RATE_LIMITED
                        return@use
                    }
                    if (!response.isSuccessful) return@use

                    val html = response.body?.string().orEmpty()
                    if (html.contains("Page Not Found", ignoreCase = true)) {
                        reason = IgFailureReason.NOT_FOUND
                        return@use
                    }

                    val formats = extractInstagramFormatsFromHtml(html)
                    val carousel = extractInstagramCarouselFromHtml(html)
                    if (formats.isNotEmpty() || carousel.isNotEmpty()) {
                        val thumb = findJsonUrlField(html, "display_url")
                            ?: findJsonUrlField(html, "thumbnail_src")
                            ?: extractMeta(html, "og:image")
                            ?: carousel.firstOrNull()?.thumbnailUrl
                        val author = Regex("""class="UsernameText"[^>]*>([^<]+)<""")
                            .find(html)?.groupValues?.getOrNull(1)?.trim()
                            ?.takeIf { it.isNotBlank() }?.let { "@$it" }
                            ?: findJsonStringField(html, "username")?.let { "@$it" }
                            ?: "إنستغرام"
                        val caption = Regex("""class="Caption"[^>]*>.*?<div[^>]*>([^<]+)</div>""", RegexOption.DOT_MATCHES_ALL)
                            .find(html)?.groupValues?.getOrNull(1)?.trim()
                            ?.takeIf { it.isNotBlank() }
                            ?: findJsonStringField(html, "caption")
                            ?: "منشور إنستغرام"

                        val finalFormats = formats.ifEmpty {
                            listOfNotNull(
                                carousel.firstOrNull()?.let { first ->
                                    MediaFormatOption(
                                        id = "ig_img_0",
                                        label = "صورة عالية الدقة (JPG)",
                                        qualityBadge = "HD JPG",
                                        extension = "jpg",
                                        mediaType = MediaType.IMAGE,
                                        isAudioOnly = false,
                                        downloadUrl = first.downloadUrl
                                    )
                                }
                            )
                        }

                        return IgAttemptResult(
                            video = ExtractedVideo(
                                sourceUrl = sourceUrl,
                                platform = SocialPlatform.INSTAGRAM,
                                title = decodeHtmlEntities(caption).take(120),
                                author = author,
                                thumbnailUrl = thumb,
                                formats = finalFormats,
                                carouselItems = carousel,
                                extractorNote = "استخراج مباشر من إنستغرام"
                            )
                        )
                    }

                    if (html.contains("\"is_video\":false", ignoreCase = true) ||
                        html.contains("EmbeddedMediaImage", ignoreCase = true)
                    ) {
                        reason = IgFailureReason.PHOTO_ONLY
                    } else if (html.contains("login", ignoreCase = true) &&
                        !html.contains("gql_data", ignoreCase = true)
                    ) {
                        reason = IgFailureReason.PRIVATE_OR_LOGIN
                    }
                }
            } catch (_: Exception) {
            }
        }
        return IgAttemptResult(reason = reason)
    }

    private fun tryInstagramGraphQl(sourceUrl: String, shortcode: String): IgAttemptResult {
        var csrfToken = ""
        var lsdToken = ""
        var cookieHeader = ""

        try {
            val preReq = Request.Builder()
                .url("https://www.instagram.com/p/$shortcode/")
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            client.newCall(preReq).execute().use { resp ->
                val cookies = resp.headers("Set-Cookie")
                val cookieMap = mutableMapOf<String, String>()
                for (c in cookies) {
                    val pair = c.substringBefore(";").trim()
                    val name = pair.substringBefore("=")
                    val value = pair.substringAfter("=", "")
                    if (name.isNotBlank() && value.isNotBlank()) {
                        cookieMap[name] = value
                    }
                }
                csrfToken = cookieMap["csrftoken"].orEmpty()
                cookieHeader = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
                val html = resp.body?.string().orEmpty()
                lsdToken = Regex("""\["LSD",\[\],\{"token":"([^"]+)"\}\]""")
                    .find(html)?.groupValues?.getOrNull(1).orEmpty()

                // Also check if the SSR page itself already embedded video_versions!
                val ssrFormats = extractInstagramFormatsFromHtml(html)
                if (ssrFormats.isNotEmpty()) {
                    return IgAttemptResult(
                        video = ExtractedVideo(
                            sourceUrl = sourceUrl,
                            platform = SocialPlatform.INSTAGRAM,
                            title = decodeHtmlEntities(extractMeta(html, "og:title") ?: "فيديو إنستغرام").take(120),
                            author = findJsonStringField(html, "username")?.let { "@$it" } ?: "إنستغرام",
                            thumbnailUrl = extractMeta(html, "og:image"),
                            formats = ssrFormats,
                            extractorNote = "استخراج مباشر من إنستغرام"
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }

        val docIds = listOf("8845758582119845", "10015901848480474")
        var reason = IgFailureReason.UNKNOWN

        for (docId in docIds) {
            try {
                val form = FormBody.Builder()
                    .add("variables", JSONObject().put("shortcode", shortcode).toString())
                    .add("doc_id", docId)
                    .apply { if (lsdToken.isNotBlank()) add("lsd", lsdToken) }
                    .build()

                val request = Request.Builder()
                    .url("https://www.instagram.com/graphql/query")
                    .post(form)
                    .header("User-Agent", DESKTOP_UA)
                    .header("X-IG-App-ID", "936619743392459")
                    .header("Accept", "application/json")
                    .header("Referer", "https://www.instagram.com/p/$shortcode/")
                    .apply {
                        if (csrfToken.isNotBlank()) header("X-CSRFToken", csrfToken)
                        if (lsdToken.isNotBlank()) header("X-FB-LSD", lsdToken)
                        if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader)
                    }
                    .build()

                client.newCall(request).execute().use { response ->
                    if (response.code == 403) {
                        reason = IgFailureReason.FORBIDDEN_OR_VPN
                        return@use
                    }
                    if (response.code == 429) {
                        reason = IgFailureReason.RATE_LIMITED
                        return@use
                    }
                    if (!response.isSuccessful) return@use
                    val raw = response.body?.string().orEmpty()
                    if (!raw.trimStart().startsWith("{")) {
                        reason = IgFailureReason.PRIVATE_OR_LOGIN
                        return@use
                    }
                    val root = JSONObject(raw)
                    val media = root.optJSONObject("data")?.optJSONObject("xdt_shortcode_media")
                        ?: return@use

                    val isVideo = media.optBoolean("is_video", false)
                    val formats = mutableListOf<MediaFormatOption>()
                    val directVideo = media.optString("video_url").takeIf { it.startsWith("http") }
                    val versionsArr = media.optJSONArray("video_versions")
                    if (versionsArr != null) {
                        for (i in 0 until versionsArr.length()) {
                            val v = versionsArr.optJSONObject(i) ?: continue
                            val vUrl = v.optString("url").takeIf { it.startsWith("http") } ?: continue
                            val w = v.optInt("width", 0).takeIf { it > 0 }
                            val h = v.optInt("height", 0).takeIf { it > 0 }
                            val badge = QualityUtils.formatQualityBadge(h, w, rawQualityLabel = "HD")
                            formats.add(
                                MediaFormatOption(
                                    id = "ig_gql_ver_${i}_${h ?: i}",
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
                    if (directVideo != null) {
                        val dims = media.optJSONObject("dimensions")
                        val w = dims?.optInt("width", 0)?.takeIf { it > 0 }
                        val h = dims?.optInt("height", 0)?.takeIf { it > 0 }
                        val badge = QualityUtils.formatQualityBadge(h, w, rawQualityLabel = "HD")
                        formats.add(
                            MediaFormatOption(
                                id = "ig_gql_main",
                                label = badge,
                                qualityBadge = badge,
                                extension = "mp4",
                                isAudioOnly = false,
                                downloadUrl = directVideo,
                                resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                                width = w,
                                height = h
                            )
                        )
                    }
                    val gqlDash = media.optJSONObject("dash_info")?.optString("video_dash_manifest")
                    if (!gqlDash.isNullOrBlank()) {
                        val parsedDash = DashManifestParser.parse(gqlDash, platformPrefix = "ig_dash")
                        formats.addAll(parsedDash.videoFormats)
                        formats.addAll(parsedDash.audioFormats)
                    }

                    val edges = media.optJSONObject("edge_sidecar_to_children")?.optJSONArray("edges")
                    if (edges != null) {
                        for (i in 0 until edges.length()) {
                            val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                            val vUrl = node.optString("video_url").takeIf { it.startsWith("http") } ?: continue
                            if (vUrl != directVideo) {
                                formats.add(
                                    MediaFormatOption(
                                        id = "ig_slide_$i",
                                        label = "مقطع #${i + 1}",
                                        qualityBadge = "720p",
                                        extension = "mp4",
                                        isAudioOnly = false,
                                        downloadUrl = vUrl
                                    )
                                )
                            }
                        }
                    }

                    if (formats.isNotEmpty()) {
                        val owner = media.optJSONObject("owner")?.optString("username")
                            ?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "إنستغرام"
                        val caption = media.optJSONObject("edge_media_to_caption")
                            ?.optJSONArray("edges")
                            ?.optJSONObject(0)
                            ?.optJSONObject("node")
                            ?.optString("text")
                            ?.takeIf { it.isNotBlank() }
                            ?: "فيديو إنستغرام"
                        val thumb = media.optString("display_url").takeIf { it.startsWith("http") }
                        val duration = media.optDouble("video_duration", 0.0).toInt().takeIf { it > 0 }

                        return IgAttemptResult(
                            video = ExtractedVideo(
                                sourceUrl = sourceUrl,
                                platform = SocialPlatform.INSTAGRAM,
                                title = caption.take(120),
                                author = owner,
                                durationSeconds = duration,
                                thumbnailUrl = thumb,
                                formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                                extractorNote = "استخراج مباشر من إنستغرام"
                            )
                        )
                    } else if (!isVideo) {
                        reason = IgFailureReason.PHOTO_ONLY
                    }
                }
            } catch (_: Exception) {
            }
        }
        return IgAttemptResult(reason = reason)
    }

    private fun tryInstagramCrawlerMeta(sourceUrl: String, shortcode: String): IgAttemptResult {
        val uas = listOf(
            "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)",
            "WhatsApp/2.23.20.0 A"
        )
        val isPostOrTv = sourceUrl.contains("/p/", ignoreCase = true) ||
            sourceUrl.contains("/tv/", ignoreCase = true)
        val targets = if (isPostOrTv) {
            listOf(
                "https://www.instagram.com/p/$shortcode/",
                "https://www.instagram.com/reel/$shortcode/"
            )
        } else {
            listOf(
                "https://www.instagram.com/reel/$shortcode/",
                "https://www.instagram.com/p/$shortcode/"
            )
        }
        var reason = IgFailureReason.UNKNOWN

        for (ua in uas) {
            for (target in targets) {
                try {
                    val request = Request.Builder()
                        .url(target)
                        .header("User-Agent", ua)
                        .header("Accept", "text/html,application/xhtml+xml")
                        .build()
                    client.newCall(request).execute().use { resp ->
                        if (resp.code == 404) {
                            reason = IgFailureReason.NOT_FOUND
                            return@use
                        }
                        if (!resp.isSuccessful) return@use
                        val html = resp.body?.string().orEmpty()
                        val videoUrl = extractMeta(html, "og:video:secure_url")
                            ?: extractMeta(html, "og:video")
                        if (!videoUrl.isNullOrBlank() && videoUrl.startsWith("http")) {
                            return IgAttemptResult(
                                video = ExtractedVideo(
                                    sourceUrl = sourceUrl,
                                    platform = SocialPlatform.INSTAGRAM,
                                    title = decodeHtmlEntities(extractMeta(html, "og:title") ?: "فيديو إنستغرام").take(120),
                                    author = "إنستغرام",
                                    thumbnailUrl = extractMeta(html, "og:image"),
                                    formats = listOf(
                                        MediaFormatOption(
                                            id = "ig_crawler",
                                            label = "فيديو إنستغرام (1080p)",
                                            qualityBadge = "1080p",
                                            extension = "mp4",
                                            isAudioOnly = false,
                                            downloadUrl = videoUrl
                                        )
                                    ),
                                    extractorNote = "استخراج مباشر من إنستغرام"
                                )
                            )
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
        return IgAttemptResult(reason = reason)
    }

    private fun tryInstagramEmbedMirrors(sourceUrl: String, shortcode: String): IgAttemptResult {
        val isPostOrTv = sourceUrl.contains("/p/", ignoreCase = true) ||
            sourceUrl.contains("/tv/", ignoreCase = true)
        val mirrorUrls = if (isPostOrTv) {
            listOf(
                "https://d.ddinstagram.com/p/$shortcode",
                "https://d.ddinstagram.com/reel/$shortcode",
                "https://www.kkinstagram.com/p/$shortcode",
                "https://www.kkinstagram.com/reel/$shortcode"
            )
        } else {
            listOf(
                "https://d.ddinstagram.com/reel/$shortcode",
                "https://d.ddinstagram.com/p/$shortcode",
                "https://www.kkinstagram.com/reel/$shortcode",
                "https://www.kkinstagram.com/p/$shortcode"
            )
        }
        for (target in mirrorUrls) {
            try {
                val request = Request.Builder()
                    .url(target)
                    .header("User-Agent", "Mozilla/5.0 (compatible; Discordbot/2.0; +https://discordapp.com)")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val contentType = resp.header("Content-Type").orEmpty()
                    if (contentType.startsWith("video/", ignoreCase = true)) {
                        val finalUrl = resp.request.url.toString()
                        return IgAttemptResult(
                            video = ExtractedVideo(
                                sourceUrl = sourceUrl,
                                platform = SocialPlatform.INSTAGRAM,
                                title = "فيديو إنستغرام",
                                author = "إنستغرام",
                                formats = listOf(
                                    MediaFormatOption(
                                        id = "ig_mirror_direct",
                                        label = "فيديو إنستغرام أصلي",
                                        qualityBadge = "1080p",
                                        extension = "mp4",
                                        isAudioOnly = false,
                                        downloadUrl = finalUrl
                                    )
                                ),
                                extractorNote = "استخراج مباشر من إنستغرام"
                            )
                        )
                    }
                    val html = resp.body?.string().orEmpty()
                    val videoUrl = extractMeta(html, "og:video:secure_url")
                        ?: extractMeta(html, "og:video")
                        ?: extractMeta(html, "twitter:player:stream")
                    if (!videoUrl.isNullOrBlank() && videoUrl.startsWith("http")) {
                        val resolvedVideo = if (videoUrl.startsWith("/")) {
                            "${resp.request.url.scheme}://${resp.request.url.host}$videoUrl"
                        } else videoUrl
                        return IgAttemptResult(
                            video = ExtractedVideo(
                                sourceUrl = sourceUrl,
                                platform = SocialPlatform.INSTAGRAM,
                                title = decodeHtmlEntities(extractMeta(html, "og:title") ?: "فيديو إنستغرام").take(120),
                                author = "إنستغرام",
                                thumbnailUrl = extractMeta(html, "og:image"),
                                formats = listOf(
                                    MediaFormatOption(
                                        id = "ig_mirror_og",
                                        label = "فيديو إنستغرام أصلي",
                                        qualityBadge = "1080p",
                                        extension = "mp4",
                                        isAudioOnly = false,
                                        downloadUrl = resolvedVideo
                                    )
                                ),
                                extractorNote = "استخراج مباشر من إنستغرام"
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return IgAttemptResult()
    }

    private fun extractInstagramFormatsFromHtml(html: String): List<MediaFormatOption> {
        val normalizedHtml = html
            .replace("\\\"", "\"")
            .replace("\\\\/", "/")

        val formats = mutableListOf<MediaFormatOption>()

        // 1. Parse ALL video_versions arrays if present (contains actual width/height + url)
        val versionsMatches = Regex(""""video_versions"\s*:\s*(\[\s*\{.*?\}\s*\])""", RegexOption.DOT_MATCHES_ALL)
            .findAll(normalizedHtml)
        for (versionsMatch in versionsMatches) {
            try {
                val arr = JSONArray(versionsMatch.groupValues[1])
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val rawUrl = obj.optString("url")
                    val clean = unescapeUrl(rawUrl)
                    if (!clean.startsWith("http")) continue
                    val height = obj.optInt("height", 0).takeIf { it > 0 }
                    val width = obj.optInt("width", 0).takeIf { it > 0 }
                    val badge = QualityUtils.formatQualityBadge(height, width, rawQualityLabel = "HD")
                    formats.add(
                        MediaFormatOption(
                            id = "ig_ver_${formats.size}_$badge",
                            label = badge,
                            qualityBadge = badge,
                            extension = "mp4",
                            isAudioOnly = false,
                            downloadUrl = clean,
                            resolutionLabel = QualityUtils.formatResolutionDimensions(width, height),
                            width = width,
                            height = height
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }

        // 2. Parse embedded DASH manifest XML if present (often carries 1080p/1440p/4K + separate audio)
        val dashMatch = Regex(""""video_dash_manifest"\s*:\s*"((?:\\.|[^"\\])+)" """.trim()).find(normalizedHtml)
        if (dashMatch != null) {
            val rawXml = dashMatch.groupValues[1]
                .replace("\\u003C", "<")
                .replace("\\u003E", ">")
                .replace("\\u0026", "&")
                .replace("\\\"", "\"")
                .replace("\\/", "/")
                .replace("\\n", "")
            val parsed = DashManifestParser.parse(rawXml, platformPrefix = "ig_dash")
            formats.addAll(parsed.videoFormats)
            formats.addAll(parsed.audioFormats)
        }

        // 3. Parse direct video_url fields as fallback
        if (formats.isEmpty()) {
            val direct = findJsonUrlField(normalizedHtml, "video_url")
                ?: Regex("""<video[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.getOrNull(1)?.let(::unescapeUrl)
                ?: Regex("""https?:\\?/\\?/[^"'\s\\<>]+?\.mp4[^"'\s\\<>]*""")
                    .find(normalizedHtml)?.value?.let(::unescapeUrl)

            if (!direct.isNullOrBlank() && direct.startsWith("http")) {
                val dims = QualityUtils.parseDimensionsFromUrl(direct)
                val w = dims?.first?.takeIf { it > 0 }
                val h = dims?.second?.takeIf { it > 0 }
                val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "MP4"
                formats.add(
                    MediaFormatOption(
                        id = "ig_direct",
                        label = badge,
                        qualityBadge = badge,
                        extension = "mp4",
                        isAudioOnly = false,
                        downloadUrl = direct,
                        resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                        width = w,
                        height = h
                    )
                )
            }
        }

        return QualityUtils.sortAndDeduplicateVideoFormats(formats.distinctBy { it.downloadUrl })
    }

    private fun extractInstagramCarouselFromHtml(html: String): List<CarouselMediaItem> {
        val normalized = html.replace("\\\"", "\"").replace("\\\\/", "/")
        val items = mutableListOf<CarouselMediaItem>()

        // Match sidecar nodes or display_url/video_url pairs
        val videoMatches = Regex(""""video_url"\s*:\s*"(https?:[^"]+)"""")
            .findAll(normalized)
            .map { unescapeUrl(it.groupValues[1]) }
            .filter { it.startsWith("http") }
            .distinct()
            .toList()

        videoMatches.forEachIndexed { idx, vUrl ->
            items.add(
                CarouselMediaItem(
                    id = "ig_car_vid_$idx",
                    index = items.size,
                    mediaType = MediaType.VIDEO,
                    downloadUrl = vUrl,
                    qualityBadge = "HD MP4",
                    extension = "mp4"
                )
            )
        }

        val imageMatches = Regex(""""display_url"\s*:\s*"(https?:[^"]+)"""")
            .findAll(normalized)
            .map { unescapeUrl(it.groupValues[1]) }
            .filter { it.startsWith("http") }
            .distinct()
            .toList()

        if (items.isEmpty() || imageMatches.size > 1) {
            imageMatches.forEachIndexed { idx, imgUrl ->
                items.add(
                    CarouselMediaItem(
                        id = "ig_car_img_$idx",
                        index = items.size,
                        mediaType = MediaType.IMAGE,
                        downloadUrl = imgUrl,
                        thumbnailUrl = imgUrl,
                        qualityBadge = "HD JPG",
                        extension = "jpg"
                    )
                )
            }
        }
        return items.distinctBy { it.downloadUrl }
    }

    fun extractFacebook(url: String): Result<ExtractedVideo> {
        val headersList = listOf(
            DESKTOP_UA,
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        )
        for (ua in headersList) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", ua)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Sec-Fetch-Mode", "navigate")
                    .header("Sec-Fetch-Site", "none")
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) continue
                    val html = response.body?.string().orEmpty()
                    val hdUrl = findJsonUrlField(html, "browser_native_hd_url")
                        ?: findJsonUrlField(html, "playable_url_quality_hd")
                    val sdUrl = findJsonUrlField(html, "browser_native_sd_url")
                        ?: findJsonUrlField(html, "playable_url")
                    val ogVideo = extractMeta(html, "og:video:secure_url")
                        ?: extractMeta(html, "og:video")

                    val formats = mutableListOf<MediaFormatOption>()

                    // Parse Facebook DASH manifest if embedded (unlocks 4K/2K/1080p/720p/480p/360p/240p + audio)
                    val dashMatch = Regex(""""(?:dash_manifest|dash_manifest_xml_string)"\s*:\s*"((?:\\.|[^"\\])+)" """)
                        .find(html.replace("\\\\/", "/"))
                    if (dashMatch != null) {
                        val rawXml = dashMatch.groupValues[1]
                            .replace("\\u003C", "<")
                            .replace("\\u003E", ">")
                            .replace("\\u0026", "&")
                            .replace("\\\"", "\"")
                            .replace("\\/", "/")
                            .replace("\\n", "")
                        val parsed = DashManifestParser.parse(rawXml, platformPrefix = "fb_dash")
                        formats.addAll(parsed.videoFormats)
                        formats.addAll(parsed.audioFormats)
                    }

                    if (hdUrl != null) {
                        val dims = QualityUtils.parseDimensionsFromUrl(hdUrl)
                        val w = dims?.first?.takeIf { it > 0 }
                        val h = dims?.second?.takeIf { it > 0 }
                        val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "HD"
                        formats.add(
                            MediaFormatOption(
                                id = "fb_hd",
                                label = badge,
                                qualityBadge = badge,
                                extension = "mp4",
                                isAudioOnly = false,
                                downloadUrl = hdUrl,
                                resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                                width = w,
                                height = h
                            )
                        )
                    }
                    if (sdUrl != null && sdUrl != hdUrl) {
                        val dims = QualityUtils.parseDimensionsFromUrl(sdUrl)
                        val w = dims?.first?.takeIf { it > 0 }
                        val h = dims?.second?.takeIf { it > 0 }
                        val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else "SD"
                        formats.add(
                            MediaFormatOption(
                                id = "fb_sd",
                                label = badge,
                                qualityBadge = badge,
                                extension = "mp4",
                                isAudioOnly = false,
                                downloadUrl = sdUrl,
                                resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                                width = w,
                                height = h
                            )
                        )
                    }
                    if (formats.isEmpty() && ogVideo != null) {
                        formats.add(
                            MediaFormatOption(
                                id = "fb_og",
                                label = "MP4",
                                qualityBadge = "MP4",
                                extension = "mp4",
                                isAudioOnly = false,
                                downloadUrl = ogVideo
                            )
                        )
                    }

                    if (formats.isNotEmpty()) {
                        val title = extractMeta(html, "og:title")
                            ?.takeIf { it.isNotBlank() }
                            ?: "فيديو فيسبوك"
                        val desc = extractMeta(html, "og:description")
                        val thumb = extractMeta(html, "og:image")
                        return Result.success(
                            ExtractedVideo(
                                sourceUrl = url,
                                platform = SocialPlatform.FACEBOOK,
                                title = decodeHtmlEntities(title).take(120),
                                author = "فيسبوك",
                                thumbnailUrl = thumb,
                                formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                                extractorNote = "استخراج مباشر من فيسبوك",
                                description = desc?.let(::decodeHtmlEntities)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return Result.failure(
            IllegalStateException("تعذر استخراج فيديو فيسبوك. تأكد أن المنشور عام وليس ضمن مجموعة خاصة.")
        )
    }

    fun extractThreads(url: String): Result<ExtractedVideo> {
        val normalized = url.replace("threads.com", "threads.net", ignoreCase = true)
        val candidates = listOf(
            normalized.substringBefore("?").trimEnd('/') + "/embed",
            normalized
        )
        for (target in candidates) {
            try {
                val request = Request.Builder()
                    .url(target)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) continue
                    val html = resp.body?.string().orEmpty()
                    val threadsFormats = extractInstagramFormatsFromHtml(html)
                        .mapIndexed { idx, fmt -> fmt.copy(id = "threads_${idx}_${fmt.qualityBadge}") }
                        .ifEmpty {
                            val videoUrl = findJsonUrlField(html, "video_url")
                                ?: Regex("""https?:\\?/\\?/[^"'\s]+\.mp4[^"'\s\\]*""").find(html)?.value?.let(::unescapeUrl)
                                ?: extractMeta(html, "og:video")
                            if (!videoUrl.isNullOrBlank() && videoUrl.startsWith("http")) {
                                listOf(
                                    MediaFormatOption(
                                        id = "threads_mp4",
                                        label = "MP4",
                                        qualityBadge = "MP4",
                                        extension = "mp4",
                                        isAudioOnly = false,
                                        downloadUrl = videoUrl
                                    )
                                )
                            } else emptyList()
                        }

                    if (threadsFormats.isNotEmpty()) {
                        val title = extractMeta(html, "og:title") ?: "فيديو ثريدز"
                        val desc = extractMeta(html, "og:description")
                        val thumb = extractMeta(html, "og:image")
                        return Result.success(
                            ExtractedVideo(
                                sourceUrl = url,
                                platform = SocialPlatform.THREADS,
                                title = decodeHtmlEntities(title).take(120),
                                author = "ثريدز",
                                thumbnailUrl = thumb,
                                formats = QualityUtils.sortAndDeduplicateVideoFormats(threadsFormats),
                                extractorNote = "استخراج مباشر من ثريدز",
                                description = desc?.let(::decodeHtmlEntities)
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
        return Result.failure(IllegalStateException("تعذر استخراج فيديو ثريدز من هذا الرابط."))
    }

    private fun extractInstagramShortcode(url: String): String? {
        val regex = Regex(
            """instagram\.com/(?:[^/]+/)?(?:reel|reels|p|tv)/([A-Za-z0-9_-]+)""",
            RegexOption.IGNORE_CASE
        )
        return regex.find(url)?.groupValues?.getOrNull(1)
    }

    private fun normalizeQualityBadge(pixels: Int, fallback: String): String {
        return when {
            pixels >= 1000 -> "1080p"
            pixels >= 680 -> "720p"
            pixels >= 440 -> "480p"
            pixels > 0 -> "360p"
            else -> fallback
        }
    }

    private fun findJsonUrlField(html: String, fieldName: String): String? {
        val escaped = Regex.escape(fieldName)
        val regex = Regex("""["']$escaped["']\s*:\s*["'](https?:[^"']+)["']""")
        val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: return null
        return unescapeUrl(raw).takeIf { it.startsWith("http") }
    }

    private fun findJsonStringField(html: String, fieldName: String): String? {
        val escaped = Regex.escape(fieldName)
        val regex = Regex("""["']$escaped["']\s*:\s*["']([^"']{2,100})["']""")
        return regex.find(html)?.groupValues?.getOrNull(1)?.takeIf { !it.startsWith("http") }
    }

    private fun unescapeUrl(raw: String): String {
        var s = raw
            .replace("\\\\/", "/")
            .replace("\\/", "/")
            .replace("\\u0026", "&")
            .replace("\\u0025", "%")
            .replace("&amp;", "&")
        if (s.contains("%25")) {
            s = try {
                URLDecoder.decode(s, "UTF-8")
            } catch (_: Exception) {
                s
            }
        }
        return s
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

    private fun decodeHtmlEntities(input: String): String {
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
