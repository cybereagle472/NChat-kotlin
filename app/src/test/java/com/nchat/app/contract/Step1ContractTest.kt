package com.nchat.app.contract

import com.nchat.app.data.repository.GroupCallEventKind
import com.nchat.app.data.repository.classifyGroupCallEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Cross-toolchain contract checks between the Android app (`app/`) and the Cloudflare worker
 * (`worker/`) so wire-name mismatches like `group-call:participant-left` or unwired privacy
 * fields fail fast in CI.
 */
class Step1ContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/groupCalls.ts").isFile }

    @Test
    fun everyGroupCallEventEmittedByWorkerIsExplicitlyClassified() {
        val worker = File(root, "worker/src/routes/groupCalls.ts").readText()
        val emitted = Regex("""type:\s*'(group-call:[a-z-]+)'""").findAll(worker)
            .map { it.groupValues[1] }
            .toSet()

        assertTrue("expected group-call events in worker/src/routes/groupCalls.ts", emitted.isNotEmpty())
        val expected = mapOf(
            "group-call:incoming" to GroupCallEventKind.Incoming,
            "group-call:signal" to GroupCallEventKind.Signal,
            "group-call:participant-joined" to GroupCallEventKind.ParticipantJoined,
            "group-call:participant-left" to GroupCallEventKind.ParticipantLeft,
            "group-call:participant-declined" to GroupCallEventKind.Ignored,
            "group-call:ended" to GroupCallEventKind.Ended,
            // The SFU directory announcement. Classified as Ignored *on purpose*: nothing plays it
            // yet. The day the phone's publish/subscribe loop lands, it becomes its own kind — and
            // this table is where that change has to be declared.
            "group-call:published" to GroupCallEventKind.Ignored
        )
        assertEquals(expected.keys, emitted)
        expected.forEach { (eventName, kind) ->
            assertEquals("classification mismatch for $eventName", kind, classifyGroupCallEvent(eventName))
        }
    }

    @Test
    fun dismissGroupInviteNotifiesDeclineEndpoint() {
        val callsRepo = File(root, "app/src/main/java/com/nchat/app/data/repository/CallRepository.kt").readText()
        val dismissBody = callsRepo.substringAfter("override fun dismissGroupInvite()", "").substringBefore("\n    }\n")
        assertTrue("dismissGroupInvite should notify api.declineGroupCall", dismissBody.contains("api.declineGroupCall("))
    }

    @Test
    fun everyPrivacyFieldAcceptedByWorkerIsWiredInApiAndRepository() {
        val workerPrivacy = File(root, "worker/src/routes/privacy.ts").readText()
        val api = File(root, "app/src/main/java/com/nchat/app/network/NChatApi.kt").readText()
        val prefsRepo = File(root, "app/src/main/java/com/nchat/app/data/repository/PreferencesRepository.kt").readText()

        val workerFields = Regex("""body\.([a-z_]+)""").findAll(workerPrivacy)
            .map { it.groupValues[1] }
            .toSet()

        val updatePrivacyBlock = api.substringAfter("suspend fun updatePrivacy(", "").substringBefore("\n    // ---")
        val apiFields = Regex("""put\("([a-z_]+)"""").findAll(updatePrivacyBlock)
            .map { it.groupValues[1] }
            .toSet()

        assertEquals(
            setOf(
                "last_seen_visibility",
                "profile_photo_visibility",
                "about_visibility",
                "status_visibility",
                "read_receipts",
                "online_status_enabled"
            ),
            workerFields
        )
        assertEquals(workerFields, apiFields)

        val pushBlock = prefsRepo.substringAfter("api.updatePrivacy(", "").substringBefore("}.getOrNull()")
        listOf(
            "lastSeenVisibility =",
            "profilePhotoVisibility =",
            "aboutVisibility =",
            "statusVisibility =",
            "readReceipts =",
            "onlineStatusEnabled ="
        ).forEach { arg ->
            assertTrue("RemotePreferencesRepository.push missing $arg", pushBlock.contains(arg))
        }
    }
}
