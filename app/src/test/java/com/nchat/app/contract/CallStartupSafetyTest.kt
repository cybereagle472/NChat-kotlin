package com.nchat.app.contract

import org.junit.Assert.assertEquals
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

    /**
     * Source with comments removed.
     *
     * Assertions about "this call must not appear" have to look at code: the history of the crash
     * these tests defend against is written in the Kdoc of the very file that must not repeat it.
     */
    private fun code(text: String): String = text
        .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        .replace(Regex("//[^\\n]*"), "")
    private val engine get() = read("app/src/main/java/com/nchat/app/data/calls/WebRtcEngine.kt")
    private val manifest get() = read("app/src/main/AndroidManifest.xml")

    @Test
    fun thecallServiceCannotBreakItsOwnContract() {
        // 1.0.82 and 1.0.83 died on
        //   RemoteServiceException: startForegroundService() did not then call startForeground().
        // The service is back, but the obligation that killed the app is not: it is requested only
        // once the line is live, and never through startForegroundService.
        val service = code(read("app/src/main/java/com/nchat/app/data/calls/CallService.kt"))
        assertFalse("the obligation must not exist", service.contains("startForegroundService"))
        assertFalse("and it is not requested from anywhere else", code(repo).contains("startForegroundService"))
        assertTrue("a killed service is not resurrected", service.contains("START_NOT_STICKY"))
        assertTrue("the claim happens before anything can fail", service.contains("foregroundClaimed = claimForeground()"))
        assertTrue("a refusal is a trace line, never a stop", service.contains("call service claim ("))
        assertTrue("and the release removes the notification", service.contains("stopForeground(STOP_FOREGROUND_REMOVE)"))
        assertTrue("the manifest still declares it", manifest.contains("data.calls.CallService"))
    }

    @Test
    fun theServiceStartsOnlyOnceTheLineIsLive() {
        val live = repo.indexOf("holdCallWakeLock()")
        val start = repo.indexOf("CallService.start(context")
        val dial = repo.indexOf("override fun dial(")
        assertTrue("both exist", live > 0 && start > 0 && dial > 0)
        assertTrue("the service is requested after the line is live", start > live)
        assertTrue("which is after dial begins", start > dial)
        // Exactly one start site, inside the connected callback: a call that never connects never
        // asks for a service at all, so the tap-time failure of 1.0.82 cannot be reproduced.
        assertEquals("exactly one start site", 1, Regex("CallService\\.start\\(").findAll(repo).count())
        val connected = repo.indexOf("override fun onConnected()")
        val disconnected = repo.indexOf("override fun onDisconnected()")
        assertTrue("inside onConnected", start > connected && start < disconnected)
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
    fun theEngineIsBuiltBeforeTheScreenIsShown() {
        // 1.0.81's order, restored: media first, overlay second. 1.0.82 published the call — and so
        // a video surface, a proximity lock and an EGL read — while the native factories were still
        // being built, and the process ended with nothing for Kotlin to report.
        val create = repo.indexOf("WebRtcEngine.create(context, video, listener)")
        val publish = repo.indexOf("_active.value = ActiveCall(")
        assertTrue("both exist in dial", create > 0 && publish > 0)
        assertTrue("the engine is created first", create < publish)
        assertTrue(
            "and the step is recorded, so a native death names it",
            repo.contains("dial: engine ready, opening the screen")
        )
    }

    @Test
    fun oldAndroidStartsConservative() {
        val safe = read("app/src/main/java/com/nchat/app/data/calls/CallSafeMode.kt")
        assertTrue(
            "Android 10 and older take the boring media path from the first call",
            safe.contains("SDK_INT <= android.os.Build.VERSION_CODES.Q")
        )
        assertTrue("software encoder, no vendor code in the loop", engine.contains("SoftwareVideoEncoderFactory()"))
        assertTrue("camera only after the line is live", engine.contains("resumeDeferredCapture()"))
    }

    @Test
    fun aVoiceCallNeverTouchesEglOrTheCodecs() {
        // The owner's traces end at `engine: start` with no Java error: the process is ended inside
        // native initialisation. A voice call does not need EGL, a camera, an encoder or a decoder —
        // and creating them anyway is what it was dying on.
        assertTrue("EGL only when video is asked for", engine.contains("val egl = if (video) {"))
        assertTrue("video factories only when video is asked for", engine.contains("if (video && egl != null) {"))
        assertTrue("the factory is asked what the call needs", engine.contains("video = video"))
        assertTrue(
            "each native step is recorded, so the next report names the exact call",
            listOf(
                "ensure: android globals",
                "ensure: egl context",
                "ensure: video codecs",
                "ensure: building the factory",
                "ensure: factory built"
            ).all { engine.contains(it) }
        )
    }

    @Test
    fun theMediaLibraryIsPinnedToAnAndroidTenEraBuild() {
        val gradle = read("app/build.gradle")
        assertTrue(
            "the newest generation ends the process on this ROM — see the owner's trace",
            gradle.contains("io.github.webrtc-sdk:android:125.6422.07")
        )
        assertTrue(
            "and the report says where the library was loaded from",
            engine.contains("libs: loaded from the apk") && engine.contains("libs: loaded from disk")
        )
    }

    @Test
    fun aPhoneThatCannotDoVideoStillCalls() {
        val safe = read("app/src/main/java/com/nchat/app/data/calls/CallSafeMode.kt")
        assertTrue("the phone's inability is remembered", safe.contains("fun videoDisabled("))
        assertTrue(repo.contains("CallSafeMode.videoDisabled(context)"))
        assertTrue("incoming video is answered as voice too", repo.contains("answerVideo"))
        assertTrue(
            "the breadcrumb decides it",
            read("app/src/main/java/com/nchat/app/NChatApplication.kt").contains("CallSafeMode.disableVideo(")
        )
    }

    @Test
    fun aCallDeathWithoutAJavaErrorStillReportsItself() {
        val app = read("app/src/main/java/com/nchat/app/NChatApplication.kt")
        assertTrue("the breadcrumbs become a report", app.contains("The app ended during a call"))
        assertTrue("only when a call was running", app.contains("wasCallRunning()"))
        assertTrue("and the phone is marked fragile", app.contains("CallSafeMode.enable("))
        assertTrue(
            "the steps travel with it",
            read("app/src/main/java/com/nchat/app/core/diagnostics/CallTrace.kt").contains("fun lastSteps()")
        )
    }

    @Test
    fun aCallIsMeasuredWhileItRunsAndAfterwards() {
        // Stage 1 of the calls plan: no quality work is possible on top of "it felt bad".
        assertTrue("the engine can read its own statistics", engine.contains("fun readStats(onResult: (List<StatRow>) -> Unit)"))
        assertTrue(engine.contains("pc.getStats {"))
        assertTrue("the repository samples the line twice a second", repo.contains("QUALITY_INTERVAL_MS"))
        assertTrue(repo.contains("startQualityWatch()"))
        assertTrue("and reports the averages when the call ends", repo.contains("stopQualityWatch()"))
        assertTrue(repo.contains("api.reportCallQuality("))
        assertTrue(
            "the call screen shows it, quietly",
            read("app/src/main/java/com/nchat/app/feature/chats/CallOverlay.kt").contains("CallQualityChip(")
        )
    }

    @Test
    fun videoAndVoiceAreTunedWithoutTouchingNativeInit() {
        // Stage 2. Both halves are deliberately text-only: the phone was closed four times by native
        // initialisation, so nothing here may run before the engine is already up.
        assertTrue("the ladder is applied through the encoder", engine.contains("fun applyVideoProfile("))
        assertTrue(engine.contains("encoding.maxFramerate = profile.fps"))
        assertTrue(engine.contains("encoding.scaleResolutionDownBy = profile.scale"))
        assertTrue("and the repository walks it from the measurements", repo.contains("CallQualityGovernor.decide("))
        assertTrue(
            "Opus FEC and DTX are requested in the description we apply",
            engine.contains("SessionDescription.tuned()")
        )
        assertTrue(
            "FEC and DTX are what the tuning sets",
            read("app/src/main/java/com/nchat/app/data/calls/OpusTuning.kt")
                .contains("useinbandfec=1")
        )
    }

    @Test
    fun theServerHasSomewhereToPutThoseNumbers() {
        val route = read("worker/src/routes/calls.ts")
        assertTrue("a dedicated endpoint, declared before the /:id routes", route.contains("calls.post('/quality'"))
        assertTrue(
            "it only accepts calls the sender took part in",
            route.contains("if (!call || !isParticipant(call, userId))")
        )
        assertTrue(
            "and its table exists",
            exists("worker/migrations/0012_call_quality.sql")
        )
        assertTrue(
            "the row is numbers and labels, never content",
            read("worker/migrations/0012_call_quality.sql").contains("loss_percent")
        )
    }

    @Test
    fun aGroupCallHasACeilingAndAPathBeyondIt() {
        // Stage 4. A mesh costs one upload per participant, so video is rationed by a rule every
        // phone computes identically, and the server refuses a ninth person rather than melting.
        val policy = read("app/src/main/java/com/nchat/app/data/calls/GroupCallPolicy.kt")
        assertTrue("the mesh ceiling", policy.contains("const val MESH_PARTICIPANTS = 8"))
        assertTrue("the number the owner asked for", policy.contains("const val SFU_PARTICIPANTS = 15"))
        assertTrue("and one rule between them", policy.contains("fun canJoin(currentParticipants: Int, viaSfu: Boolean = false)"))
        assertTrue(policy.contains("const val MAX_VIDEO_SENDERS = 3"))
        assertTrue("the cap is enforced where people join", repo.contains("GroupCallPolicy.canJoin("))
        assertTrue("and video is rationed, not negotiated", repo.contains("GroupCallPolicy.mayPublishVideo("))

        val route = read("worker/src/routes/groupCalls.ts")
        assertTrue(
            "the server enforces the same ceiling",
            route.contains("if ((joined?.n ?? 0) >= ceiling)") &&
                route.contains("const SFU_CEILING = 15") &&
                route.contains("const MESH_CEILING = 8")
        )
        assertTrue("and re-joining your own call is not blocked", route.contains("SELECT 1 AS present"))
    }

    @Test
    fun theSfuIsServerSideAndOptional() {
        val route = read("worker/src/routes/groupCalls.ts")
        assertTrue("an endpoint exists", route.contains("groupCalls.post('/:id/sfu'"))
        assertTrue(
            "it answers mesh when nothing is configured, so calls keep working",
            route.contains("provider: 'mesh'")
        )
        assertTrue(
            "the app secret never leaves the worker",
            route.contains("CF_REALTIME_APP_SECRET") &&
                !read("app/src/main/java/com/nchat/app/network/NChatApi.kt").contains("REALTIME_APP_SECRET")
        )
        assertTrue("the client asks and traces the answer", repo.contains("api.groupSfu("))
        assertTrue("and keeps a typed answer", read("app/src/main/java/com/nchat/app/network/Dtos.kt").contains("data class GroupSfuEnvelope"))
    }

    @Test
    fun theSfuIsProxiedAndTheDirectoryIsServerSide() {
        val route = read("worker/src/routes/groupCalls.ts")
        // The phone cannot hold the app secret, so every SFU call goes through the worker...
        listOf("/sfu/tracks", "/sfu/renegotiate", "/sfu/close", "/sfu/publish", "/sfu/publications")
            .forEach { path -> assertTrue("relay missing: $path", route.contains(path)) }
        // ...which re-checks the caller every time rather than trusting an authenticated session.
        assertTrue("membership is re-checked on the proxy", route.contains("async function sfuContext"))
        assertTrue("a call that has ended cannot publish", route.contains("This call has ended"))
        assertTrue("bodies are bounded", route.contains("SFU_MAX_BODY"))
        // Subscribers need to know where a stream lives. That is a directory, never media, and it
        // lives in the Durable Object the call's signalling already uses — so deploying the worker
        // is the only step, with no schema change to apply by hand.
        assertTrue(
            "the directory is in the Durable Object",
            read("worker/src/durable-objects/RealtimeRoom.ts").contains("/sfu/publications")
        )
        assertTrue(
            "and it expires on its own",
            read("worker/src/durable-objects/RealtimeRoom.ts").contains("SFU_PUBLICATION_TTL_MS")
        )
        // Cloudflare builds the worker from this repository whenever `worker/` changes; a second
        // deploy path in Actions would only be a thing to keep in sync.
        assertFalse(
            "no duplicate deploy workflow",
            java.io.File(root, ".github/workflows/deploy-worker.yml").exists()
        )
        // And the two ends agree about how many people fit.
        assertTrue("two ceilings in the worker", route.contains("const SFU_CEILING = 15"))
        assertTrue(
            "and the app decides by the transport it actually got",
            read("app/src/main/java/com/nchat/app/data/calls/GroupCallPolicy.kt")
                .contains("viaSfu")
        )
    }

    @Test
    fun theSoundsOfAChatAreEventsAndTheSoundsOfACallAreReasons() {
        val screen = read("app/src/main/java/com/nchat/app/feature/chats/ConversationScreen.kt")
        // Opening a chat is silent: history is older than the instant the conversation opened.
        assertTrue("the open time is the anchor", screen.contains("val openedAt = remember(chatId)"))
        assertTrue("history cannot be mistaken for arrivals", screen.contains("CLOCK_GRACE_MS"))
        // The whoosh belongs to the server accepting the message, not to the finger.
        assertTrue(
            "sent sound follows the delivery state, keyed by the id that survives the swap",
            screen.contains("previous[identity(message)] == DeliveryState.Sending")
        )
        assertFalse(
            "and no longer fires on the tap",
            screen.contains("ChatSounds.sent()\n                    viewModel.onSend()")
        )

        val repo = read("app/src/main/java/com/nchat/app/data/repository/CallRepository.kt")
        assertTrue("the caller hears why", repo.contains("CallTonePlayer.Tone.Busy"))
        // Offline is no longer an error message: a silent "Calling…" wait that becomes
        // ringing the moment the callee comes online (owner follow-up 2026-12-05).
        assertTrue("offline waits as Calling", repo.contains("awaitingCallee = true"))
        assertTrue("with the calling tone looping", repo.contains("CallTonePlayer.Tone.Calling"))
        assertTrue(repo.contains("\"Calling…\""))
        assertFalse("the long unreachable text is gone", repo.contains("They're not reachable right now"))
        assertTrue("callee-online starts the ringback", repo.contains("\"call:ringing\""))
        assertTrue("and arms the ring clock then", repo.contains("armRingTimeout()"))
        assertTrue("and hears it ring", repo.contains("CallTonePlayer.Tone.Ringing"))
        assertTrue("answered silences it", repo.contains("// Answered: the ringback has done its job"))
        assertTrue("so does the end of the call", repo.contains("terminated = true\n        com.nchat.app.core.media.CallTonePlayer.stop()"))

        // The tones are looked up by name, so a build without them plays silence instead of
        // failing to compile — and dropping the files in later needs no code change.
        val player = read("app/src/main/java/com/nchat/app/core/media/CallTonePlayer.kt")
        assertTrue(player.contains("getIdentifier(name, \"raw\""))

        val worker = read("worker/src/routes/calls.ts")
        assertTrue("the server decides busy/offline", worker.contains(": 'offline'"))
        // 2026-12-05 always-busy regression: busy/offline screens stay until hangup (no
        // auto-close), and the server only counts fresh calls as busy.
        assertFalse("busy no longer auto-closes after one tone", repo.contains("toneHoldMs"))
        assertTrue("busy screen keeps its reason and stays ringing", repo.contains("note = \"They're on another call\""))
        assertTrue("the server only counts fresh calls as busy", worker.contains("freshCallCutoffs"))
        assertTrue("and says so in the answer", worker.contains("created_at }, reason"))
        assertTrue(
            "presence is asked of the room, not guessed",
            read("worker/src/durable-objects/RealtimeRoom.ts").contains("/online")
        )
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
