package com.example.data.network.extractors

import com.example.domain.model.ExtractedVideo
import com.example.domain.model.MediaFormatOption
import com.example.domain.model.QualityUtils
import com.example.domain.model.SocialPlatform
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class CobaltAndHtmlExtractor(private val client: OkHttpClient) {

    fun extractViaCobalt(
        url: String,
        platform: SocialPlatform,
        cobaltBaseUrl: String
    ): Result<ExtractedVideo> {
        val base = cobaltBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) {
            return Result.failure(IllegalStateException("لا يوجد خادم Cobalt مخصّص."))
        }
        val endpoint = if (base.endsWith("/api/json")) base else "$base/"

        return try {
            val payload = JSONObject().apply {
                put("url", url)
                put("videoQuality", "max")
                put("filenameStyle", "pretty")
                put("downloadMode", "auto")
                put("tiktokFullAudio", true)
            }
            val request = Request.Builder()
                .url(endpoint)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("User-Agent", DESKTOP_UA)
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (rawBody.isBlank()) {
                    return Result.failure(
                        IllegalStateException("خادم الاستخراج لم يرجع استجابة (${response.code}).")
                    )
                }
                val json = JSONObject(rawBody)
                when (json.optString("status")) {
                    "tunnel", "redirect" -> {
                        val downloadUrl = json.optString("url")
                        val filename = json.optString("filename").ifBlank { "فيديو ${platform.arabicName}" }
                        val ext = guessExtension(downloadUrl)
                        val dims = QualityUtils.parseDimensionsFromUrl(downloadUrl)
                        val badge = if (dims?.second != null && dims.second > 0) {
                            QualityUtils.formatQualityBadge(dims.second, dims.first)
                        } else {
                            "MAX ${ext.uppercase()}"
                        }
                        val formats = mutableListOf(
                            MediaFormatOption(
                                id = "cobalt_max",
                                label = badge,
                                qualityBadge = badge,
                                extension = ext,
                                isAudioOnly = false,
                                downloadUrl = downloadUrl,
                                resolutionLabel = QualityUtils.formatResolutionDimensions(dims?.first, dims?.second),
                                width = dims?.first?.takeIf { it > 0 },
                                height = dims?.second?.takeIf { it > 0 }
                            )
                        )
                        fetchCobaltAudioOption(endpoint, url)?.let { formats.add(it) }
                        Result.success(
                            ExtractedVideo(
                                sourceUrl = url,
                                platform = platform,
                                title = filename.removeSuffix(".mp4"),
                                author = platform.arabicName,
                                formats = formats,
                                extractorNote = "استخراج مباشر بدون علامة مائية"
                            )
                        )
                    }
                    "picker" -> {
                        val picker = json.optJSONArray("picker") ?: JSONArray()
                        val formats = mutableListOf<MediaFormatOption>()
                        var thumb: String? = null
                        for (i in 0 until picker.length()) {
                            val item = picker.optJSONObject(i) ?: continue
                            val itemType = item.optString("type")
                            val itemUrl = item.optString("url").takeIf { it.startsWith("http") } ?: continue
                            if (thumb == null) {
                                thumb = item.optString("thumb").takeIf { it.startsWith("http") }
                            }
                            if (itemType == "video" || itemType == "gif" || itemType.isBlank()) {
                                formats.add(
                                    MediaFormatOption(
                                        id = "picker_$i",
                                        label = "فيديو #${i + 1} (بدون علامة مائية)",
                                        qualityBadge = "HD MP4",
                                        extension = "mp4",
                                        isAudioOnly = false,
                                        downloadUrl = itemUrl
                                    )
                                )
                            }
                        }
                        val audioUrl = json.optString("audio").takeIf { it.startsWith("http") }
                        if (audioUrl != null) {
                            formats.add(
                                MediaFormatOption(
                                    id = "picker_audio",
                                    label = "ملف الصوت فقط",
                                    qualityBadge = "MP3",
                                    extension = "mp3",
                                    isAudioOnly = true,
                                    downloadUrl = audioUrl
                                )
                            )
                        }
                        if (formats.isEmpty()) {
                            return Result.failure(IllegalStateException("لم يتم العثور على مقاطع فيديو في هذا الرابط."))
                        }
                        Result.success(
                            ExtractedVideo(
                                sourceUrl = url,
                                platform = platform,
                                title = "وسائط ${platform.arabicName}",
                                author = platform.arabicName,
                                thumbnailUrl = thumb,
                                formats = formats
                            )
                        )
                    }
                    "error" -> {
                        val code = json.optJSONObject("error")?.optString("code").orEmpty()
                        Result.failure(
                            IllegalStateException("تعذر الاستخراج عبر الخادم المخصص ($code).")
                        )
                    }
                    else -> Result.failure(
                        IllegalStateException("استجابة غير متوقعة من خادم الاستخراج (${response.code}).")
                    )
                }
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("تعذر الاتصال بخادم الاستخراج: ${e.localizedMessage ?: "خطأ في الشبكة"}")
            )
        }
    }

    fun extractViaOpenGraph(url: String, platform: SocialPlatform): Result<ExtractedVideo> {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml")
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.failure(IllegalStateException("تعذر تحميل صفحة الفيديو (${response.code})."))
                }
                val html = response.body?.string().orEmpty()
                val sourceTags = extractHtmlVideoSources(html)
                val videoCandidates = (sourceTags.map { it.first } + listOfNotNull(
                    extractMetaContent(html, "og:video:secure_url"),
                    extractMetaContent(html, "og:video:url"),
                    extractMetaContent(html, "og:video"),
                    extractMetaContent(html, "twitter:player:stream"),
                    extractHtmlVideoSrc(html)
                )).filter { it.startsWith("http") && !it.endsWith(".m3u8") }.distinct()

                if (videoCandidates.isEmpty()) {
                    return Result.failure(IllegalStateException("لم يتم العثور على ملف فيديو مباشر في هذا الرابط."))
                }

                val title = extractMetaContent(html, "og:title")
                    ?: extractHtmlTitle(html)
                    ?: "فيديو ${platform.arabicName}"
                val desc = extractMetaContent(html, "og:description")
                    ?: extractMetaContent(html, "description")
                val thumb = extractMetaContent(html, "og:image")

                val heightByUrl = sourceTags.toMap()
                val formats = videoCandidates.mapIndexed { idx, videoUrl ->
                    val ext = guessExtension(videoUrl)
                    val dims = QualityUtils.parseDimensionsFromUrl(videoUrl)
                    val h = heightByUrl[videoUrl]?.takeIf { it > 0 } ?: dims?.second?.takeIf { it > 0 }
                    val w = dims?.first?.takeIf { it > 0 }
                    val badge = if (h != null) QualityUtils.formatQualityBadge(h, w) else ext.uppercase()
                    MediaFormatOption(
                        id = "og_${idx}_${h ?: ext}",
                        label = badge,
                        qualityBadge = badge,
                        extension = ext,
                        isAudioOnly = false,
                        downloadUrl = videoUrl,
                        resolutionLabel = QualityUtils.formatResolutionDimensions(w, h),
                        width = w,
                        height = h
                    )
                }

                Result.success(
                    ExtractedVideo(
                        sourceUrl = url,
                        platform = platform,
                        title = title.take(120),
                        author = platform.arabicName,
                        thumbnailUrl = thumb,
                        formats = QualityUtils.sortAndDeduplicateVideoFormats(formats),
                        description = desc
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("تعذر فحص رابط الصفحة: ${e.localizedMessage ?: "خطأ في الشبكة"}")
            )
        }
    }

    private fun fetchCobaltAudioOption(endpoint: String, url: String): MediaFormatOption? {
        return try {
            val payload = JSONObject().apply {
                put("url", url)
                put("downloadMode", "audio")
                put("audioFormat", "mp3")
            }
            val request = Request.Builder()
                .url(endpoint)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .header("Accept", "application/json")
                .header("Content-Type", "application/json")
                .header("User-Agent", DESKTOP_UA)
                .build()
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val status = json.optString("status")
                if (status == "tunnel" || status == "redirect") {
                    val audioUrl = json.optString("url").takeIf { it.startsWith("http") } ?: return null
                    MediaFormatOption(
                        id = "cobalt_mp3",
                        label = "استخراج الصوت فقط",
                        qualityBadge = "MP3",
                        extension = "mp3",
                        isAudioOnly = true,
                        downloadUrl = audioUrl
                    )
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun guessExtension(url: String): String {
        val path = url.substringBefore("?").lowercase()
        return when {
            path.endsWith(".mp3") -> "mp3"
            path.endsWith(".m4a") -> "m4a"
            path.endsWith(".webm") -> "webm"
            path.endsWith(".mov") -> "mov"
            else -> "mp4"
        }
    }

    private fun extractMetaContent(html: String, propertyName: String): String? {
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

    private fun extractHtmlVideoSrc(html: String): String? {
        val regex = Regex("""<(?:video|source)[^>]+src=["']([^"']+\.(?:mp4|webm|mov)[^"']*)["']""", RegexOption.IGNORE_CASE)
        return regex.find(html)?.groupValues?.getOrNull(1)?.replace("&amp;", "&")
    }

    private fun extractHtmlVideoSources(html: String): List<Pair<String, Int?>> {
        val tagRegex = Regex("""<source\b[^>]*>""", RegexOption.IGNORE_CASE)
        val srcRegex = Regex("""\bsrc=["']([^"']+\.(?:mp4|webm|mov)[^"']*)["']""", RegexOption.IGNORE_CASE)
        val resRegex = Regex("""\b(?:size|res|data-res|label)=["'](\d{3,4})p?["']""", RegexOption.IGNORE_CASE)
        return tagRegex.findAll(html).mapNotNull { match ->
            val tag = match.value
            val src = srcRegex.find(tag)?.groupValues?.getOrNull(1)?.replace("&amp;", "&")
                ?: return@mapNotNull null
            val height = resRegex.find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()
            src to height
        }.toList()
    }

    private fun extractHtmlTitle(html: String): String? {
        val regex = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        return regex.find(html)?.groupValues?.getOrNull(1)?.trim()
    }

    companion object {
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}
