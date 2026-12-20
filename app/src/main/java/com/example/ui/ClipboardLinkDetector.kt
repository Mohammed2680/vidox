package com.example.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.textclassifier.TextClassifier
import com.example.domain.model.SocialPlatform
import java.net.URI

/**
 * Validated, supported media URL extracted from clipboard text.
 */
data class ValidatedClipboardUrl(
    val url: String,
    val canonicalKey: String,
    val platform: SocialPlatform
)

/**
 * Strict URL extraction, validation, and canonical deduplication for clipboard detection.
 */
object ClipboardUrlValidator {

    const val NOTIFICATION_ARABIC = "تم نسخ الرابط إلى حافظة VIDOX"
    const val NOTIFICATION_ENGLISH = "Link copied to VIDOX clipboard"
    const val UNSUPPORTED_YOUTUBE_TITLE = "Unsupported Platform"
    const val UNSUPPORTED_YOUTUBE_MESSAGE =
        "VIDOX does not currently support YouTube links due to restrictions and policies imposed by the YouTube platform. Please use a link from one of the supported platforms."
    const val UNSUPPORTED_YOUTUBE_TITLE_ARABIC = "❗منصة غير مدعومة"
    const val UNSUPPORTED_YOUTUBE_MESSAGE_ARABIC =
        "لا يدعم VIDOX حاليًا روابط يوتيوب بسبب القيود والسياسات التي تفرضها منصة يوتيوب. يُرجى استخدام رابط من إحدى المنصات المدعومة"

    private const val MAX_CLIPBOARD_LENGTH = 4096

    // Explicit http(s) URLs anywhere in text (not preceded by a word character or '@' so emails/typos are ignored).
    private val EXPLICIT_URL_REGEX = Regex(
        pattern = """(?<![\w@:/])https?://[^\s<>"'{}|\\^`\[\]]+""",
        option = RegexOption.IGNORE_CASE
    )

    // Scheme-less URLs starting with www. or a known supported platform domain WITH a path segment.
    // Bare mentions like "tiktok.com" or "john.co" or "Dr.Ahmed" are deliberately rejected.
    private val SUPPORTED_DOMAIN_PATTERN: String by lazy {
        SocialPlatform.entries
            .filter { it.isDownloadSupported }
            .flatMap { it.domains }
            .distinct()
            .sortedByDescending { it.length }
            .joinToString("|") { Regex.escape(it) }
    }

    private val SCHEME_LESS_URL_REGEX: Regex by lazy {
        Regex(
            pattern = """(?<![\w@./:-])(?:www\.[a-z0-9-]+(?:\.[a-z0-9-]+)+|(?:[a-z0-9-]+\.)*(?:$SUPPORTED_DOMAIN_PATTERN))/[^\s<>"'{}|\\^`\[\]]*""",
            option = RegexOption.IGNORE_CASE
        )
    }

    private val YOUTUBE_SCHEMELESS_URL_REGEX = Regex(
        pattern = """(?<![\w@./:-])(?:[a-z0-9-]+\.)*(?:youtube\.com|youtu\.be|youtube-nocookie\.com)(?![a-z0-9.-])(?::\d{1,5})?(?:/[^\s<>"'{}|\\^`\[\]]*|\?[^\s<>"'{}|\\^`\[\]]*)""",
        option = RegexOption.IGNORE_CASE
    )

    private val VALID_HOST_REGEX = Regex("""^[a-z0-9-]+(?:\.[a-z0-9-]+)+$""")
    private val VALID_TLD_REGEX = Regex("""^[a-z]{2,24}$""")

    private val DIRECT_MEDIA_EXTENSIONS = listOf(
        ".mp4", ".webm", ".mov", ".m3u8",
        ".mp3", ".m4a", ".wav",
        ".jpg", ".jpeg", ".png", ".webp"
    )

