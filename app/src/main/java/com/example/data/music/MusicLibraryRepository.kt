package com.example.data.music

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.DownloadRecordDao
import com.example.data.local.DownloadStatus
import com.example.domain.model.MediaType
import com.example.player.music.EQ_BAND_FREQUENCIES_HZ
import com.example.player.music.EqualizerPreset
import com.example.player.music.ExternalAudioIntentResolver
import com.example.player.music.MusicAudioSettings
import com.example.player.music.MusicPlaylist
import com.example.player.music.MusicRepeatMode
import com.example.player.music.MusicTrack
import com.example.player.music.MusicTrackSource
import com.example.player.music.VisualizerPalette
import com.example.player.music.VisualizerStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private val Context.musicPlayerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vidox_music_player"
)

/**
 * Local zero-permission music library & preferences store backed by DataStore and SAF.
 *
 * Persists:
 * - [MusicAudioSettings] (10-band EQ, presets, Bass/Treble, Balance, Speed/Pitch, Visualizer)
 * - SAF folder tree URIs & single audio file URIs (with persistable read permissions)
 * - User [MusicPlaylist] collections
 * - Shuffle & Repeat mode state
 *
 * Discovers local audio via MediaStore using minimal audio-only permissions
 * (READ_MEDIA_AUDIO on API 33+, READ_EXTERNAL_STORAGE capped at API 32), with optional SAF folders/files.
 * Never copies audio files and never requests READ_MEDIA_IMAGES / READ_MEDIA_VIDEO / MANAGE_EXTERNAL_STORAGE.
 */
