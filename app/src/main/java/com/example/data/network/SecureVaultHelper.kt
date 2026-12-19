package com.example.data.network

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.local.DownloadRecordEntity
import com.example.domain.model.MediaType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Handles physical, atomic transfers between public storage (Download/VIDOX / MediaStore)
 * and the application's private internal Secure Folder (`filesDir/private_vault`).
 *
 * Original public files are never deleted until the destination copy is written,
 * synced to disk, and verified by exact byte length and SHA-256 digest.
 * If removing the public file fails, the vault copy is rolled back cleanly.
 */
object SecureVaultHelper {

    private const val VAULT_ROOT_DIR = "private_vault"
    private const val BUFFER_SIZE = 64 * 1024
    private const val STORAGE_SAFETY_MARGIN_BYTES = 512L * 1024L // 512 KB headroom

    data class VaultTransferResult(
        val newFileUri: String,
        val fileSizeBytes: Long,
        val contentHash: String,
        val preservedFileName: String
    )

    class VaultTransferException(
        message: String,
        cause: Throwable? = null
    ) : Exception(message, cause)

    private data class ResolvedSource(
        val uri: Uri,
        val fileName: String,
        val expectedBytes: Long,
        val diskFileIfKnown: File?,
        val openStream: () -> InputStream?
    )

    fun getVaultRootDir(context: Context): File {
        return File(context.filesDir, VAULT_ROOT_DIR).apply {
            if (!exists()) mkdirs()
        }
    }

    fun getRecordVaultDir(context: Context, recordId: Long): File {
        return File(getVaultRootDir(context), recordId.toString())
    }

    fun isUriInPrivateVault(context: Context, uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        val uri = Uri.parse(uriString)
        if (uri.scheme != "file") return false
        val path = uri.path ?: return false
        val vaultRootPath = getVaultRootDir(context).canonicalPath
        return try {
            val canonicalTarget = File(path).canonicalPath
            canonicalTarget.startsWith(vaultRootPath + File.separator)
        } catch (_: Exception) {
            false
        }
    }

