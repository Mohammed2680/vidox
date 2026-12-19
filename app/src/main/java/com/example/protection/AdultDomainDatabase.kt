package com.example.protection

import com.example.data.local.PreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

class AdultDomainDatabase(
    private val preferencesRepository: PreferencesRepository? = null,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    data class BlocklistUpdateResult(
        val success: Boolean,
        val domainCount: Int,
        val version: Int,
        val errorMessage: String? = null
    )

    data class DomainMatch(
        val matched: Boolean,
        val matchedDomain: String? = null,
        val reason: String? = null
    )

    fun checkUrl(
        rawUrl: String,
        syncedDomains: Set<String> = emptySet(),
        customDomains: Set<String> = emptySet()
    ): DomainMatch {
        val host = extractHost(rawUrl) ?: return DomainMatch(false)

        // 1. Explicit adult TLDs
        if (ADULT_TLDS.any { tld -> host.endsWith(tld) }) {
            return DomainMatch(
                matched = true,
                matchedDomain = host,
                reason = "Blocked explicit adult TLD ($host)"
            )
        }

        // 2. Exact & subdomain match against built-in + remotely synced + user custom blocklists
        val combined = BUILTIN_ADULT_DOMAINS + syncedDomains + customDomains
        for (domain in combined) {
            if (host == domain || host.endsWith(".$domain")) {
                return DomainMatch(
                    matched = true,
                    matchedDomain = domain,
                    reason = "Matched adult website database ($domain)"
                )
            }
        }

        // 3. Explicit host/path adult tokens (domain or immediate slug)
        val fullLower = rawUrl.lowercase()
        val hostTokens = host.split('.', '-').filter { it.isNotBlank() }
        for (token in ADULT_HOST_TOKENS) {
            val allowSubstring = token.length >= 4 && token !in EXACT_ONLY_HOST_TOKENS
            if (hostTokens.any { it == token || (allowSubstring && it.contains(token)) }) {
                return DomainMatch(
                    matched = true,
                    matchedDomain = host,
                    reason = "Adult keyword in domain ($token)"
                )
            }
        }

        val pathAndQuery = runCatching { URI(rawUrl).rawPath.orEmpty() }.getOrDefault(fullLower).lowercase()
        if (ADULT_PATH_PATTERNS.any { regex -> regex.containsMatchIn(pathAndQuery) }) {
            return DomainMatch(
                matched = true,
                matchedDomain = host,
                reason = "Explicit adult URL path signature"
            )
        }

        return DomainMatch(false)
    }

    fun isUrlShortener(rawUrl: String): Boolean {
        val host = extractHost(rawUrl) ?: return false
        return URL_SHORTENER_DOMAINS.any { shortener ->
            host == shortener || host.endsWith(".$shortener")
        }
    }

    fun extractHost(rawUrl: String): String? {
        return try {
            val normalized = if (rawUrl.startsWith("http://", true) || rawUrl.startsWith("https://", true)) {
                rawUrl
            } else {
                "https://$rawUrl"
            }
            URI(normalized).host?.lowercase()?.removePrefix("www.")?.trim()
        } catch (_: Exception) {
            null
        }
    }

    suspend fun refreshFromRemoteFeed(
        feedUrl: String,
        currentVersion: Int
    ): BlocklistUpdateResult = withContext(Dispatchers.IO) {
        val trimmedUrl = feedUrl.trim()
        if (!trimmedUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext BlocklistUpdateResult(
                success = false,
                domainCount = 0,
                version = currentVersion,
                errorMessage = "Feed URL must use HTTPS"
            )
        }

        try {
            val request = Request.Builder()
                .url(trimmedUrl)
                .header("User-Agent", "VIDOX-Protection-Updater/1.0")
                .build()
            val bodyText = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext BlocklistUpdateResult(
                        success = false,
                        domainCount = 0,
                        version = currentVersion,
                        errorMessage = "HTTP ${response.code}"
                    )
                }
                response.body?.string().orEmpty()
            }

            if (bodyText.isBlank()) {
                return@withContext BlocklistUpdateResult(
                    success = false,
                    domainCount = 0,
                    version = currentVersion,
                    errorMessage = "Empty blocklist response"
                )
            }

            val parsed = parseFeedPayload(bodyText, currentVersion)
            if (parsed.first.isEmpty()) {
                return@withContext BlocklistUpdateResult(
                    success = false,
                    domainCount = 0,
                    version = currentVersion,
                    errorMessage = "No valid domains found in feed"
                )
            }

            val now = System.currentTimeMillis()
            preferencesRepository?.updateSyncedBlockedDomains(
                domains = parsed.first,
                version = parsed.second,
                updatedAtMs = now
            )

            BlocklistUpdateResult(
                success = true,
                domainCount = parsed.first.size,
                version = parsed.second
            )
        } catch (e: Exception) {
            BlocklistUpdateResult(
                success = false,
                domainCount = 0,
                version = currentVersion,
                errorMessage = e.localizedMessage ?: "Network update failed"
            )
        }
    }

    internal fun parseFeedPayload(raw: String, currentVersion: Int): Pair<Set<String>, Int> {
        val trimmed = raw.trim()
        val domains = LinkedHashSet<String>()
        var nextVersion = currentVersion + 1

        if (trimmed.startsWith("{")) {
            val json = JSONObject(trimmed)
            nextVersion = json.optInt("version", currentVersion + 1).coerceAtLeast(currentVersion)
            val arr = json.optJSONArray("domains")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    normalizeDomainCandidate(arr.optString(i))?.let { domains.add(it) }
                    if (domains.size >= MAX_SYNCED_DOMAINS) break
                }
            }
        } else {
            trimmed.lineSequence().forEach { line ->
                if (domains.size >= MAX_SYNCED_DOMAINS) return@forEach
                val cleanLine = line.substringBefore("#").trim()
                if (cleanLine.isBlank()) return@forEach
                // Supports both `0.0.0.0 bad.com` / `127.0.0.1 bad.com` hosts format and plain host lines
                val parts = cleanLine.split(Regex("\\s+"))
                val candidate = if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1")) {
                    parts[1]
                } else {
                    parts[0]
                }
                normalizeDomainCandidate(candidate)?.let { domains.add(it) }
            }
        }

        return domains to nextVersion
    }

    private fun normalizeDomainCandidate(raw: String): String? {
        val clean = raw.trim().lowercase()
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore("/")
            .removePrefix("www.")
        if (clean.isBlank() || clean == "localhost" || !clean.contains(".")) return null
        if (!DOMAIN_REGEX.matches(clean)) return null
        return clean
    }

    companion object {
        private const val MAX_SYNCED_DOMAINS = 25_000
        private val DOMAIN_REGEX = Regex("^[a-z0-9.-]+\\.[a-z]{2,}$")

        private val ADULT_TLDS = listOf(
            ".xxx", ".porn", ".sex", ".adult", ".sexy"
        )

        private val URL_SHORTENER_DOMAINS = setOf(
            "bit.ly", "tinyurl.com", "t.co", "is.gd", "rebrand.ly", "shorturl.at",
            "cutt.ly", "rb.gy", "ow.ly", "v.gd", "soo.gd", "s.id", "x.co", "tiny.cc",
            "lnkd.in", "buff.ly", "goo.gl", "clck.ru", "short.io", "t.ly", "bl.ink",
            "adf.ly", "ouo.io", "q.gs", "mcaf.ee", "shorte.st", "lnk.bio"
        )

        private val EXACT_ONLY_HOST_TOKENS = setOf(
            "nude", "naked", "erotic", "fetish", "nudist", "beeg"
        )

        private val ADULT_HOST_TOKENS = setOf(
            "porn", "porno", "xxx", "xnxx", "xvideos", "xhamster", "redtube", "youporn",
            "spankbang", "brazzers", "onlyfans", "chaturbate", "stripchat", "cam4",
            "livejasmin", "bongacams", "myfreecams", "eporner", "hentai", "rule34",
            "nhentai", "hanime", "nsfw", "erotic", "fetish", "sex", "sextube",
            "tube8", "beeg", "tnaflix", "drtuber", "hqporner", "txxx", "upornia",
            "fap", "nudist", "naked", "nude", "milf", "bdsm", "incest", "jav",
            "سكس", "اباحي", "إباحي", "نيك"
        )

        private val ADULT_PATH_PATTERNS = listOf(
            Regex("/(?:porn|xxx|nsfw|nude|nudity|hentai|adult|erotic|sex-?tape|onlyfans|camgirls?)(?:/|$|-|\\?)"),
            Regex("/tags?/(?:porn|xxx|nsfw|hentai|nude|bdsm|milf)(?:/|$)")
        )

        val BUILTIN_ADULT_DOMAINS = setOf(
            "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
            "youporn.com", "spankbang.com", "tube8.com", "xtube.com", "beeg.com",
            "eporner.com", "hqporner.com", "txxx.com", "tnaflix.com", "drtuber.com",
            "brazzers.com", "bangbros.com", "realitykings.com", "naughtyamerica.com",
            "chaturbate.com", "stripchat.com", "livejasmin.com", "bongacams.com",
            "cam4.com", "myfreecams.com", "onlyfans.com", "fansly.com", "manyvids.com",
            "rule34.xxx", "nhentai.net", "hanime.tv", "hentaihaven.xxx", "e-hentai.org",
            "gelbooru.com", "danbooru.donmai.us", "motherless.com", "heavy-r.com",
            "efukt.com", "thumbzilla.com", "youjizz.com", "keezmovies.com",
            "extremetube.com", "sunporno.com", "nuvid.com", "vporn.com", "porn.com",
            "sex.com", "3movs.com", "4tube.com", "empflix.com", "fapdu.com",
            "gotporn.com", "hclips.com", "ixxx.com", "ok.xxx", "porn300.com",
            "porndoe.com", "pornhd.com", "pornone.com", "pornrox.com", "porntrex.com",
            "sxyprn.com", "vjav.com", "missav.com", "jable.tv", "javhd.com",
            "thisvid.com", "motherless.org", "literotica.com", "luscious.net"
        )
    }
}
