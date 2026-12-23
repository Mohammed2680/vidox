package com.example.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.IntentCompat
import java.io.File
import java.util.Locale

data class ExternalVideoRequest(
    val uri: Uri,
    val title: String,
    val mimeType: String?,
    val hasPersistablePermission: Boolean
)

enum class ExternalVideoErrorReason {
    UNSUPPORTED_FORMAT,
    INVALID_OR_BLOCKED_URI,
    UNREADABLE_OR_PERMISSION_DENIED
}

sealed class ExternalVideoResolveResult {
    data object Ignored : ExternalVideoResolveResult()
    data class Success(val request: ExternalVideoRequest) : ExternalVideoResolveResult()
    data class Error(val reason: ExternalVideoErrorReason, val detail: String? = null) : ExternalVideoResolveResult()
}

/**
 * Safely resolves incoming Android [Intent.ACTION_SEND] and [Intent.ACTION_VIEW] intents
 * pointing to local/device video files (`content://` or `file://`) using ContentResolver and SAF
 * without requesting broad storage permissions or copying the file.
 */
object ExternalVideoIntentResolver {

    private val KNOWN_VIDEO_EXTENSIONS = setOf(
        "mp4", "m4v", "mkv", "webm", "mov", "3gp", "3gpp", "avi", "ts", "mts", "m2ts", "flv", "wmv", "ogv", "mpg", "mpeg"
    )

    private val EXTENSION_TO_MIME = mapOf(
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
        "mov" to "video/quicktime",
        "3gp" to "video/3gpp",
        "3gpp" to "video/3gpp",
        "avi" to "video/x-msvideo",
        "ts" to "video/mp2t",
        "mts" to "video/mp2t",
        "m2ts" to "video/mp2t",
        "flv" to "video/x-flv",
        "wmv" to "video/x-ms-wmv",
        "ogv" to "video/ogg",
        "mpg" to "video/mpeg",
        "mpeg" to "video/mpeg"
    )

    fun resolve(context: Context, intent: Intent?): ExternalVideoResolveResult {
        if (intent == null) return ExternalVideoResolveResult.Ignored
        val action = intent.action ?: return ExternalVideoResolveResult.Ignored
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_VIEW) {
            return ExternalVideoResolveResult.Ignored
        }

        // Preserve existing text/plain URL-sharing flow untouched
        if (action == Intent.ACTION_SEND && intent.type.equals("text/plain", ignoreCase = true)) {
            return ExternalVideoResolveResult.Ignored
        }

