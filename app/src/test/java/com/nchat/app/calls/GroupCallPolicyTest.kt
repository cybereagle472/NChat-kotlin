package com.nchat.app.calls

import com.nchat.app.data.calls.GroupCallPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Who may send video in a group call.
 *
 * The rule has to be computable by every phone from the same roster, with no negotiation: two
 * phones that disagree about who is on camera produce exactly the stall this is meant to avoid. So
 * the test that matters most is the boring one — the same list always yields the same answer.
 */
class GroupCallPolicyTest {

    private val roster = listOf("zara", "ali", "mira", "omar", "sana", "bilal")

    @Test
    fun theSameRosterAlwaysGivesTheSameVideoSenders() {
        val one = GroupCallPolicy.videoSenders(roster)
        val other = GroupCallPolicy.videoSenders(roster.reversed())
        assertEquals(one, other)
        assertEquals(listOf("ali", "bilal", "mira"), one)
    }

    @Test
    fun onlyTheFirstThreeInOrderMayPublishVideo() {
        assertTrue(GroupCallPolicy.mayPublishVideo(roster, "ali"))
        assertTrue(GroupCallPolicy.mayPublishVideo(roster, "mira"))
        assertFalse(GroupCallPolicy.mayPublishVideo(roster, "omar"))
    }

    @Test
    fun aSmallCallLetsEverybodyOnCamera() {
        val two = listOf("ali", "mira")
        assertTrue(GroupCallPolicy.mayPublishVideo(two, "ali"))
        assertTrue(GroupCallPolicy.mayPublishVideo(two, "mira"))
        assertNull(GroupCallPolicy.videoNote(two, "mira", askedForVideo = true))
    }

    @Test
    fun somebodyElseGetsTheCameraWhenASenderLeaves() {
        // "ali" leaves: the fourth id in order simply becomes a sender, with no extra signalling.
        assertTrue(GroupCallPolicy.mayPublishVideo(roster - "ali", "omar"))
    }

    @Test
    fun fifteenIsTheGoalAndEightIsWhatIsHonestToday() {
        // The owner's number is 15, WhatsApp-style. What a mesh can carry is 8, and that is what is
        // enforced until the phone's SFU publish/subscribe loop exists — the gate is declarative so
        // there is exactly one place to flip when it does.
        assertEquals(15, GroupCallPolicy.SFU_PARTICIPANTS)
        assertEquals(8, GroupCallPolicy.MESH_PARTICIPANTS)
        assertEquals(
            "the enforced ceiling follows the gate",
            if (GroupCallPolicy.SFU_MEDIA_READY) 15 else 8,
            GroupCallPolicy.MAX_PARTICIPANTS
        )
    }

    @Test
    fun eightIsTheCeilingAndNineIsNotAllowed() {
        assertTrue(GroupCallPolicy.canJoin(7))
        assertFalse(GroupCallPolicy.canJoin(8))
    }

    @Test
    fun blankIdsAndDuplicatesCannotClaimACameraSlot() {
        val messy = listOf("ali", "", "  ", "ali", "mira")
        assertEquals(listOf("ali", "mira"), GroupCallPolicy.videoSenders(messy))
        assertFalse("a blank id is nobody", GroupCallPolicy.mayPublishVideo(messy, " "))
    }

    @Test
    fun theNoteIsQuietAndOnlyWhenItApplies() {
        assertNull(GroupCallPolicy.videoNote(roster, "ali", askedForVideo = true))
        assertNull("an audio-only joiner needs no explanation", GroupCallPolicy.videoNote(roster, "omar", false))
        val note = GroupCallPolicy.videoNote(roster, "omar", askedForVideo = true)
        assertTrue(note != null && note.contains("camera stays off"))
    }
}
