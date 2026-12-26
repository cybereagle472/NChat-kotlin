package com.nchat.app.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 5 is a foundation only, and must stay one until Phase 6 is approved.
 *
 * The danger with a dormant feature is that it stops being dormant by accident: one `since=`
 * argument added to the API, one call wired into `ServiceLocator`, and the app starts making
 * incremental requests against endpoints that do not understand them, with a cursor that would
 * silently skip rows. These assertions are the fence around that.
 *
 * A source assertion is a tripwire, not a proof: the behaviour itself is covered by the other
 * Phase 5 test classes. What is checked here is that the *shape* of the foundation has not been
 * quietly widened — no delta parameter, no wiring, no new persisted field, one place that deletes.
 */
class Phase5FoundationContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/polls.ts").isFile }

    private fun read(path: String) = File(root, path).readText()
    private fun exists(path: String) = File(root, path).exists()

    private fun code(text: String): String = text
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//[^\\n]*"), "")

    /** The `val` names a serialisable class declares, read from its primary constructor only. */
    private fun fieldsOf(source: String, marker: String): List<String> {
        val start = source.indexOf(marker)
        assertTrue("$marker is declared", start >= 0)
        val body = StringBuilder()
        var depth = 0
        for (index in start + marker.length - 1 until source.length) {
            val char = source[index]
            if (char == '(') depth++
            if (char == ')') {
                depth--
                if (depth == 0) break
            }
            body.append(char)
        }
        return Regex("val (\\w+):").findAll(body).map { it.groupValues[1] }.toList()
    }

    private val api get() = code(read("app/src/main/java/com/nchat/app/network/NChatApi.kt"))
    private val locator get() = code(read("app/src/main/java/com/nchat/app/data/ServiceLocator.kt"))
    private val store get() = code(read("app/src/main/java/com/nchat/app/data/local/SyncStateStore.kt"))
    private val merge get() = code(read("app/src/main/java/com/nchat/app/core/util/SyncMerge.kt"))

    // ------------------------------------------------------------------ dormant, not active

    @Test
    fun nothingAsksTheServerWhatChangedYet() {
        // Phase 6 owns `?since=`. Until it exists, no request may carry one: an old worker would
        // ignore it and the client would believe it had a delta.
        listOf(
            "app/src/main/java/com/nchat/app/network/NChatApi.kt",
            "app/src/main/java/com/nchat/app/network/APIClient.kt",
            "app/src/main/java/com/nchat/app/network/ApiClient.kt"
        ).filter { exists(it) }.forEach { path ->
            val source = code(read(path))
            assertFalse("$path must not send a since/updated_since parameter", source.contains("since="))
            assertFalse("$path must not send a delta parameter", source.contains("\"since\""))
        }
        assertTrue("the message paging cursor (unrelated) is still the only cursor in the API", api.contains("cursor"))
    }

    @Test
    fun theStoreIsNotWiredIntoTheRunningApp() {
        // No construction, no calls: the feature cannot change behaviour because nothing invokes it.
        assertFalse(locator.contains("SyncStateStore"))
        assertFalse(locator.contains("SyncPolicy"))
        assertFalse(locator.contains("SyncMerge"))
    }

    @Test
    fun theFullRefreshPathIsUntouched() {
        // The behaviour that must remain identical while Phase 6 is pending: the same two whole-list
        // calls, and the same guard against persisting a half answer.
        val repo = code(read("app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt"))
        assertTrue(repo.contains("api.chats()"))
        assertTrue(repo.contains("api.groups()"))
        assertTrue("the half-answer guard is still there", repo.contains("chatsTrusted"))
        assertTrue(repo.contains("groupsTrusted"))
    }

    // ------------------------------------------------------------------ no schema, no backend

    @Test
    fun noBackendOrMigrationFileWasTouched() {
        // Phase 6 is not approved. A migration appearing here would be it starting without one.
        val migrations = File(root, "worker/migrations").listFiles()?.map { it.name }?.sorted() ?: emptyList()
        assertEquals("no migration was added", listOf(
            "0001_init.sql", "0002_privacy_extra.sql", "0003_group_voice_duration.sql",
            "0004_group_read_state.sql", "0005_group_calls.sql", "0006_trusted_media_references.sql",
            "0007_restore_friendships.sql", "0008_e2ee_keys.sql", "0009_e2ee_attachments_groups.sql",
            "0010_message_delivered_at.sql", "0011_step5_chat_features.sql", "0012_call_quality.sql",
            "0014_deleted_accounts.sql", "0015_status_custom_audience.sql", "0016_media_uploads.sql",
            "0017_e2ee_remaining.sql", "0018_e2ee_columns.sql", "0019_status_client_id.sql",
            "0020_message_status_ref.sql", "0021_status_feed_cursor.sql"
        ), migrations)
        // The foundation must not reach into the worker at all.
        listOf("core/util/SyncPolicy.kt", "core/util/SyncMerge.kt", "data/local/SyncStateStore.kt").forEach {
            val source = code(read("app/src/main/java/com/nchat/app/$it"))
            assertFalse("$it must not touch the backend", source.contains("worker/"))
        }
    }

    @Test
    fun noE2eeOrSealedFormatWasChanged() {
        // The new store reuses LocalFiles/LocalSeal exactly as they are; it does not introduce a
        // second sealing scheme, and it holds metadata only.
        assertTrue("it seals through the existing machinery", store.contains("LocalFiles("))
        assertFalse("no new crypto", store.contains("javax.crypto"))

        // Metadata only, and exactly the metadata that was reviewed: a new persisted field cannot
        // appear without this test failing and somebody looking at it. Read from the declarations,
        // not from prose, so a comment can neither satisfy nor break it.
        assertEquals(
            "the state may hold a place, an instant and a failure count — never content",
            listOf(
                "ownerId", "cursors", "failures", "nextAttemptAtMillis", "lastAttemptAtMillis",
                "lastSyncedAtMillis"
            ),
            fieldsOf(store, "data class SyncAccountState(")
        )
        assertEquals(
            listOf("value", "recordedAtMillis"),
            fieldsOf(store, "data class SyncCursor(")
        )
    }

    // ------------------------------------------------------------------ account scoping

    @Test
    fun everySyncStateOperationTakesAnOwner() {
        val publicFns = Regex("fun (\\w+)\\(([^)]*)\\)").findAll(store).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val mustBeScoped = setOf("load", "cursorOf", "attemptsOf", "recordAttempt", "recordSuccess", "clear")
        mustBeScoped.forEach { name ->
            val signature = publicFns.firstOrNull { it.first == name }?.second ?: ""
            assertTrue("$name must take an ownerId", signature.contains("ownerId"))
        }
        // And the owner is part of the state, checked on read, behind a name that cannot leave the
        // directory.
        assertTrue("the owner is checked on read", store.contains("belongsTo(ownerId)"))
        assertTrue("one file per account", store.contains("File(root, \"\$ownerId.json\")"))
        assertTrue("and a name that could escape it is refused", store.contains("fun isSafeOwner("))
        assertTrue(store.contains("it == '/' || it == '\\\\'"))
    }

    @Test
    fun aMissingOrCorruptFileFallsBackToAFullRefresh() {
        assertTrue(
            "an unreadable file returns an empty state, which means 'ask for everything'",
            store.contains("?: return SyncAccountState()")
        )
        assertTrue("and a decode failure does too", store.contains("getOrNull()"))
    }

    @Test
    fun theCursorIsWrittenOnlyAfterTheData() {
        // The one ordering that matters, enforced at the only two places that can move a cursor.
        assertTrue("no advance without a positive write result", store.contains("if (!dataWritten"))
        assertTrue("and no rewind", store.contains("cursorAtMillis < known"))
        assertTrue("a success that did not land is recorded as a failure", store.contains("SyncPolicy.afterFailure"))
        assertFalse("a merge never advances a cursor itself", merge.contains("cursor"))
    }

    @Test
    fun aDeletionNeedsAWholeAnswer() {
        val policy = merge
        // Every removal is a tombstone in the one loop; nothing may filter the local list by
        // membership in the incoming one.
        assertTrue(policy.contains("deletedIds.forEach"))
        assertTrue("the only removal is the tombstone loop", Regex("remove\\(").findAll(policy).count() == 1)
        assertFalse("no 'not in incoming' sweep", policy.contains("filterNot"))
        // And the answer's type, not a flag, is what allows it.
        assertTrue("a page is a type", policy.contains("data class Page<T>"))
        assertTrue("so is a whole answer", policy.contains("data class Whole<T>"))
        assertTrue("and the deletion gate is the whole answer", policy.contains("answer is SyncAnswer.Whole"))
        assertTrue("exactly two answers", Regex("\\) : SyncAnswer<T>").findAll(policy).count() == 2)
    }

    @Test
    fun theErasePathTakesTheSyncStateWithIt() {
        // "Log out and erase" removes a fixed list of directories; this one has to be on it, or a
        // new account could inherit an old account's place in the stream.
        val files = code(read("app/src/main/java/com/nchat/app/data/local/PhoneFiles.kt"))
        assertTrue(files.contains("\"sync-state\""))
        assertTrue("and it is one of the directories erase walks", files.contains("ACCOUNT_DIRECTORIES"))
    }
}
