package com.example.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.data.network.extractors.YouTubeExtractor

@OptIn(UnstableApi::class)
object StreamPlaybackHelper {

    fun buildRequestHeadersForUri(uriString: String): Map<String, String> {
        if (!isHttpUrl(uriString) || !YouTubeExtractor.isYouTubeStreamUrl(uriString)) {
            return emptyMap()
        }
        return buildMap {
            putAll(YouTubeExtractor.downloadHeadersForUrl(uriString))
            put("Accept", "*/*")
            put("Accept-Encoding", "identity")
        }
    }

    fun buildHttpDataSourceFactory(uriString: String): DefaultHttpDataSource.Factory {
        val headers = buildRequestHeadersForUri(uriString)
        val userAgent = headers["User-Agent"]
        val requestProps = headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        return DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(30_000)
            .apply {
                if (!userAgent.isNullOrBlank()) {
                    setUserAgent(userAgent)
                }
                if (requestProps.isNotEmpty()) {
                    setDefaultRequestProperties(requestProps)
                }
            }
    }

    fun buildMediaItem(
        uri: Uri,
        title: String,
        mimeType: String? = null
    ): MediaItem {
        val normalizedMime = ExternalVideoIntentResolver.normalizeMimeTypeForPlayer(
            mimeType = mimeType,
            displayName = title,
            uri = uri
        )
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .apply {
                if (!normalizedMime.isNullOrBlank()) {
                    setMimeType(normalizedMime)
                }
            }
            .build()
    }

    fun buildExoPlayerForUri(context: Context, uri: Uri): ExoPlayer {
        val uriString = uri.toString()
        if (!isHttpUrl(uriString)) {
            return ExoPlayer.Builder(context).build()
        }
        val httpFactory = buildHttpDataSourceFactory(uriString)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        return ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
    }

    fun extractHttpResponseCode(error: PlaybackException): Int? {
        var cause: Throwable? = error.cause
        var depth = 0
        while (cause != null && depth < 6) {
            if (cause is HttpDataSource.InvalidResponseCodeException) {
                return cause.responseCode
            }
            cause = cause.cause
            depth++
        }
        return null
    }

    fun classifyPlaybackError(
        error: PlaybackException?,
        isArabic: Boolean,
        isExternalMedia: Boolean
    ): String {
        val httpCode = error?.let(::extractHttpResponseCode)
        if (httpCode == 403) {
            return if (isArabic) "رفض خادم الفيديو تشغيل المعاينة مباشرة (403)"
            else "Media preview rejected by server (403)"
        }
        if (httpCode != null) {
            return if (isArabic) "تعذر تشغيل المعاينة المباشرة ($httpCode)"
            else "Unable to play media preview ($httpCode)"
        }

        val code = error?.errorCode
        return when {
            code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                code == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                code == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> {
                if (isArabic) "تنسيق أو ترميز هذا الفيديو غير مدعوم على جهازك"
                else "This video format or codec is not supported on your device"
            }
            code == PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> {
                if (isArabic) "لا توجد صلاحية قراءة للوصول إلى هذا الفيديو"
                else "Permission denied while reading this video file"
            }
            code == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> {
                if (isArabic) "تعذر العثور على ملف الفيديو أو تم نقله"
                else "Video file could not be found or was moved"
            }
            code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                code == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                code == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> {
                if (isArabic) "ملف الفيديو تالف أو غير مدعوم للتشغيل"
                else "This video file is corrupted or cannot be decoded"
            }
            isExternalMedia -> {
                if (isArabic) "تعذر تشغيل هذا الفيديو. قد يكون التنسيق غير مدعوم أو انتهت صلاحية الوصول."
                else "Unable to play this video. The format may be unsupported or access expired."
            }
            else -> {
                if (isArabic) "تعذر تشغيل المعاينة المباشرة"
                else "Unable to play media preview"
            }
        }
    }

    private fun isHttpUrl(uriString: String): Boolean {
        return uriString.startsWith("http://", ignoreCase = true) ||
            uriString.startsWith("https://", ignoreCase = true)
    }
}
