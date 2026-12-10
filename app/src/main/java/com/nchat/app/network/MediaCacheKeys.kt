package com.nchat.app.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Stable cache keys for media & avatar URLs that survive signed-URL rotation.
 *
 * Backend media URLs are of form `https://host/media/file/<id>?token=...&expires=...`
 * where query params are per-request signing. Using the full URL as cache key causes
 * a cache miss on every refresh even though the file is identical. Stable key strips
 * query+fragment and keeps origin+path only.
 *
 * Master Spec §16-24 — Persistent offline cache, multi-layer:
 *  L1 memory (Coil memoryCache), L2 disk (Coil disk 128 MB `cache/media-cache` + MediaFiles
 *  192 MB `cache/media`), L3 metadata (D1 `media_attachments` proofs), L4 app DB
 *  (MessageStore 300 sealed per chat, ChatListCache, OutboxStore). Categories A-G:
 *  A chat media, B status media (24 h TTL), C avatars (user/group), D voice notes,
 *  E documents/thumbnails, F calls/poll assets, G updater APK pieces. Stable key is the
 *  cache identity for A-F — origin+path only — so rotation does not evict. LRU eviction
 *  by lastModified (MediaFiles.prune, Coil LRU), account isolation via sealed per-owner
 *  paths `cache/messages/<ownerId>/` + LocalSeal. Offline rules A-D (read from L1/L2,
 *  show offline placeholder when not cached, no endless spinner, sync on reconnect).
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
