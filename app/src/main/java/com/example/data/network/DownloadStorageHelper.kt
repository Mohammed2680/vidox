package com.example.data.network

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.domain.model.MediaType
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

object DownloadStorageHelper {

    const val VIDOX_FOLDER_NAME = "VIDOX"
    const val VIDOX_DISPLAY_PATH = "Internal Storage/Download/VIDOX/"
    const val DEFAULT_DISPLAY_PATH = "Internal Storage/Download/VIDOX"

    private val creationMutex = Mutex()

    data class OutputTarget(
        val outputStream: OutputStream,
        val mediaStoreUri: Uri?,
        val safDocumentUri: Uri? = null,
        val legacyFile: File?,
        val resolvedFileName: String
    )

    data class SafFolderMetadata(
        val treeUri: String,
        val folderName: String,
        val displayPath: String
    )

    data class FileNameParts(
        val baseName: String,
        val extension: String
    )

    fun hasStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun persistAndDescribeTreeUri(context: Context, treeUri: Uri): SafFolderMetadata {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (_: SecurityException) {
            // Best-effort in environments / custom providers that do not issue persistable flags
        } catch (_: Exception) {
        }
        return describeSafTreeUri(context, treeUri)
    }

    fun describeSafTreeUri(context: Context?, treeUri: Uri): SafFolderMetadata {
        val docId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            treeUri.lastPathSegment
        }.orEmpty()

        val parts = docId.split(":", limit = 2)
        val volume = parts.getOrNull(0).orEmpty()
        val relative = parts.getOrNull(1)?.trim('/') .orEmpty()

        val volumeLabel = when {
            volume.equals("primary", ignoreCase = true) || volume.isBlank() -> "Internal Storage"
            volume.equals("home", ignoreCase = true) -> "Internal Storage/Documents"
            else -> "Storage ($volume)"
        }

        val queriedDisplayName = if (context != null && docId.isNotBlank()) {
            queryTreeDisplayName(context, treeUri, docId)
        } else {
            null
        }

        val folderName = when {
            relative.isNotBlank() -> relative.substringAfterLast('/')
            !queriedDisplayName.isNullOrBlank() -> queriedDisplayName
            else -> volumeLabel
        }

        val displayPath = when {
            relative.isNotBlank() -> "$volumeLabel/$relative"
            !queriedDisplayName.isNullOrBlank() && volume.isNotBlank() && !volume.equals("primary", ignoreCase = true) ->
                "$volumeLabel/$queriedDisplayName"
            else -> volumeLabel
        }

