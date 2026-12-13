package com.nchat.app.contract

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract: the opened-status cache stays under its 200 MB LRU ceiling and
 * every status cache leaves the phone when the account signs out — Phase B of
 * the WhatsApp-parity work (storage safety). Client + wiring, pinned as
 * source because the behaviour spans a Compose-free object, the auth
 * repository and the service locator that joins them.
 */
class StorageWipeContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun statusMediaCacheCarriesThe200MbLruCeiling() {
        val store = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaStore.kt")
        assertTrue("200 MB ceiling missing", store.contains("MAX_CACHE_BYTES = 200L * 1024 * 1024"))
        assertTrue("every write must trim to the budget", store.contains("trimToBudget(context)"))
        assertTrue("reads must touch the file so LRU means recently used",
            store.contains("setLastModified(System.currentTimeMillis())"))
        assertTrue("the trim must go through the tested budget helper",
            store.contains("CacheBudget.trim("))
    }

    @Test
    fun signingOutRemovesEveryStatusCache() {
        val auth = read("app/src/main/java/com/nchat/app/data/repository/RemoteAuthRepository.kt")
        val locator = read("app/src/main/java/com/nchat/app/data/ServiceLocator.kt")
        val store = read("app/src/main/java/com/nchat/app/feature/status/StatusMediaStore.kt")
        assertTrue("logOut must wipe the status caches", auth.contains("wipeStatusCaches(uid)"))
        // Both sign-out paths: the account is named before its tokens go.
        val logOutAt = auth.indexOf("override fun logOut(")
        assertTrue("logOut missing", logOutAt >= 0)
        val uidAt = auth.indexOf("tokens.userId", logOutAt)
        val clearAt = auth.indexOf("tokens.clear()", logOutAt)
        assertTrue("logOut must name the account before its tokens go", uidAt in logOutAt until clearAt)
        val deleteAt = auth.indexOf("override suspend fun deleteAccount(")
        assertTrue("deleteAccount missing", deleteAt >= 0)
        val deleteUid = auth.indexOf("tokens.userId", deleteAt)
        val deleteClear = auth.indexOf("tokens.clear()", deleteAt)
        assertTrue("deleteAccount must name the account before its tokens go", deleteUid in deleteAt until deleteClear)
        assertTrue("deleteAccount must wipe the status caches too",
            auth.indexOf("wipeStatusCaches(uid)", deleteAt) in deleteAt until deleteClear + 200)
        assertTrue("the locator must wire the wipe", locator.contains("StatusMediaStore.wipe("))
        assertTrue("the wipe must remove the opened media", store.contains("cacheDir(context).listFiles()"))
        assertTrue("the wipe must remove this account's list copy",
            store.contains("status-cache-\$uid.json"))
    }
}
