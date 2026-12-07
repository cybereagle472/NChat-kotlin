package com.nchat.app.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Stable cache keys for media & avatar URLs that survive signed-URL rotation.
 *
 * Backend media URLs are of form `https://host/media/file/<id>?token=...&expires=...`
 * where query params are per-request signing. Using the full URL as cache key causes
 * a cache miss on every refresh even though the file is identical. Stable key strips
 * query+fragment and keeps origin+path only.
 */
object MediaCacheKeys {

    /** Stable key for Coil disk/memory cache: origin + path, no query/fragment. */
    fun stableKey(url: String): String {
        if (url.isBlank()) return url
        // Fast path: no query/fragment → already stable
        if (!url.contains('?') && !url.contains('#')) return url
        val parsed = url.toHttpUrlOrNull()
        if (parsed != null) {
            // Preserve scheme+host+port+path exactly; strip query/fragment
            val portPart = if (parsed.port != okhttp3.HttpUrl.defaultPort(parsed.scheme)) ":${parsed.port}" else ""
            return "${parsed.scheme}://${parsed.host}$portPart${parsed.encodedPath}"
        }
        // Fallback for non-http schemes (data:, file:)
        return url.substringBefore('?').substringBefore('#')
    }

    /** Avatar URLs are also signed; same stable-key rule applies. */
    fun stableAvatarKey(url: String): String = stableKey(url)
}
