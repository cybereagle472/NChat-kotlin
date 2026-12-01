package com.nchat.app.data.calls

import android.content.Context
import com.nchat.app.core.diagnostics.CallTrace

/**
 * "This phone's WebRTC has died once — stop asking it to do the fragile thing."
 *
 * Samsung's hardware video encoders abort inside libwebrtc on some builds; the app has no way to
 * catch that, because the process is gone before any Kotlin runs. What it *can* do is remember it
 * happened during a call and start the next call more conservatively:
 *
 * - the shared `PeerConnectionFactory` is built with the **software** video encoder instead of the
 *   hardware one (softer picture, no vendor encoder in the loop), and
 * - the camera starts **after** the connection is live rather than during setup, so a camera or EGL
 *   failure can no longer take down the ringing/connecting phase.
 *
 * The flag is sticky until the user clears it (Settings ▸ About), because a phone that crashed once
 * will usually do it again with the same path.
 */
object CallSafeMode {

    private const val PREFS = "nchat_calls"
    private const val KEY_ENABLED = "safe_mode"
    private const val KEY_REASON = "safe_mode_reason"
    private const val KEY_SINCE = "safe_mode_since"
    private const val KEY_NO_VIDEO = "no_video"

    /**
     * True when the conservative media path applies.
     *
     * Two independent reasons, and either is enough: the phone has died in a call before (the flag),
     * or it runs **Android 10 or older** — the generation of devices on which the owner's TECNO
     * closes the app during a call without recording any Java error, which only native code or the
     * system can do. On those versions NChat now takes the boring path from the first call, instead
     * of waiting for a crash to learn what the phone cannot do.
     */
    fun enabled(context: Context): Boolean = runCatching {
        if (android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.Q) return@runCatching true
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
    }.getOrDefault(false)

    /** Why the conservative path applies — for the settings row, never for behaviour. */
    fun effectiveReason(context: Context): String? = when {
        reason(context) != null -> reason(context)
        android.os.Build.VERSION.SDK_INT <= android.os.Build.VERSION_CODES.Q ->
            "Android ${android.os.Build.VERSION.RELEASE} — software video, camera after connect"
        else -> null
    }

    /** Why it is on, for the settings row — null when it is off. */
    fun reason(context: Context): String? = runCatching {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) null else prefs.getString(KEY_REASON, null)
    }.getOrNull()

    /**
     * True when this phone ended a **video** call inside the media engine.
     *
     * A voice call and a video call share the library but not the code: video adds EGL and the
     * codec factories. When the trace shows the process died at engine initialisation on a video
     * call, asking for video again is asking for the same death. Video then becomes a voice call
     * with one quiet sentence, and audio — the part that is a phone call — keeps working.
     */
    fun videoDisabled(context: Context): Boolean = runCatching {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_NO_VIDEO, false)
    }.getOrDefault(false)

    fun disableVideo(context: Context, reason: String) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_NO_VIDEO, true).apply()
            CallTrace.step("video calls disabled: $reason")
        }
    }

    fun enable(context: Context, reason: String) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, true)
                .putString(KEY_REASON, reason)
                .putLong(KEY_SINCE, System.currentTimeMillis())
                .apply()
            CallTrace.step("call safe mode enabled: $reason")
        }
    }

    fun disable(context: Context) {
        runCatching {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, false).remove(KEY_REASON).apply()
        }
    }
}
