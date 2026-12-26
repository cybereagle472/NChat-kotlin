package com.nchat.app.feature.chats

import com.nchat.app.data.model.Message
import com.nchat.app.network.E2eeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How a conversation is listed on the screen: a line for each day, a bubble
 * for each message — and one notice for a stretch of messages this phone has
 * no key for, however many there are. A phone that is new to an account used
 * to show a wall of "can't be shown" in their place, one for every message.
 */
class ConversationTimelineTest {
    private val day = 24L * 60 * 60 * 1000

    private fun label(at: Long): String = "day ${at / day}"

    private fun text(id: String, at: Long, author: String = "peer") = Message(
        id = id,
        chatId = "peer",
        authorId = author,
        authorName = author,
        text = "words",
        timestamp = at,
        isMine = author == "me",
        encrypted = true,
    )

    /** A sealed message this phone has no key for, as the repository hands it over. */
    private fun locked(id: String, at: Long, author: String = "peer") =
        text(id, at, author).copy(text = E2eeText.CANNOT_SHOW, encrypted = false, unreadable = true)

    private fun timeline(messages: List<Message>, firstUnreadId: String? = null) = buildTimeline(messages, firstUnreadId, ::label)

    @Test
    fun aConversationWithNothingLockedIsListedMessageByMessage() {
        val a = text("a", 10)
        val b = text("b", 20)
        val c = text("c", 30, author = "me")
        val d = text("d", day + 10)
        assertEquals(
            listOf(
                TimelineItem.Separator("day 0"),
                TimelineItem.Bubble(a, showSender = true),
                TimelineItem.Bubble(b, showSender = false),
                TimelineItem.Bubble(c, showSender = true),
                TimelineItem.Separator("day 1"),
                TimelineItem.Bubble(d, showSender = true),
            ),
            timeline(listOf(a, b, c, d)),
        )
        assertEquals(emptyList<TimelineItem>(), timeline(emptyList()))
    }

    @Test
    fun everyWaitingMessageKeepsItsOwnPlaceInTheThread() {
        // Owner, 2026-11-30: "it should show for each message like WhatsApp, it should not show in
        // one big box for all combine unavailable msgs".
        val first = locked("l1", 10)
        val second = locked("l2", 20, author = "me")
        val third = locked("l3", day + 10)
        val readable = text("r1", day + 20)
        val alone = locked("l4", day + 30)
        val last = text("r2", 2 * day + 10)
        assertEquals(
            listOf(
                TimelineItem.Separator("day 0"),
                TimelineItem.Locked(listOf(first)),
                TimelineItem.Locked(listOf(second)),
                TimelineItem.Separator("day 1"),
                TimelineItem.Locked(listOf(third)),
                TimelineItem.Bubble(readable, showSender = true),
                TimelineItem.Locked(listOf(alone)),
                TimelineItem.Separator("day 2"),
                TimelineItem.Bubble(last, showSender = true),
            ),
            timeline(listOf(first, second, third, readable, alone, last)),
        )
    }

    @Test
    fun aWholeHistoryThisPhoneCannotShowIsARowPerMessageAndNotAWall() {
        // What the owner rejected was a *wall of the same sentence*: it said the same three words
        // three hundred times. His replacement keeps the shape of the thread — one quiet bubble
        // per message, each with its own time — which is also what WhatsApp lists.
        val history = (0 until 300).map { locked("m$it", it * (day / 10)) }
        val items = timeline(history)
        val rows = items.filterIsInstance<TimelineItem.Locked>()
        assertEquals(300, rows.size)
        assertTrue("one message per row", rows.all { it.messages.size == 1 })
        assertEquals(history.map { it.id }, rows.map { it.messages.single().id })
    }

    @Test
    fun whatABackupCannotBringBackIsStillToldMessageByMessage() {
        // Content of a kind this build does not know, a file that is gone, a deleted message:
        // each says what is the matter with it, and none of them is what "Restore backup" is for.
        val newer = locked("newer", 20).copy(text = E2eeText.NEEDS_UPDATE)
        val gone = locked("gone", 30).copy(text = E2eeText.FILE_UNAVAILABLE)
        val deleted = locked("deleted", 40).copy(deleted = true)
        val before = locked("before", 10)
        val after = locked("after", 50)
        assertEquals(
            listOf(
                TimelineItem.Separator("day 0"),
                TimelineItem.Locked(listOf(before)),
                TimelineItem.Bubble(newer, showSender = true),
                TimelineItem.Bubble(gone, showSender = false),
                TimelineItem.Bubble(deleted, showSender = false),
                TimelineItem.Locked(listOf(after)),
            ),
            timeline(listOf(before, newer, gone, deleted, after)),
        )
        assertTrue(before.lockedHere)
        assertFalse(newer.lockedHere)
        assertFalse(gone.lockedHere)
        assertFalse(deleted.lockedHere)
        assertFalse("a message that opened is not locked, whatever it says", text("t", 1).copy(text = E2eeText.CANNOT_SHOW).lockedHere)
    }

