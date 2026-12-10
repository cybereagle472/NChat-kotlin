package com.nchat.app.contract

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Offline cache Master Spec §16-27 — persistent multi-layer cache contracts.
 *
 * §16-24 multi-layer memory+disk+metadata D1+app DB, stableKeys A-G,
 * safe lifecycle, offline rules A-D, LRU eviction, account isolation.
 * §25-27 offline-first: chats open offline, media cached, sync on reconnect.
 */
class OfflineCacheContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun messageStoreIsBoundedAndSealedPerAccount() {
        val store = read("app/src/main/java/com/nchat/app/data/local/MessageStore.kt")
        assertTrue("MessageStore must cap at 300", store.contains("MAX_MESSAGES = 300") && store.contains("takeLast(MAX_MESSAGES)"))
        assertTrue("MessageStore must be per ownerId/chatId", store.contains("cache/messages/<ownerId>") || store.contains("ownerId"))
        assertTrue("MessageStore must be sealed", store.contains("sealed") || store.contains("LocalSeal"))
        assertTrue("MessageStore must be atomic rename", read("app/src/main/java/com/nchat/app/data/local/LocalFiles.kt").contains("rename") || store.contains("atomic"))
    }

    @Test
    fun mediaCachesAreBoundedLru() {
        val mediaFiles = read("app/src/main/java/com/nchat/app/network/MediaFiles.kt")
        val mediaImages = read("app/src/main/java/com/nchat/app/network/MediaImages.kt")
        val statusViewer = read("app/src/main/java/com/nchat/app/feature/status/StatusViewer.kt")

        assertTrue("MediaFiles 192MB + prune LRU", mediaFiles.contains("CACHE_BYTES = 192") && mediaFiles.contains("prune"))
        assertTrue("MediaImages 128MB DiskCache", mediaImages.contains("DISK_CACHE_BYTES = 128") && mediaImages.contains("maxSizeBytes"))
        assertTrue("StatusVideoCache 128MB LRU", statusViewer.contains("STATUS_VIDEO_CACHE_BYTES = 128") && statusViewer.contains("LeastRecentlyUsedCacheEvictor"))
    }

    @Test
    fun storageReportCoversAllCategories() {
        val report = read("app/src/main/java/com/nchat/app/data/local/StorageReport.kt")
        assertTrue("StorageReport must list images cache/media-cache", report.contains("media-cache"))
        assertTrue("StorageReport must list media cache/media", report.contains("\"media\""))
        assertTrue("StorageReport must list messages destructive", report.contains("messages") && report.contains("destructive = true"))
        assertTrue("StorageReport must format bytes", report.contains("fun format"))
    }

    @Test
    fun stableKeysUsedForAvatarsAndMedia() {
        val avatar = read("app/src/main/java/com/nchat/app/core/designsystem/NcComponents.kt")
        val bubble = read("app/src/main/java/com/nchat/app/feature/chats/MessageBubble.kt")
        val keys = read("app/src/main/java/com/nchat/app/network/MediaCacheKeys.kt")

        assertTrue("NcAvatar must use stableAvatarKey", avatar.contains("stableAvatarKey"))
        assertTrue("MessageBubble media must use stableKey", bubble.contains("MediaCacheKeys.stableKey"))
        assertTrue("MediaCacheKeys must strip query/fragment", keys.contains("substringBefore('?')") || keys.contains("toHttpUrlOrNull"))
        assertTrue("MediaCacheKeys must document §16-24 A-G", keys.contains("§16-24") && keys.contains("A-G"))
    }

    @Test
    fun offlineRulesAndCronExpiry() {
        val statusRoute = read("worker/src/routes/status.ts")
        val index = read("worker/src/index.ts")
        val cleanup = read("worker/src/lib/media-cleanup.ts")

        assertTrue("statuses must expire", statusRoute.contains("expires_at") || index.contains("runExpiredStatusCleanup"))
        assertTrue("cron 5min + daily must sweep", index.contains("*/5 * * * *") && index.contains("runExpiredStatusCleanup"))
        assertTrue("media-cleanup must delete expired status media", cleanup.contains("expires_at"))
    }

    @Test
    fun noMemoryOnlyCache() {
        val store = read("app/src/main/java/com/nchat/app/data/local/MessageStore.kt")
        val files = read("app/src/main/java/com/nchat/app/network/MediaFiles.kt")
        // Must be file-backed, not just in-memory
        assertTrue("MessageStore writes to File", store.contains("File(") && store.contains(".json"))
        assertTrue("MediaFiles writes to cacheDir/media", files.contains("cacheDir") && files.contains("\"media\""))
    }
}
