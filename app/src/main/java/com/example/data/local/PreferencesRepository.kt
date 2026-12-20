package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.util.Locale

private val Context.safiDataStore: DataStore<Preferences> by preferencesDataStore(name = "safi_prefs")

enum class AppLanguage(val arabicLabel: String, val englishLabel: String) {
    SYSTEM("تلقائي (لغة الجهاز)", "Automatic (device language)"),
    ARABIC("العربية", "Arabic"),
    ENGLISH("English", "English");

    val isArabic: Boolean
        get() = when (this) {
            SYSTEM -> Locale.getDefault().language.startsWith("ar", ignoreCase = true)
            ARABIC -> true
            ENGLISH -> false
        }

    fun resolve(systemLocale: Locale): AppLanguage = when (this) {
        SYSTEM -> if (systemLocale.language.startsWith("ar", ignoreCase = true)) ARABIC else ENGLISH
        ARABIC, ENGLISH -> this
    }
}

enum class PreferredQuality(val arabicLabel: String, val englishLabel: String) {
    AUTO_BEST("تلقائي (أفضل توازن للجودة والحجم)", "Auto (Best balance between quality and file size)"),
    HD_1080("أعلى جودة (1080p)", "Highest Quality (1080p)"),
    SD_720("جودة متوسطة (720p)", "Medium Quality (720p)"),
    SD_480("توفير البيانات (480p)", "Data Saver (480p)"),
    SD_360("جودة منخفضة (360p)", "Low Quality (360p)"),
    AUDIO_MP3("صوت فقط (MP3 / M4A)", "Audio Only (MP3 / M4A)")
}

enum class AppThemeMode(
    val arabicLabel: String,
    val englishLabel: String
) {
    SYSTEM("افتراضي النظام", "System Default"),
    LIGHT("فاتح", "Light"),
    DARK("داكن", "Dark")
}