    @Test
    fun afterANoticeTheNextBubbleSaysWhoWroteIt() {
        val before = text("a", 10)
        val hidden = locked("l", 20)
        val after = text("b", 30)
        val items = timeline(listOf(before, hidden, after))
        assertEquals(TimelineItem.Bubble(after, showSender = true), items.last())
    }

    @Test
    fun theUnreadMarkerStandsBeforeTheNoticeWhenTheFirstUnreadMessageIsInIt() {
        val read = text("a", 10)
        val l1 = locked("l1", 20)
        val l2 = locked("l2", 30)
        val l3 = locked("l3", 40)
        val new = text("b", 50)
        assertEquals(
            listOf(
                TimelineItem.Separator("day 0"),
                TimelineItem.Bubble(read, showSender = true),
                TimelineItem.Locked(listOf(l1)),
                // The marker stands before the waiting message that was first unread — its own
                // bubble now, so the marker sits exactly where the unread run begins.
                TimelineItem.UnreadDivider,
                TimelineItem.Locked(listOf(l2)),
                TimelineItem.Locked(listOf(l3)),
                TimelineItem.Bubble(new, showSender = true),
            ),
            timeline(listOf(read, l1, l2, l3, new), firstUnreadId = "l2"),
        )
        // …and where it always stood when the first unread message is one that can be shown.
        assertEquals(
            listOf(
                TimelineItem.Separator("day 0"),
                TimelineItem.Bubble(read, showSender = true),
                TimelineItem.Locked(listOf(l1)),
                TimelineItem.Locked(listOf(l2)),
                TimelineItem.Locked(listOf(l3)),
                TimelineItem.UnreadDivider,
                TimelineItem.Bubble(new, showSender = true),
            ),
            timeline(listOf(read, l1, l2, l3, new), firstUnreadId = "b"),
        )
        assertEquals("once", 1, timeline(listOf(l1, l2, l3), firstUnreadId = "l1").count { it is TimelineItem.UnreadDivider })
    }

    @Test
    fun aMessageIsFoundWhereItIsListed() {
        val a = text("a", 10)
        val l1 = locked("l1", 20)
        val l2 = locked("l2", 30)
        val b = text("b", 40)
        val items = timeline(listOf(a, l1, l2, b))
        // separator, a, waiting, waiting, b
        assertEquals(1, items.indexOfMessage("a"))
        assertEquals("a waiting message is found in its own row", 2, items.indexOfMessage("l1"))
        assertEquals(3, items.indexOfMessage("l2"))
        assertEquals(4, items.indexOfMessage("b"))
        assertEquals(-1, items.indexOfMessage("not loaded"))
    }

    @Test
    fun everyRowHasAKeyOfItsOwnAndKeepsItWhenOlderMessagesJoinTheList() {
        val l2 = locked("l2", day + 20)
        val l3 = locked("l3", day + 30)
        val readable = text("r", 2 * day + 10)
        val later = locked("l4", 2 * day + 20)
        val page = timeline(listOf(l2, l3, readable, later))
        assertEquals("no two rows share a key", page.size, page.map { it.key }.toSet().size)
        assertEquals("one row per waiting message (three of the four)", 3, page.count { it is TimelineItem.Locked })

        // An older page arrives: older messages are new rows above, and every row that was
        // already on screen keeps the key it had, so the list does not jump.
        val l0 = locked("l0", 10)
        val l1 = locked("l1", day + 10)
        val more = timeline(listOf(l0, l1, l2, l3, readable, later))
        for (id in listOf("l2", "l3", "r", "l4")) {
            assertEquals(
                "the row holding $id keeps its key when older messages arrive above it",
                page[page.indexOfMessage(id)].key,
                more[more.indexOfMessage(id)].key
            )
        }
        assertEquals(5, more.count { it is TimelineItem.Locked })
    }

