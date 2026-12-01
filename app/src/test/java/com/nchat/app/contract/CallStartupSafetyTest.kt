package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The call path may not be able to close the app.
 *
 * 1.0.82–1.0.85 each died on the same phone (TECNO KD7, Android 10) for a different reason, while
 * 1.0.76–1.0.81 — **no foreground service at all** — called fine. So the rule now is: a call owns
 * the microphone, a wake lock and a notification, and it owns no platform obligation it can fail to
 * meet. These tests are what keeps that decision from drifting back.
 */
class CallStartupSafetyTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/polls.ts").isFile }

    private fun read(path: String) = File(root, path).readText()

    private fun exists(path: String) = File(root, path).exists()

    private val repo get() = read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
    private val engine get() = read("app/src/main/java/com/nchat/app/data/calls/WebRtcEngine.kt")
    private val manifest get() = read("app/src/main/AndroidManifest.xml")

    @Test
    fun callsDoNotRunInAForegroundService() {
        assertFalse("the call service is gone", exists("app/src/main/java/com/nchat/app/data/calls/CallService.kt"))
        assertFalse("its manifest entry is gone", manifest.contains("data.calls.CallService"))
        assertFalse(
            "the call path never creates a foreground obligation",
            repo.contains("startForegroundService") || repo.contains("CallService.")
        )
    }

    @Test
    fun aLiveCallStillOwnsTheCpuAndTheShade() {
        assertTrue("a partial wake lock holds the CPU", repo.contains("PowerManager.PARTIAL_WAKE_LOCK"))
        assertTrue(repo.contains("private fun holdCallWakeLock()"))
        assertTrue("and is released with the call", repo.contains("private fun releaseCallWakeLock()"))
        assertTrue(
            "the shade still shows the call, as a plain notification",
            read("app/src/main/java/com/nchat/app/data/notifications/NcNotifications.kt")
                .contains("fun showOngoingCall(")
        )
        assertTrue(repo.contains("showOngoingCall("))
        assertTrue(repo.contains("cancelOngoingCall()"))
    }

    @Test
    fun aMediaCallbackCannotEndTheProcess() {
        assertTrue(engine.contains("media callback failed"))
        assertTrue(
            "every listener call goes through the guarded post",
            engine.contains("runCatching(block).onFailure")
        )
        // The engine hands everything to the repository through `post`, so a throw cannot reach the
        // looper. The dial/answer coroutines are guarded separately.
        assertTrue(repo.contains("scope.safeCallLaunch(\"dial\")"))
        assertTrue(repo.contains("scope.safeCallLaunch(\"answer\")"))
    }

    @Test
    fun theMediaEngineIsProbedByLoadingItNotByLookingForAFile() {
        assertTrue(engine.contains("Class.forName(\"org.webrtc.PeerConnectionFactory\", true, context.classLoader)"))
        assertTrue(engine.contains("libwebrtc cannot be loaded on this device"))
        assertTrue(
            "the engine is proven to start on a real Android runtime",
            read("app/src/androidTest/java/com/nchat/app/calls/CallMediaEngineTest.kt")
                .contains("WebRtcFactory.ensure(context.applicationContext)")
        )
        assertTrue("a video call that cannot build video becomes a voice call", repo.contains("calling with voice"))
    }

    @Test
    fun theNextReportIsOnePasteAway() {
        assertTrue(
            "the report is copied to the clipboard when it is shown",
            read("app/src/main/java/com/nchat/app/MainActivity.kt").contains("ClipData.newPlainText")
        )
        assertTrue(
            "and the call steps travel with it",
            read("app/src/main/java/com/nchat/app/core/util/CrashLog.kt").contains("CallTrace.lastSteps()")
        )
    }
}