    private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'', '>', '’', '”')

    fun notificationMessage(isArabic: Boolean): String {
        return if (isArabic) NOTIFICATION_ARABIC else NOTIFICATION_ENGLISH
    }

    fun unsupportedYoutubeTitle(isArabic: Boolean): String {
        return if (isArabic) UNSUPPORTED_YOUTUBE_TITLE_ARABIC else UNSUPPORTED_YOUTUBE_TITLE
    }

    fun unsupportedYoutubeMessage(isArabic: Boolean): String {
        return if (isArabic) UNSUPPORTED_YOUTUBE_MESSAGE_ARABIC else UNSUPPORTED_YOUTUBE_MESSAGE
    }

    /** Extracts a genuine YouTube URL without matching lookalike hosts. */
    fun extractYouTubeUrl(input: String?): String? {
        val raw = input?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > MAX_CLIPBOARD_LENGTH) return null

        val candidates = sequence {
            EXPLICIT_URL_REGEX.findAll(raw).forEach { yield(stripTrailingPunctuation(it.value)) }
            YOUTUBE_SCHEMELESS_URL_REGEX.findAll(raw).forEach { yield(stripTrailingPunctuation(it.value)) }
            if (!raw.any(Char::isWhitespace)) yield(stripTrailingPunctuation(raw))
        }

        for (candidateText in candidates) {
            if (candidateText.isBlank()) continue
            val candidate = if (candidateText.contains("://")) candidateText else "https://$candidateText"
            if (parseAndValidateUri(candidate) != null &&
                SocialPlatform.detectFromUrl(candidate) == SocialPlatform.YOUTUBE
            ) {
                return candidate
            }
        }
        return null
    }

    /**
     * Extracts and validates the first genuine HTTP/HTTPS URL from [input].
     * Rejects ordinary text, names, phone numbers, emails, IP literals, malformed URLs, and random text.
     */
    fun extractFirstValidUrl(
        input: String?,
        allowSchemeLessSupported: Boolean = true
    ): String? {
        val raw = input?.trim().orEmpty()
        if (raw.isEmpty() || raw.length > MAX_CLIPBOARD_LENGTH) return null

        EXPLICIT_URL_REGEX.findAll(raw).forEach { match ->
            val candidate = stripTrailingPunctuation(match.value)
            if (parseAndValidateUri(candidate) != null) {
                return candidate
            }
        }

        if (allowSchemeLessSupported) {
            SCHEME_LESS_URL_REGEX.findAll(raw).forEach { match ->
                val cleaned = stripTrailingPunctuation(match.value)
                val candidate = "https://$cleaned"
                if (parseAndValidateUri(candidate) != null) {
                    return candidate
                }
            }
        }

        return null
    }

    /**
     * Validates that [rawClipboardText] contains a genuine, well-formed URL belonging to
     * a supported social media platform (with a real media/post path or query) or a direct media file URL.
     *
     * Returns null for ordinary text, unsupported websites, malformed URLs, and bare homepages.
     */
    fun validateSupportedMediaUrl(rawClipboardText: String?): ValidatedClipboardUrl? {
        val url = extractFirstValidUrl(rawClipboardText, allowSchemeLessSupported = true) ?: return null
        val uri = parseAndValidateUri(url) ?: return null
        val platform = SocialPlatform.detectFromUrl(url)

        val isSupported = if (platform != SocialPlatform.DIRECT) {
            platform.isDownloadSupported && hasMediaPathOrQuery(uri)
        } else {
            isDirectMediaUrl(url)
        }
        if (!isSupported) return null

        return ValidatedClipboardUrl(
            url = url,
            canonicalKey = canonicalKey(url),
            platform = platform
        )
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val uri = parseAndValidateUri(url) ?: return false
        val path = uri.path?.lowercase().orEmpty()
        if (path.isBlank() || path == "/") return false
        return DIRECT_MEDIA_EXTENSIONS.any { path.endsWith(it) }
    }

    /**
     * Produces a stable comparison key for deduplication across scheme casing,
     * leading `www.`, and trailing slashes while preserving meaningful query parameters.
     */
    fun canonicalKey(url: String): String {
        val uri = parseAndValidateUri(url) ?: return url.trim().lowercase().trimEnd('/')
        val host = uri.host.orEmpty().lowercase().removePrefix("www.")
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val query = uri.rawQuery?.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
        val port = if (uri.port != -1 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
        return "https://$host$port$path$query"
    }

    private fun hasMediaPathOrQuery(uri: URI): Boolean {
        val path = uri.rawPath.orEmpty().trim('/')
        val hasQuery = !uri.rawQuery.isNullOrBlank()
        return path.isNotEmpty() || hasQuery
    }

    private fun stripTrailingPunctuation(raw: String): String {
        var end = raw.length
        while (end > 0 && raw[end - 1] in TRAILING_PUNCTUATION) {
            end--
        }
        return raw.substring(0, end)
    }

    private fun parseAndValidateUri(candidate: String): URI? {
        if (candidate.isBlank() || candidate.any { it.isWhitespace() }) return null
        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return null
        }

        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawUserInfo != null) return null

        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        if (host.isEmpty() || !VALID_HOST_REGEX.matches(host)) return null
        val tld = host.substringAfterLast('.')
        if (!VALID_TLD_REGEX.matches(tld)) return null

        val port = uri.port
        if (port != -1 && port !in 1..65535) return null

        return uri
    }
}

sealed class ClipboardProbeResult {
    data object Empty : ClipboardProbeResult()
    data object Unchanged : ClipboardProbeResult()
    data object NonUrlSkipped : ClipboardProbeResult()
    data object ClassificationPending : ClipboardProbeResult()
    data class CandidateText(val text: String, val timestamp: Long) : ClipboardProbeResult()
}

