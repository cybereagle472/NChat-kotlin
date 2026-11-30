package com.nchat.app.feature.chats

import androidx.compose.runtime.mutableStateListOf

/**
 * Messages whose media the server no longer has (it answered 404), by message id.
 *
 * The owner's screenshot of "Couldn't load this voice message — the file is no longer on the
 * server" is why this exists: that toast was news to nobody and it appeared again on every tap.
 * WhatsApp does not announce it either — the bubble itself says the media is gone and asks the
 * sender to send it again. So a 404 is remembered here, once, and every bubble that reads this
 * registry draws that sentence instead of a player that cannot play.
 *
 * Process-wide and keyed by message id: a clip that is gone stays gone while the app runs, and
 * the bubble does not have to be the one that discovered it. Nothing is written to disk, and
 * nothing is deleted on the server by this: a 404 means the server already decided.
 */
internal object MissingMedia {

    private val ids = mutableStateListOf<String>()

    /** Reading this inside a composable subscribes it to later marks. */
    fun isGone(messageId: String): Boolean = messageId in ids

    fun mark(messageId: String) {
        if (messageId.isNotBlank() && messageId !in ids) ids += messageId
    }
}