    suspend fun moveToSecureVault(
        context: Context,
        record: DownloadRecordEntity,
        availableInternalBytesOverride: Long? = null
    ): VaultTransferResult = withContext(Dispatchers.IO) {
        val rawUri = record.fileUri?.takeIf { it.isNotBlank() }
            ?: throw VaultTransferException("الملف غير موجود للنقل إلى المجلد الخاص.")
        val sourceUri = Uri.parse(rawUri)

        // Idempotent guard if already physically located inside private_vault
        if (record.isPrivate && isUriInPrivateVault(context, rawUri)) {
            val existingFile = sourceUri.path?.let(::File)
            if (existingFile != null && existingFile.exists() && existingFile.isFile && existingFile.length() > 0L) {
                val hash = computeFileSha256(existingFile).take(16)
                return@withContext VaultTransferResult(
                    newFileUri = rawUri,
                    fileSizeBytes = existingFile.length(),
                    contentHash = hash,
                    preservedFileName = existingFile.name
                )
            }
        }

        val resolved = resolveSource(context, sourceUri, record)
            ?: throw VaultTransferException("تعذر العثور على الملف الأصلي في وحدة التخزين.")

        // Pre-flight storage check
        val requiredBytes = resolved.expectedBytes.coerceAtLeast(record.fileSizeBytes)
        val availableBytes = availableInternalBytesOverride ?: queryAvailableBytes(context.filesDir)
        if (requiredBytes > 0L && availableBytes > 0L && availableBytes < requiredBytes + STORAGE_SAFETY_MARGIN_BYTES) {
            throw VaultTransferException(
                "مساحة التخزين الداخلية غير كافية لنقل \"${record.title}\" إلى المجلد الخاص. بقي الملف الأصلي آمناً في مكانه."
            )
        }

        val recordDir = getRecordVaultDir(context, record.id).apply { mkdirs() }
        val finalVaultFile = File(recordDir, resolved.fileName)
        val tempFile = File(recordDir, "${resolved.fileName}.tmp")
        if (tempFile.exists()) tempFile.delete()

        var copiedBytes = 0L
        var sourceSha256 = ""

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            resolved.openStream()?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        copiedBytes += read
                    }
                    output.flush()
                    try {
                        output.fd.sync()
                    } catch (_: Exception) {
                    }
                }
            } ?: throw VaultTransferException("تعذر قراءة بيانات الملف الأصلي.")

            sourceSha256 = digest.digest().joinToString("") { "%02x".format(it) }

            if (copiedBytes <= 0L) {
                throw VaultTransferException("فشل التحقق من الملف المنقول (حجم فارغ). تم الاحتفاظ بالملف الأصلي.")
            }
            if (resolved.expectedBytes > 0L && copiedBytes != resolved.expectedBytes) {
                throw VaultTransferException("حجم النسخة المنقولة غير مطابق للأصل. تم إلغاء النقل والاحتفاظ بالملف الأصلي.")
            }

            // Re-read tempFile to verify bit-for-bit SHA-256 integrity
            val destSha256 = computeFileSha256(tempFile)
            if (destSha256 != sourceSha256) {
                throw VaultTransferException("فشل التحقق من سلامة الملف داخل المجلد الخاص. تم الاحتفاظ بالملف الأصلي.")
            }

            if (finalVaultFile.exists()) {
                finalVaultFile.delete()
            }
            if (!tempFile.renameTo(finalVaultFile)) {
                throw VaultTransferException("تعذر تثبيت الملف في المجلد الخاص. تم الاحتفاظ بالملف الأصلي.")
            }
            if (!finalVaultFile.exists() || finalVaultFile.length() != copiedBytes) {
                throw VaultTransferException("تعذر تأكيد وجود الملف داخل المجلد الخاص.")
            }

            // Only AFTER full verification, remove the original public file & MediaStore/Gallery entry
            val removed = removePublicOriginal(context, sourceUri, resolved.diskFileIfKnown)
            if (!removed) {
                // Rollback vault copy so we never claim the file is secured while it still sits in Gallery!
                recordDir.deleteRecursively()
                throw VaultTransferException(
                    "تعذر إزالة النسخة العامة من المعرض أو وحدة التخزين، لذلك تم إلغاء النقل لتجنب ترك نسخة مكشوفة."
                )
            }

            VaultTransferResult(
                newFileUri = Uri.fromFile(finalVaultFile).toString(),
                fileSizeBytes = copiedBytes,
                contentHash = sourceSha256.take(16),
                preservedFileName = finalVaultFile.name
            )
        } catch (ce: CancellationException) {
            tempFile.delete()
            if (!finalVaultFile.exists()) {
                recordDir.deleteRecursively()
            }
            throw ce
        } catch (e: VaultTransferException) {
            tempFile.delete()
            if (!finalVaultFile.exists()) {
                recordDir.deleteRecursively()
            }
            throw e
        } catch (io: IOException) {
            tempFile.delete()
            if (!finalVaultFile.exists()) {
                recordDir.deleteRecursively()
            }
            throw VaultTransferException(
                "تعذر إكمال النقل (تأكد من توفر مساحة كافية). بقي الملف الأصلي آمناً: ${io.localizedMessage ?: ""}".trim(),
                io
            )
        } catch (e: Exception) {
            tempFile.delete()
            if (!finalVaultFile.exists()) {
                recordDir.deleteRecursively()
            }
            throw VaultTransferException(
                "فشل نقل الملف إلى المجلد الخاص. بقي الملف الأصلي آمناً.",
                e
            )
        }
    }

    suspend fun restoreFromSecureVault(
        context: Context,
        record: DownloadRecordEntity,
        availablePublicBytesOverride: Long? = null,
        customTreeUri: String? = null
    ): VaultTransferResult = withContext(Dispatchers.IO) {
        val rawUri = record.fileUri?.takeIf { it.isNotBlank() }
            ?: throw VaultTransferException("الملف غير موجود داخل المجلد الخاص.")
        val sourceUri = Uri.parse(rawUri)
        val vaultFile = if (sourceUri.scheme == "file" && !sourceUri.path.isNullOrBlank()) {
            File(sourceUri.path!!)
        } else {
            null
        }

        if (vaultFile == null || !vaultFile.exists() || !vaultFile.isFile || vaultFile.length() <= 0L) {
            throw VaultTransferException("تعذر العثور على الملف المحمي داخل المجلد الخاص.")
        }

        val expectedSize = vaultFile.length()
        val publicCheckDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            ?.takeIf { it.exists() }
            ?: context.filesDir
        val availableBytes = availablePublicBytesOverride ?: queryAvailableBytes(publicCheckDir)
        if (availableBytes > 0L && availableBytes < expectedSize + STORAGE_SAFETY_MARGIN_BYTES) {
            throw VaultTransferException(
                "مساحة التخزين غير كافية لاستعادة \"${record.title}\". بقي الملف آمناً في المجلد الخاص."
            )
        }

        val extension = vaultFile.extension.ifBlank { record.extension }.lowercase().ifBlank { "mp4" }
        val baseTitle = vaultFile.nameWithoutExtension.ifBlank { record.title }
        val mediaType = record.resolvedMediaType
        val mimeType = DownloadStorageHelper.mimeTypeFor(extension, mediaType)

        var outputTarget: DownloadStorageHelper.OutputTarget? = null
        try {
            val target = DownloadStorageHelper.createVidoxOutputTarget(
                context = context,
                rawTitle = baseTitle,
                extension = extension,
                mediaType = mediaType,
                customTreeUri = customTreeUri
            )
            outputTarget = target

            val sourceSha256 = computeFileSha256(vaultFile)
            val destDigest = MessageDigest.getInstance("SHA-256")
            var writtenBytes = 0L

            FileInputStream(vaultFile).use { input ->
                target.outputStream.use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        destDigest.update(buffer, 0, read)
                        writtenBytes += read
                    }
                    output.flush()
                }
            }

            if (writtenBytes != expectedSize) {
                throw VaultTransferException("حجم الملف المستعاد غير مكتمل. بقي الملف آمناً في المجلد الخاص.")
            }

            val finalPublicUri = DownloadStorageHelper.finalizeVidoxOutput(context, target, mimeType)

            // Verify the restored public file is readable and matches the vault SHA-256 digest
            val verifiedHash = verifyUriReadableAndSha256(context, finalPublicUri, expectedSize)
            if (verifiedHash != sourceSha256) {
                DownloadStorageHelper.cleanupFailedOutput(context, target)
                throw VaultTransferException("فشل التحقق من الملف المستعاد في المعرض. بقي الملف آمناً في المجلد الخاص.")
            }

            // Safely remove private vault file only after verified public restoration
            vaultFile.delete()
            val recordDir = getRecordVaultDir(context, record.id)
            if (recordDir.exists() && (recordDir.listFiles()?.isEmpty() == true)) {
                recordDir.delete()
            }

            VaultTransferResult(
                newFileUri = finalPublicUri.toString(),
                fileSizeBytes = writtenBytes,
                contentHash = sourceSha256.take(16),
                preservedFileName = target.resolvedFileName
            )
        } catch (ce: CancellationException) {
            DownloadStorageHelper.cleanupFailedOutput(context, outputTarget)
            throw ce
        } catch (e: VaultTransferException) {
            DownloadStorageHelper.cleanupFailedOutput(context, outputTarget)
            throw e
        } catch (e: Exception) {
            DownloadStorageHelper.cleanupFailedOutput(context, outputTarget)
            throw VaultTransferException(
                "تعذر استعادة الملف من المجلد الخاص. بقي الملف آمناً داخله.",
                e
            )
        }
    }

    /**
     * Deletes the physical file (whether in MediaStore, FileProvider, or private_vault `file://`)
     * so deleting/emptying trash never leaves orphaned files on disk or in Gallery.
     */
    fun deletePhysicalMedia(context: Context, record: DownloadRecordEntity) {
        val rawUri = record.fileUri
        if (!rawUri.isNullOrBlank()) {
            val uri = Uri.parse(rawUri)
            when (uri.scheme) {
                "file" -> {
                    uri.path?.let { path ->
                        val file = File(path)
                        if (file.exists()) file.delete()
                        purgeMediaStoreEntriesByPath(context, path)
                    }
                }
                "content" -> {
                    val diskPath = queryMediaFilePath(context, uri)
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                    if (!diskPath.isNullOrBlank()) {
                        val file = File(diskPath)
                        if (file.exists()) file.delete()
                        purgeMediaStoreEntriesByPath(context, diskPath)
                    }
                }
            }
        }
        val vaultDir = getRecordVaultDir(context, record.id)
        if (vaultDir.exists()) {
            vaultDir.deleteRecursively()
        }
    }

    private fun resolveSource(
        context: Context,
        sourceUri: Uri,
        record: DownloadRecordEntity
    ): ResolvedSource? {
        val fallbackExt = record.extension.lowercase().ifBlank {
            when (record.resolvedMediaType) {
                MediaType.AUDIO -> "m4a"
                MediaType.IMAGE -> "jpg"
                MediaType.VIDEO -> "mp4"
            }
        }
        val fallbackParts = DownloadStorageHelper.sanitizeOriginalFileName(record.title, fallbackExt)
        val fallbackName = "${fallbackParts.baseName}.${fallbackParts.extension}"

        val isFileProvider = sourceUri.scheme == "content" && sourceUri.authority == "${context.packageName}.fileprovider"
        val mediaTypeExt = fallbackParts.extension
        return when (sourceUri.scheme) {
            "file" -> {
                val path = sourceUri.path ?: return null
                val file = File(path)
                if (!file.exists() || !file.isFile) return null
                ResolvedSource(
                    uri = sourceUri,
                    fileName = file.name.ifBlank { fallbackName },
                    expectedBytes = file.length(),
                    diskFileIfKnown = file,
                    openStream = { FileInputStream(file) }
                )
            }
            "content" -> {
                val meta = queryOpenableMetadata(context, sourceUri)
                val diskPath = queryMediaFilePath(context, sourceUri)
                val rawName = meta.displayName?.takeIf { it.isNotBlank() } ?: fallbackName
                val sanitizedName = sanitizeExactFilenameWithExt(rawName, mediaTypeExt)
                val fpDiskFile = if (isFileProvider) {
                    val pubCandidate = File(DownloadStorageHelper.getPublicDownloadsVidoxDir(), sanitizedName)
                    if (pubCandidate.exists() && pubCandidate.isFile) pubCandidate else null
                } else null
                val diskFile = diskPath?.let(::File)?.takeIf { it.exists() && it.isFile } ?: fpDiskFile
                // Verify stream is actually openable before staging
                val canOpen = try {
                    context.contentResolver.openInputStream(sourceUri)?.use { true } ?: false
                } catch (_: Exception) {
                    false
                }
                if (!canOpen) return null

                ResolvedSource(
                    uri = sourceUri,
                    fileName = sanitizedName,
                    expectedBytes = meta.sizeBytes ?: diskFile?.length() ?: record.fileSizeBytes,
                    diskFileIfKnown = diskFile,
                    openStream = { context.contentResolver.openInputStream(sourceUri) }
                )
            }
            else -> null
        }
    }

    private fun removePublicOriginal(
        context: Context,
        sourceUri: Uri,
        diskFileIfKnown: File?
    ): Boolean {
        return when (sourceUri.scheme) {
            "file" -> {
                val targetFile = sourceUri.path?.let(::File) ?: return false
                val deleted = !targetFile.exists() || targetFile.delete()
                if (!deleted || targetFile.exists()) return false
                purgeMediaStoreEntriesByPath(context, targetFile.absolutePath)
                true
            }
            "content" -> {
                val isFileProvider = sourceUri.authority == "${context.packageName}.fileprovider"
                val isDocumentUri = try {
                    DocumentsContract.isDocumentUri(context, sourceUri)
                } catch (_: Exception) {
                    false
                }
                var contentDeleted = false
                try {
                    if (isDocumentUri) {
                        contentDeleted = DocumentsContract.deleteDocument(context.contentResolver, sourceUri) ||
                            !isStreamOpenable(context, sourceUri)
                    } else {
                        val rows = context.contentResolver.delete(sourceUri, null, null)
                        contentDeleted = if (isFileProvider) {
                            rows > 0 || !isStreamOpenable(context, sourceUri)
                        } else {
                            rows > 0 || !mediaStoreUriExists(context, sourceUri)
                        }
                    }
                } catch (_: SecurityException) {
                    return false
                } catch (_: Exception) {
                    contentDeleted = if (isFileProvider || isDocumentUri) {
                        !isStreamOpenable(context, sourceUri)
                    } else {
                        !mediaStoreUriExists(context, sourceUri)
                    }
                }

                if (diskFileIfKnown != null && diskFileIfKnown.exists()) {
                    val diskDeleted = diskFileIfKnown.delete()
                    if (!diskDeleted || diskFileIfKnown.exists()) {
                        return false
                    }
                    purgeMediaStoreEntriesByPath(context, diskFileIfKnown.absolutePath)
                }

                if (isFileProvider || isDocumentUri) {
                    contentDeleted && !isStreamOpenable(context, sourceUri)
                } else {
                    contentDeleted && !mediaStoreUriExists(context, sourceUri)
                }
            }
            else -> false
        }
    }

    private fun isStreamOpenable(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun mediaStoreUriExists(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use {
                it.count > 0
            } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun purgeMediaStoreEntriesByPath(context: Context, absolutePath: String) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val filesUri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                @Suppress("DEPRECATION")
                context.contentResolver.delete(
                    filesUri,
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(absolutePath)
                )
            } else {
                val filesUri = MediaStore.Files.getContentUri("external")
                @Suppress("DEPRECATION")
                context.contentResolver.delete(
                    filesUri,
                    "${MediaStore.MediaColumns.DATA} = ?",
                    arrayOf(absolutePath)
                )
            }
        } catch (_: Exception) {
        }
        try {
            MediaScannerConnection.scanFile(context, arrayOf(absolutePath), null, null)
        } catch (_: Exception) {
        }
    }

    private data class OpenableMeta(val displayName: String?, val sizeBytes: Long?)

    private fun queryOpenableMetadata(context: Context, uri: Uri): OpenableMeta {
        var displayName: String? = null
        var sizeBytes: Long? = null
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        } catch (_: Exception) {
        }
        return OpenableMeta(displayName, sizeBytes)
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

    private fun sanitizeExactFilenameWithExt(rawName: String, fallbackExt: String): String {
        val lastDot = rawName.lastIndexOf('.')
        val ext = if (lastDot > 0 && lastDot < rawName.length - 1) {
            rawName.substring(lastDot + 1)
        } else {
            fallbackExt
        }
        val base = if (lastDot > 0) rawName.substring(0, lastDot) else rawName
        val parts = DownloadStorageHelper.sanitizeOriginalFileName(base, ext)
        return "${parts.baseName}.${parts.extension}"
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun verifyUriReadableAndSha256(context: Context, uri: Uri, expectedSize: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var actualBytes = 0L
        val stream = when (uri.scheme) {
            "file" -> uri.path?.let { FileInputStream(File(it)) }
            else -> context.contentResolver.openInputStream(uri)
        } ?: throw VaultTransferException("تعذر التحقق من الملف المستعاد.")

        stream.use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                digest.update(buf, 0, read)
                actualBytes += read
            }
        }
        if (actualBytes != expectedSize) {
            throw VaultTransferException("حجم الملف المستعاد ($actualBytes) لا يطابق الأصل ($expectedSize).")
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun queryAvailableBytes(dir: File): Long {
        return try {
            val target = if (dir.exists()) dir else Environment.getDataDirectory()
            StatFs(target.path).availableBytes
        } catch (_: Exception) {
            0L
        }
    }
}
