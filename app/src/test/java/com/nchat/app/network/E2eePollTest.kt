package com.nchat.app.network

import org.junit.Assert.*
import org.junit.Test

class E2eePollTest {
    @Test
    fun encryptDecryptVoteSingle() {
        val key = E2eePoll.newKey()
        val vote = listOf(1)
        val ct = E2eePoll.encryptVote(key, vote)
        assertNotNull(ct)
        val opened = E2eePoll.decryptVote(key, ct!!)
        assertEquals(vote, opened)
    }
    @Test
    fun encryptDecryptVoteMultiple() {
        val key = E2eePoll.newKey()
        val vote = listOf(0, 2, 3)
        val ct = E2eePoll.encryptVote(key, vote)!!
        assertEquals(vote, E2eePoll.decryptVote(key, ct))
    }
    @Test
    fun emptyVote() {
        val key = E2eePoll.newKey()
        val vote = emptyList<Int>()
        val ct = E2eePoll.encryptVote(key, vote)!!
        assertEquals(vote, E2eePoll.decryptVote(key, ct))
    }
    @Test
    fun wrongKeyFails() {
        val key = E2eePoll.newKey()
        val other = E2eePoll.newKey()
        val vote = listOf(0)
        val ct = E2eePoll.encryptVote(key, vote)!!
        assertNull(E2eePoll.decryptVote(other, ct))
    }
}
