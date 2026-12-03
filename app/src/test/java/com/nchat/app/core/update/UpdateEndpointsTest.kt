package com.nchat.app.core.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UpdateEndpointsTest {

    @Test
    fun primaryManifestUsesConfiguredHttpsServerAndKeepsGithubAsSecondaryFallback() {
        val urls = UpdateEndpoints.manifestUrls("https://nchat-friends.usa66486.workers.dev/")
        assertEquals(
            listOf(
                "https://nchat-friends.usa66486.workers.dev/updates/version.json",
                UpdateEndpoints.LEGACY_GITHUB_VERSION_URL
            ),
            urls
        )
    }

    @Test
    fun blankOrNonHttpsApiBaseFallsBackToGithubManifestOnly() {
        assertEquals(
            listOf(UpdateEndpoints.LEGACY_GITHUB_VERSION_URL),
            UpdateEndpoints.manifestUrls("")
        )
        assertEquals(
            listOf(UpdateEndpoints.LEGACY_GITHUB_VERSION_URL),
            UpdateEndpoints.manifestUrls("   ")
        )
        assertEquals(
            listOf(UpdateEndpoints.LEGACY_GITHUB_VERSION_URL),
            UpdateEndpoints.manifestUrls("http://insecure.example")
        )
    }

    @Test
    fun releasePagePointsToOwnCloudflareServerWhenConfigured() {
        assertEquals(
            "https://nchat-friends.usa66486.workers.dev/updates/download",
            UpdateEndpoints.releasePageUrl("https://nchat-friends.usa66486.workers.dev///")
        )
        assertEquals(
            UpdateEndpoints.LEGACY_GITHUB_RELEASE_PAGE,
            UpdateEndpoints.releasePageUrl("")
        )
        assertEquals(
            UpdateEndpoints.LEGACY_GITHUB_RELEASE_PAGE,
            UpdateEndpoints.releasePageUrl("http://insecure.example")
        )
    }

    @Test
    fun fallbackManifestIsUsedOn404OrTransientErrorsButNeverOnInvalidSigner() {
        assertTrue(UpdateEndpoints.shouldTryFallbackManifest(UpdateHttpException(404)))
        assertTrue(UpdateEndpoints.shouldTryFallbackManifest(UpdateHttpException(503)))
        assertTrue(UpdateEndpoints.shouldTryFallbackManifest(IOException("timeout")))
        assertFalse(UpdateEndpoints.shouldTryFallbackManifest(InvalidUpdateDownload("bad signer", refusedAfterChecks = true)))
    }
}