class MusicLibraryRepository(
    private val context: Context,
    private val downloadRecordDao: DownloadRecordDao? = null
) {
    private val artworkCache = LruCache<String, Bitmap>(24)
    private val noArtworkUris = mutableSetOf<String>()

    private object Keys {
        val AUDIO_SETTINGS = stringPreferencesKey("music_audio_settings_json")
        val FOLDER_URIS = stringSetPreferencesKey("music_saf_folder_uris")
        val SINGLE_TRACK_URIS = stringSetPreferencesKey("music_saf_track_uris")
        val PLAYLISTS = stringPreferencesKey("music_playlists_json")
        val FAVORITE_TRACK_IDS = stringSetPreferencesKey("music_favorite_track_ids")
        val SHUFFLE = booleanPreferencesKey("music_shuffle_enabled")
        val REPEAT_MODE = stringPreferencesKey("music_repeat_mode")
    }

    val audioSettingsFlow: Flow<MusicAudioSettings> =
        context.musicPlayerDataStore.data.map { prefs ->
            decodeSettings(prefs[Keys.AUDIO_SETTINGS])
        }

    val folderUrisFlow: Flow<Set<String>> =
        context.musicPlayerDataStore.data.map { prefs ->
            prefs[Keys.FOLDER_URIS].orEmpty()
        }

    val singleTrackUrisFlow: Flow<Set<String>> =
        context.musicPlayerDataStore.data.map { prefs ->
            prefs[Keys.SINGLE_TRACK_URIS].orEmpty()
        }

    val playlistsFlow: Flow<List<MusicPlaylist>> =
        context.musicPlayerDataStore.data.map { prefs ->
            decodePlaylists(prefs[Keys.PLAYLISTS])
        }

    val favoriteTrackIdsFlow: Flow<Set<String>> =
        context.musicPlayerDataStore.data.map { prefs ->
            prefs[Keys.FAVORITE_TRACK_IDS].orEmpty()
        }

    val shuffleFlow: Flow<Boolean> =
        context.musicPlayerDataStore.data.map { prefs ->
            prefs[Keys.SHUFFLE] ?: false
        }

    val repeatModeFlow: Flow<MusicRepeatMode> =
        context.musicPlayerDataStore.data.map { prefs ->
            val raw = prefs[Keys.REPEAT_MODE]
            runCatching { MusicRepeatMode.valueOf(raw.orEmpty()) }.getOrDefault(MusicRepeatMode.OFF)
        }

    suspend fun saveAudioSettings(settings: MusicAudioSettings) {
        val encoded = encodeSettings(settings.normalized())
        context.musicPlayerDataStore.edit { prefs ->
            prefs[Keys.AUDIO_SETTINGS] = encoded
        }
    }

    suspend fun saveShuffle(enabled: Boolean) {
        context.musicPlayerDataStore.edit { prefs ->
            prefs[Keys.SHUFFLE] = enabled
        }
    }

    suspend fun saveRepeatMode(mode: MusicRepeatMode) {
        context.musicPlayerDataStore.edit { prefs ->
            prefs[Keys.REPEAT_MODE] = mode.name
        }
    }

    suspend fun toggleFavoriteTrack(trackId: String): Boolean {
        if (trackId.isBlank()) return false
        var nowFavorite = false
        context.musicPlayerDataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_TRACK_IDS].orEmpty().toMutableSet()
            nowFavorite = if (current.contains(trackId)) {
                current.remove(trackId)
                false
            } else {
                current.add(trackId)
                true
            }
            prefs[Keys.FAVORITE_TRACK_IDS] = current
        }
        return nowFavorite
    }

    suspend fun addFolderUri(treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val tookPermission = runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            true
        }.getOrDefault(false)
        context.musicPlayerDataStore.edit { prefs ->
            val current = prefs[Keys.FOLDER_URIS].orEmpty().toMutableSet()
            current.add(treeUri.toString())
            prefs[Keys.FOLDER_URIS] = current
        }
        tookPermission || treeUri.scheme == "content"
    }

    suspend fun removeFolderUri(treeUriString: String) {
        context.musicPlayerDataStore.edit { prefs ->
            val current = prefs[Keys.FOLDER_URIS].orEmpty().toMutableSet()
            current.remove(treeUriString)
            prefs[Keys.FOLDER_URIS] = current
        }
    }

    suspend fun addTrackUris(uris: List<Uri>) = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext
        val uriStrings = mutableListOf<String>()
        for (uri in uris) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            uriStrings.add(uri.toString())
        }
        context.musicPlayerDataStore.edit { prefs ->
            val current = prefs[Keys.SINGLE_TRACK_URIS].orEmpty().toMutableSet()
            current.addAll(uriStrings)
            prefs[Keys.SINGLE_TRACK_URIS] = current
        }
    }

    suspend fun removeTrackUri(uriString: String) {
        context.musicPlayerDataStore.edit { prefs ->
            val current = prefs[Keys.SINGLE_TRACK_URIS].orEmpty().toMutableSet()
            current.remove(uriString)
            prefs[Keys.SINGLE_TRACK_URIS] = current
        }
    }

    suspend fun createPlaylist(name: String, initialTrackIds: List<String> = emptyList()): MusicPlaylist? {
        val clean = name.trim()
        if (clean.isEmpty()) return null
        val playlist = MusicPlaylist(
            id = UUID.randomUUID().toString(),
            name = clean,
            trackIds = initialTrackIds.distinct()
        )
        context.musicPlayerDataStore.edit { prefs ->
            val list = decodePlaylists(prefs[Keys.PLAYLISTS]).toMutableList()
            list.add(playlist)
            prefs[Keys.PLAYLISTS] = encodePlaylists(list)
        }
        return playlist
    }

    suspend fun renamePlaylist(playlistId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        context.musicPlayerDataStore.edit { prefs ->
            val list = decodePlaylists(prefs[Keys.PLAYLISTS]).map {
                if (it.id == playlistId) it.copy(name = clean) else it
            }
            prefs[Keys.PLAYLISTS] = encodePlaylists(list)
        }
    }

    suspend fun deletePlaylist(playlistId: String) {
        context.musicPlayerDataStore.edit { prefs ->
            val list = decodePlaylists(prefs[Keys.PLAYLISTS]).filterNot { it.id == playlistId }
            prefs[Keys.PLAYLISTS] = encodePlaylists(list)
        }
    }

    suspend fun addTrackToPlaylist(playlistId: String, trackId: String) {
        context.musicPlayerDataStore.edit { prefs ->
            val list = decodePlaylists(prefs[Keys.PLAYLISTS]).map { pl ->
                if (pl.id == playlistId && !pl.trackIds.contains(trackId)) {
                    pl.copy(trackIds = pl.trackIds + trackId)
                } else pl
            }
            prefs[Keys.PLAYLISTS] = encodePlaylists(list)
        }
    }

    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        context.musicPlayerDataStore.edit { prefs ->
            val list = decodePlaylists(prefs[Keys.PLAYLISTS]).map { pl ->
                if (pl.id == playlistId) {
                    pl.copy(trackIds = pl.trackIds.filterNot { it == trackId })
                } else pl
            }
            prefs[Keys.PLAYLISTS] = encodePlaylists(list)
        }
    }

    fun hasAudioReadPermission(): Boolean = hasAudioReadPermission(context)

    suspend fun loadAllTracks(): List<MusicTrack> = withContext(Dispatchers.IO) {
        val prefs = context.musicPlayerDataStore.data.first()
        val folders = prefs[Keys.FOLDER_URIS].orEmpty()
        val singleUris = prefs[Keys.SINGLE_TRACK_URIS].orEmpty()
        val seenUris = mutableSetOf<String>()
        val seenContentKeys = mutableSetOf<String>()
        val result = mutableListOf<MusicTrack>()

        // 1. Primary source: automatic Android MediaStore scan when audio read permission is granted
        if (hasAudioReadPermission(context)) {
            loadMediaStoreTracks(out = result, seenUris = seenUris, seenContentKeys = seenContentKeys)
        }

        // 2. Merge completed audio downloads from VIDOX library
        if (downloadRecordDao != null) {
            val downloaded = runCatching {
                downloadRecordDao.observeAll().first()
            }.getOrDefault(emptyList())
            for (rec in downloaded) {
                if (rec.isTrashed || rec.isPrivate || rec.downloadStatus != DownloadStatus.COMPLETED) continue
                if (rec.resolvedMediaType != MediaType.AUDIO) continue
                val uriStr = rec.fileUri?.takeIf { it.isNotBlank() } ?: continue
                if (!seenUris.add(uriStr)) continue
                val extMime = ExternalAudioIntentResolver.normalizeAudioMime(null, null, "${rec.title}.${rec.extension}")
                val formatLabel = ExternalAudioIntentResolver.formatLabelFor(extMime, "${rec.title}.${rec.extension}")
                result.add(
                    MusicTrack(
                        id = "dl_${rec.id}",
                        uri = uriStr,
                        title = rec.title.ifBlank { "Audio" },
                        artist = cleanMetadataTag(rec.author),
                        album = cleanMetadataTag(rec.platform.arabicName),
                        folderName = rec.folderName.ifBlank { "VIDOX" },
                        durationMs = (rec.durationSeconds ?: 0) * 1000L,
                        mimeType = extMime,
                        formatLabel = formatLabel,
                        source = MusicTrackSource.DOWNLOADED,
                        sizeBytes = rec.fileSizeBytes,
                        dateAddedMs = rec.createdAt,
                        hasEmbeddedArt = false
                    )
                )
            }
        }

        // 3. Secondary source: optional SAF folders added manually
        for (folderStr in folders) {
            val treeUri = runCatching { Uri.parse(folderStr) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                ?: continue
            scanSafDirectory(treeUri, rootDocId, folderName = "", depth = 0, maxDepth = 4, out = result, seenUris = seenUris)
        }

        // 4. Secondary source: optional individually picked SAF tracks
        for (uriStr in singleUris) {
            if (!seenUris.add(uriStr)) continue
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            val track = buildTrackFromUri(uri, MusicTrackSource.SAF_FILE)
            if (track != null) result.add(track)
        }

        result.sortedByDescending { it.dateAddedMs }
    }

    internal fun loadMediaStoreTracks(
        out: MutableList<MusicTrack>,
        seenUris: MutableSet<String>,
        seenContentKeys: MutableSet<String>
    ) {
        val collection: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.IS_MUSIC)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Audio.Media.DATA)
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val mimeIdx = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val dateIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                val isMusicIdx = cursor.getColumnIndex(MediaStore.Audio.Media.IS_MUSIC)
                val pathIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                }

                while (cursor.moveToNext()) {
                    if (idIdx < 0 || cursor.isNull(idIdx)) continue
                    val id = cursor.getLong(idIdx)
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val durationMs = if (durIdx >= 0 && !cursor.isNull(durIdx)) cursor.getLong(durIdx) else 0L
                    val isMusic = if (isMusicIdx >= 0 && !cursor.isNull(isMusicIdx)) cursor.getInt(isMusicIdx) != 0 else true
                    val displayName = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else ""
                    val rawMime = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) cursor.getString(mimeIdx) else null
                    val rawPath = if (pathIdx >= 0 && !cursor.isNull(pathIdx)) cursor.getString(pathIdx) else ""

                    // Skip zero-byte/deleted entries and tiny notification sounds unless explicitly marked as music.
                    if (!isMusic && durationMs in 1L..3000L) continue
                    if (size == 0L && durationMs == 0L && rawMime.isNullOrBlank()) continue
                    if (!ExternalAudioIntentResolver.isAudioMimeOrExtension(rawMime, displayName.ifBlank { rawPath })) continue

                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val uriStr = contentUri.toString()
                    if (!seenUris.add(uriStr)) continue

                    val rawTitle = if (titleIdx >= 0 && !cursor.isNull(titleIdx)) cursor.getString(titleIdx) else ""
                    val rawArtist = if (artistIdx >= 0 && !cursor.isNull(artistIdx)) cursor.getString(artistIdx) else ""
                    val rawAlbum = if (albumIdx >= 0 && !cursor.isNull(albumIdx)) cursor.getString(albumIdx) else ""
                    val dateAddedSec = if (dateIdx >= 0 && !cursor.isNull(dateIdx)) cursor.getLong(dateIdx) else 0L

                    val title = cleanMetadataTag(rawTitle)
                        .ifBlank { ExternalAudioIntentResolver.cleanDisplayTitle(displayName) ?: "Audio" }
                    val artist = cleanMetadataTag(rawArtist)
                    val album = cleanMetadataTag(rawAlbum)
                    val folder = extractFolderName(rawPath)
                    val effectiveMime = ExternalAudioIntentResolver.normalizeAudioMime(rawMime, null, displayName.ifBlank { rawPath })
                    val formatLabel = ExternalAudioIntentResolver.formatLabelFor(effectiveMime, displayName.ifBlank { rawPath })
                    val contentKey = "${displayName.lowercase()}_$size"
                    seenContentKeys.add(contentKey)

                    out.add(
                        MusicTrack(
                            id = "ms_$id",
                            uri = uriStr,
                            title = title,
                            artist = artist,
                            album = album,
                            folderName = folder,
                            durationMs = durationMs.coerceAtLeast(0L),
                            mimeType = effectiveMime,
                            formatLabel = formatLabel,
                            source = MusicTrackSource.MEDIA_STORE,
                            sizeBytes = size.coerceAtLeast(0L),
                            dateAddedMs = (dateAddedSec * 1000L).coerceAtLeast(0L),
                            hasEmbeddedArt = true
                        )
                    )
                }
            }
        }
    }

    private fun scanSafDirectory(
        treeUri: Uri,
        parentDocId: String,
        folderName: String,
        depth: Int,
        maxDepth: Int,
        out: MutableList<MusicTrack>,
        seenUris: MutableSet<String>
    ) {
        if (depth > maxDepth) return
        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        }.getOrNull() ?: return

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0 && !cursor.isNull(idIdx)) cursor.getString(idIdx) else continue
                    val displayName = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx) else ""
                    val mime = if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) cursor.getString(mimeIdx) else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val modified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        scanSafDirectory(
                            treeUri = treeUri,
                            parentDocId = docId,
                            folderName = displayName.ifBlank { folderName },
                            depth = depth + 1,
                            maxDepth = maxDepth,
                            out = out,
                            seenUris = seenUris
                        )
                    } else if (ExternalAudioIntentResolver.isAudioMimeOrExtension(mime, displayName)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val uriStr = docUri.toString()
                        if (!seenUris.add(uriStr)) continue
                        val embedded = ExternalAudioIntentResolver.extractEmbeddedMetadata(context, docUri)
                        val effectiveMime = ExternalAudioIntentResolver.normalizeAudioMime(mime, null, displayName)
                        val cleanTitle = ExternalAudioIntentResolver.cleanDisplayTitle(displayName) ?: displayName.ifBlank { "Audio" }
                        val resolvedFolder = folderName.ifBlank {
                            extractFolderName(parentDocId)
                        }
                        out.add(
                            MusicTrack(
                                id = "saf_${uriStr.hashCode()}",
                                uri = uriStr,
                                title = cleanMetadataTag(embedded.title).ifBlank { cleanTitle },
                                artist = cleanMetadataTag(embedded.artist),
                                album = cleanMetadataTag(embedded.album),
                                folderName = resolvedFolder,
                                durationMs = embedded.durationMs.coerceAtLeast(0L),
                                mimeType = effectiveMime,
                                formatLabel = ExternalAudioIntentResolver.formatLabelFor(effectiveMime, displayName),
                                source = MusicTrackSource.SAF_FOLDER,
                                sizeBytes = size.coerceAtLeast(0L),
                                dateAddedMs = modified.coerceAtLeast(0L),
                                hasEmbeddedArt = embedded.hasArt
                            )
                        )
                    }
                }
            }
        }
    }

    private fun buildTrackFromUri(uri: Uri, source: MusicTrackSource): MusicTrack? {
        val resolver = context.contentResolver
        val openMeta = ExternalAudioIntentResolver.queryOpenableMetadata(resolver, uri)
        val reportedMime = runCatching { resolver.getType(uri) }.getOrNull()
        val name = openMeta.displayName ?: uri.lastPathSegment
        if (!ExternalAudioIntentResolver.isAudioMimeOrExtension(reportedMime, name)) return null
        val embedded = ExternalAudioIntentResolver.extractEmbeddedMetadata(context, uri)
        val effectiveMime = ExternalAudioIntentResolver.normalizeAudioMime(reportedMime, null, name)
        val cleanTitle = ExternalAudioIntentResolver.cleanDisplayTitle(name) ?: "Audio"
        return MusicTrack(
            id = "saf_${uri.toString().hashCode()}",
            uri = uri.toString(),
            title = embedded.title?.takeIf { it.isNotBlank() } ?: cleanTitle,
            artist = embedded.artist.orEmpty(),
            album = embedded.album.orEmpty(),
            durationMs = embedded.durationMs.coerceAtLeast(0L),
            mimeType = effectiveMime,
            formatLabel = ExternalAudioIntentResolver.formatLabelFor(effectiveMime, name),
            source = source,
            sizeBytes = openMeta.sizeBytes.coerceAtLeast(0L),
            dateAddedMs = System.currentTimeMillis(),
            hasEmbeddedArt = embedded.hasArt
        )
    }

    suspend fun loadAlbumArt(uriString: String, maxSizePx: Int = 512): Bitmap? = withContext(Dispatchers.IO) {
        if (uriString.isBlank()) return@withContext null
        synchronized(artworkCache) {
            artworkCache.get(uriString)?.let { return@withContext it }
            if (noArtworkUris.contains(uriString)) return@withContext null
        }

        val retriever = MediaMetadataRetriever()
        val bitmap: Bitmap? = try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file" && uri.path != null && !File(uri.path!!).exists()) {
                null
            } else {
                retriever.setDataSource(context, uri)
                val artBytes = retriever.embeddedPicture
                if (artBytes != null && artBytes.isNotEmpty()) {
                    decodeSampledBitmap(artBytes, maxSizePx)
                } else null
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }

        synchronized(artworkCache) {
            if (bitmap != null) {
                artworkCache.put(uriString, bitmap)
            } else {
                noArtworkUris.add(uriString)
            }
        }
        bitmap
    }

    private fun decodeSampledBitmap(bytes: ByteArray, reqSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var inSampleSize = 1
        val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
        if (maxDim > reqSize) {
            val half = maxDim / 2
            while ((half / inSampleSize) >= reqSize) {
                inSampleSize *= 2
            }
        }
        val opts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull()
    }

    companion object {
        fun requiredAudioReadPermission(): String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }

        fun hasAudioReadPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                requiredAudioReadPermission()
            ) == PackageManager.PERMISSION_GRANTED

        fun cleanMetadataTag(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.equals("<unknown>", ignoreCase = true) ||
                trimmed.equals("unknown", ignoreCase = true)
            ) "" else trimmed
        }

        fun extractFolderName(pathOrRelative: String?): String {
            val clean = pathOrRelative?.trim()?.replace('\\', '/').orEmpty()
            if (clean.isEmpty()) return ""
            val normalized = if (clean.endsWith("/")) clean.dropLast(1) else {
                val lastSlash = clean.lastIndexOf('/')
                val lastDot = clean.lastIndexOf('.')
                if (lastDot > lastSlash && lastSlash >= 0) clean.substring(0, lastSlash) else clean
            }
            return normalized.substringAfterLast('/').substringAfterLast(':').trim()
        }

        fun encodeSettings(s: MusicAudioSettings): String {
            val obj = JSONObject()
            obj.put("eqEnabled", s.eqEnabled)
            obj.put("preset", s.preset.name)
            val bands = JSONArray()
            s.bandGainsDb.forEach { bands.put(it.toDouble()) }
            obj.put("bands", bands)
            obj.put("bassBoost", s.bassBoost.toDouble())
            obj.put("treble", s.treble.toDouble())
            obj.put("balance", s.balance.toDouble())
            obj.put("volume", s.volume.toDouble())
            obj.put("speed", s.speed.toDouble())
            obj.put("pitch", s.pitch.toDouble())
            obj.put("limiterEnabled", s.limiterEnabled)
            obj.put("visualizerEnabled", s.visualizerEnabled)
            obj.put("visualizerStyle", s.visualizerStyle.name)
            obj.put("visualizerSelectionMode", s.visualizerSelectionMode.name)
            obj.put("visualizerPalette", s.visualizerPalette.name)
            obj.put("visualizerBarCount", s.visualizerBarCount)
            obj.put("visualizerSensitivity", s.visualizerSensitivity.toDouble())
            obj.put("visualizerSmoothing", s.visualizerSmoothing.toDouble())
            obj.put("dynamicColorEnabled", s.dynamicColorEnabled)
            obj.put("bassReaction", s.bassReaction.toDouble())
            obj.put("glowIntensity", s.glowIntensity.toDouble())
            obj.put("reflectionEnabled", s.reflectionEnabled)
            obj.put("reflectionIntensity", s.reflectionIntensity.toDouble())
            obj.put("backgroundEffectsEnabled", s.backgroundEffectsEnabled)
            obj.put("performanceMode", s.performanceMode)
            return obj.toString()
        }

        fun decodeSettings(json: String?): MusicAudioSettings {
            if (json.isNullOrBlank()) return MusicAudioSettings()
            return runCatching {
                val obj = JSONObject(json)
                val bandsArr = obj.optJSONArray("bands")
                val bands = List(EQ_BAND_FREQUENCIES_HZ.size) { i ->
                    if (bandsArr != null && i < bandsArr.length()) bandsArr.optDouble(i, 0.0).toFloat() else 0f
                }
                MusicAudioSettings(
                    eqEnabled = obj.optBoolean("eqEnabled", true),
                    preset = runCatching {
                        EqualizerPreset.valueOf(obj.optString("preset", EqualizerPreset.FLAT.name))
                    }.getOrDefault(EqualizerPreset.FLAT),
                    bandGainsDb = bands,
                    bassBoost = obj.optDouble("bassBoost", 0.0).toFloat(),
                    treble = obj.optDouble("treble", 0.0).toFloat(),
                    balance = obj.optDouble("balance", 0.0).toFloat(),
                    volume = obj.optDouble("volume", 1.0).toFloat(),
                    speed = obj.optDouble("speed", 1.0).toFloat(),
                    pitch = obj.optDouble("pitch", 1.0).toFloat(),
                    limiterEnabled = obj.optBoolean("limiterEnabled", true),
                    visualizerEnabled = obj.optBoolean("visualizerEnabled", true),
                    visualizerStyle = runCatching {
                        VisualizerStyle.valueOf(obj.optString("visualizerStyle", VisualizerStyle.CLASSIC_EQUALIZER.name))
                    }.getOrDefault(VisualizerStyle.CLASSIC_EQUALIZER),
                    visualizerSelectionMode = runCatching {
                        com.example.player.music.VisualizerSelectionMode.valueOf(
                            obj.optString(
                                "visualizerSelectionMode",
                                com.example.player.music.VisualizerSelectionMode.MANUAL.name
                            )
                        )
                    }.getOrDefault(com.example.player.music.VisualizerSelectionMode.MANUAL),
                    visualizerPalette = runCatching {
                        VisualizerPalette.valueOf(obj.optString("visualizerPalette", VisualizerPalette.VIDOX_NEON.name))
                    }.getOrDefault(VisualizerPalette.VIDOX_NEON),
                    visualizerBarCount = obj.optInt("visualizerBarCount", 32),
                    visualizerSensitivity = obj.optDouble("visualizerSensitivity", 1.2).toFloat(),
                    visualizerSmoothing = obj.optDouble("visualizerSmoothing", 0.68).toFloat(),
                    dynamicColorEnabled = obj.optBoolean("dynamicColorEnabled", false),
                    bassReaction = obj.optDouble("bassReaction", 1.0).toFloat(),
                    glowIntensity = obj.optDouble("glowIntensity", 0.65).toFloat(),
                    reflectionEnabled = obj.optBoolean("reflectionEnabled", true),
                    reflectionIntensity = obj.optDouble("reflectionIntensity", 0.35).toFloat(),
                    backgroundEffectsEnabled = obj.optBoolean("backgroundEffectsEnabled", false),
                    performanceMode = obj.optBoolean("performanceMode", false)
                ).normalized()
            }.getOrDefault(MusicAudioSettings())
        }

        fun encodePlaylists(playlists: List<MusicPlaylist>): String {
            val arr = JSONArray()
            for (pl in playlists) {
                val obj = JSONObject()
                obj.put("id", pl.id)
                obj.put("name", pl.name)
                obj.put("createdAtMs", pl.createdAtMs)
                val ids = JSONArray()
                pl.trackIds.forEach { ids.put(it) }
                obj.put("trackIds", ids)
                arr.put(obj)
            }
            return arr.toString()
        }

        fun decodePlaylists(json: String?): List<MusicPlaylist> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                        val name = obj.optString("name").takeIf { it.isNotBlank() } ?: continue
                        val idsArr = obj.optJSONArray("trackIds")
                        val trackIds = buildList {
                            if (idsArr != null) {
                                for (j in 0 until idsArr.length()) {
                                    idsArr.optString(j).takeIf { it.isNotBlank() }?.let(::add)
                                }
                            }
                        }
                        add(
                            MusicPlaylist(
                                id = id,
                                name = name,
                                trackIds = trackIds,
                                createdAtMs = obj.optLong("createdAtMs", 0L)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}
