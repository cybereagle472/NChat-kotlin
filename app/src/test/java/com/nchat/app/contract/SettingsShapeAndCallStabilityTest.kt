package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The two promises of this round, checked against the source: the Settings page only shows rows
 * that do something, and a call can no longer take the app down with it.
 */
class SettingsShapeAndCallStabilityTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/polls.ts").isFile }

    private fun read(path: String) = File(root, path).readText()

    private val screen get() = read("app/src/main/java/com/nchat/app/feature/settings/SettingsScreen.kt")
    private val panes get() = read("app/src/main/java/com/nchat/app/feature/settings/SettingsPanes.kt")

    @Test
    fun theMainPageHasNoDeadRows() {
        assertFalse("Language row should be gone", screen.contains("title = \"Language\""))
        assertFalse("Blocked users now lives inside Privacy", screen.contains("title = \"Blocked Users\""))
        assertTrue(screen.contains("title = \"Privacy\""))
        assertTrue(screen.contains("title = \"Notifications\""))
        assertTrue(screen.contains("title = \"Appearance\""))
    }

    @Test
    fun blockedContactsMovedInsidePrivacyAndReturnsThere() {
        assertTrue("Privacy must offer Blocked contacts", panes.contains("title = \"Blocked contacts\""))
        assertTrue(
            "Blocked pane must go back to Privacy, not to the main page",
            screen.contains("BlockedUsersPane(") && screen.contains("onBack = { section = SettingsPane.Privacy }")
        )
    }

    @Test
    fun lostSeenAndOnlineAreOneDecision() {
        assertTrue(panes.contains("Last seen and online"))
        assertFalse("No second Online status switch", panes.contains("title = \"Online status\""))
        assertTrue("Last seen must also set the online flag", screen.contains("preferences.setOnlineStatus("))
    }

    @Test
    fun notificationsHasExactlyThreeBlocks() {
        val titles = listOf("Message notifications", "Call notifications", "While the app is closed")
        titles.forEach { assertTrue("missing block $it", panes.contains("PaneSection(title = \"$it\")")) }
        assertFalse("the old extra Sound block must be gone", panes.contains("PaneSection(title = \"Sound\")"))
        assertTrue("the tone picker lives in Messages", panes.contains("title = \"Message tone\""))
        assertTrue("the ringtone picker lives in Calls", panes.contains("title = \"Ringtone\""))
    }

    // ------------------------------------------------------------------ calls

    private val manifest get() = read("app/src/main/AndroidManifest.xml")

    @Test
    fun aCallOwnsTheMicrophoneInTheForeground() {
        assertTrue(manifest.contains("FOREGROUND_SERVICE_MICROPHONE"))
        assertTrue(manifest.contains("FOREGROUND_SERVICE_CAMERA"))
        assertTrue(
            "call service must declare both service types",
            manifest.contains("android:name=\".data.calls.CallService\"") &&
                manifest.contains("android:foregroundServiceType=\"microphone|camera\"")
        )
        val service = read("app/src/main/java/com/nchat/app/data/calls/CallService.kt")
        assertTrue(service.contains("FOREGROUND_SERVICE_TYPE_MICROPHONE"))
        assertTrue(service.contains("startForeground(NOTIFICATION_ID, notification, type)"))
    }

    @Test
    fun theServiceFollowsTheCall() {
        val locator = read("app/src/main/java/com/nchat/app/data/ServiceLocator.kt")
        assertTrue(locator.contains("startCallForegroundWatch()"))
        assertTrue(locator.contains("CallService.start("))
        assertTrue("service must be stopped when no call remains", locator.contains("CallService.stop("))
    }

    @Test
    fun aCallTapCannotKillTheApp() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
        assertTrue(repo.contains("scope.safeCallLaunch(\"dial\")"))
        assertTrue(repo.contains("scope.safeCallLaunch(\"answer\")"))
        assertTrue("failures are recorded, not thrown", repo.contains("CrashLog.note(\"call: "))

        val engine = read("app/src/main/java/com/nchat/app/data/calls/WebRtcEngine.kt")
        assertTrue("native library presence is checked first", engine.contains("libjingle_peerconnection_so.so"))
        assertTrue(
            "engine construction is guarded",
            engine.contains("runCatching { WebRtcEngine(context.applicationContext, video, listener, safe) }")
        )
    }

    @Test
    fun aNativeDeathIsReportedNextLaunch() {
        val app = read("app/src/main/java/com/nchat/app/NChatApplication.kt")
        assertTrue(app.contains("ExitReasons.takeUnreported(this)"))
        val exit = read("app/src/main/java/com/nchat/app/core/diagnostics/ExitReasons.kt")
        assertTrue(exit.contains("ApplicationExitInfo.REASON_CRASH_NATIVE"))
        assertTrue(exit.contains("ApplicationExitInfo.REASON_LOW_MEMORY"))
    }
}
