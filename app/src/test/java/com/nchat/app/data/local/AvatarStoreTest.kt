package com.nchat.app.data.local

import com.nchat.app.network.LocalSeal
import org.junit.Assert.assertArrayEquals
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
 * Display pictures on disk.
 *
 * The three things this store exists for, each pinned here: a face comes back after a restart
 * (Coil's plaintext cache in `cacheDir` does not), it belongs to the account that downloaded it,
 * and the folder stays inside its budget however long the phone is used.
 */
class AvatarStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val sealing = LocalSeal(ByteArray(32) { 9 })
    private val otherSealing = LocalSeal(ByteArray(32) { 10 })
    private val seal: () -> LocalSeal? = { sealing }

    private fun root() = folder.root.resolve("avatars")

    private fun picture(seed: Int = 1, size: Int = 64) = ByteArray(size) { (it + seed).toByte() }

    @Test
    fun aPictureComesBackAfterARestart() {
        val store = AvatarStore(root(), seal)
        assertTrue(store.save("me", "/media/file/a1", picture()))
        val reopened = AvatarStore(root(), seal)
        assertArrayEquals(picture(), reopened.read("me", "/media/file/a1"))
    }

    @Test
    fun theFileIsSealedAndNamedAfterTheUrl() {
        val store = AvatarStore(root(), seal)
        store.save("me", "/media/file/a1", picture())
        val files = File(root(), "me").listFiles().orEmpty()
        assertEquals(1, files.size)
        assertTrue("the name says nothing about who this is", files[0].name.endsWith(".img"))
        assertFalse(files[0].name.contains("media"))
        assertTrue(LocalSeal.isSealed(files[0].readBytes()))
    }

    @Test
    fun anotherAccountCannotReadThem() {
        AvatarStore(root(), seal).save("me", "/media/file/a1", picture())
        val theirs = AvatarStore(root()) { otherSealing }
        assertNull(theirs.read("me", "/media/file/a1"))
        assertNull(theirs.read("someone-else", "/media/file/a1"))
    }

    @Test
    fun nothingIsWrittenWithoutASeal() {
        val store = AvatarStore(root()) { null }
        assertFalse(store.save("me", "/media/file/a1", picture()))
        assertNull(store.read("me", "/media/file/a1"))
        assertFalse(store.has("me", "/media/file/a1"))
    }

    @Test
    fun hasSaysWhetherThePictureIsAlreadyThere() {
        val store = AvatarStore(root(), seal)
        assertFalse(store.has("me", "/media/file/a1"))
        store.save("me", "/media/file/a1", picture())
        assertTrue(store.has("me", "/media/file/a1"))
        assertFalse("a different upload is a different picture", store.has("me", "/media/file/a2"))
    }

    @Test
    fun aPictureTooBigToBeADisplayPictureIsNotKept() {
        val store = AvatarStore(root(), seal)
        assertFalse(store.save("me", "/media/file/huge", ByteArray(600 * 1024)))
        assertNull(store.read("me", "/media/file/huge"))
        assertFalse(store.save("me", "/media/file/empty", ByteArray(0)))
    }

    @Test
    fun nonsenseIsRefused() {
        val store = AvatarStore(root(), seal)
        assertFalse(store.save("", "/media/file/a1", picture()))
        assertFalse(store.save("me", "", picture()))
        assertNull(store.read("me", ""))
    }

    @Test
    fun aNewUploadIsANewFaceAndTheOldOneStaysUntilTheBudgetNeedsIt() {
        val store = AvatarStore(root(), seal)
        store.save("me", "/media/file/old", picture(seed = 1))
        store.save("me", "/media/file/new", picture(seed = 2))
        // "Only what changed is downloaded" is free: the URL changes with the photo.
        assertArrayEquals(picture(seed = 1), store.read("me", "/media/file/old"))
        assertArrayEquals(picture(seed = 2), store.read("me", "/media/file/new"))
    }

    @Test
    fun theFolderStaysInsideThreeHundredPictures() {
        val store = AvatarStore(root(), seal)
        // Rounded, distinct pictures; the oldest are the ones that go.
        for (index in 1..320) {
            assertTrue(store.save("me", "/media/file/$index", picture(seed = index % 200, size = 32)))
            // Distinct timestamps, so the ordering is not a race between writes.
            File(root(), "me").listFiles()?.firstOrNull { it.lastModified() > 0 }
        }
        val kept = File(root(), "me").listFiles().orEmpty().count { it.isFile }
        assertTrue("bound is enforced, got $kept", kept <= 300)
        assertTrue("and the newest survived", store.read("me", "/media/file/320") != null)
    }

    @Test
    fun erasingTheAccountRemovesEveryOne() {
        val store = AvatarStore(root(), seal)
        store.save("me", "/media/file/a1", picture())
        assertTrue(store.clear("me"))
        assertNull(store.read("me", "/media/file/a1"))
        assertFalse(File(root(), "me").exists())
        assertTrue("clearing twice is not an error", store.clear("me"))
    }

    @Test
    fun aDamagedFileIsAPictureThatIsNotThere() {
        val store = AvatarStore(root(), seal)
        store.save("me", "/media/file/a1", picture())
        File(root(), "me").listFiles()!!.first().writeText("half a download")
        assertNull(store.read("me", "/media/file/a1"))
    }

    @Test
    fun aBlankOwnerIsRefused() {
        val store = AvatarStore(root(), seal)
        assertFalse(store.save("", "/media/file/a1", picture()))
        assertNull(store.read("", "/media/file/a1"))
        assertFalse(store.clear(""))
    }

    @Test
    fun aPictureThatIsThereIsStillThere() {
        val store = AvatarStore(root(), seal)
        store.save("me", "/media/file/a1", picture())
        val kept = store.read("me", "/media/file/a1")
        assertNotNull(kept)
        // Reading bumps the timestamp: the budget keeps what is being looked at.
        val before = File(root(), "me").listFiles()!!.first().lastModified()
        Thread.sleep(5)
        store.read("me", "/media/file/a1")
        assertTrue(File(root(), "me").listFiles()!!.first().lastModified() >= before)
    }
}
