package com.example.player.music

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import java.io.File
import java.util.Locale

data class ResolvedExternalAudio(
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String?,
    val formatLabel: String,
    val sizeBytes: Long,
    val hasEmbeddedArt: Boolean
) {
    fun toMusicTrack(): MusicTrack = MusicTrack(
        id = "intent_${uri.toString().hashCode()}",
        uri = uri.toString(),
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        mimeType = mimeType,
        formatLabel = formatLabel,
        source = MusicTrackSource.DEVICE_INTENT,
        sizeBytes = sizeBytes,
        dateAddedMs = System.currentTimeMillis(),
        hasEmbeddedArt = hasEmbeddedArt
    )
}

/**
 * Safely resolves incoming ACTION_SEND / ACTION_VIEW intents for local audio files
 * directly from content:// or file:// URIs without copying or requesting broad storage permissions.
 */
object ExternalAudioIntentResolver {

    val SUPPORTED_EXTENSIONS: Set<String> = setOf(
        "mp3", "wav", "flac", "aac", "m4a", "ogg", "opus", "wma",
        "oga", "amr", "3ga", "mpga", "aiff", "aif", "m4b", "webm"
    )

    val SUPPORTED_MIME_TYPES: Set<String> = setOf(
        "application/ogg",
        "application/x-ogg",
        "application/x-flac",
        "application/flac",
        "audio/x-ms-wma",
        "audio/wma",
        "audio/opus",
        "audio/ogg",
        "audio/flac",
        "audio/mpeg",
        "audio/mp3",
        "audio/mp4",
        "audio/m4a",
        "audio/x-m4a",
        "audio/aac",
        "audio/x-aac",
        "audio/wav",
        "audio/x-wav",
        "audio/wave",
        "audio/vnd.wave",
        "audio/3gpp",
        "audio/amr"
    )

    val DOCUMENT_PICKER_MIME_TYPES: Array<String> = arrayOf(
        "audio/*",
        "application/ogg",
        "application/x-flac",
        "audio/x-ms-wma",
        "audio/opus"
    )

    fun isAudioMimeOrExtension(mimeType: String?, nameOrUri: String?): Boolean {
        val normalizedMime = mimeType?.trim()?.lowercase(Locale.ROOT)
        if (!normalizedMime.isNullOrEmpty()) {
            if (normalizedMime.startsWith("audio/")) return true
            if (normalizedMime in SUPPORTED_MIME_TYPES) return true
            // Ignore explicit non-audio types like video/* or text/plain
            if (normalizedMime != "*/*" && normalizedMime != "application/octet-stream") {
                return false
            }
        }
        val ext = extractExtension(nameOrUri)
        return ext != null && ext in SUPPORTED_EXTENSIONS
    }

    fun resolve(context: Context, intent: Intent?): ResolvedExternalAudio? {
        if (intent == null) return null
        val action = intent.action ?: return null
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_VIEW) return null

