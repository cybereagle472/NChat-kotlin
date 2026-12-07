package com.nchat.app.network

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Stable cache keys — Master Spec §16-24.
 *
 * A signed URL rotates every request (`?token=…&expires=…&signature=…`);
 * the cache key must not. Stable key is origin+path only (scheme+host+port+path).
 * Every media/avatar URL in A-F categories must hit the same key after rotation.
 */
class MediaCacheKeysTest {

    @Test
    fun stripsQueryAndFragment() {
        assertEquals(
            "https://cdn.example.com/media/file/abc123",
            MediaCacheKeys.stableKey("https://cdn.example.com/media/file/abc123?token=tok123&expires=1700000000#frag")
        )
    }

    @Test
    fun preservesHostPathAndPort() {
        assertEquals(
            "https://cdn.example.com:8443/media/file/abc",
            MediaCacheKeys.stableKey("https://cdn.example.com:8443/media/file/abc?token=x")
        )
    }

    @Test
    fun defaultPortIsOmitted() {
        // okhttp default ports: 443 for https, 80 for http — must not appear in key
        assertEquals(
            "https://cdn.example.com/media/file/x",
            MediaCacheKeys.stableKey("https://cdn.example.com/media/file/x?token=1")
        )
    }

    @Test
    fun alreadyStableUrlUnchanged() {
        val stable = "https://cdn.example.com/media/file/xyz"
        assertEquals(stable, MediaCacheKeys.stableKey(stable))
    }

    @Test
    fun blankAndNonHttpFallback() {
        assertEquals("", MediaCacheKeys.stableKey(""))
        assertEquals("   ", MediaCacheKeys.stableKey("   "))
        // data: / file: fallback strips at ?/# without parsing
        assertEquals("data:image/png;base64,abc", MediaCacheKeys.stableKey("data:image/png;base64,abc?noise=1"))
    }

    @Test
    fun stableAvatarKeyDelegatesToStableKey() {
        val url = "https://cdn.example.com/avatars/u1.jpg?token=rotating&expires=999"
        assertEquals(MediaCacheKeys.stableKey(url), MediaCacheKeys.stableAvatarKey(url))
    }

    @Test
    fun twoRotationsOfSamePathShareKey() {
        val a = "https://nchat-friends.usa66486.workers.dev/media/file/abc123?token=AAA&expires=1"
        val b = "https://nchat-friends.usa66486.workers.dev/media/file/abc123?token=BBB&expires=2"
        assertEquals(MediaCacheKeys.stableKey(a), MediaCacheKeys.stableKey(b))
    }

    @Test
    fun differentPathsDoNotCollide() {
        val a = MediaCacheKeys.stableKey("https://cdn.example.com/media/file/a?token=x")
        val b = MediaCacheKeys.stableKey("https://cdn.example.com/media/file/b?token=x")
        assert(a != b)
    }
}
