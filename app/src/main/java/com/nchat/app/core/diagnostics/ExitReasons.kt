package com.nchat.app.core.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/**
 * Why the app stopped last time — asked of Android itself.
 *
 * The owner, 2026-11-30: pressing call *"the app is lagging or crashing or closing itself"*, and
 * **no crash report appears** on the next launch. That rules out a Java exception: [CrashLog]'s
 * handler writes those to disk every time. A process can also die below Java — a native crash
 * inside libwebrtc, an ANR, or the low-memory killer — and no app code runs at all.
 *
 * Since Android 11 the system keeps exactly that record per app: [ApplicationExitInfo], with a
 * reason (`REASON_CRASH_NATIVE`, `REASON_ANR`, `REASON_LOW_MEMORY`, …), a description (the signal
 * for a native crash, the exception class for a Java one) and the time. This reads the newest
 * abnormal exit once, hands it to [CrashLog] so the existing report screen can show it, and
 * remembers it was reported so the same kill is not announced on every launch.
 *
 * On Android 10 and older the API does not exist and this does nothing — the app is unchanged there.
 */
/** One abnormal exit, with everything we can say about it without adb. */
data class ExitReport(
    /** Ready to show on the crash screen. */
    val text: String,
    /** True when the process died inside a native library — the case Kotlin cannot catch. */
    val native: Boolean,
    val reason: Int
)

object ExitReasons {

    private const val PREFS = "nchat_exit_reasons"
    private const val KEY_REPORTED_AT = "reported_at"

    /** Only an exit this recent is worth explaining on the next launch. */
    private const val RECENT_WINDOW_MS = 12L * 60L * 60L * 1000L

    /**
     * A human line describing the last abnormal exit, or `null` when the app exited normally, the
     * system has no record, or this exit has already been reported.
     */
    fun takeUnreported(context: Context): ExitReport? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val manager = context.getSystemService(ActivityManager::class.java) ?: return null
        val exits = runCatching {
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 5)
        }.getOrNull() ?: return null
        // Only recent news: an old kill from a week ago is not this launch's problem, and the
        // report screen is meant to explain what just happened, not to nag.
        val fresh = System.currentTimeMillis() - RECENT_WINDOW_MS
        val latest = exits.firstOrNull { it.reason in ABNORMAL && it.timestamp >= fresh } ?: return null

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val reported = prefs.getLong(KEY_REPORTED_AT, 0L)
        if (latest.timestamp <= reported) return null
        prefs.edit().putLong(KEY_REPORTED_AT, latest.timestamp).apply()

        val when_ = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date(latest.timestamp))
        val detail = runCatching { latest.description }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: latest.status.toString()
        val steps = com.nchat.app.core.diagnostics.CallTrace.lastSteps()
        val text = buildString {
            appendLine("NChat was closed by Android — not by a mistake in the app's own code.")
            appendLine("when:    $when_")
            appendLine("why:     ${reasonName(latest.reason)}")
            appendLine("detail:  $detail")
            appendLine("android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("app:     ${com.nchat.app.BuildConfig.VERSION_NAME} (build ${com.nchat.app.BuildConfig.VERSION_CODE})")
            if (steps != null) {
                appendLine()
                appendLine("The call system was doing this, in order:")
                appendLine(steps)
            }
        }
        return ExitReport(
            text = text,
            native = latest.reason == ApplicationExitInfo.REASON_CRASH_NATIVE,
            reason = latest.reason
        )
    }

    private val ABNORMAL = setOf(
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_SIGNALED,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE
    )

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "crash in app code"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash (libwebrtc or another native library)"
        ApplicationExitInfo.REASON_ANR -> "the app stopped responding (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "the system was low on memory and closed it"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "the app failed to start"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "closed for using too many resources"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed on request"
        ApplicationExitInfo.REASON_EXIT_SELF -> "the app exited itself"
        else -> "reason $reason"
    }
}
