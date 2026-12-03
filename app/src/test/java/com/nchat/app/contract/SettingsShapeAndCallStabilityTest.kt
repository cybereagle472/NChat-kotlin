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
    fun aCallOwnsTheMicrophoneWithoutOwingAnything() {
        // 1.0.82/1.0.83 died in a foreground service started at the tap. 1.0.86 removed the service
        // and calling worked. Stage 3 brings it back — requested only once the line is live, and
        // never through startForegroundService, so the five-second obligation cannot exist.
        assertTrue("the service is declared", manifest.contains("data.calls.CallService"))
        assertTrue("with the types it needs", manifest.contains("foregroundServiceType=\"microphone|camera\""))
        assertTrue("and the permissions that go with them", manifest.contains("FOREGROUND_SERVICE_MICROPHONE"))
        assertTrue(manifest.contains("android.permission.WAKE_LOCK"))
        assertFalse(
            "nothing in the app creates the obligation",
            read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
                .contains(".startForegroundService(")
        )
    }

    @Test
    fun aCallTapCannotKillTheApp() {
        val repo = read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
        assertTrue(repo.contains("scope.safeCallLaunch(\"dial\")"))
        assertTrue(repo.contains("scope.safeCallLaunch(\"answer\")"))
        assertTrue("failures are recorded, not thrown", repo.contains("CrashLog.note(\"call: "))

        val engine = read("app/src/main/java/com/nchat/app/data/calls/WebRtcEngine.kt")
        assertTrue("the probe loads the library", engine.contains("Class.forName(\"org.webrtc.PeerConnectionFactory\""))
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
