package com.nchat.app.contract

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Cross-toolchain contract checks for Step 4A: real delivered double-tick receipts
 * and account security endpoints shared between `worker/` and `app/`.
 */
class Step4ContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/auth.ts").isFile }

    @Test
    fun deliveryReceiptRouteAndRealtimeEventMatchBetweenWorkerAndAndroid() {
        val workerMessages = File(root, "worker/src/routes/messages.ts").readText()
        val api = File(root, "app/src/main/java/com/nchat/app/network/NChatApi.kt").readText()
        val repo = File(root, "app/src/main/java/com/nchat/app/data/repository/RemoteChatRepository.kt").readText()

        assertTrue("worker must define POST /delivered", workerMessages.contains("messages.post('/delivered'"))
        assertTrue("worker must broadcast message:delivered", workerMessages.contains("type: 'message:delivered'"))
        assertTrue("android api must call /messages/delivered", api.contains("\"/messages/delivered\""))
        assertTrue("android repo must handle message:delivered", repo.contains("\"message:delivered\" ->"))
    }

    @Test
    fun accountSecurityRoutesMatchBetweenWorkerAndAndroid() {
        val workerAuth = File(root, "worker/src/routes/auth.ts").readText()
        val api = File(root, "app/src/main/java/com/nchat/app/network/NChatApi.kt").readText()

        val routes = listOf(
            "change-password" to "auth.post('/change-password'",
            "sessions" to "auth.post('/sessions'",
            "sessions/revoke-others" to "auth.post('/sessions/revoke-others'",
            "sessions/:id" to "auth.delete('/sessions/:id'",
            "delete-account" to "auth.post('/delete-account'"
        )
        routes.forEach { (label, workerDecl) ->
            assertTrue("worker missing $label route", workerAuth.contains(workerDecl))
        }
        assertTrue("android missing /auth/change-password", api.contains("\"/auth/change-password\""))
        assertTrue("android missing /auth/sessions", api.contains("\"/auth/sessions\""))
        assertTrue("android missing /auth/sessions/revoke-others", api.contains("\"/auth/sessions/revoke-others\""))
        assertTrue("android missing /auth/sessions/\$sessionId", api.contains("\"/auth/sessions/\$sessionId\""))
        assertTrue("android missing /auth/delete-account", api.contains("\"/auth/delete-account\""))
    }
}
