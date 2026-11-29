package com.nchat.app.data.model

import com.nchat.app.feature.chats.computeNextPollSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Step5FeaturesTest {

    @Test
    fun disappearingTimerFromSecondsMatchesAllSupportedTtls() {
        assertEquals(DisappearingTimer.Off, DisappearingTimer.fromSeconds(0))
        assertEquals(DisappearingTimer.Off, DisappearingTimer.fromSeconds(-10))
        assertEquals(DisappearingTimer.Hours24, DisappearingTimer.fromSeconds(86_400))
        assertEquals(DisappearingTimer.Days7, DisappearingTimer.fromSeconds(604_800))
        assertEquals(DisappearingTimer.Days30, DisappearingTimer.fromSeconds(2_592_000))
        assertEquals(DisappearingTimer.Days90, DisappearingTimer.fromSeconds(7_776_000))
        // Unknown positive value defaults safely to Off.
        assertEquals(DisappearingTimer.Off, DisappearingTimer.fromSeconds(1234))
    }

    @Test
    fun parsePollSummaryDecodesWorkerPayload() {
        val raw = """{"poll_id":"p1","question":"Lunch?","options":["Biryani","Tacos","Pasta"],"allow_multiple":true}"""
        val summary = parsePollSummary(raw)
        assertNotNull(summary)
        assertEquals("p1", summary!!.pollId)
        assertEquals("Lunch?", summary.question)
        assertEquals(listOf("Biryani", "Tacos", "Pasta"), summary.options)
        assertTrue(summary.allowMultiple)
    }

    @Test
    fun parsePollSummaryRejectsInvalidOrEmptyPayloads() {
        assertNull(parsePollSummary(""))
        assertNull(parsePollSummary("not json"))
        assertNull(parsePollSummary("""{"poll_id":"","question":"Q","options":["A","B"]}"""))
        assertNull(parsePollSummary("""{"poll_id":"p1","question":"","options":["A","B"]}"""))
    }

    @Test
    fun messageRenderCoversViewOnceAndPolls() {
        val pollMsg = Message(
            id = "m1",
            chatId = "c1",
            authorId = "u1",
            authorName = "Ali",
            text = """{"poll_id":"p1","question":"Movie tonight?","options":["Yes","No"],"allow_multiple":false}""",
            timestamp = 1L,
            isMine = true,
            kind = MessageKind.Poll
        )
        assertEquals("Poll: Movie tonight?", pollMsg.render())

        val unopenedPhoto = pollMsg.copy(id = "m2", kind = MessageKind.Photo, text = "", viewOnce = true, viewedAt = null)
        assertEquals("Photo (view once)", unopenedPhoto.render())

        val openedPhoto = unopenedPhoto.copy(viewedAt = "2026-11-29T10:00:00Z")
        assertEquals("Opened photo", openedPhoto.render())

        val unopenedVideo = pollMsg.copy(id = "m3", kind = MessageKind.Video, text = "", viewOnce = true, viewedAt = null)
        assertEquals("Video (view once)", unopenedVideo.render())

        val openedVideo = unopenedVideo.copy(viewedAt = "2026-11-29T10:00:00Z")
        assertEquals("Opened video", openedVideo.render())
    }

    @Test
    fun computeNextPollSelectionHandlesSingleAndMultiChoice() {
        // Single choice: select, switch, deselect.
        assertEquals(listOf(1), computeNextPollSelection(emptyList(), tappedIndex = 1, allowMultiple = false))
        assertEquals(listOf(2), computeNextPollSelection(listOf(1), tappedIndex = 2, allowMultiple = false))
        assertEquals(emptyList<Int>(), computeNextPollSelection(listOf(2), tappedIndex = 2, allowMultiple = false))

        // Multi choice: accumulate sorted, toggle off individually.
        assertEquals(listOf(0, 2), computeNextPollSelection(listOf(2), tappedIndex = 0, allowMultiple = true))
        assertEquals(listOf(2), computeNextPollSelection(listOf(0, 2), tappedIndex = 0, allowMultiple = true))
    }

    @Test
    fun pollIsClosedReflectsClosedAtField() {
        val openPoll = Poll(
            id = "p1",
            creatorId = "u1",
            chatType = "dm",
            chatId = "u1:u2",
            question = "Ready?",
            options = listOf(PollOption(0, "Yes", 1, true)),
            totalVotes = 1,
            allowMultiple = false,
            closedAt = null
        )
        assertFalse(openPoll.isClosed)
        assertTrue(openPoll.copy(closedAt = "2026-11-29T12:00:00Z").isClosed)
    }
}
