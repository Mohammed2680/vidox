package com.example.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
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

    private fun isHttpUrl(uriString: String): Boolean {
        return uriString.startsWith("http://", ignoreCase = true) ||
            uriString.startsWith("https://", ignoreCase = true)
    }
}
