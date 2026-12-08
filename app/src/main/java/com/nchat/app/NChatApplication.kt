package com.nchat.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.nchat.app.core.diagnostics.ExitReasons
import com.nchat.app.core.util.CrashLog
import com.nchat.app.data.ServiceLocator

/**
 * Application entry point.
 *
 * Two jobs, both of which must be done before the first frame:
 * 1. install the crash recorder, so "the app keeps stopping" comes with a reason
 *    (see [CrashLog]);
 * 2. hand Coil the app's loader, so every `AsyncImage` sends the session token when it
 *    reads a private photo from `/media/file/...` (see [com.nchat.app.network.MediaImages]).
 *
 * The loader is built defensively: a failure to construct it must never stop the app from
 * starting — pictures are not worth a process death — so it falls back to a plain loader and
 * records what went wrong.
 */
class NChatApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        // A process can die below Java (a native crash inside libwebrtc, an ANR, the low-memory
        // killer) and then nothing of ours runs. Android keeps that record; this hands it to the
        // crash screen, so "it just closed" becomes a reason and a time.
        com.nchat.app.core.diagnostics.CallTrace.install(this)
        runCatching {
            ExitReasons.takeUnreported(this)?.let { report ->
                CrashLog.noteText("previous exit", report.text)
                /*
                 * A native death during a call is the one failure the app cannot catch, so it is
                 * answered by remembering it: this phone's WebRTC gets software video and a
                 * delayed camera from now on (see CallSafeMode), and the report says which step it
                 * died on, because CallTrace persisted them before the process went away.
                 */
                if (report.native && com.nchat.app.core.diagnostics.CallTrace.wasCallRunning()) {
                    com.nchat.app.data.calls.CallSafeMode.enable(
                        this,
                        "WebRTC crashed natively during a call on this phone"
                    )
                }
                com.nchat.app.core.diagnostics.CallTrace.callEnded()
            }
        }
        /*
         * Android 10 and older have no `ApplicationExitInfo`, so the block above never runs there —
         * and that is the phone this matters on: 1.0.86 died in a call and the crash screen was empty,
         * the clipboard had nothing to copy. The breadcrumbs CallTrace writes as each step happens
         * survive a native abort, so this is the only place that can turn "it closed" into "it closed
         * while opening the camera" on those versions. Nothing is sent anywhere.
         */
        runCatching {
            val trace = com.nchat.app.core.diagnostics.CallTrace
            if (trace.wasCallRunning() && CrashLog.read(this) == null) {
                CrashLog.noteText(
                    "The app ended during a call",
                    "No Java error was recorded, so the process was ended by native code or by the " +
                        "system, not by a Kotlin exception.\n\n" +
                        "android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})\n" +
                        "device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n\n" +
                        "steps before it ended:\n" +
                        (trace.lastSteps() ?: "(none recorded)")
                )
                com.nchat.app.data.calls.CallSafeMode.enable(
                    this,
                    "the app ended during a call on this phone"
                )
                /*
                 * Which call was it? The trace's first line carries it (`dial: preparing X (video=true)`),
                 * and a death inside the engine's own initialisation on a video call means this phone
                 * cannot build the video half — EGL and the codec factories — without being ended by
                 * native code. Video then falls back to voice instead of being tried again and again.
                 */
                val steps = trace.lastSteps().orEmpty()
                if (steps.contains("video=true") && steps.contains("engine: start")) {
                    com.nchat.app.data.calls.CallSafeMode.disableVideo(
                        this,
                        "a video call ended the app inside media setup"
                    )
                }
            }
            trace.callEnded()
        }
        // NChat/Media/* — ensure organised media tree exists before any chat touches it.
        runCatching { com.nchat.app.data.media.MediaDirectoryOrganizer.ensureTree(this) }
        ServiceLocator.init(this)
        // A view-once viewer keeps its transient media only in cache; sweep files left by a process death.
        runCatching { com.nchat.app.network.MediaFiles.clearTemporaryMedia(this) }
        // End-to-end encryption: confirm this phone's public keys with the server. Somebody
        // who was already signed in when this version arrived registers here for the first
        // time; a sign-in does the same for a new session.
        ServiceLocator.syncE2eeKeys()
    }

    override fun newImageLoader(): ImageLoader =
        runCatching { ServiceLocator.images }.getOrElse { error ->
            CrashLog.note("image loader failed to build — using Coil's default", error)
            ImageLoader.Builder(this).build()
        }
}
