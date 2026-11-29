package com.nchat.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies group-call realtime event classification and invite dismissal rules.
 *
 * The Cloudflare worker broadcasts `group-call:participant-left` (not `leave`) and sends
 * `group-call:ended` to members who are still ringing when the last participant hangs up.
 */
class GroupCallEventTest {

    @Test
    fun classifiesEveryWorkerGroupCallEvent() {
        assertEquals(GroupCallEventKind.Incoming, classifyGroupCallEvent("group-call:incoming"))
        assertEquals(GroupCallEventKind.Signal, classifyGroupCallEvent("group-call:signal"))
        assertEquals(GroupCallEventKind.ParticipantJoined, classifyGroupCallEvent("group-call:participant-joined"))
        assertEquals(GroupCallEventKind.ParticipantLeft, classifyGroupCallEvent("group-call:participant-left"))
        assertEquals(GroupCallEventKind.ParticipantLeft, classifyGroupCallEvent("group-call:leave"))
        assertEquals(GroupCallEventKind.Ended, classifyGroupCallEvent("group-call:ended"))
        assertEquals(GroupCallEventKind.Ignored, classifyGroupCallEvent("group-call:participant-declined"))
    }

    @Test
    fun ignoresNonGroupEventsRegardlessOfSuffix() {
        assertEquals(GroupCallEventKind.Ignored, classifyGroupCallEvent("call:incoming"))
        assertEquals(GroupCallEventKind.Ignored, classifyGroupCallEvent("call:signal"))
        assertEquals(GroupCallEventKind.Ignored, classifyGroupCallEvent("call:ended"))
        assertEquals(GroupCallEventKind.Ignored, classifyGroupCallEvent("message:new"))
    }

    @Test
    fun matchesEventNamesCaseInsensitively() {
        assertEquals(GroupCallEventKind.ParticipantLeft, classifyGroupCallEvent("GROUP-CALL:PARTICIPANT-LEFT"))
        assertEquals(GroupCallEventKind.Ended, classifyGroupCallEvent("Group-Call:Ended"))
    }

    @Test
    fun dismissesRingingInviteOnlyWhenCallMatchesOrIsUnspecified() {
        val invite = GroupCallInvite(
            callId = "call-1",
            groupId = "group-1",
            groupName = "Family",
            fromName = "Alice",
            video = true
        )
        assertTrue(shouldDismissGroupInvite(invite, "call-1"))
        assertTrue(shouldDismissGroupInvite(invite, null))
        assertFalse(shouldDismissGroupInvite(invite, "call-2"))
        assertFalse(shouldDismissGroupInvite(null, "call-1"))
    }
}
