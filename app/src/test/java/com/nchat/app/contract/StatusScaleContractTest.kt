package com.nchat.app.contract

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Contract: the status feed scales — paged by a created_at|id cursor on the
 * server with the client walking the pages, and custom audiences checked in
 * bulk instead of one query per status (Phase C of the WhatsApp-parity work).
 */
class StatusScaleContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/status.ts").isFile }

    private fun read(path: String): String = File(root, path).readText()

    @Test
    fun feedPagesWithACursorAndTheClientWalksIt() {
        val worker = read("worker/src/routes/status.ts")
        val api = read("app/src/main/java/com/nchat/app/network/NChatApi.kt")
        val dtos = read("app/src/main/java/com/nchat/app/network/Dtos.kt")
        val repo = read("app/src/main/java/com/nchat/app/data/repository/StatusRepository.kt")
        assertTrue("server page size missing", worker.contains("FEED_PAGE_SIZE = 50"))
        assertTrue("server must page by created_at and id", worker.contains("s.created_at > ? OR (s.created_at = ? AND s.id > ?)"))
        assertTrue("cursorless clients must still get the full list",
            worker.contains("const paginated = cursor !== undefined"))
        assertTrue("client must offer a cursor", api.contains("statusFeed(cursor: String? = null)"))
        assertTrue("envelope must carry nextCursor", dtos.contains("nextCursor: String? = null"))
        assertTrue("client must walk the pages", repo.contains("while (cursor != null && pages < 40)"))
    }

    @Test
    fun customAudiencesAreCheckedInBulkAndTheCursorIsIndexed() {
        val worker = read("worker/src/routes/status.ts")
        val privacy = read("worker/src/lib/privacy.ts")
        val migration = read("worker/migrations/0021_status_feed_cursor.sql")
        assertTrue("bulk audience helper missing", privacy.contains("export async function getAudienceSets"))
        assertTrue("feed must use the bulk path", worker.contains("getAudienceSets(c.env"))
        val feedStart = worker.indexOf("status.get('/feed'")
        val viewStart = worker.indexOf("status.post('/:id/view'")
        assertTrue("feed and view routes must both be found", feedStart >= 0 && viewStart > feedStart)
        assertTrue("the per-row N+1 must be gone from the feed",
            !worker.substring(feedStart, viewStart).contains("Promise.all(candidates.map"))
        assertTrue("cursor range needs its index", migration.contains("idx_statuses_created_id"))
    }
}