        return SafFolderMetadata(
            treeUri = treeUri.toString(),
            folderName = folderName,
            displayPath = displayPath
        )
    }

    private fun queryTreeDisplayName(context: Context, treeUri: Uri, docId: String): String? {
        return try {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.contentResolver.query(docUri, projection, null, null)
            } else {
                @Suppress("DEPRECATION")
                context.contentResolver.query(docUri, projection, null, null, null)
            }
            cursor?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeOriginalFileName(rawTitle: String, extension: String): FileNameParts {
        val cleanExt = extension
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank { "mp4" }

        var cleaned = rawTitle
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .trim()

        val extSuffix = ".$cleanExt"
        if (cleaned.endsWith(extSuffix, ignoreCase = true) && cleaned.length > extSuffix.length) {
            cleaned = cleaned.dropLast(extSuffix.length).trim().trim('.')
        }

        val finalBase = cleaned
            .take(120)
            .trimEnd('.', ' ')
            .ifBlank { "VIDOX_Media" }

        return FileNameParts(baseName = finalBase, extension = cleanExt)
    }

    fun resolveUniqueFileName(
        existingNamesLower: Set<String>,
        baseName: String,
        extension: String
    ): String {
        val cleanExt = extension.lowercase().ifBlank { "mp4" }
        val originalCandidate = "$baseName.$cleanExt"
        if (!existingNamesLower.contains(originalCandidate.lowercase())) {
            return originalCandidate
        }

        var index = 1
        while (index < 10_000) {
            val numbered = "$baseName ($index).$cleanExt"
            if (!existingNamesLower.contains(numbered.lowercase())) {
                return numbered
            }
            index++
        }
        return "${baseName}_${System.currentTimeMillis()}.$cleanExt"
    }

    fun mimeTypeFor(extension: String, mediaType: MediaType): String {
        return when (extension.lowercase()) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "ogg" -> "audio/ogg"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mp4" -> "video/mp4"
            else -> when (mediaType) {
                MediaType.IMAGE -> "image/jpeg"
                MediaType.AUDIO -> "audio/mp4"
                MediaType.VIDEO -> "video/mp4"
            }
        }
    }

    suspend fun createVidoxOutputTarget(
        context: Context,
        rawTitle: String,
        extension: String,
        mediaType: MediaType,
        customTreeUri: String? = null
    ): OutputTarget = creationMutex.withLock {
        val parts = sanitizeOriginalFileName(rawTitle, extension)
        val mimeType = mimeTypeFor(parts.extension, mediaType)

        if (!customTreeUri.isNullOrBlank()) {
            val safTarget = tryCreateSafTreeTarget(context, Uri.parse(customTreeUri), parts, mimeType)
            if (safTarget != null) {
                return@withLock safTarget
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val mediaStoreTarget = tryCreateMediaStoreDownloadTarget(context, parts, mimeType)
            if (mediaStoreTarget != null) {
                return@withLock mediaStoreTarget
            }
        }

        // Android 7-9 (API 24-28) or fallback when MediaStore.Downloads provider is unavailable
        val vidoxDir = resolveWritableVidoxDirectory(context)
        val existingNames = collectDiskFileNames(vidoxDir)
        val uniqueFileName = resolveUniqueFileName(existingNames, parts.baseName, parts.extension)
        val destinationFile = File(vidoxDir, uniqueFileName)

        if (!destinationFile.createNewFile()) {
            val fallbackUnique = resolveUniqueFileName(
                existingNames + uniqueFileName.lowercase(),
                parts.baseName,
                parts.extension
            )
            val altFile = File(vidoxDir, fallbackUnique)
            if (!altFile.createNewFile() && altFile.exists()) {
                throw IllegalStateException("تعذر إنشاء ملف جديد دون استبدال الملفات السابقة")
            }
            return@withLock OutputTarget(
                outputStream = FileOutputStream(altFile),
                mediaStoreUri = null,
                safDocumentUri = null,
                legacyFile = altFile,
                resolvedFileName = altFile.name
            )
        }

        return@withLock OutputTarget(
            outputStream = FileOutputStream(destinationFile),
            mediaStoreUri = null,
            safDocumentUri = null,
            legacyFile = destinationFile,
            resolvedFileName = destinationFile.name
        )
    }

    fun finalizeVidoxOutput(
        context: Context,
        target: OutputTarget,
        mimeType: String
    ): Uri {
        val safUri = target.safDocumentUri
        if (safUri != null) {
            queryMediaFilePath(context, safUri)?.let { path ->
                try {
                    MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mimeType), null)
                } catch (_: Exception) {
                }
            }
            return safUri
        }

        val mediaUri = target.mediaStoreUri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaUri != null) {
            val update = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            context.contentResolver.update(mediaUri, update, null, null)

            // Trigger media scanner on resolved path (if exposed) so Gallery & Media apps index Download/VIDOX immediately
            queryMediaFilePath(context, mediaUri)?.let { path ->
                try {
                    MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(mimeType), null)
                } catch (_: Exception) {
                }
            }
            return mediaUri
        }

        val legacyFile = target.legacyFile
            ?: throw IllegalStateException("الملف النهائي غير موجود")

        try {
            MediaScannerConnection.scanFile(
                context,
                arrayOf(legacyFile.absolutePath),
                arrayOf(mimeType),
                null
            )
        } catch (_: Exception) {
        }

        return try {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                legacyFile
            )
        } catch (_: IllegalArgumentException) {
            Uri.fromFile(legacyFile)
        }
    }

    fun cleanupFailedOutput(context: Context, target: OutputTarget?) {
        if (target == null) return
        try {
            target.safDocumentUri?.let { uri ->
                val deleted = try {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                } catch (_: Exception) {
                    false
                }
                if (!deleted) {
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                }
            }
            target.mediaStoreUri?.let { uri ->
                context.contentResolver.delete(uri, null, null)
            }
            target.legacyFile?.let { file ->
                if (file.exists()) file.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun tryCreateSafTreeTarget(
        context: Context,
        treeUri: Uri,
        parts: FileNameParts,
        mimeType: String
    ): OutputTarget? {
        val resolver = context.contentResolver
        return try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
            val existingNames = querySafChildNames(context, treeUri, treeDocId)
            val uniqueName = resolveUniqueFileName(existingNames, parts.baseName, parts.extension)

            val createdDocUri = DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                mimeType,
                uniqueName
            ) ?: return null

            val stream = try {
                resolver.openOutputStream(createdDocUri, "w") ?: resolver.openOutputStream(createdDocUri)
            } catch (_: Exception) {
                null
            } ?: run {
                try {
                    DocumentsContract.deleteDocument(resolver, createdDocUri)
                } catch (_: Exception) {
                }
                return null
            }

            OutputTarget(
                outputStream = stream,
                mediaStoreUri = null,
                safDocumentUri = createdDocUri,
                legacyFile = null,
                resolvedFileName = uniqueName
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun querySafChildNames(
        context: Context,
        treeUri: Uri,
        treeDocId: String
    ): Set<String> {
        val names = mutableSetOf<String>()
        try {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.contentResolver.query(childrenUri, projection, null, null)
            } else {
                @Suppress("DEPRECATION")
                context.contentResolver.query(childrenUri, projection, null, null, null)
            }
            cursor?.use { c ->
                val idx = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (idx >= 0) {
                    while (c.moveToNext()) {
                        c.getString(idx)?.takeIf { it.isNotBlank() }?.let {
                            names.add(it.lowercase())
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return names
    }

    private fun tryCreateMediaStoreDownloadTarget(
        context: Context,
        parts: FileNameParts,
        mimeType: String
    ): OutputTarget? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$VIDOX_FOLDER_NAME"

        val existingNames = mutableSetOf<String>()
        existingNames.addAll(queryMediaStoreVidoxNames(context, collection, relativePath))

        val publicVidox = getPublicDownloadsVidoxDir()
        if (publicVidox.exists() && publicVidox.isDirectory) {
            existingNames.addAll(collectDiskFileNames(publicVidox))
        }

        val uniqueName = resolveUniqueFileName(existingNames, parts.baseName, parts.extension)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = try {
            resolver.insert(collection, values)
        } catch (_: Exception) {
            null
        } ?: return null

        val stream = try {
            resolver.openOutputStream(uri)
        } catch (e: Exception) {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            throw IllegalStateException("تعذر فتح مجرى الكتابة في مجلد VIDOX", e)
        } ?: run {
            try {
                resolver.delete(uri, null, null)
            } catch (_: Exception) {
            }
            throw IllegalStateException("تعذر فتح مجرى الكتابة في مجلد VIDOX")
        }

        return OutputTarget(
            outputStream = stream,
            mediaStoreUri = uri,
            safDocumentUri = null,
            legacyFile = null,
            resolvedFileName = uniqueName
        )
    }

    private fun queryMediaStoreVidoxNames(
        context: Context,
        collection: Uri,
        relativePath: String
    ): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptySet()
        val names = mutableSetOf<String>()
        val projection = arrayOf(MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?"
        val selectionArgs = arrayOf("$relativePath/", relativePath)
        try {
            context.contentResolver.query(collection, projection, selection, selectionArgs, null)
                ?.use { cursor ->
                    val colIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                    if (colIdx >= 0) {
                        while (cursor.moveToNext()) {
                            cursor.getString(colIdx)?.takeIf { it.isNotBlank() }?.let {
                                names.add(it.lowercase())
                            }
                        }
                    }
                }
        } catch (_: Exception) {
        }
        return names
    }

    private fun queryMediaFilePath(context: Context, uri: Uri): String? {
        return try {
            @Suppress("DEPRECATION")
            val projection = arrayOf(MediaStore.MediaColumns.DATA)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getPublicDownloadsVidoxDir(): File {
        @Suppress("DEPRECATION")
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return File(downloadsDir, VIDOX_FOLDER_NAME)
    }

    private fun resolveWritableVidoxDirectory(context: Context): File {
        val publicVidox = getPublicDownloadsVidoxDir()
        if (ensureDirectoryExistsAndWritable(publicVidox)) {
            return publicVidox
        }

        val appDownloads = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (appDownloads != null) {
            val appVidox = File(appDownloads, VIDOX_FOLDER_NAME)
            if (ensureDirectoryExistsAndWritable(appVidox)) {
                return appVidox
            }
        }

        val internalVidox = File(File(context.filesDir, "Download"), VIDOX_FOLDER_NAME)
        if (ensureDirectoryExistsAndWritable(internalVidox)) {
            return internalVidox
        }

        throw IllegalStateException("تعذر إنشاء مجلد التحميلات VIDOX أو الكتابة فيه")
    }

    private fun ensureDirectoryExistsAndWritable(dir: File): Boolean {
        return try {
            if (!dir.exists()) {
                dir.mkdirs()
            }
            dir.exists() && dir.isDirectory && dir.canWrite()
        } catch (_: Exception) {
            false
        }
    }

    private fun collectDiskFileNames(dir: File): Set<String> {
        return try {
            dir.listFiles()?.map { it.name.lowercase() }?.toSet().orEmpty()
        } catch (_: Exception) {
            emptySet()
        }
    }
}
