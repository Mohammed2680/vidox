package com.example.domain.model

import java.net.URI

/**
 * Single source of truth for detecting YouTube URLs across all input methods
 * and presenting the standardized Unsupported Platform notification.
 */
object YouTubeUrlPolicy {

    const val UNSUPPORTED_TITLE_EN = "Unsupported Platform"
    const val UNSUPPORTED_MESSAGE_EN =
        "VIDOX does not currently support YouTube links due to restrictions and policies imposed by the YouTube platform. Please use a link from one of the supported platforms."

    const val UNSUPPORTED_TITLE_AR = "❗منصة غير مدعومة"
    const val UNSUPPORTED_MESSAGE_AR =
        "لا يدعم VIDOX حاليًا روابط يوتيوب بسبب القيود والسياسات التي تفرضها منصة يوتيوب. يُرجى استخدام رابط من إحدى المنصات المدعومة"

    private val YOUTUBE_HOSTS = setOf(
        "youtube.com",
        "youtu.be",
        "youtube-nocookie.com",
        "googlevideo.com"
    )

    // Matches explicit or scheme-less YouTube URLs anywhere inside pasted/shared text,
    // without falsely matching unrelated search URLs like google.com/search?q=youtube.com.
    private val YOUTUBE_TEXT_REGEX = Regex(
        pattern = """(?<![\w@./:-])(?:https?://)?(?:(?:www|m|music|gaming|tv|studio|kids)\.)?(?:youtube\.com|youtu\.be|youtube-nocookie\.com)(?::\d+)?(?:/[^\s<>"'{}|\\^`\[\]]*|\?[^\s<>"'{}|\\^`\[\]]*)?""",
        option = RegexOption.IGNORE_CASE
    )

    fun title(isArabic: Boolean): String = if (isArabic) UNSUPPORTED_TITLE_AR else UNSUPPORTED_TITLE_EN

    fun message(isArabic: Boolean): String = if (isArabic) UNSUPPORTED_MESSAGE_AR else UNSUPPORTED_MESSAGE_EN

    fun isUnsupportedYouTubeMessage(message: String): Boolean {
        return message == UNSUPPORTED_MESSAGE_EN ||
            message == UNSUPPORTED_MESSAGE_AR ||
            message.contains("does not currently support YouTube", ignoreCase = true) ||
            message.contains("لا يدعم VIDOX حاليًا روابط يوتيوب", ignoreCase = true) ||
            message.contains("لا يدعم تطبيق VIDOX روابط YouTube", ignoreCase = true) ||
            message.contains("غير مدعوم حالياً") ||
            message.contains("not currently supported", ignoreCase = true)
    }

    /**
     * Returns true when [rawInput] is or contains a YouTube URL (full or scheme-less,
     * including watch, shorts, live, embed, music, m.youtube.com, www.youtube.com, and youtu.be).
     */
    fun containsYouTubeUrl(rawInput: String?): Boolean {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isEmpty()) return false

        // 1. Direct host check for clean single URLs
        if (isYouTubeHostUrl(trimmed)) return true

        // 2. Scan embedded URLs inside shared/pasted text snippets
        return YOUTUBE_TEXT_REGEX.findAll(trimmed).any { match ->
            val candidate = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'', '>')
            val precededByQuery = match.range.first > 0 && trimmed[match.range.first - 1] == '='
            !precededByQuery && isYouTubeHostUrl(candidate)
        }
    }

    /**
     * Extracts the first YouTube URL snippet if [rawInput] contains one, or null otherwise.
     */
    fun extractYouTubeUrl(rawInput: String?): String? {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return YOUTUBE_TEXT_REGEX.findAll(trimmed)
            .map { match ->
                val raw = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'', '>')
                val precededByQuery = match.range.first > 0 && trimmed[match.range.first - 1] == '='
                if (precededByQuery) "" else raw
            }
            .firstOrNull { candidate ->
                candidate.isNotBlank() && isYouTubeHostUrl(candidate)
            }
    }

    private fun isYouTubeHostUrl(candidate: String): Boolean {
        val withScheme = if (candidate.contains("://")) candidate else "https://$candidate"
        val host = try {
            URI(withScheme).host?.lowercase()?.trimEnd('.')
        } catch (_: Exception) {
            null
        } ?: run {
            val afterScheme = withScheme.substringAfter("://", "")
            val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            if (authority.contains('@')) return false
            authority.substringBefore(':').lowercase().trimEnd('.')
        }
        if (host.isBlank()) return false
        return YOUTUBE_HOSTS.any { domain -> host == domain || host.endsWith(".$domain") }
    }
}