data class UserPreferences(
    val language: AppLanguage = AppLanguage.SYSTEM,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val preferredQuality: PreferredQuality = PreferredQuality.AUTO_BEST,
    val preferredMaxSizeMb: Int = 0, // 0 = no size limit
    val saveSubfolder: String = "VIDOX",
    val downloadTreeUri: String? = null,
    val downloadFolderName: String = "VIDOX",
    val downloadFolderDisplayPath: String = "Internal Storage/Download/VIDOX/",
    val maxConcurrentDownloads: Int = 2,
    val wifiOnlyDownload: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val autoClipboardDetection: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val autoEnterPip: Boolean = true,
    val backgroundAudioPlay: Boolean = true,
    val vaultPinHash: String? = null,
    val biometricEnabled: Boolean = true,
    // Inappropriate Content Protection (Enabled by default on install)
    val contentProtectionEnabled: Boolean = true,
    val blockAdultWebsites: Boolean = true,
    val detectNudityScenes: Boolean = true,
    val detectExplicitKeywords: Boolean = true,
    val analyzeTextAndAudio: Boolean = true,
    val scanEntireVideo: Boolean = true,
    val blocklistFeedUrl: String = DEFAULT_BLOCKLIST_FEED_URL,
    val customBlockedDomains: Set<String> = emptySet(),
    val syncedBlockedDomains: Set<String> = emptySet(),
    val blocklistLastUpdatedMs: Long = 0L,
    val blocklistVersion: Int = 1,
    val whatsappTreeUri: String? = null,
    val whatsappBusinessTreeUri: String? = null
) {
    companion object {
        const val DEFAULT_BLOCKLIST_FEED_URL =
            "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn/hosts"
    }
}

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
        val PREFERRED_MAX_SIZE_MB = intPreferencesKey("preferred_max_size_mb")
        val SAVE_SUBFOLDER = stringPreferencesKey("save_subfolder")
        val DOWNLOAD_TREE_URI = stringPreferencesKey("download_tree_uri")
        val DOWNLOAD_FOLDER_NAME = stringPreferencesKey("download_folder_name")
        val DOWNLOAD_FOLDER_DISPLAY_PATH = stringPreferencesKey("download_folder_display_path")
        val MAX_CONCURRENT = intPreferencesKey("max_concurrent_downloads")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_download")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val AUTO_CLIPBOARD = booleanPreferencesKey("auto_clipboard_detection")
        val PLAYBACK_SPEED = floatPreferencesKey("default_playback_speed")
        val AUTO_PIP = booleanPreferencesKey("auto_enter_pip")
        val BACKGROUND_AUDIO = booleanPreferencesKey("background_audio_play")
        val VAULT_PIN_HASH = stringPreferencesKey("vault_pin_hash")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val CONTENT_PROTECTION_ENABLED = booleanPreferencesKey("content_protection_enabled")
        val BLOCK_ADULT_WEBSITES = booleanPreferencesKey("block_adult_websites")
        val DETECT_NUDITY_SCENES = booleanPreferencesKey("detect_nudity_scenes")
        val DETECT_EXPLICIT_KEYWORDS = booleanPreferencesKey("detect_explicit_keywords")
        val ANALYZE_TEXT_AND_AUDIO = booleanPreferencesKey("analyze_text_and_audio")
        val SCAN_ENTIRE_VIDEO = booleanPreferencesKey("scan_entire_video")
        val BLOCKLIST_FEED_URL = stringPreferencesKey("blocklist_feed_url")
        val CUSTOM_BLOCKED_DOMAINS = stringPreferencesKey("custom_blocked_domains")
        val SYNCED_BLOCKED_DOMAINS = stringPreferencesKey("synced_blocked_domains")
        val BLOCKLIST_LAST_UPDATED_MS = androidx.datastore.preferences.core.longPreferencesKey("blocklist_last_updated_ms")
        val BLOCKLIST_VERSION = intPreferencesKey("blocklist_version")
        val WHATSAPP_TREE_URI = stringPreferencesKey("whatsapp_tree_uri")
        val WHATSAPP_BUSINESS_TREE_URI = stringPreferencesKey("whatsapp_business_tree_uri")
    }

    val preferencesFlow: Flow<UserPreferences> = context.safiDataStore.data.map { prefs ->
        val language = prefs[Keys.LANGUAGE]
            ?.let { name -> AppLanguage.entries.firstOrNull { it.name == name } }
            ?: AppLanguage.SYSTEM
        val theme = prefs[Keys.THEME_MODE]
            ?.let { name -> AppThemeMode.entries.firstOrNull { it.name == name } }
            ?: AppThemeMode.SYSTEM
        val quality = prefs[Keys.PREFERRED_QUALITY]
            ?.let { name -> PreferredQuality.entries.firstOrNull { it.name == name } }
            ?: PreferredQuality.AUTO_BEST

        val customDomains = prefs[Keys.CUSTOM_BLOCKED_DOMAINS]
            ?.split('\n')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()

        val syncedDomains = prefs[Keys.SYNCED_BLOCKED_DOMAINS]
            ?.split('\n')
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: emptySet()

        val folderName = prefs[Keys.DOWNLOAD_FOLDER_NAME]?.takeIf { it.isNotBlank() } ?: "VIDOX"
        val displayPath = prefs[Keys.DOWNLOAD_FOLDER_DISPLAY_PATH]?.takeIf { it.isNotBlank() }
            ?: "Internal Storage/Download/VIDOX/"

        UserPreferences(
            language = language,
            themeMode = theme,
            preferredQuality = quality,
            preferredMaxSizeMb = prefs[Keys.PREFERRED_MAX_SIZE_MB] ?: 0,
            saveSubfolder = folderName,
            downloadTreeUri = prefs[Keys.DOWNLOAD_TREE_URI]?.takeIf { it.isNotBlank() },
            downloadFolderName = folderName,
            downloadFolderDisplayPath = displayPath,
            maxConcurrentDownloads = (prefs[Keys.MAX_CONCURRENT] ?: 2).coerceIn(1, 5),
            wifiOnlyDownload = prefs[Keys.WIFI_ONLY] ?: false,
            // Notifications, automatic clipboard detection, PiP, and background audio remain enabled by default
            notificationsEnabled = true,
            autoClipboardDetection = true,
            defaultPlaybackSpeed = 1.0f,
            autoEnterPip = true,
            backgroundAudioPlay = true,
            vaultPinHash = prefs[Keys.VAULT_PIN_HASH],
            biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: true,
            // Content protection is permanently enabled and cannot be disabled through preferences
            contentProtectionEnabled = true,
            blockAdultWebsites = true,
            detectNudityScenes = true,
            detectExplicitKeywords = true,
            analyzeTextAndAudio = true,
            scanEntireVideo = true,
            blocklistFeedUrl = prefs[Keys.BLOCKLIST_FEED_URL] ?: UserPreferences.DEFAULT_BLOCKLIST_FEED_URL,
            customBlockedDomains = customDomains,
            syncedBlockedDomains = syncedDomains,
            blocklistLastUpdatedMs = prefs[Keys.BLOCKLIST_LAST_UPDATED_MS] ?: 0L,
            blocklistVersion = prefs[Keys.BLOCKLIST_VERSION] ?: 1,
            whatsappTreeUri = prefs[Keys.WHATSAPP_TREE_URI]?.takeIf { it.isNotBlank() },
            whatsappBusinessTreeUri = prefs[Keys.WHATSAPP_BUSINESS_TREE_URI]?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.safiDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.safiDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setPreferredQuality(quality: PreferredQuality) {
        context.safiDataStore.edit { it[Keys.PREFERRED_QUALITY] = quality.name }
    }

    suspend fun setPreferredMaxSizeMb(maxMb: Int) {
        context.safiDataStore.edit { it[Keys.PREFERRED_MAX_SIZE_MB] = maxMb.coerceAtLeast(0) }
    }

    suspend fun setSaveSubfolder(folder: String) {
        val cleaned = folder.replace(Regex("[^\\p{L}\\p{N}_\\-]"), "").trim().ifBlank { "VIDOX" }
        context.safiDataStore.edit { it[Keys.SAVE_SUBFOLDER] = cleaned }
    }

    suspend fun setDownloadTreeFolder(treeUri: String, folderName: String, displayPath: String) {
        val cleanName = folderName.trim().ifBlank { "VIDOX" }
        val cleanPath = displayPath.trim().ifBlank { "Internal Storage/$cleanName" }
        context.safiDataStore.edit {
            it[Keys.DOWNLOAD_TREE_URI] = treeUri
            it[Keys.DOWNLOAD_FOLDER_NAME] = cleanName
            it[Keys.DOWNLOAD_FOLDER_DISPLAY_PATH] = cleanPath
            it[Keys.SAVE_SUBFOLDER] = cleanName
        }
    }

    suspend fun resetDownloadFolderToDefault() {
        context.safiDataStore.edit {
            it.remove(Keys.DOWNLOAD_TREE_URI)
            it.remove(Keys.DOWNLOAD_FOLDER_NAME)
            it.remove(Keys.DOWNLOAD_FOLDER_DISPLAY_PATH)
            it[Keys.SAVE_SUBFOLDER] = "VIDOX"
        }
    }

    suspend fun setMaxConcurrentDownloads(count: Int) {
        context.safiDataStore.edit { it[Keys.MAX_CONCURRENT] = count.coerceIn(1, 5) }
    }

    suspend fun setWifiOnlyDownload(enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setNotificationsEnabled(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.NOTIFICATIONS] = true }
    }

    suspend fun setAutoClipboardDetection(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.AUTO_CLIPBOARD] = true }
    }

    suspend fun setDefaultPlaybackSpeed(@Suppress("UNUSED_PARAMETER") speed: Float) {
        context.safiDataStore.edit { it[Keys.PLAYBACK_SPEED] = 1.0f }
    }

    suspend fun setAutoEnterPip(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.AUTO_PIP] = true }
    }

    suspend fun setBackgroundAudioPlay(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.BACKGROUND_AUDIO] = true }
    }

    suspend fun setVaultPin(pin: String?) {
        context.safiDataStore.edit {
            if (pin.isNullOrBlank()) {
                it.remove(Keys.VAULT_PIN_HASH)
            } else {
                it[Keys.VAULT_PIN_HASH] = hashPin(pin)
            }
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setContentProtectionEnabled(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.CONTENT_PROTECTION_ENABLED] = true }
    }

    suspend fun setBlockAdultWebsites(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.BLOCK_ADULT_WEBSITES] = true }
    }

    suspend fun setDetectNudityScenes(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.DETECT_NUDITY_SCENES] = true }
    }

    suspend fun setDetectExplicitKeywords(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.DETECT_EXPLICIT_KEYWORDS] = true }
    }

    suspend fun setAnalyzeTextAndAudio(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.ANALYZE_TEXT_AND_AUDIO] = true }
    }

    suspend fun setScanEntireVideo(@Suppress("UNUSED_PARAMETER") enabled: Boolean) {
        context.safiDataStore.edit { it[Keys.SCAN_ENTIRE_VIDEO] = true }
    }

    suspend fun setBlocklistFeedUrl(url: String) {
        val clean = url.trim().ifBlank { UserPreferences.DEFAULT_BLOCKLIST_FEED_URL }
        context.safiDataStore.edit { it[Keys.BLOCKLIST_FEED_URL] = clean }
    }

    suspend fun addCustomBlockedDomain(domain: String) {
        val normalized = domain.trim().lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .substringBefore("?")
            .removePrefix("www.")
            .trim()
        if (normalized.isBlank() || !normalized.contains(".")) return
        context.safiDataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_BLOCKED_DOMAINS]
                ?.split('\n')
                ?.map { it.trim().lowercase() }
                ?.filter { it.isNotBlank() }
                ?.toMutableSet()
                ?: mutableSetOf()
            current.add(normalized)
            prefs[Keys.CUSTOM_BLOCKED_DOMAINS] = current.joinToString("\n")
        }
    }

    suspend fun updateSyncedBlockedDomains(domains: Set<String>, version: Int, updatedAtMs: Long) {
        context.safiDataStore.edit { prefs ->
            prefs[Keys.SYNCED_BLOCKED_DOMAINS] = domains.joinToString("\n")
            prefs[Keys.BLOCKLIST_VERSION] = version
            prefs[Keys.BLOCKLIST_LAST_UPDATED_MS] = updatedAtMs
        }
    }

    suspend fun setWhatsAppTreeUri(isBusiness: Boolean, treeUri: String?) {
        val key = if (isBusiness) Keys.WHATSAPP_BUSINESS_TREE_URI else Keys.WHATSAPP_TREE_URI
        context.safiDataStore.edit { prefs ->
            if (treeUri.isNullOrBlank()) {
                prefs.remove(key)
            } else {
                prefs[key] = treeUri
            }
        }
    }

    fun verifyPin(rawPin: String, storedHash: String?): Boolean {
        if (storedHash.isNullOrBlank()) return false
        return hashPin(rawPin) == storedHash
    }

    private fun hashPin(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
