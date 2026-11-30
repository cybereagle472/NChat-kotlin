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
        com.nchat.app.core.util.AppLifecycle.install(this)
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
        ServiceLocator.init(this)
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