/**
 * Privacy-safe clipboard reader that inspects [ClipDescription] metadata BEFORE calling
 * [ClipboardManager.getPrimaryClip].
 *
 * On Android 12+ (API 31+), calling `getPrimaryClip()` triggers the OS toast
 * "VIDOX pasted from clipboard" even for ordinary text. Checking MIME types, the
 * sensitive flag (API 33+), timestamp, and [TextClassifier.TYPE_URL] confidence score
 * avoids calling `getPrimaryClip()` completely whenever the clipboard does not hold a URL.
 */
class ClipboardAutoReader {

    internal var lastInspectedTimestamp: Long = NO_TIMESTAMP
        private set

    fun probe(context: Context): ClipboardProbeResult {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return ClipboardProbeResult.Empty

        return try {
            if (!cm.hasPrimaryClip()) return ClipboardProbeResult.Empty
            val description = cm.primaryClipDescription ?: return ClipboardProbeResult.NonUrlSkipped

            val preCheck = evaluateDescription(
                description = description,
                sdkInt = Build.VERSION.SDK_INT,
                previousTimestamp = lastInspectedTimestamp
            )
            when (preCheck) {
                DescriptionDecision.READ_CLIP -> readPrimaryClipText(cm, description)
                DescriptionDecision.UNCHANGED -> ClipboardProbeResult.Unchanged
                DescriptionDecision.CLASSIFICATION_PENDING -> ClipboardProbeResult.ClassificationPending
                DescriptionDecision.SKIP_AND_RECORD -> {
                    val ts = readTimestamp(description, Build.VERSION.SDK_INT)
                    if (ts > 0L) lastInspectedTimestamp = ts
                    ClipboardProbeResult.NonUrlSkipped
                }
            }
        } catch (_: Exception) {
            ClipboardProbeResult.NonUrlSkipped
        }
    }

    internal enum class DescriptionDecision {
        READ_CLIP,
        UNCHANGED,
        CLASSIFICATION_PENDING,
        SKIP_AND_RECORD
    }

    internal fun evaluateDescription(
        description: ClipDescription,
        sdkInt: Int,
        previousTimestamp: Long
    ): DescriptionDecision {
        val hasTextMime = description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
            description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) ||
            description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)
        if (!hasTextMime) return DescriptionDecision.SKIP_AND_RECORD

        if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
            val isSensitive = description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
            if (isSensitive) return DescriptionDecision.SKIP_AND_RECORD
        }

        val timestamp = readTimestamp(description, sdkInt)
        if (timestamp > 0L && timestamp == previousTimestamp) {
            return DescriptionDecision.UNCHANGED
        }

        if (sdkInt >= Build.VERSION_CODES.S) {
            return evaluateClassification(
                classificationStatus = description.classificationStatus,
                urlConfidence = if (description.classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE) {
                    description.getConfidenceScore(TextClassifier.TYPE_URL)
                } else {
                    0f
                }
            )
        }

        return DescriptionDecision.READ_CLIP
    }

    internal fun evaluateClassification(
        classificationStatus: Int,
        urlConfidence: Float
    ): DescriptionDecision {
        return when (classificationStatus) {
            ClipDescription.CLASSIFICATION_NOT_COMPLETE -> DescriptionDecision.CLASSIFICATION_PENDING
            ClipDescription.CLASSIFICATION_COMPLETE -> {
                if (urlConfidence >= URL_CONFIDENCE_THRESHOLD) {
                    DescriptionDecision.READ_CLIP
                } else {
                    DescriptionDecision.SKIP_AND_RECORD
                }
            }
            else -> {
                // On Android 12+ devices where TextClassifier is unsupported/disabled,
                // skip background reads so the OS never shows "VIDOX pasted from clipboard"
                // for ordinary copied text. The manual Paste button remains fully operational.
                DescriptionDecision.SKIP_AND_RECORD
            }
        }
    }

    private fun readPrimaryClipText(
        cm: ClipboardManager,
        description: ClipDescription
    ): ClipboardProbeResult {
        val timestamp = readTimestamp(description, Build.VERSION.SDK_INT)
        if (timestamp > 0L) lastInspectedTimestamp = timestamp

        val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
            ?: return ClipboardProbeResult.Empty
        val text = item.text?.toString()
            ?: item.uri?.toString()
            ?: return ClipboardProbeResult.NonUrlSkipped

        return if (text.isBlank()) {
            ClipboardProbeResult.Empty
        } else {
            ClipboardProbeResult.CandidateText(text = text, timestamp = timestamp)
        }
    }

    private fun readTimestamp(description: ClipDescription, sdkInt: Int): Long {
        return if (sdkInt >= Build.VERSION_CODES.O) description.timestamp else NO_TIMESTAMP
    }

    fun reset() {
        lastInspectedTimestamp = NO_TIMESTAMP
    }

    companion object {
        const val NO_TIMESTAMP = 0L
        const val URL_CONFIDENCE_THRESHOLD = 0.5f
    }
}
