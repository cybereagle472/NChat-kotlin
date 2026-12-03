package com.nchat.app.feature.chats

import androidx.compose.runtime.mutableStateListOf

/**
 * Media the server no longer has, by the URL the message points at.
 *
 * The owner's decision of 2026-11-30 (after his screenshot of "Couldn't load this voice message —
 * the file is no longer on the server", which he called frustrating): the bubble stays exactly as
 * it always looks, and the news arrives as a short toast **when the thing is tapped**:
 * *"This media is no longer available — ask the sender to send it again."*
 *
 * That means the app has to remember which taps are hopeless, or every tap would go to the network
 * again only to fail again. A 404 is recorded here once; the bubble asks this before it plays,
 * opens or shows anything, and says the sentence instead.
 *
 * Process-wide and keyed by URL, because the media address is what the server answered about.
 * Nothing is written to disk and nothing is deleted here — a 404 means the server already decided.
 */
internal object MissingMedia {

    private val urls = mutableStateListOf<String>()

    /** Reading this inside a composable subscribes it to later marks. */
    fun isGone(url: String?): Boolean {
        val key = url?.takeIf { it.isNotBlank() } ?: return false
        return key in urls
    }

    fun mark(url: String?) {
        val key = url?.takeIf { it.isNotBlank() } ?: return
        if (key !in urls) urls += key
    }

    /** The one sentence the app says about media it can no longer fetch. */
    const val GONE_TOAST = "This media is no longer available — ask the sender to send it again."
}
