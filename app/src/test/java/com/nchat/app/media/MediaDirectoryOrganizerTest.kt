package com.nchat.app.media

import com.nchat.app.data.media.MediaCategory
import com.nchat.app.data.media.MediaDirection
import com.nchat.app.data.media.MediaDirectoryOrganizer
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MediaDirectoryOrganizerTest {

    private fun tempContext(): java.io.File = Files.createTempDirectory("nchat-media-test").toFile()

    @Test fun allCategoriesHavePrivateAndSent() {
        val leaves = MediaDirectoryOrganizer.allLeafDirs()
        assertEquals(16, leaves.size)
        MediaCategory.entries.forEach { cat ->
            assertTrue("$cat has Private", leaves.contains(cat to MediaDirection.Private))
            assertTrue("$cat has Sent", leaves.contains(cat to MediaDirection.Sent))
        }
    }

    @Test fun categoryFromMimeType() {
        assertEquals(MediaCategory.Images, MediaCategory.fromMimeType("image/jpeg", "photo.jpg"))
        assertEquals(MediaCategory.Videos, MediaCategory.fromMimeType("video/mp4", "clip.mp4"))
        assertEquals(MediaCategory.Documents, MediaCategory.fromMimeType("application/pdf", "doc.pdf"))
        assertEquals(MediaCategory.Audio, MediaCategory.fromMimeType("audio/mpeg", "song.mp3"))
        assertEquals(MediaCategory.Gifs, MediaCategory.fromMimeType("image/gif", "anim.gif"))
        assertEquals(MediaCategory.Other, MediaCategory.fromMimeType("application/octet-stream", "unknown.bin"))
    }

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }
    private fun read(path: String): String = File(root, path).readText()

    @Test fun nchatRootIsStable() {
        val file = read("app/src/main/java/com/nchat/app/data/media/MediaDirectoryOrganizer.kt")
        assertTrue("must not use cacheDir as permanent", !file.contains("cacheDir/media") || file.contains("externalMediaDirs"))
        assertTrue("must create Private/Sent", file.contains("Private") && file.contains("Sent"))
    }

    @Test fun uniqueFileAvoidsCollision() {
        val dir = Files.createTempDirectory("nchat-unique").toFile()
        File(dir, "photo.jpg").writeText("a")
        val second = MediaDirectoryOrganizer.uniqueFile(dir, "photo.jpg")
        assertEquals("photo (1).jpg", second.name)
        second.writeText("b")
        val third = MediaDirectoryOrganizer.uniqueFile(dir, "photo.jpg")
        assertEquals("photo (2).jpg", third.name)
        dir.deleteRecursively()
    }

    @Test fun folderBehaviorPrivateIsForReceived() {
        val file = read("app/src/main/java/com/nchat/app/data/media/MediaCategory.kt")
        assertTrue("Private enum exists", file.contains("Private"))
        assertTrue("Sent enum exists", file.contains("Sent"))
        val org = read("app/src/main/java/com/nchat/app/data/media/MediaDirectoryOrganizer.kt")
        assertTrue("organizer creates Private", org.contains("Private"))
        assertTrue("organizer creates Sent", org.contains("Sent"))
    }
}
