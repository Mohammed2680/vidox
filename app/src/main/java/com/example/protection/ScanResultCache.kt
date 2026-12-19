package com.example.protection

import android.graphics.Bitmap
import com.example.domain.model.ExtractedVideo
import java.security.MessageDigest
import java.util.Collections
import java.util.LinkedHashMap

/**
 * Thread-safe bounded LRU cache for verified content protection scan results.
 * Entries are keyed by a cryptographic fingerprint covering the source URL,
 * metadata, format URLs, thumbnail identity/hash, and active blocklist version
 * so cached results are reused ONLY when the content can be reliably verified as identical.
 * Transient network/fail-closed errors are never cached.
 */
class ScanResultCache(
    private val maxEntries: Int = 128,
    private val ttlMs: Long = 30L * 60L * 1000L // 30 minutes
) {
    private data class CacheEntry(
        val report: ProtectionReport,
        val storedAtMs: Long
    )

    private val entries: MutableMap<String, CacheEntry> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CacheEntry>(maxEntries, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry>?): Boolean {
                return size > maxEntries
            }
        }
    )

    fun computeFingerprint(
        video: ExtractedVideo,
        blocklistVersion: Int,
        customDomainCount: Int,
        syncedDomainCount: Int,
        thumbnailContentHashes: List<String> = emptyList()
    ): String {
        val raw = buildString {
            append("v=").append(ENGINE_CACHE_VERSION)
            append("|bl=").append(blocklistVersion).append(':').append(syncedDomainCount).append(':').append(customDomainCount)
            append("|src=").append(video.sourceUrl.trim())
            append("|title=").append(video.title)
            append("|author=").append(video.author)
            append("|desc=").append(video.description.orEmpty())
            append("|cap=").append(video.captionText.orEmpty())
            append("|dur=").append(video.durationSeconds ?: -1)
            append("|thumb=").append(video.thumbnailUrl.orEmpty())
            append("|fmts=")
            video.formats.forEach { f ->
                append(f.id).append(',').append(f.mediaType.name).append(',').append(f.downloadUrl).append(';')
            }
            if (video.carouselItems.isNotEmpty()) {
                append("|car=")
                video.carouselItems.forEach { c ->
                    append(c.id).append(',').append(c.downloadUrl).append(';')
                }
            }
            if (thumbnailContentHashes.isNotEmpty()) {
                append("|thash=").append(thumbnailContentHashes.sorted().joinToString(","))
            }
        }
        return sha256Hex(raw.toByteArray(Charsets.UTF_8))
    }

    fun getVerified(fingerprint: String, nowMs: Long = System.currentTimeMillis()): ProtectionReport? {
        val entry = entries[fingerprint] ?: return null
        if (nowMs - entry.storedAtMs > ttlMs) {
            entries.remove(fingerprint)
            return null
        }
        return entry.report
    }

    fun putIfCacheable(
        fingerprint: String,
        report: ProtectionReport,
        nowMs: Long = System.currentTimeMillis()
    ) {
        // Never cache transient network errors or fail-closed blocks caused by connectivity failures
        if (report.isFailClosedNetworkBlock || report.triggeredSources.contains(DetectionSource.NETWORK_FAIL_CLOSED)) {
            return
        }
        entries[fingerprint] = CacheEntry(report = report, storedAtMs = nowMs)
    }

    fun clear() {
        entries.clear()
    }

    fun size(): Int = entries.size

    companion object {
        private const val ENGINE_CACHE_VERSION = 4

        fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val chars = CharArray(digest.size * 2)
            val hex = "0123456789abcdef"
            for (i in digest.indices) {
                val b = digest[i].toInt() and 0xFF
                chars[i * 2] = hex[b ushr 4]
                chars[i * 2 + 1] = hex[b and 0x0F]
            }
            return String(chars)
        }

        fun hashBitmapSample(bitmap: Bitmap): String {
            val width = bitmap.width
            val height = bitmap.height
            val stepX = (width / 16).coerceAtLeast(1)
            val stepY = (height / 16).coerceAtLeast(1)
            val sample = ByteArray(16 * 16 * 4 + 8)
            var outIdx = 0
            // Include dimensions to distinguish resized images
            sample[outIdx++] = (width shr 24).toByte()
            sample[outIdx++] = (width shr 16).toByte()
            sample[outIdx++] = (width shr 8).toByte()
            sample[outIdx++] = width.toByte()
            sample[outIdx++] = (height shr 24).toByte()
            sample[outIdx++] = (height shr 16).toByte()
            sample[outIdx++] = (height shr 8).toByte()
            sample[outIdx++] = height.toByte()
            var y = 0
            while (y < height && outIdx + 4 <= sample.size) {
                var x = 0
                while (x < width && outIdx + 4 <= sample.size) {
                    val px = bitmap.getPixel(x, y)
                    sample[outIdx++] = (px shr 24).toByte()
                    sample[outIdx++] = (px shr 16).toByte()
                    sample[outIdx++] = (px shr 8).toByte()
                    sample[outIdx++] = px.toByte()
                    x += stepX
                }
                y += stepY
            }
            return sha256Hex(sample)
        }
    }
}
