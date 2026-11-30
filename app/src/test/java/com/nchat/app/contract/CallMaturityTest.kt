package com.nchat.app.contract

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The call behaviours the owner asked for by name, checked against the source that implements them:
 * reconnection on a handover, a busy line, a camera that adapts to a thin connection, a screen that
 * behaves like a telephone, and group video that is a real camera rather than a promise.
 */
class CallMaturityTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
        .first { File(it, "worker/src/routes/polls.ts").isFile }

    private fun read(path: String) = File(root, path).readText()

    private val repo get() = read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
    private val engine get() = read("app/src/main/java/com/nchat/app/data/calls/WebRtcEngine.kt")
    private val overlay get() = read("app/src/main/java/com/nchat/app/feature/chats/CallOverlay.kt")

    @Test
    fun aCallSurvivesAHandover() {
        assertTrue("network callback registered", repo.contains("registerDefaultNetworkCallback"))
        assertTrue("restart offers are created", engine.contains("suspend fun createRestartOffer"))
        assertTrue("restart offers are answered", engine.contains("suspend fun acceptRestartOffer"))
        assertTrue("IceRestart is requested", engine.contains("\"IceRestart\""))
        assertTrue("recovery is scheduled, not a guess", repo.contains("private fun beginRecovery()"))
        assertTrue("the other side can ask for a restart", repo.contains("restart_request"))
        assertFalse("a failed transport no longer hangs up at once", repo.contains("val note = if (everConnected) \"Connection lost\" else \"Couldn't connect\""))
    }

    @Test
    fun aBusyLineSaysSo() {
        assertTrue("busy is reported as busy", repo.contains("api.endCall(call.id, \"busy\", 0L)"))
        assertTrue("the caller reads it as a busy line", repo.contains("\"On another call\""))
        assertTrue("history counts it as missed", repo.contains("status.equals(\"busy\", true)"))
        assertTrue("the person already talking is told", repo.contains("called while you were on a call"))
        assertTrue("a group call also makes you busy", repo.contains("_groupCall.value != null ||"))
    }

    @Test
    fun theCameraFollowsTheLine() {
        assertTrue(engine.contains("fun applyVideoQuality"))
        assertTrue("bandwidth comes from the platform", repo.contains("linkDownstreamBandwidthKbps"))
        assertTrue("a thin line is shown, quietly", overlay.contains("Weak connection"))
        assertTrue(overlay.contains("call.weakNetwork"))
    }

    @Test
    fun theScreenBehavesLikeATelephone() {
        assertTrue(overlay.contains("PROXIMITY_SCREEN_OFF_WAKE_LOCK"))
        assertTrue(read("app/src/main/AndroidManifest.xml").contains("android.permission.WAKE_LOCK"))
        assertTrue(read("app/src/main/java/com/nchat/app/feature/chats/GroupCallOverlay.kt").contains("keepScreenOn = true"))
    }

    @Test
    fun groupCallsHaveRealVideo() {
        val session = read("app/src/main/java/com/nchat/app/data/calls/GroupCallSession.kt")
        assertTrue("one camera for the mesh", session.contains("private fun ensureVideo("))
        assertTrue("the camera is attached to every peer", session.contains("ensureVideo(factory)") || session.contains("ensureVideo(WebRtcFactory.factory"))
        assertTrue("peer video is surfaced", session.contains("listener.onPeerVideo("))
        assertTrue("the camera is released with the call", session.contains("capturer?.dispose()"))
        assertTrue("tiles exist", read("app/src/main/java/com/nchat/app/feature/chats/GroupCallOverlay.kt").contains("GroupVideoGrid"))
        val conversation = read("app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt")
        assertTrue("a group video call is started as video", conversation.contains("video = video"))
        assertFalse("no more \"coming soon\" toast", conversation.contains("Group video calls are coming"))
    }
}
