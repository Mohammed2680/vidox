package com.example.data.music

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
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
 * Never copies audio files and never requires READ_MEDIA_AUDIO / READ_EXTERNAL_STORAGE (API 29+).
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

    suspend fun loadAllTracks(): List<MusicTrack> = withContext(Dispatchers.IO) {
        val prefs = context.musicPlayerDataStore.data.first()
        val folders = prefs[Keys.FOLDER_URIS].orEmpty()
        val singleUris = prefs[Keys.SINGLE_TRACK_URIS].orEmpty()
        val seenUris = mutableSetOf<String>()
        val result = mutableListOf<MusicTrack>()

        // 1. Scan persisted SAF folders recursively (depth-limited for responsiveness)
        for (folderStr in folders) {
            val treeUri = runCatching { Uri.parse(folderStr) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                ?: continue
            scanSafDirectory(treeUri, rootDocId, depth = 0, maxDepth = 4, out = result, seenUris = seenUris)
        }

        // 2. Load individually picked SAF tracks
        for (uriStr in singleUris) {
            if (!seenUris.add(uriStr)) continue
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            val track = buildTrackFromUri(uri, MusicTrackSource.SAF_FILE)
            if (track != null) result.add(track)
        }

        // 3. Merge completed audio downloads from VIDOX library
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
                        artist = rec.author,
                        album = rec.platform.arabicName,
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

        result.sortedByDescending { it.dateAddedMs }
    }

    private fun scanSafDirectory(
        treeUri: Uri,
        parentDocId: String,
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
                        scanSafDirectory(treeUri, docId, depth + 1, maxDepth, out, seenUris)
                    } else if (ExternalAudioIntentResolver.isAudioMimeOrExtension(mime, displayName)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val uriStr = docUri.toString()
                        if (!seenUris.add(uriStr)) continue
                        val embedded = ExternalAudioIntentResolver.extractEmbeddedMetadata(context, docUri)
                        val effectiveMime = ExternalAudioIntentResolver.normalizeAudioMime(mime, null, displayName)
                        val cleanTitle = ExternalAudioIntentResolver.cleanDisplayTitle(displayName) ?: displayName.ifBlank { "Audio" }
                        out.add(
                            MusicTrack(
                                id = "saf_${uriStr.hashCode()}",
                                uri = uriStr,
                                title = embedded.title?.takeIf { it.isNotBlank() } ?: cleanTitle,
                                artist = embedded.artist.orEmpty(),
                                album = embedded.album.orEmpty(),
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
            obj.put("visualizerPalette", s.visualizerPalette.name)
            obj.put("visualizerBarCount", s.visualizerBarCount)
            obj.put("visualizerSensitivity", s.visualizerSensitivity.toDouble())
            obj.put("visualizerSmoothing", s.visualizerSmoothing.toDouble())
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
                        VisualizerStyle.valueOf(obj.optString("visualizerStyle", VisualizerStyle.GRADIENT_SPECTRUM.name))
                    }.getOrDefault(VisualizerStyle.GRADIENT_SPECTRUM),
                    visualizerPalette = runCatching {
                        VisualizerPalette.valueOf(obj.optString("visualizerPalette", VisualizerPalette.VIDOX_NEON.name))
                    }.getOrDefault(VisualizerPalette.VIDOX_NEON),
                    visualizerBarCount = obj.optInt("visualizerBarCount", 32),
                    visualizerSensitivity = obj.optDouble("visualizerSensitivity", 1.2).toFloat(),
                    visualizerSmoothing = obj.optDouble("visualizerSmoothing", 0.68).toFloat()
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
