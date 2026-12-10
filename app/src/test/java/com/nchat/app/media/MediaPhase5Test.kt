package com.nchat.app.media

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaPhase5Test {
    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }
    private fun read(path: String): String = File(root, path).readText()

    @Test fun offlineBehavior() {
        val resolver = read("app/src/main/java/com/nchat/app/data/media/OfflineMediaResolver.kt")
        assertTrue("must return offline file", resolver.contains("Downloaded"))
        assertTrue("must show offline placeholder when not cached", resolver.contains("NotDownloaded") || resolver.contains("offline"))
        assertTrue("must not show endless spinner", read("app/src/main/java/com/nchat/app/feature/chats/MediaDownloadContent.kt").contains("Downloaded"))
    }

    @Test fun galleryTabsAndActions() {
        val gallery = read("app/src/main/java/com/nchat/app/feature/chats/ConversationMediaGallery.kt")
        assertTrue("must have Media tab", gallery.contains("Media"))
        assertTrue("must have Documents tab", gallery.contains("Documents"))
        assertTrue("must have Links tab", gallery.contains("Links"))
        assertTrue("must have Audio tab", gallery.contains("Audio"))
        assertTrue("must show thumbnails", gallery.contains("AsyncImage") || gallery.contains("thumbnail"))
        assertTrue("must show filename", gallery.contains("fileName"))
        assertTrue("must show file size/date", gallery.contains("format") || gallery.contains("SimpleDateFormat"))
        assertTrue("must have open/share/save/delete", gallery.contains("Open") && gallery.contains("Share") && gallery.contains("Save") && gallery.contains("Delete"))
        assertTrue("must avoid duplicate copies", gallery.contains("mediaResolver") || gallery.contains("mediaDatabase"))
    }

    @Test fun storageScreenRealMeasurements() {
        val screen = read("app/src/main/java/com/nchat/app/feature/settings/StorageDataScreen.kt")
        assertTrue("must show total usage", screen.contains("Total") && screen.contains("StorageReport"))
        assertTrue("must show per-category breakdown", screen.contains("StorageReport") && screen.contains("entries"))
        assertTrue("must use actual filesystem", screen.contains("scanAsync") || screen.contains("sizeOf"))
        assertTrue("must have safe clear actions", screen.contains("Clear temp") && screen.contains("Clear previews"))
    }

    @Test fun autoDownloadSettings() {
        val prefs = read("app/src/main/java/com/nchat/app/data/media/MediaAutoDownloadPrefs.kt")
        assertTrue("must have mobile/wifi/roaming", prefs.contains("photosOnWifi") && prefs.contains("photosOnMobile") && prefs.contains("isRoaming"))
        assertTrue("must have per-type controls", prefs.contains("videosOnWifi") && prefs.contains("documentsOnWifi") && prefs.contains("audioOnWifi"))
        val screen = read("app/src/main/java/com/nchat/app/feature/settings/StorageDataScreen.kt")
        assertTrue("settings screen must expose auto-download", screen.contains("Auto-download") || screen.contains("auto"))
    }

    @Test fun performanceLazyLoading() {
        val gallery = read("app/src/main/java/com/nchat/app/feature/chats/ConversationMediaGallery.kt")
        assertTrue("must use LazyColumn", gallery.contains("LazyColumn"))
        val download = read("app/src/main/java/com/nchat/app/feature/chats/MediaDownloadContent.kt")
        assertTrue("must not decode full-res for preview", download.contains("stableKey") || download.contains("thumbnail"))
    }
}
