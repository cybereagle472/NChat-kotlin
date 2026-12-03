package com.nchat.app.core.update

import java.io.IOException
import java.net.URL

/**
 * Resolves where NChat checks for updates and where "Open release page" leads.
 *
 * The app prefers its own Cloudflare backend (`/updates/version.json` and
 * `/updates/download`) so updates keep working after the source repository is
 * made private. While a release has not yet been published to Cloudflare, the
 * public GitHub manifest remains a secondary fallback.
 */
internal object UpdateEndpoints {

    const val LEGACY_GITHUB_VERSION_URL =
        "https://raw.githubusercontent.com/cybereagle472/NChat-kotlin/main/version.json"
    const val LEGACY_GITHUB_RELEASE_PAGE =
        "https://github.com/cybereagle472/NChat-kotlin/releases/latest"

    /** Normalized HTTPS origin/base URL, or null when unconfigured or insecure. */
    private fun normalizedHttpsBase(apiBase: String): String? {
        val trimmed = apiBase.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val parsed = try {
            URL(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!parsed.protocol.equals("https", ignoreCase = true) ||
            parsed.host.isNullOrBlank() ||
            parsed.userInfo != null
        ) {
            return null
        }
        return trimmed
    }

    /** Ordered manifest URLs to try: own Cloudflare server first, GitHub fallback second. */
    fun manifestUrls(apiBase: String): List<String> {
        val base = normalizedHttpsBase(apiBase)
        return if (base != null) {
            listOf("$base/updates/version.json", LEGACY_GITHUB_VERSION_URL)
        } else {
            listOf(LEGACY_GITHUB_VERSION_URL)
        }
    }

    /** Browser download page opened by "Open release page". */
    fun releasePageUrl(apiBase: String): String {
        val base = normalizedHttpsBase(apiBase)
        return if (base != null) "$base/updates/download" else LEGACY_GITHUB_RELEASE_PAGE
    }

    /**
     * Whether a failed manifest fetch from the primary source may try the secondary fallback.
     * Refused/corrupt manifests (e.g. invalid signing fingerprint) must fail immediately.
     */
    fun shouldTryFallbackManifest(error: IOException): Boolean = when (error) {
        is InvalidUpdateDownload -> false
        is UpdateHttpException -> error.status == 404 || error.status == 408 ||
            error.status == 429 || error.status in 500..599
        else -> true
    }
}