        val rawUri: Uri = when (action) {
            Intent.ACTION_VIEW -> intent.data ?: extractClipDataUri(intent)
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: extractClipDataUri(intent)
            }
            else -> null
        } ?: return null

        val scheme = rawUri.scheme?.lowercase(Locale.ROOT)
        if (scheme != ContentResolver.SCHEME_CONTENT && scheme != ContentResolver.SCHEME_FILE) {
            return null
        }

        // Security: block file:// URIs pointing inside this app's private data directory.
        if (scheme == ContentResolver.SCHEME_FILE && isInsideAppPrivateDir(context, rawUri)) {
            return null
        }

        val resolver = context.contentResolver
        val reportedMime = runCatching { resolver.getType(rawUri) }.getOrNull()
        val intentMime = intent.type
        val queryMeta = queryOpenableMetadata(resolver, rawUri)
        val candidateName = queryMeta.displayName ?: rawUri.lastPathSegment
        val effectiveMime = normalizeAudioMime(reportedMime, intentMime, candidateName)

        if (!isAudioMimeOrExtension(effectiveMime ?: reportedMime ?: intentMime, candidateName)) {
            return null
        }

        // Attempt to keep read permission across restarts if the source grants persistable rights.
        val hasRead = (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0
        val hasPersistable = (intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0
        if (scheme == ContentResolver.SCHEME_CONTENT && hasRead && hasPersistable) {
            runCatching {
                resolver.takePersistableUriPermission(rawUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val embedded = extractEmbeddedMetadata(context, rawUri)
        val fallbackTitle = cleanDisplayTitle(candidateName) ?: "Audio"
        val formatLabel = formatLabelFor(effectiveMime, candidateName)

        return ResolvedExternalAudio(
            uri = rawUri,
            title = embedded.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            artist = embedded.artist.orEmpty(),
            album = embedded.album.orEmpty(),
            durationMs = embedded.durationMs.coerceAtLeast(0L),
            mimeType = effectiveMime,
            formatLabel = formatLabel,
            sizeBytes = queryMeta.sizeBytes.coerceAtLeast(0L),
            hasEmbeddedArt = embedded.hasArt
        )
    }

    fun normalizeAudioMime(
        resolverMime: String?,
        intentMime: String?,
        nameOrUri: String?
    ): String? {
        val candidates = listOf(resolverMime, intentMime)
            .mapNotNull { it?.trim()?.lowercase(Locale.ROOT)?.takeIf { s -> s.isNotEmpty() } }

        for (mime in candidates) {
            if (mime.startsWith("audio/") && mime != "audio/*") return mime
            if (mime in SUPPORTED_MIME_TYPES) return mime
        }

        return when (extractExtension(nameOrUri)) {
            "mp3", "mpga" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "flac" -> "audio/flac"
            "aac" -> "audio/aac"
            "m4a", "m4b" -> "audio/mp4"
            "ogg", "oga" -> "audio/ogg"
            "opus" -> "audio/opus"
            "wma" -> "audio/x-ms-wma"
            "amr" -> "audio/amr"
            "3ga" -> "audio/3gpp"
            "aif", "aiff" -> "audio/aiff"
            "webm" -> "audio/webm"
            else -> candidates.firstOrNull { it.startsWith("audio/") }
        }
    }

    fun formatLabelFor(mimeType: String?, nameOrUri: String?): String {
        val ext = extractExtension(nameOrUri)
        if (!ext.isNullOrBlank() && ext in SUPPORTED_EXTENSIONS) {
            return ext.uppercase(Locale.ROOT)
        }
        return when (mimeType?.lowercase(Locale.ROOT)) {
            "audio/mpeg", "audio/mp3" -> "MP3"
            "audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "WAV"
            "audio/flac", "application/x-flac", "application/flac" -> "FLAC"
            "audio/aac", "audio/x-aac" -> "AAC"
            "audio/mp4", "audio/m4a", "audio/x-m4a" -> "M4A"
            "audio/ogg", "application/ogg", "application/x-ogg" -> "OGG"
            "audio/opus" -> "OPUS"
            "audio/x-ms-wma", "audio/wma" -> "WMA"
            else -> "AUDIO"
        }
    }

    fun extractExtension(nameOrUri: String?): String? {
        if (nameOrUri.isNullOrBlank()) return null
        val cleaned = nameOrUri.substringBefore('?').substringBefore('#')
        val lastDot = cleaned.lastIndexOf('.')
        val lastSlash = cleaned.lastIndexOf('/')
        if (lastDot <= lastSlash || lastDot == cleaned.lastIndex) return null
        return cleaned.substring(lastDot + 1).lowercase(Locale.ROOT)
    }

    fun cleanDisplayTitle(nameOrUri: String?): String? {
        if (nameOrUri.isNullOrBlank()) return null
        val decoded = Uri.decode(nameOrUri)
        val segment = decoded.substringAfterLast('/').substringAfterLast(':')
        val stripped = segment.substringBeforeLast('.').trim()
        return stripped.takeIf { it.isNotEmpty() } ?: segment.trim().takeIf { it.isNotEmpty() }
    }

    internal data class OpenableMeta(val displayName: String?, val sizeBytes: Long)
    internal data class EmbeddedAudioMeta(
        val title: String?,
        val artist: String?,
        val album: String?,
        val durationMs: Long,
        val hasArt: Boolean
    )

    internal fun queryOpenableMetadata(resolver: ContentResolver, uri: Uri): OpenableMeta {
        var displayName: String? = null
        var sizeBytes = 0L
        runCatching {
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        }
        return OpenableMeta(displayName, sizeBytes)
    }

    internal fun extractEmbeddedMetadata(context: Context, uri: Uri): EmbeddedAudioMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val hasArt = runCatching { retriever.embeddedPicture != null }.getOrDefault(false)
            EmbeddedAudioMeta(title, artist, album, duration, hasArt)
        } catch (_: Throwable) {
            EmbeddedAudioMeta(null, null, null, 0L, false)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractClipDataUri(intent: Intent): Uri? {
        val clipData = intent.clipData ?: return null
        return if (clipData.itemCount > 0) clipData.getItemAt(0)?.uri else null
    }

    private fun isInsideAppPrivateDir(context: Context, uri: Uri): Boolean {
        val path = uri.path ?: return false
        return runCatching {
            val targetCanonical = File(path).canonicalPath
            val privateRoots = listOfNotNull(
                context.filesDir?.parentFile?.canonicalPath,
                context.dataDir?.canonicalPath
            )
            privateRoots.any { root ->
                targetCanonical == root || targetCanonical.startsWith("$root${File.separator}")
            }
        }.getOrDefault(true)
    }
}
