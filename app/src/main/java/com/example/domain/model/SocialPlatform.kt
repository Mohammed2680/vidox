package com.example.domain.model

import androidx.compose.ui.graphics.Color

enum class SocialPlatform(
    val arabicName: String,
    val englishName: String,
    val accentColor: Color,
    val domains: List<String>,
    val isDownloadSupported: Boolean = true
) {
    TIKTOK(
        arabicName = "تيك توك",
        englishName = "TikTok",
        accentColor = Color(0xFF00F2EA),
        domains = listOf("tiktok.com", "vm.tiktok.com", "vt.tiktok.com")
    ),
    INSTAGRAM(
        arabicName = "إنستغرام",
        englishName = "Instagram",
        accentColor = Color(0xFFE1306C),
        domains = listOf("instagram.com", "instagr.am")
    ),
    YOUTUBE(
        arabicName = "يوتيوب",
        englishName = "YouTube",
        accentColor = Color(0xFFFF3B30),
        domains = listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "music.youtube.com"),
        isDownloadSupported = false
    ),
    X_TWITTER(
        arabicName = "منصة X",
        englishName = "X / Twitter",
        accentColor = Color(0xFF38BDF8),
        domains = listOf("x.com", "twitter.com", "t.co", "fxtwitter.com", "vxtwitter.com")
    ),
    FACEBOOK(
        arabicName = "فيسبوك",
        englishName = "Facebook",
        accentColor = Color(0xFF1877F2),
        domains = listOf("facebook.com", "fb.watch", "fb.com")
    ),
    REDDIT(
        arabicName = "ريديت",
        englishName = "Reddit",
        accentColor = Color(0xFFFF5700),
        domains = listOf("reddit.com", "redd.it", "v.redd.it")
    ),
    THREADS(
        arabicName = "ثريدز",
        englishName = "Threads",
        accentColor = Color(0xFFA78BFA),
        domains = listOf("threads.net", "threads.com")
    ),
    PINTEREST(
        arabicName = "بنترست",
        englishName = "Pinterest",
        accentColor = Color(0xFFE60023),
        domains = listOf("pinterest.com", "pin.it")
    ),
    SNAPCHAT(
        arabicName = "سناب شات",
        englishName = "Snapchat",
        accentColor = Color(0xFFFACC15),
        domains = listOf("snapchat.com", "t.snapchat.com")
    ),
    DIRECT(
        arabicName = "رابط مباشر",
        englishName = "Direct",
        accentColor = Color(0xFF00E5A3),
        domains = emptyList()
    );

    companion object {
        val supportedForDownload: List<SocialPlatform>
            get() = entries.filter { it != DIRECT && it.isDownloadSupported }

        fun detectFromUrl(url: String): SocialPlatform {
            val host = extractHost(url) ?: return DIRECT
            return entries.firstOrNull { platform ->
                platform.domains.any { domain ->
                    host == domain || host.endsWith(".$domain")
                }
            } ?: DIRECT
        }

        private fun extractHost(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            val parsedHost = try {
                java.net.URI(withScheme).host?.lowercase()
            } catch (_: Exception) {
                null
            }
            if (!parsedHost.isNullOrBlank()) return parsedHost

            val afterScheme = withScheme.substringAfter("://", "")
            val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
            if (authority.contains('@')) return null
            val hostOnly = authority.substringBefore(':').lowercase().trimEnd('.')
            return hostOnly.takeIf { it.isNotBlank() && !it.contains(' ') }
        }
    }
}
