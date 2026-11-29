package com.nchat.app.contract

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Cross-toolchain contract checks for Step 5: disappearing messages, view-once media,
 * interactive polls, and full-screen incoming calls.
 */
class Step5ContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/polls.ts").isFile }

    @Test
    fun disappearingAndViewOnceRoutesMatchBetweenWorkerAndAndroid() {
        val workerMessages = File(root, "worker/src/routes/messages.ts").readText()
        val api = File(root, "app/src/main/java/com/nchat/app/network/NChatApi.kt").readText()
        val repo = File(root, "app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt").readText()

        assertTrue("worker missing GET /disappearing/:otherId", workerMessages.contains("messages.get('/disappearing/:otherId'"))
        assertTrue("worker missing PUT /disappearing/:otherId", workerMessages.contains("messages.put('/disappearing/:otherId'"))
        assertTrue("worker missing POST /:id/view-once", workerMessages.contains("messages.post('/:id/view-once'"))
        assertTrue("android api missing /messages/disappearing/", api.contains("\"/messages/disappearing/\$otherId\""))
        assertTrue("android api missing /messages/\$messageId/view-once", api.contains("\"/messages/\$messageId/view-once\""))
        assertTrue("android repo missing disappearing:updated handler", repo.contains("\"disappearing:updated\" ->"))
        assertTrue("android repo missing message:view-once-opened handler", repo.contains("\"message:view-once-opened\" ->"))
    }

    @Test
    fun pollRoutesAndRealtimeEventsMatchBetweenWorkerAndAndroid() {
        val workerPolls = File(root, "worker/src/routes/polls.ts").readText()
        val workerIndex = File(root, "worker/src/index.ts").readText()
        val api = File(root, "app/src/main/java/com/nchat/app/network/NChatApi.kt").readText()
        val repo = File(root, "app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt").readText()

        assertTrue("worker index missing /polls route mount", workerIndex.contains("app.route('/polls', pollRoutes)"))
        assertTrue("worker polls missing POST /", workerPolls.contains("polls.post('/'"))
        assertTrue("worker polls missing GET /:id", workerPolls.contains("polls.get('/:id'"))
        assertTrue("worker polls missing POST /:id/vote", workerPolls.contains("polls.post('/:id/vote'"))
        assertTrue("worker polls missing POST /:id/close", workerPolls.contains("polls.post('/:id/close'"))
        assertTrue("android api missing /polls", api.contains("\"/polls\""))
        assertTrue("android api missing /polls/\$pollId/vote", api.contains("\"/polls/\$pollId/vote\""))
        assertTrue("android api missing /polls/\$pollId/close", api.contains("\"/polls/\$pollId/close\""))
        assertTrue("android repo missing poll:updated/poll:closed handler", repo.contains("\"poll:updated\", \"poll:closed\" ->"))
    }

    @Test
    fun fullScreenIncomingCallManifestAndFlagSecureArePresent() {
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val step5Ui = File(root, "app/src/main/java/com/nchat/app/feature/chats/Step5ChatUi.kt").readText()

        assertTrue("manifest missing USE_FULL_SCREEN_INTENT", manifest.contains("USE_FULL_SCREEN_INTENT"))
        assertTrue("manifest missing IncomingCallActivity", manifest.contains(".feature.calls.IncomingCallActivity"))
        assertTrue("view-once viewer missing FLAG_SECURE", step5Ui.contains("FLAG_SECURE"))
    }
}
