package com.example.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.media3.common.C
import com.example.data.local.DownloadRecordEntity
import com.example.domain.model.MediaType
import java.io.File
import java.util.Locale

data class SafePlaybackTiming(
    val positionMs: Long,
    val durationMs: Long
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

/**
 * Normalizes raw player timestamps so displayed position is always finite,
 * non-negative, and never exceeds a known total video duration.
 */
fun computeSafePlaybackTiming(
    rawPositionMs: Long,
    rawDurationMs: Long
): SafePlaybackTiming {
    val safeDuration = if (rawDurationMs > 0L && rawDurationMs != C.TIME_UNSET) {
        rawDurationMs
    } else {
        0L
    }
    val nonNegativePos = if (rawPositionMs == C.TIME_UNSET || rawPositionMs < 0L) 0L else rawPositionMs
    val safePosition = if (safeDuration > 0L) {
        nonNegativePos.coerceIn(0L, safeDuration)
    } else {
        0L
    }
    return SafePlaybackTiming(
        positionMs = safePosition,
        durationMs = safeDuration
    )
}

fun formatTimeMs(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hrs = totalSeconds / 3600L
    val mins = (totalSeconds % 3600L) / 60L
    val secs = totalSeconds % 60L
    return if (hrs > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}

fun formatPlaybackTimePair(rawPositionMs: Long, rawDurationMs: Long): String {
    val timing = computeSafePlaybackTiming(rawPositionMs, rawDurationMs)
    return "${formatTimeMs(timing.positionMs)} / ${formatTimeMs(timing.durationMs)}"
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "—"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
}

fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "—"
    val kb = bytesPerSec / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB/s", mb)
    } else {
        String.format(Locale.US, "%.0f KB/s", kb.coerceAtLeast(1.0))
    }
}

fun formatEta(seconds: Long?): String {
    if (seconds == null || seconds <= 0L) return ""
    val mins = seconds / 60
    val secs = seconds % 60
    return if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
}

fun formatDuration(seconds: Int?): String? {
    if (seconds == null || seconds <= 0) return null
    return formatTimeMs(seconds.toLong() * 1000L)
}

fun mimeCategoryFor(record: DownloadRecordEntity): String {
    return when (record.resolvedMediaType) {
        MediaType.AUDIO -> "audio/*"
        MediaType.IMAGE -> "image/*"
        MediaType.VIDEO -> "video/*"
    }
}

fun resolvedMimeTypeFor(record: DownloadRecordEntity): String {
    val ext = record.extension.trim().trimStart('.').lowercase(Locale.US)
    val mapped = if (ext.isNotEmpty()) {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    } else {
        null
    }
    return mapped ?: mimeCategoryFor(record)
}

private fun resolveShareableUri(context: Context, uriString: String): Uri? {
    val parsed = Uri.parse(uriString)
    return if (parsed.scheme.equals("file", ignoreCase = true) || parsed.scheme.isNullOrBlank()) {
        val path = parsed.path ?: return null
        val file = File(path)
        if (!file.exists()) return null
        try {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        } catch (_: IllegalArgumentException) {
            null
        }
    } else {
        parsed
    }
}

private fun safeClipData(context: Context, title: String, uri: Uri, mime: String): ClipData {
    return try {
        ClipData.newUri(context.contentResolver, title, uri)
    } catch (_: Exception) {
        ClipData(title, arrayOf(mime), ClipData.Item(uri))
    }
}

fun buildShareMediaIntent(context: Context, record: DownloadRecordEntity): Intent? {
    if (record.isPrivate) return null
    val uriStr = record.fileUri?.takeIf { it.isNotBlank() } ?: return null
    val uri = resolveShareableUri(context, uriStr) ?: return null
    val mime = resolvedMimeTypeFor(record)
    return Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, record.title)
        putExtra(Intent.EXTRA_TEXT, record.title)
        clipData = safeClipData(context, record.title, uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

fun buildExternalPlayerIntent(context: Context, record: DownloadRecordEntity): Intent? {
    if (record.isPrivate) return null
    val uriStr = record.fileUri?.takeIf { it.isNotBlank() } ?: return null
    val uri = resolveShareableUri(context, uriStr) ?: return null
    val mime = resolvedMimeTypeFor(record)
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        clipData = safeClipData(context, record.title, uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

fun shareDownloadedMedia(context: Context, record: DownloadRecordEntity) {
    if (record.isPrivate) {
        Toast.makeText(context, "لا يمكن مشاركة الملفات المحمية داخل المجلد الخاص خارج التطبيق", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = buildShareMediaIntent(context, record)
    if (intent == null) {
        Toast.makeText(context, "تعذر العثور على الملف للمشاركة", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        context.startActivity(Intent.createChooser(intent, record.title))
    } catch (_: Exception) {
        Toast.makeText(context, "تعذر فتح قائمة المشاركة", Toast.LENGTH_SHORT).show()
    }
}

fun shareMultipleMedia(context: Context, records: List<DownloadRecordEntity>) {
    val publicRecords = records.filter { !it.isPrivate }
    val uris = ArrayList(publicRecords.mapNotNull { rec ->
        rec.fileUri?.takeIf { it.isNotBlank() }?.let { resolveShareableUri(context, it) }
    })
    if (uris.isEmpty()) {
        if (records.any { it.isPrivate }) {
            Toast.makeText(context, "لا يمكن مشاركة الملفات المحمية داخل المجلد الخاص", Toast.LENGTH_SHORT).show()
        }
        return
    }
    val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "*/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Share (${uris.size})"))
    } catch (_: Exception) {
        Toast.makeText(context, "تعذر مشاركة الملفات", Toast.LENGTH_SHORT).show()
    }
}

fun openInExternalPlayer(context: Context, record: DownloadRecordEntity) {
    if (record.isPrivate) {
        Toast.makeText(context, "الملفات المحمية متاحة للتشغيل داخل VIDOX فقط", Toast.LENGTH_SHORT).show()
        return
    }
    val intent = buildExternalPlayerIntent(context, record)
    if (intent == null) {
        Toast.makeText(context, "تعذر العثور على الملف للتشغيل الخارجي", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        context.startActivity(Intent.createChooser(intent, record.title))
    } catch (_: Exception) {
        Toast.makeText(context, "لا يوجد مشغل خارجي متاح لهذا الملف", Toast.LENGTH_SHORT).show()
    }
}

fun shareExternalMediaUri(context: Context, uri: android.net.Uri, title: String, mimeType: String?) {
    val mime = mimeType?.takeIf { it.isNotBlank() } ?: "video/*"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, title)
        clipData = safeClipData(context, title, uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, title))
    } catch (_: Exception) {
        Toast.makeText(context, "تعذر فتح قائمة المشاركة", Toast.LENGTH_SHORT).show()
    }
}

fun openExternalMediaUri(context: Context, uri: android.net.Uri, title: String, mimeType: String?) {
    val mime = mimeType?.takeIf { it.isNotBlank() } ?: "video/*"
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        clipData = safeClipData(context, title, uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, title))
    } catch (_: Exception) {
        Toast.makeText(context, "لا يوجد مشغل خارجي متاح لهذا الملف", Toast.LENGTH_SHORT).show()
    }
}
