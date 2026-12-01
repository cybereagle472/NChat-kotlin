package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The 1.0.82 foreground-service crash, pinned so it cannot come back, plus the native-crash answer.
 *
 * `RemoteServiceException: startForegroundService() did not then call Service.startForeground()`
 * closed the app on a TECNO KD7 (Android 10) the moment a call started. The cause was a guard
 * around a mandatory call. These tests read the source and refuse the shape that produced it.
 */
class CallForegroundContractTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/polls.ts").isFile }

    private fun read(path: String) = File(root, path).readText()

    private val service get() = read("app/src/main/java/com/nchat/app/data/calls/CallService.kt")

    @Test
    fun theForegroundClaimHappensBeforeAnythingCanFail() {
        val create = service.indexOf("override fun onCreate()")
        val claim = service.indexOf("foregroundClaimed = claimForeground()")
        val command = service.indexOf("override fun onStartCommand")
        assertTrue("onCreate must claim the foreground", create >= 0 && claim > create)
        assertTrue("the claim must come before onStartCommand", claim in (create + 1) until command)
        assertTrue("the claim is remembered", service.contains("private var foregroundClaimed"))
        assertTrue("a failed claim is retried in onStartCommand", service.contains("if (!foregroundClaimed) foregroundClaimed = claimForeground()"))
    }

    @Test
    fun theFiveSecondContractIsAvoidedWhenTheAppIsVisible() {
        // The exception that closed 1.0.82 and 1.0.83 exists only for startForegroundService().
        assertTrue(service.contains("if (AppLifecycle.isVisible)"))
        assertTrue(service.contains("context.startService(intent)"))
        assertTrue(service.contains("ContextCompat.startForegroundService(context, intent)"))
        assertTrue(service.contains("private fun claimForeground(): Boolean"))
        assertTrue("all three claim shapes are tried", listOf("manifest type", "no type", "microphone").all { service.contains("\"$it\"") })
        assertFalse("stopping before a claim is the crash itself", service.contains("runCatching { stopSelf() }"))
        assertTrue(read("app/src/main/java/com/nchat/app/NChatApplication.kt").contains("AppLifecycle.install(this)"))
        assertTrue(
            "the steps reach every report, not only the exit one",
            read("app/src/main/java/com/nchat/app/core/util/CrashLog.kt").contains("CallTrace.lastSteps()")
        )
    }

    @Test
    fun aRefusedTypeIsADowngradeNotACrash() {
        assertTrue("types are chosen by permission", service.contains("private fun foregroundType(video: Boolean)"))
        assertTrue(
            "a refusal of the upgrade falls back to the untyped claim",
            service.contains("startForegroundWithType(notification(title, video), 0)")
        )
        assertFalse(
            "the type must not be decided inside the claim itself",
            service.contains("val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {\n                if (video)")
        )
    }

    @Test
    fun theServiceIsNeverRequestedWithoutTheMicrophone() {
        assertTrue(service.contains("private fun granted(permission: String)"))
        assertTrue(service.contains("if (!mic)"))
        assertTrue(service.contains("call service skipped: no microphone permission"))
    }

    @Test
    fun aNativeCrashChangesHowTheNextCallRuns() {
        val app = read("app/src/main/java/com/nchat/app/NChatApplication.kt")
        assertTrue("native deaths are attributed to calls", app.contains("report.native && "))
        assertTrue(app.contains("CallSafeMode.enable("))
        val engine = read("app/src/main/java/com/nchat/app/data/calls/WebRtcEngine.kt")
        assertTrue("software encoder exists as a path", engine.contains("SoftwareVideoEncoderFactory()"))
        assertTrue("the camera may wait for the line", engine.contains("private fun resumeDeferredCapture()"))
        val repo = read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
        assertTrue("the group session gets the same treatment", repo.contains("deferCapture ="))
        val screen = read("app/src/main/java/com/nchat/app/feature/settings/SettingsScreen.kt")
        assertTrue("the owner can see and clear it", screen.contains("Call compatibility mode"))
    }

    @Test
    fun theMediaEngineIsProbedByLoadingItNotByLookingForAFile() {
        val engine = read("app/src/main/java/com/nchat/app/data/calls/WebRtcEngine.kt")
        // 1.0.82–1.0.84 answered "can this phone call?" with a file in nativeLibraryDir, which is
        // empty when libraries are packaged inside the APK. The probe must let the linker try.
        assertTrue(engine.contains("Class.forName(\"org.webrtc.PeerConnectionFactory\", true, context.classLoader)"))
        assertTrue(
            "the extracted file, when it exists, is only a shortcut",
            engine.contains("return@runCatching true")
        )
        assertTrue(
            "a genuine load failure is reported, not guessed",
            engine.contains("libwebrtc cannot be loaded on this device")
        )
        // And there is a test on a real Android runtime now, not only a source assertion.
        assertTrue(
            read("app/src/androidTest/java/com/nchat/app/calls/CallMediaEngineTest.kt")
                .contains("WebRtcFactory.ensure(context.applicationContext)")
        )
        // A video call that cannot build video becomes a voice call instead of a dead end.
        val repo = read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
        assertTrue(repo.contains("Video isn't available on this phone — calling with voice"))
    }

    @Test
    fun theReportNamesTheStep() {
        val trace = read("app/src/main/java/com/nchat/app/core/diagnostics/CallTrace.kt")
        assertTrue("steps survive a native death", trace.contains("commit()") || trace.contains(".commit"))
        val exit = read("app/src/main/java/com/nchat/app/core/diagnostics/ExitReasons.kt")
        assertTrue("the report includes them", exit.contains("CallTrace.lastSteps()"))
        assertTrue("and says they are ordered", exit.contains("The call system was doing this, in order:"))
    }
}
