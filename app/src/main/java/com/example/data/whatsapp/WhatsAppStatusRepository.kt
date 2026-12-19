package com.example.data.whatsapp

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.network.DownloadStorageHelper
import com.example.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

class WhatsAppStatusRepository(
    private val context: Context,
    private val durationResolver: (Uri) -> Long = { uri -> queryVideoDurationMs(context, uri) },
    private val savedRootDirOverride: File? = null
) {

    fun isSourceInstalled(source: WhatsAppSource): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    source.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(source.packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasLegacyReadPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun requiresSafPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun buildOpenDocumentTreeIntent(source: WhatsAppSource): Intent {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val encodedPath = Uri.encode(source.safInitialRelativePath)
                val initialUri = Uri.parse(
                    "content://com.android.externalstorage.documents/document/primary%3A$encodedPath"
                )
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
            }
        }
        return intent
    }

    fun persistTreePermission(treeUri: Uri): Boolean {
        return try {
            val readFlag = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, readFlag)
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    fun hasValidPersistedTreeUri(treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        return try {
            val parsed = Uri.parse(treeUriString)
            val persisted = context.contentResolver.persistedUriPermissions
            if (persisted.isNotEmpty()) {
                persisted.any { it.uri == parsed && it.isReadPermission }
            } else {
                // Fallback when running under unit test / provider without persistedUriPermissions
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun loadAvailableStatuses(
        source: WhatsAppSource,
        persistedTreeUri: String?,
        savedFileNames: Set<String> = emptySet()
    ): WhatsAppStatusLoadResult = withContext(Dispatchers.IO) {
        val rawItems = mutableListOf<WhatsAppStatusItem>()
        val normalizedSavedKeys = savedFileNames.map { it.lowercase(Locale.ROOT) }.toSet()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (persistedTreeUri.isNullOrBlank() || !hasValidPersistedTreeUri(persistedTreeUri)) {
                return@withContext WhatsAppStatusLoadResult(
                    statuses = emptyList(),
                    needsFolderPermission = true
                )
            }
            val treeUri = runCatching { Uri.parse(persistedTreeUri) }.getOrNull()
                ?: return@withContext WhatsAppStatusLoadResult(needsFolderPermission = true)

            val safItems = scanStatusesFromSafTree(treeUri, source, normalizedSavedKeys)
            rawItems.addAll(safItems)
        } else {
            if (!persistedTreeUri.isNullOrBlank()) {
                runCatching { Uri.parse(persistedTreeUri) }.getOrNull()?.let { treeUri ->
                    rawItems.addAll(scanStatusesFromSafTree(treeUri, source, normalizedSavedKeys))
                }
            }
            if (rawItems.isEmpty()) {
                if (!hasLegacyReadPermission()) {
                    return@withContext WhatsAppStatusLoadResult(
                        statuses = emptyList(),
                        needsFolderPermission = true
                    )
                }
                rawItems.addAll(scanLegacyDirectories(source, normalizedSavedKeys))
            }
        }

        val deduped = deduplicateAndSort(rawItems)
        WhatsAppStatusLoadResult(
            statuses = deduped,
            needsFolderPermission = false
        )
    }

    internal fun scanStatusesFromDirectory(
        dir: File,
        source: WhatsAppSource,
        savedKeysLower: Set<String> = emptySet()
    ): List<WhatsAppStatusItem> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files = dir.listFiles() ?: return emptyList()
        val results = mutableListOf<WhatsAppStatusItem>()
        for (file in files) {
            if (!isValidStatusFileName(file.name)) continue
            if (!file.isFile || !file.canRead() || file.length() <= 0L) continue
            val mediaType = mediaTypeForFileName(file.name) ?: continue
            val mimeType = mimeTypeForFileName(file.name, mediaType)
            val savedKey = buildSavedKey(source, file.name)
            val uri = Uri.fromFile(file)
            val duration = if (mediaType == MediaType.VIDEO) {
                runCatching { durationResolver(uri) }.getOrDefault(0L)
            } else 0L
            results.add(
                WhatsAppStatusItem(
                    id = "${source.name}_${file.name}_${file.length()}",
                    displayName = file.name,
                    uri = uri,
                    mediaType = mediaType,
                    mimeType = mimeType,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    durationMs = duration,
                    source = source,
                    isSaved = savedKeysLower.contains(savedKey.lowercase(Locale.ROOT)) ||
                        savedKeysLower.contains(file.name.lowercase(Locale.ROOT)),
                    savedFileKey = savedKey
                )
            )
        }
        return deduplicateAndSort(results)
    }

    private fun scanLegacyDirectories(
        source: WhatsAppSource,
        savedKeysLower: Set<String>
    ): List<WhatsAppStatusItem> {
        @Suppress("DEPRECATION")
        val extRoot = Environment.getExternalStorageDirectory() ?: return emptyList()
        val combined = mutableListOf<WhatsAppStatusItem>()
        for (rel in source.legacyRelativePaths) {
            val dir = File(extRoot, rel)
            if (dir.exists() && dir.isDirectory) {
                combined.addAll(scanStatusesFromDirectory(dir, source, savedKeysLower))
            }
        }
        return combined
    }

    private fun scanStatusesFromSafTree(
        treeUri: Uri,
        source: WhatsAppSource,
        savedKeysLower: Set<String>
    ): List<WhatsAppStatusItem> {
        val resolver = context.contentResolver
        val results = mutableListOf<WhatsAppStatusItem>()
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return emptyList()
        }

        // Support selecting either .Statuses directly OR a parent folder like Media / WhatsApp
        val candidateDocIds = findStatusesFolderDocIds(treeUri, rootDocId, maxDepth = 3)
        val targets = if (candidateDocIds.isNotEmpty()) candidateDocIds else listOf(rootDocId)

        for (folderDocId in targets) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            )
            try {
                resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                        val rawMime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                        if (rawMime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                        if (!isValidStatusFileName(displayName)) continue

                        val sizeBytes = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        if (sizeBytes <= 0L) continue

                        val mediaType = mediaTypeForFileName(displayName)
                            ?: mediaTypeForMime(rawMime)
                            ?: continue
                        val mimeType = rawMime.takeIf { it.startsWith("image/") || it.startsWith("video/") }
                            ?: mimeTypeForFileName(displayName, mediaType)
                        val lastModified = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val savedKey = buildSavedKey(source, displayName)
                        val duration = if (mediaType == MediaType.VIDEO) {
                            runCatching { durationResolver(docUri) }.getOrDefault(0L)
                        } else 0L

                        results.add(
                            WhatsAppStatusItem(
                                id = "${source.name}_${displayName}_$sizeBytes",
                                displayName = displayName,
                                uri = docUri,
                                mediaType = mediaType,
                                mimeType = mimeType,
                                sizeBytes = sizeBytes,
                                lastModifiedMs = lastModified,
                                durationMs = duration,
                                source = source,
                                isSaved = savedKeysLower.contains(savedKey.lowercase(Locale.ROOT)) ||
                                    savedKeysLower.contains(displayName.lowercase(Locale.ROOT)),
                                savedFileKey = savedKey
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                // Skip unreadable folders safely
            }
        }

        return results
    }

    private fun findStatusesFolderDocIds(treeUri: Uri, currentDocId: String, maxDepth: Int): List<String> {
        if (currentDocId.endsWith("/.Statuses", ignoreCase = true) ||
            currentDocId.endsWith(":.Statuses", ignoreCase = true)
        ) {
            return listOf(currentDocId)
        }
        if (maxDepth <= 0) return emptyList()

        val found = mutableListOf<String>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    if (mime != DocumentsContract.Document.MIME_TYPE_DIR) continue
                    val childId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                    if (name.equals(".Statuses", ignoreCase = true)) {
                        found.add(childId)
                    } else if (
                        name.equals("Media", ignoreCase = true) ||
                        name.equals("WhatsApp", ignoreCase = true) ||
                        name.equals("WhatsApp Business", ignoreCase = true) ||
                        name.equals("com.whatsapp", ignoreCase = true) ||
                        name.equals("com.whatsapp.w4b", ignoreCase = true)
                    ) {
                        found.addAll(findStatusesFolderDocIds(treeUri, childId, maxDepth - 1))
                    }
                }
            }
        } catch (_: Exception) {
        }
        return found
    }

    suspend fun loadSavedStatuses(): List<WhatsAppStatusItem> = withContext(Dispatchers.IO) {
        val savedItems = mutableListOf<WhatsAppStatusItem>()
        val dir = resolveSavedStatusesDirectory(createIfMissing = false)
        if (dir != null && dir.exists() && dir.isDirectory) {
            dir.listFiles()?.forEach { file ->
                if (!file.isFile || file.length() <= 0L || !isValidStatusFileName(file.name)) return@forEach
                val mediaType = mediaTypeForFileName(file.name) ?: return@forEach
                val mimeType = mimeTypeForFileName(file.name, mediaType)
                val uri = toShareableUri(file)
                val source = if (file.name.startsWith("WAB_", ignoreCase = true)) {
                    WhatsAppSource.WHATSAPP_BUSINESS
                } else {
                    WhatsAppSource.WHATSAPP
                }
                val duration = if (mediaType == MediaType.VIDEO) {
                    runCatching { durationResolver(Uri.fromFile(file)) }.getOrDefault(0L)
                } else 0L
                savedItems.add(
                    WhatsAppStatusItem(
                        id = "SAVED_${file.name}",
                        displayName = file.name,
                        uri = uri,
                        mediaType = mediaType,
                        mimeType = mimeType,
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        durationMs = duration,
                        source = source,
                        isSaved = true,
                        savedFileKey = file.name
                    )
                )
            }
        }

        // Also include MediaStore entries saved under Downloads/VIDOX/WhatsApp Statuses (API 29+)
        if (savedRootDirOverride == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            savedItems.addAll(querySavedFromMediaStore())
        }

        deduplicateAndSort(savedItems)
    }

    suspend fun saveStatuses(items: List<WhatsAppStatusItem>): WhatsAppSaveResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext WhatsAppSaveResult()
        val existingSaved = loadSavedStatuses()
        val existingNamesLower = existingSaved.map { it.displayName.lowercase(Locale.ROOT) }.toMutableSet()

        var savedCount = 0
        var skipped = 0
        var failed = 0
        val createdItems = mutableListOf<WhatsAppStatusItem>()
        var lastError: String? = null

        for (item in items) {
            val targetName = item.savedFileKey.ifBlank { buildSavedKey(item.source, item.displayName) }
            if (existingNamesLower.contains(targetName.lowercase(Locale.ROOT))) {
                skipped++
                continue
            }

            try {
                val inputStream = openStatusInputStream(item.uri)
                if (inputStream == null) {
                    failed++
                    lastError = "Unable to read status file"
                    continue
                }
                val savedItem = inputStream.use { input ->
                    if (savedRootDirOverride == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        saveStreamToMediaStore(input, item, targetName)
                            ?: saveStreamToLocalDir(input, item, targetName)
                    } else {
                        saveStreamToLocalDir(input, item, targetName)
                    }
                }
                if (savedItem != null) {
                    existingNamesLower.add(savedItem.displayName.lowercase(Locale.ROOT))
                    createdItems.add(savedItem)
                    savedCount++
                } else {
                    failed++
                    lastError = "Unable to write status copy"
                }
            } catch (e: Exception) {
                failed++
                lastError = e.localizedMessage ?: "Save failed"
            }
        }

        WhatsAppSaveResult(
            savedCount = savedCount,
            skippedDuplicateCount = skipped,
            failedCount = failed,
            savedItems = createdItems,
            errorMessage = lastError
        )
    }

    suspend fun deleteSavedStatus(item: WhatsAppStatusItem): Boolean = withContext(Dispatchers.IO) {
        try {
            if (item.uri.scheme == "content") {
                val deletedRows = try {
                    context.contentResolver.delete(item.uri, null, null)
                } catch (_: Exception) {
                    0
                }
                if (deletedRows > 0) return@withContext true
            }
            val dir = resolveSavedStatusesDirectory(createIfMissing = false)
            val file = dir?.let { File(it, item.displayName) }
            if (file != null && file.exists()) {
                return@withContext file.delete()
            }
            val pathFile = item.uri.path?.let(::File)
            if (pathFile != null && pathFile.exists()) {
                return@withContext pathFile.delete()
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    fun resolveSavedStatusesDirectory(createIfMissing: Boolean = true): File? {
        savedRootDirOverride?.let { override ->
            if (createIfMissing && !override.exists()) override.mkdirs()
            return override
        }

        val appDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (appDownloads != null) {
            val target = File(File(appDownloads, DownloadStorageHelper.VIDOX_FOLDER_NAME), SAVED_SUBFOLDER_NAME)
            if (!createIfMissing || ensureWritable(target)) return target
        }

        val internalFallback = File(File(context.filesDir, DownloadStorageHelper.VIDOX_FOLDER_NAME), SAVED_SUBFOLDER_NAME)
        if (!createIfMissing || ensureWritable(internalFallback)) return internalFallback
        return null
    }

    private fun ensureWritable(dir: File): Boolean {
        return try {
            if (!dir.exists()) dir.mkdirs()
            dir.exists() && dir.isDirectory && dir.canWrite()
        } catch (_: Exception) {
            false
        }
    }

    private fun openStatusInputStream(uri: Uri): InputStream? {
        return try {
            if (uri.scheme == "file" || uri.scheme == null) {
                uri.path?.let { File(it).takeIf { f -> f.exists() && f.length() > 0L }?.inputStream() }
            } else {
                context.contentResolver.openInputStream(uri)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveStreamToLocalDir(
        input: InputStream,
        item: WhatsAppStatusItem,
        targetFileName: String
    ): WhatsAppStatusItem? {
        val dir = resolveSavedStatusesDirectory(createIfMissing = true) ?: return null
        val destFile = File(dir, targetFileName)
        var totalBytes = 0L
        try {
            FileOutputStream(destFile).use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    totalBytes += read
                }
                output.flush()
            }
            if (totalBytes <= 0L) {
                destFile.delete()
                return null
            }
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(destFile.absolutePath),
                    arrayOf(item.mimeType),
                    null
                )
            }
            return item.copy(
                id = "SAVED_${destFile.name}",
                displayName = destFile.name,
                uri = toShareableUri(destFile),
                sizeBytes = totalBytes,
                lastModifiedMs = destFile.lastModified(),
                isSaved = true,
                savedFileKey = destFile.name
            )
        } catch (_: Exception) {
            if (destFile.exists()) destFile.delete()
            return null
        }
    }

    private fun saveStreamToMediaStore(
        input: InputStream,
        item: WhatsAppStatusItem,
        targetFileName: String
    ): WhatsAppStatusItem? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/${DownloadStorageHelper.VIDOX_FOLDER_NAME}/$SAVED_SUBFOLDER_NAME"
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, targetFileName)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        var totalBytes = 0L
        return try {
            val out = resolver.openOutputStream(uri) ?: run {
                resolver.delete(uri, null, null)
                return null
            }
            out.use { output ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    totalBytes += read
                }
                output.flush()
            }
            if (totalBytes <= 0L) {
                resolver.delete(uri, null, null)
                return null
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            item.copy(
                id = "SAVED_$targetFileName",
                displayName = targetFileName,
                uri = uri,
                sizeBytes = totalBytes,
                lastModifiedMs = System.currentTimeMillis(),
                isSaved = true,
                savedFileKey = targetFileName
            )
        } catch (_: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    private fun querySavedFromMediaStore(): List<WhatsAppStatusItem> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val results = mutableListOf<WhatsAppStatusItem>()
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/${DownloadStorageHelper.VIDOX_FOLDER_NAME}/$SAVED_SUBFOLDER_NAME"
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        val selectionArgs = arrayOf("$relativePath/", relativePath)
        try {
            context.contentResolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val rowId = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else continue
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    if (size <= 0L || !isValidStatusFileName(name)) continue
                    val mediaType = mediaTypeForFileName(name) ?: continue
                    val mime = (if (mimeIdx >= 0) cursor.getString(mimeIdx) else null)
                        ?.takeIf { it.isNotBlank() } ?: mimeTypeForFileName(name, mediaType)
                    val modifiedMs = (if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L) * 1000L
                    val itemUri = Uri.withAppendedPath(collection, rowId.toString())
                    val source = if (name.startsWith("WAB_", ignoreCase = true)) {
                        WhatsAppSource.WHATSAPP_BUSINESS
                    } else {
                        WhatsAppSource.WHATSAPP
                    }
                    results.add(
                        WhatsAppStatusItem(
                            id = "SAVED_$name",
                            displayName = name,
                            uri = itemUri,
                            mediaType = mediaType,
                            mimeType = mime,
                            sizeBytes = size,
                            lastModifiedMs = modifiedMs,
                            durationMs = 0L,
                            source = source,
                            isSaved = true,
                            savedFileKey = name
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return results
    }

    private fun toShareableUri(file: File): Uri {
        return try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: Exception) {
            Uri.fromFile(file)
        }
    }

    companion object {
        const val SAVED_SUBFOLDER_NAME = "WhatsApp Statuses"
        const val SAVED_DISPLAY_PATH = "VIDOX/WhatsApp Statuses/"

        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val VIDEO_EXTENSIONS = setOf("mp4", "3gp", "mkv", "mov", "webm")

        internal fun isValidStatusFileName(name: String): Boolean {
            if (name.isBlank()) return false
            if (name.startsWith(".")) return false // skips .nomedia and hidden metadata files
            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            return ext in IMAGE_EXTENSIONS || ext in VIDEO_EXTENSIONS
        }

        internal fun buildSavedKey(source: WhatsAppSource, originalName: String): String {
            val prefix = if (source == WhatsAppSource.WHATSAPP_BUSINESS) "WAB_" else "WA_"
            val sanitized = originalName.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
            return if (sanitized.startsWith("WA_", ignoreCase = true) ||
                sanitized.startsWith("WAB_", ignoreCase = true)
            ) {
                sanitized
            } else {
                "$prefix$sanitized"
            }
        }

        internal fun mediaTypeForFileName(name: String): MediaType? {
            return when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                in VIDEO_EXTENSIONS -> MediaType.VIDEO
                in IMAGE_EXTENSIONS -> MediaType.IMAGE
                else -> null
            }
        }

        private fun mediaTypeForMime(mime: String): MediaType? {
            return when {
                mime.startsWith("video/", ignoreCase = true) -> MediaType.VIDEO
                mime.startsWith("image/", ignoreCase = true) -> MediaType.IMAGE
                else -> null
            }
        }

        private fun mimeTypeForFileName(name: String, mediaType: MediaType): String {
            return when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
                "png" -> "image/png"
                "webp" -> "image/webp"
                "3gp" -> "video/3gpp"
                "mkv" -> "video/x-matroska"
                "mov" -> "video/quicktime"
                "webm" -> "video/webm"
                "mp4" -> "video/mp4"
                "jpg", "jpeg" -> "image/jpeg"
                else -> if (mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
            }
        }

        internal fun deduplicateAndSort(items: List<WhatsAppStatusItem>): List<WhatsAppStatusItem> {
            val seen = LinkedHashMap<String, WhatsAppStatusItem>()
            for (item in items) {
                val key = "${item.source.name}|${item.displayName.lowercase(Locale.ROOT)}|${item.sizeBytes}"
                val existing = seen[key]
                if (existing == null || item.lastModifiedMs > existing.lastModifiedMs) {
                    seen[key] = item
                }
            }
            return seen.values.sortedByDescending { it.lastModifiedMs }
        }

        private fun queryVideoDurationMs(context: Context, uri: Uri): Long {
            val retriever = MediaMetadataRetriever()
            return try {
                if (uri.scheme == "file" || uri.scheme == null) {
                    uri.path?.let { retriever.setDataSource(it) } ?: return 0L
                } else {
                    retriever.setDataSource(context, uri)
                }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                    ?.coerceAtLeast(0L)
                    ?: 0L
            } catch (_: Exception) {
                0L
            } finally {
                runCatching { retriever.release() }
            }
        }
    }
}
