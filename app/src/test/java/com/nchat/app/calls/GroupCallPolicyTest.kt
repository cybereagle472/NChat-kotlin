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
    fun fifteenWithAnSfuAndEightWithout() {
        // The owner's number is 15. It is real only on the SFU path, where every phone uploads one
        // stream; on a mesh the eighth person is the last one whose audio still arrives.
        assertEquals(15, GroupCallPolicy.SFU_PARTICIPANTS)
        assertEquals(8, GroupCallPolicy.MESH_PARTICIPANTS)
        assertTrue("a ninth person fits over an SFU", GroupCallPolicy.canJoin(9, viaSfu = true))
        assertFalse("but not over a mesh", GroupCallPolicy.canJoin(9, viaSfu = false))
        assertTrue(GroupCallPolicy.canJoin(14, viaSfu = true))
        assertFalse("and fifteen is the last one", GroupCallPolicy.canJoin(15, viaSfu = true))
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