        val uri = extractMediaUri(intent, action)
            ?: return if (looksLikeVideoIntentType(intent.type)) {
                ExternalVideoResolveResult.Error(ExternalVideoErrorReason.UNREADABLE_OR_PERMISSION_DENIED)
            } else {
                ExternalVideoResolveResult.Ignored
            }

        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "content" && scheme != "file") {
            return if (looksLikeVideoIntentType(intent.type)) {
                ExternalVideoResolveResult.Error(ExternalVideoErrorReason.INVALID_OR_BLOCKED_URI)
            } else {
                ExternalVideoResolveResult.Ignored
            }
        }

        // Prevent external apps from tricking VIDOX into opening its own private storage/vault/database files
        if (isInternalAppPrivateUri(context, uri)) {
            return ExternalVideoResolveResult.Error(ExternalVideoErrorReason.INVALID_OR_BLOCKED_URI)
        }

        val hasPersistablePermission = if (scheme == "content") {
            tryTakePersistableReadPermission(context, uri, intent.flags)
        } else {
            false
        }

        val displayName = queryDisplayName(context, uri)
        val resolvedMime = resolveMimeType(context, uri, intent.type, displayName)

        if (!isPlayableVideoCandidate(resolvedMime, intent.type, displayName, uri)) {
            return ExternalVideoResolveResult.Error(
                reason = ExternalVideoErrorReason.UNSUPPORTED_FORMAT,
                detail = resolvedMime
            )
        }

        if (scheme == "file") {
            val path = uri.path
            if (path.isNullOrBlank()) {
                return ExternalVideoResolveResult.Error(ExternalVideoErrorReason.INVALID_OR_BLOCKED_URI)
            }
            val file = File(path)
            if (!file.exists()) {
                return ExternalVideoResolveResult.Error(ExternalVideoErrorReason.UNREADABLE_OR_PERMISSION_DENIED)
            }
        }

        val title = displayName
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: defaultVideoTitle(context)

        return ExternalVideoResolveResult.Success(
            ExternalVideoRequest(
                uri = uri,
                title = title,
                mimeType = normalizeMimeTypeForPlayer(resolvedMime, displayName, uri),
                hasPersistablePermission = hasPersistablePermission
            )
        )
    }

    fun localizedErrorMessage(reason: ExternalVideoErrorReason, isArabic: Boolean): String {
        return when (reason) {
            ExternalVideoErrorReason.UNSUPPORTED_FORMAT -> if (isArabic) {
                "تنسيق الفيديو غير مدعوم للتشغيل داخل VIDOX"
            } else {
                "This video format is not supported for playback in VIDOX"
            }
            ExternalVideoErrorReason.INVALID_OR_BLOCKED_URI -> if (isArabic) {
                "رابط ملف الفيديو غير صالح أو غير مسموح بفتحه"
            } else {
                "This video URI is invalid or cannot be opened"
            }
            ExternalVideoErrorReason.UNREADABLE_OR_PERMISSION_DENIED -> if (isArabic) {
                "تعذر الوصول إلى ملف الفيديو. تأكد من توفر الملف ومنح صلاحية القراءة."
            } else {
                "Unable to access the video file. Make sure the file exists and read access is granted."
            }
        }
    }

    fun normalizeMimeTypeForPlayer(
        mimeType: String?,
        displayName: String? = null,
        uri: Uri? = null
    ): String? {
        val raw = mimeType?.trim()?.lowercase(Locale.ROOT)
        if (!raw.isNullOrBlank() && raw != "video/*" && raw != "application/octet-stream" && raw != "*/*") {
            return when (raw) {
                "application/x-matroska", "video/mkv" -> "video/x-matroska"
                "audio/webm" -> "video/webm"
                else -> raw
            }
        }
        val ext = extractExtension(displayName) ?: extractExtension(uri?.lastPathSegment)
        return ext?.let { EXTENSION_TO_MIME[it] }
    }

    private fun extractMediaUri(intent: Intent, action: String): Uri? {
        return if (action == Intent.ACTION_VIEW) {
            intent.data ?: firstClipUri(intent)
        } else {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: firstClipUri(intent)
                ?: intent.data
        }
    }

    private fun firstClipUri(intent: Intent): Uri? {
        val clip = intent.clipData ?: return null
        if (clip.itemCount <= 0) return null
        return clip.getItemAt(0)?.uri
    }

    private fun tryTakePersistableReadPermission(context: Context, uri: Uri, flags: Int): Boolean {
        val hasRead = (flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        val hasPersistable = (flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0
        if (!hasRead || !hasPersistable) return false
        return try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun isInternalAppPrivateUri(context: Context, uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if (scheme == "file") {
            val path = uri.path ?: return true
            return try {
                val canonical = File(path).canonicalPath
                val blockedDirs = listOfNotNull(
                    context.filesDir,
                    context.cacheDir,
                    context.noBackupFilesDir,
                    context.dataDir
                ).mapNotNull {
                    try {
                        it.canonicalPath
                    } catch (_: Exception) {
                        null
                    }
                }
                blockedDirs.any { dir ->
                    canonical == dir || canonical.startsWith("$dir${File.separator}")
                }
            } catch (_: Exception) {
                true
            }
        }
        return false
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall back to URI last path segment below
            }
        }
        val segment = uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
        return segment?.takeIf { it.isNotBlank() }
    }

    private fun resolveMimeType(
        context: Context,
        uri: Uri,
        intentType: String?,
        displayName: String?
    ): String? {
        val resolverType = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() && it != "*/*" && it != "video/*" }

        if (resolverType != null && resolverType != "application/octet-stream") {
            return resolverType
        }

        val cleanedIntentType = intentType?.trim()?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it != "*/*" && it != "video/*" && it != "application/octet-stream" }
        if (cleanedIntentType != null) {
            return cleanedIntentType
        }

        val ext = extractExtension(displayName) ?: extractExtension(uri.lastPathSegment)
        if (ext != null) {
            EXTENSION_TO_MIME[ext]?.let { return it }
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.lowercase(Locale.ROOT)?.let { return it }
        }

        return resolverType ?: intentType?.trim()?.lowercase(Locale.ROOT)
    }

    private fun isPlayableVideoCandidate(
        resolvedMime: String?,
        intentType: String?,
        displayName: String?,
        uri: Uri
    ): Boolean {
        val mime = resolvedMime?.lowercase(Locale.ROOT).orEmpty()
        if (mime.startsWith("video/") || mime == "application/x-matroska") {
            return true
        }
        if (mime.isNotBlank() && mime != "application/octet-stream" && mime != "*/*") {
            // Clearly non-video MIME such as image/*, text/*, application/pdf
            return false
        }
        val ext = extractExtension(displayName) ?: extractExtension(uri.lastPathSegment)
        if (ext != null && ext in KNOWN_VIDEO_EXTENSIONS) {
            return true
        }
        return looksLikeVideoIntentType(intentType)
    }

    private fun looksLikeVideoIntentType(mime: String?): Boolean {
        val normalized = mime?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return normalized.startsWith("video/") || normalized == "application/x-matroska"
    }

    private fun extractExtension(name: String?): String? {
        if (name.isNullOrBlank()) return null
        val cleaned = name.substringBefore('?').substringBefore('#')
        val dot = cleaned.lastIndexOf('.')
        if (dot <= 0 || dot >= cleaned.lastIndex) return null
        return cleaned.substring(dot + 1).lowercase(Locale.ROOT)
    }

    private fun defaultVideoTitle(context: Context): String {
        val isArabic = Locale.getDefault().language.startsWith("ar", ignoreCase = true)
        return if (isArabic) "فيديو" else "Video"
    }
}
