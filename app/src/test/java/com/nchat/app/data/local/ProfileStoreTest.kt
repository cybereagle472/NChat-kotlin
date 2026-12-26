package com.nchat.app.data.local

import com.nchat.app.data.model.UserProfile
import com.nchat.app.network.LocalSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The account's own profile, kept on the phone.
 *
 * What matters: the About text and the @handle cooldown survive a restart (the two things the
 * token identity never held), one account cannot read another's, the file is sealed, and a
 * rejected edit — which is never written — cannot come back as if it had worked.
 */
class ProfileStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val sealing = LocalSeal(ByteArray(32) { 5 })
    private val otherSealing = LocalSeal(ByteArray(32) { 6 })
    private val seal: () -> LocalSeal? = { sealing }

    private fun root() = folder.root.resolve("own-profile")

    private fun snapshot(
        name: String = "Ayesha Khan",
        handle: String = "@ayesha",
        about: String = "Coffee and code",
        avatarUrl: String? = "/media/file/abc"
    ) = ProfileStore.Snapshot(
        fullName = name,
        handle = handle,
        about = about,
        avatarUrl = avatarUrl,
        usernameChangeAllowedAt = "2026-12-27T00:00:00.000Z",
        usernameLastChanged = "2026-12-20T00:00:00.000Z"
    )

    @Test
    fun theProfileComesBackAfterARestart() {
        assertTrue(ProfileStore(root(), seal).save("me", snapshot()))
        val kept = ProfileStore(root(), seal).load("me")
        assertNotNull(kept)
        assertEquals("Coffee and code", kept!!.about)
        assertEquals("@ayesha", kept.handle)
        assertEquals("2026-12-27T00:00:00.000Z", kept.usernameChangeAllowedAt)
    }

    @Test
    fun theFileIsSealedAndPerAccount() {
        val store = ProfileStore(root(), seal)
        store.save("me", snapshot())
        val raw = File(root(), "me.json").readBytes()
        assertTrue(LocalSeal.isSealed(raw))
        assertFalse(String(raw, Charsets.UTF_8).contains("Coffee and code"))

        val theirs = ProfileStore(root()) { otherSealing }
        assertNull("another account never reads it", theirs.load("me"))
    }

    @Test
    fun nothingIsWrittenWithoutASeal() {
        val store = ProfileStore(root()) { null }
        assertFalse(store.save("me", snapshot()))
        assertFalse(File(root(), "me.json").exists())
        assertNull(store.load("me"))
    }

    @Test
    fun anEmptyProfileIsNeitherKeptNorPainted() {
        val store = ProfileStore(root(), seal)
        assertTrue(store.save("me", ProfileStore.Snapshot()))
        assertNull("nothing to show", store.load("me"))
    }

    @Test
    fun nonsenseIsTrimmed() {
        val store = ProfileStore(root(), seal)
        store.save("me", snapshot(about = "x".repeat(5_000), handle = "@" + "y".repeat(200)))
        val kept = store.load("me")!!
        assertEquals(500, kept.about.length)
        assertEquals(64, kept.handle.length)
    }

    @Test
    fun erasingTheAccountRemovesTheFile() {
        val store = ProfileStore(root(), seal)
        store.save("me", snapshot())
        assertTrue(store.clear("me"))
        assertFalse(File(root(), "me.json").exists())
        assertTrue("clearing twice is not an error", store.clear("me"))
    }

    @Test
    fun aBlankOwnerIsRefused() {
        val store = ProfileStore(root(), seal)
        assertFalse(store.save("", snapshot()))
        assertNull(store.load(""))
        assertFalse(store.clear(""))
    }

    @Test
    fun aCorruptFileIsNotACrash() {
        val store = ProfileStore(root(), seal)
        store.save("me", snapshot())
        File(root(), "me.json").writeText("torn write")
        assertNull(store.load("me"))
    }

    @Test
    fun theSnapshotIsWhatTheScreenDraws() {
        val profile = snapshot().toUserProfile()
        assertEquals("Ayesha Khan", profile.fullName)
        assertEquals("@ayesha", profile.handle)
        assertEquals("Coffee and code", profile.about)
        assertEquals("/media/file/abc", profile.avatarUrl)
        // The screen does not show a phone number and nothing reads it, so it is not kept.
        assertEquals("", profile.phoneNumber)
    }

    @Test
    fun whatIsKeptIsWhatTheServerConfirmed() {
        val confirmed = UserProfile(
            fullName = "Ayesha Khan",
            handle = "@ayesha",
            about = "Coffee and code",
            phoneNumber = "+92 300 0000000",
            avatarUrl = "/media/file/abc",
            usernameChangeAllowedAt = "2026-12-27T00:00:00.000Z",
            usernameLastChanged = "2026-12-20T00:00:00.000Z"
        )
        val kept = confirmed.toSnapshot(savedAt = 7L)
        assertEquals("Ayesha Khan", kept.fullName)
        assertEquals(7L, kept.savedAt)
        // Round trip through the store is the same profile, minus the phone number.
        val store = ProfileStore(root(), seal)
        store.save("me", kept)
        assertEquals("", store.load("me")!!.toUserProfile().phoneNumber)
    }
}
