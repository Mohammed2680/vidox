package com.example.protection

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.Collections
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit

class UrlSafetyInspector(
    private val domainDatabase: AdultDomainDatabase,
    private val redirectClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) {
    private data class CachedUrlCheck(
        val result: InspectionResult,
        val storedAtMs: Long
    )

    private val urlCache: MutableMap<String, CachedUrlCheck> = Collections.synchronizedMap(
        object : LinkedHashMap<String, CachedUrlCheck>(192, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedUrlCheck>?): Boolean {
                return size > 192
            }
        }
    )

    sealed class InspectionResult {
        data class Clean(
            val initialUrl: String,
            val finalUrl: String,
            val redirectChain: List<String>,
            val resolutionWarning: String? = null
        ) : InspectionResult()

        data class BlockedAdultUrl(
            val initialUrl: String,
            val blockedUrl: String,
            val matchedDomain: String?,
            val viaRedirect: Boolean,
            val reason: String
        ) : InspectionResult()

        data class VerificationFailedNetwork(
            val initialUrl: String,
            val reason: String
        ) : InspectionResult()
    }

    suspend fun inspectAndResolve(
        rawUrl: String,
        blockAdultWebsites: Boolean,
        syncedDomains: Set<String>,
        customDomains: Set<String>
    ): InspectionResult = withContext(Dispatchers.IO) {
        val cleanUrl = rawUrl.trim()
        val enforceBlocking = true
        val isShortener = domainDatabase.isUrlShortener(cleanUrl)

        // Instant zero-network blocklist check before any cache or HTTP call
        if (enforceBlocking) {
            val initialMatch = domainDatabase.checkUrl(cleanUrl, syncedDomains, customDomains)
            if (initialMatch.matched) {
                return@withContext InspectionResult.BlockedAdultUrl(
                    initialUrl = cleanUrl,
                    blockedUrl = cleanUrl,
                    matchedDomain = initialMatch.matchedDomain,
                    viaRedirect = false,
                    reason = initialMatch.reason ?: "Known adult website"
                )
            }
        }

        val cacheKey = buildCacheKey(cleanUrl, syncedDomains, customDomains)
        val now = System.currentTimeMillis()
        urlCache[cacheKey]?.let { cached ->
            if (now - cached.storedAtMs <= URL_CACHE_TTL_MS) {
                return@withContext cached.result
            } else {
                urlCache.remove(cacheKey)
            }
        }

        val hopChain = mutableListOf(cleanUrl)
        var currentUrl = cleanUrl
        var redirectResolutionError: String? = null

        for (hop in 0 until MAX_REDIRECT_HOPS) {
            val hopResolution = resolveSingleHop(currentUrl)
            if (hopResolution.error != null) {
                redirectResolutionError = hopResolution.error
                break
            }
            val nextUrl = hopResolution.nextLocation
            if (nextUrl.isNullOrBlank() || nextUrl == currentUrl) {
                break
            }
            hopChain.add(nextUrl)
            currentUrl = nextUrl

            if (enforceBlocking) {
                val hopMatch = domainDatabase.checkUrl(nextUrl, syncedDomains, customDomains)
                if (hopMatch.matched) {
                    val blockedResult = InspectionResult.BlockedAdultUrl(
                        initialUrl = cleanUrl,
                        blockedUrl = nextUrl,
                        matchedDomain = hopMatch.matchedDomain,
                        viaRedirect = true,
                        reason = hopMatch.reason ?: "Redirected to adult website"
                    )
                    urlCache[cacheKey] = CachedUrlCheck(blockedResult, now)
                    return@withContext blockedResult
                }
            }
        }

        // Fail-closed: if the user passed a shortened URL whose destination could not be verified due to network error,
        // never let an unverified shortened link bypass the adult-domain filter (and never cache transient errors).
        if (enforceBlocking && isShortener && hopChain.size == 1 && redirectResolutionError != null) {
            return@withContext InspectionResult.VerificationFailedNetwork(
                initialUrl = cleanUrl,
                reason = redirectResolutionError
            )
        }

        val cleanResult = InspectionResult.Clean(
            initialUrl = cleanUrl,
            finalUrl = currentUrl,
            redirectChain = hopChain,
            resolutionWarning = redirectResolutionError
        )
        // Only cache verified clean results that had no resolution error
        if (redirectResolutionError == null) {
            urlCache[cacheKey] = CachedUrlCheck(cleanResult, now)
        }
        cleanResult
    }

    private fun buildCacheKey(url: String, syncedDomains: Set<String>, customDomains: Set<String>): String {
        return "$url|${syncedDomains.hashCode()}|${customDomains.hashCode()}"
    }

    private data class SingleHopResult(
        val nextLocation: String? = null,
        val error: String? = null
    )

    private fun resolveSingleHop(url: String): SingleHopResult {
        return try {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", DESKTOP_UA)
                .build()
            redirectClient.newCall(req).execute().use { resp ->
                if (resp.isRedirect) {
                    val loc = resp.header("Location")
                    if (!loc.isNullOrBlank()) {
                        return SingleHopResult(nextLocation = resolveRelativeUrl(url, loc))
                    }
                }
                val contentType = (resp.header("Content-Type") ?: resp.body?.contentType()?.toString()).orEmpty()
                // Skip body reading for direct binary media (video/audio/image)
                if (contentType.startsWith("video/", ignoreCase = true) ||
                    contentType.startsWith("audio/", ignoreCase = true) ||
                    contentType.startsWith("image/", ignoreCase = true)
                ) {
                    return SingleHopResult(nextLocation = null)
                }
                if (contentType.contains("text/html", ignoreCase = true) || contentType.contains("xhtml", ignoreCase = true)) {
                    val snippet = resp.body?.source()?.let { source ->
                        source.request(HTML_SNIPPET_BYTES)
                        val bytesToRead = minOf(source.buffer.size, HTML_SNIPPET_BYTES)
                        source.buffer.clone().readUtf8(bytesToRead)
                    }.orEmpty()
                    val metaRedirect = extractHtmlRedirect(snippet)
                    if (!metaRedirect.isNullOrBlank()) {
                        return SingleHopResult(nextLocation = resolveRelativeUrl(url, metaRedirect))
                    }
                }
                SingleHopResult(nextLocation = null)
            }
        } catch (e: Exception) {
            SingleHopResult(error = e.localizedMessage ?: "Failed to resolve URL redirect")
        }
    }

    private fun extractHtmlRedirect(html: String): String? {
        val metaMatch = META_REFRESH_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()
        if (!metaMatch.isNullOrBlank()) return metaMatch
        return JS_REDIRECT_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()
    }

    private fun resolveRelativeUrl(baseUrl: String, target: String): String {
        return try {
            URI(baseUrl).resolve(target).toString()
        } catch (_: Exception) {
            target
        }
    }

    companion object {
        private const val MAX_REDIRECT_HOPS = 8
        private const val HTML_SNIPPET_BYTES = 8_192L
        private const val URL_CACHE_TTL_MS = 10L * 60L * 1000L
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        private val META_REFRESH_REGEX = Regex(
            "<meta[^>]+http-equiv\\s*=\\s*[\"']?refresh[\"']?[^>]+content\\s*=\\s*[\"'][^\"']*url=([^\"'>\\s]+)",
            RegexOption.IGNORE_CASE
        )
        private val JS_REDIRECT_REGEX = Regex(
            "window\\.location(?:\\.href)?\\s*=\\s*[\"'](https?://[^\"']+)[\"']",
            RegexOption.IGNORE_CASE
        )
    }
}
