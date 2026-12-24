package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The badge after a local read.
 *
 * The complaint was precise: "I open the chat, I read it, I go back — still unread." The number
 * on the row comes from the server, and a list refresh that lands between the tap and the
 * read receipt brought the old number back. These cases pin what a local mark is allowed to do
 * — and, just as important, what it is not: something that arrived after the read is unread.
 */
class ReadMarksTest {

    @Test
    fun noMarkLeavesTheServerCountAlone() {
        assertEquals(3, unreadAfterLocalRead(serverCount = 3, lastMessageAt = 1_000L, readAt = null))
    }

    @Test
    fun aChatReadAfterItsLastMessageIsRead() {
        assertEquals(0, unreadAfterLocalRead(serverCount = 3, lastMessageAt = 1_000L, readAt = 1_001L))
    }

    @Test
    fun readingAtTheSameMomentAsTheMessageCounts() {
        assertEquals(0, unreadAfterLocalRead(serverCount = 5, lastMessageAt = 1_000L, readAt = 1_000L))
    }

    @Test
    fun somethingNewerThanTheReadIsGenuinelyUnread() {
        assertEquals(2, unreadAfterLocalRead(serverCount = 2, lastMessageAt = 2_000L, readAt = 1_000L))
    }

    @Test
    fun anEmptyChatHasNoBadgeEitherWay() {
        assertEquals(0, unreadAfterLocalRead(serverCount = 0, lastMessageAt = 9_999L, readAt = 1L))
        assertEquals(0, unreadAfterLocalRead(serverCount = -1, lastMessageAt = 9_999L, readAt = null))
    }

    @Test
    fun aMarkCanOnlyTakeAttentionAway() {
        // Whatever the mark is, the answer never exceeds the server's own count.
        for (server in 1..4) {
            for (readAt in listOf(null, 0L, 500L, 1_500L)) {
                val badge = unreadAfterLocalRead(server, lastMessageAt = 1_000L, readAt = readAt)
                assertEquals(true, badge in 0..server)
            }
        }
    }
}