    @Test
    fun theNoticeIsQuietAndSaysWhatIsHappening() {
        // The owner's screenshot: "this pop up is very frustrating… make it professional".
        // A missing key is a message still on its way, not an error, so the notice says so in
        // WhatsApp's words and never in the language of a failure.
        assertEquals("Waiting for this message", RestoreText.WAITING_TITLE)
        assertEquals("This may take a while.", RestoreText.WAITING_BODY)
        assertTrue(
            "why, in words true of a new phone and of one the account came back to",
            RestoreText.WAITING_WHY.contains("before you signed in on this phone")
        )
        val said = listOf(
            RestoreText.WAITING_TITLE,
            RestoreText.WAITING_BODY,
            RestoreText.WAITING_WHY
        )
        for (line in said) {
            assertFalse("no alarm in: $line", line.contains("can't be shown") || line.contains("error"))
            assertFalse("no emoji in: $line", line.contains("\uD83D\uDD12"))
        }
        assertEquals("Restore backup", RestoreText.RESTORE)
    }

    @Test
    fun theQuestionAfterSigningInSaysWhatItIsAboutAndThatItCanWait() {
        assertEquals("Restore your messages?", RestoreText.ASK_TITLE)
        val body = RestoreText.ASK_BODY
        assertTrue(body, body.contains("backup"))
        assertTrue("it is about messages from before, not the ones to come", body.contains("before you signed in on this phone"))
        assertTrue("where to find it later", body.contains("Settings") && body.contains("Chat backup"))
        assertEquals("Restore backup", RestoreText.RESTORE)
        assertEquals("Not now", RestoreText.NOT_NOW)
    }

    @Test fun historyAndTypingDoNotCountAsOutgoingSends() {
        assertFalse(shouldFollowConversation("mine", "mine", true, false))
        assertFalse(shouldFollowConversation("peer", "peer", false, false))
        assertFalse(shouldFollowConversation("old", "incoming", false, false))
        assertFalse(shouldFollowConversation(null, "cached", true, false))
    }

    @Test fun newOutgoingAndBottomReadersFollow() {
        assertTrue(shouldFollowConversation("old", "new", true, false))
        assertTrue(shouldFollowConversation("old", "incoming", false, true))
        assertTrue(shouldFollowConversation("same", "same", false, true))
    }

    @Test fun dayLabelsAreComputedOncePerLocalDay() {
        val calendar = java.util.GregorianCalendar(2026, 11, 14, 10, 0)
        val morning = calendar.timeInMillis
        calendar.set(java.util.Calendar.HOUR_OF_DAY, 18)
        val evening = calendar.timeInMillis
        calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
        var calls = 0
        val label = cachedDayLabels { calls++; "label-$calls" }
        assertEquals(label(morning), label(evening))
        assertEquals(1, calls)
        assertEquals("label-2", label(calendar.timeInMillis))
        assertEquals(2, calls)
    }

    @Test fun localDayCacheHandlesDstAndYearBoundaries() {
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"))
            val calendar = java.util.GregorianCalendar(2026, 2, 8, 0, 30)
            var calls = 0
            val label = cachedDayLabels { calls++; "day-$calls" }
            val first = label(calendar.timeInMillis)
            calendar.set(java.util.Calendar.HOUR_OF_DAY, 23)
            assertEquals(first, label(calendar.timeInMillis))
            calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            assertEquals("day-2", label(calendar.timeInMillis))
            calendar.set(2026, 11, 31, 12, 0)
            assertEquals("day-3", label(calendar.timeInMillis))
            calendar.add(java.util.Calendar.DAY_OF_YEAR, 1)
            assertEquals("day-4", label(calendar.timeInMillis))
        } finally { java.util.TimeZone.setDefault(original) }
    }

    @Test fun deletingNewestDoesNotTreatExposedOwnMessageAsASend() {
        assertFalse(shouldFollowConversation("deleted", "older-own", true, false, true))
    }

    @Test fun threeHundredSameDayMessagesNeedOneLabelCalculation() {
        val at = java.util.GregorianCalendar(2026, 11, 14, 12, 0).timeInMillis
        var baselineCalls = 0
        buildTimeline((0 until 300).map { text("$it", at + it) }) {
            baselineCalls++; "Today"
        }
        var cachedCalls = 0
        buildTimeline(
            (0 until 300).map { text("$it", at + it) },
            dayLabel = cachedDayLabels { cachedCalls++; "Today" }
        )
        assertEquals(300, baselineCalls)
        assertEquals(1, cachedCalls)
    }
}
