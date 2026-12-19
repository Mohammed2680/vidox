package com.example.data.local

import java.net.URI
import java.net.URLDecoder

/**
 * Strips credentials, tokens, and other sensitive parameters from URLs before
 * storing them in or displaying them from local link history.
 */
object UrlSanitizer {

    private val sensitiveParamKeys = setOf(
        "password",
        "passwd",
        "pwd",
        "pass",
        "token",
        "access_token",
        "refresh_token",
        "id_token",
        "auth",
        "authorization",
        "api_key",
        "apikey",
        "key",
        "secret",
        "client_secret",
        "sig",
        "signature",
        "session",
        "sessionid",
        "sid",
        "jsessionid",
        "phpsessid",
        "cookie",
        "jwt",
        "bearer",
        "code",
        "oauth",
        "credential",
        "credentials",
        "x-amz-signature",
        "x-amz-security-token",
        "x-amz-credential",
        "x-goog-signature",
        "x-goog-credential",
        "fb_access_token",
        "csrf",
        "xsrf"
    )

    private val userInfoRegex = Regex("^(https?://)[^/@\\s]+@", RegexOption.IGNORE_CASE)

    fun sanitizeForHistory(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""

        // First strip userinfo regex safely even if URI parsing fails on unusual characters
        val withoutRegexUserInfo = userInfoRegex.replace(trimmed, "$1")

        return try {
            val uri = URI(withoutRegexUserInfo)
            val scheme = uri.scheme
            val host = uri.host
            if (scheme.isNullOrBlank() || host.isNullOrBlank()) {
                fallbackSanitizeQueryAndFragment(withoutRegexUserInfo)
            } else {
                val filteredQuery = filterParamsString(uri.rawQuery)
                val filteredFragment = filterFragment(uri.rawFragment)
                val portPart = if (uri.port != -1) ":${uri.port}" else ""
                val pathPart = uri.rawPath.orEmpty()
                buildString {
                    append(scheme)
                    append("://")
                    append(host)
                    append(portPart)
                    append(pathPart)
                    if (!filteredQuery.isNullOrEmpty()) {
                        append('?')
                        append(filteredQuery)
                    }
                    if (!filteredFragment.isNullOrEmpty()) {
                        append('#')
                        append(filteredFragment)
                    }
                }
            }
        } catch (_: Exception) {
            fallbackSanitizeQueryAndFragment(withoutRegexUserInfo)
        }
    }

    private fun fallbackSanitizeQueryAndFragment(url: String): String {
        val hashIndex = url.indexOf('#')
        val beforeHash = if (hashIndex >= 0) url.substring(0, hashIndex) else url
        val rawFragment = if (hashIndex >= 0) url.substring(hashIndex + 1) else null

        val qIndex = beforeHash.indexOf('?')
        val base = if (qIndex >= 0) beforeHash.substring(0, qIndex) else beforeHash
        val rawQuery = if (qIndex >= 0) beforeHash.substring(qIndex + 1) else null

        val filteredQuery = filterParamsString(rawQuery)
        val filteredFragment = filterFragment(rawFragment)

        return buildString {
            append(base)
            if (!filteredQuery.isNullOrEmpty()) {
                append('?')
                append(filteredQuery)
            }
            if (!filteredFragment.isNullOrEmpty()) {
                append('#')
                append(filteredFragment)
            }
        }
    }

    private fun filterFragment(rawFragment: String?): String? {
        if (rawFragment.isNullOrEmpty()) return null
        return if (rawFragment.contains('=')) {
            filterParamsString(rawFragment)
        } else {
            rawFragment
        }
    }

    private fun filterParamsString(rawParams: String?): String? {
        if (rawParams.isNullOrEmpty()) return null
        val kept = rawParams.split('&')
            .filter { it.isNotBlank() }
            .filterNot { pair ->
                val rawKey = pair.substringBefore('=')
                val decodedKey = try {
                    URLDecoder.decode(rawKey, Charsets.UTF_8.name())
                } catch (_: Exception) {
                    rawKey
                }
                val normalized = decodedKey.trim().lowercase()
                isSensitiveKey(normalized)
            }
        return kept.joinToString("&").takeIf { it.isNotEmpty() }
    }

    private fun isSensitiveKey(normalizedKey: String): Boolean {
        if (normalizedKey in sensitiveParamKeys) return true
        return normalizedKey.endsWith("_token") ||
            normalizedKey.endsWith("_secret") ||
            normalizedKey.endsWith("_password") ||
            normalizedKey.endsWith("_api_key") ||
            normalizedKey.endsWith("_apikey") ||
            normalizedKey.endsWith("_session")
    }
}
