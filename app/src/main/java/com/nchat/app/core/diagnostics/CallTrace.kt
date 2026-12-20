package com.nchat.app.core.diagnostics

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The last few things the call system did, written where a native crash cannot erase them.
 *
 * A native crash kills the process without running a line of Kotlin, so an in-memory breadcrumb is
 * lost at exactly the moment it would be useful — and the report we got ("native crash … detail:
 * crash") names no step. These steps are therefore persisted as they happen: starting the engine,
 * creating the camera, applying the offer, first connected. The next launch puts them in the crash
 * report, which is what turns "it closed" into "it closed while opening the camera".
 *
 * Deliberately tiny: a handful of short strings, committed at most a few times per call.
 */
object CallTrace {

    private const val PREFS = "nchat_call_trace"
    private const val KEY_STEPS = "steps"
    private const val KEY_LIVE = "live"
    private const val KEY_ENDED_AT = "ended_at"
    private const val MAX_STEPS = 8

    @Volatile
    private var appContext: Context? = null

    fun install(context: Context) {
        appContext = context.applicationContext
    }

    /** A call is starting: remember that, so a later native crash can be attributed to calling. */
    fun callStarted() {
        val prefs = prefs() ?: return
        runCatching { prefs.edit().putBoolean(KEY_LIVE, true).remove(KEY_STEPS).commit() }
    }

    /** A call finished normally: nothing to attribute any more. Record timestamp for exit diagnostics only. */
    fun callEnded() {
        val prefs = prefs() ?: return
        runCatching {
            prefs.edit()
                .putBoolean(KEY_LIVE, false)
                .putLong(KEY_ENDED_AT, System.currentTimeMillis())
                .remove(KEY_STEPS)
                .commit()
        }
    }

    /** Records one step. Cheap, ordered, and bounded. */
    fun step(text: String) {
        val prefs = prefs() ?: return
        runCatching {
            val now = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val existing = prefs.getString(KEY_STEPS, null).orEmpty().lines().filter { it.isNotBlank() }
            val kept = (existing + "$now  $text").takeLast(MAX_STEPS)
            prefs.edit().putString(KEY_STEPS, kept.joinToString("\n")).commit()
        }
    }

    /** True when the previous process ended while a call was running. */
    fun wasCallRunning(): Boolean = runCatching {
        prefs()?.getBoolean(KEY_LIVE, false) == true
    }.getOrDefault(false)

    /** Epoch ms when the last call ended normally, if recorded. Purely diagnostic. */
    fun lastCallEndedAt(): Long? = runCatching {
        prefs()?.getLong(KEY_ENDED_AT, 0L)?.takeIf { it > 0L }
    }.getOrNull()

    /** The recorded steps, ready to be printed in a report. */
    fun lastSteps(): String? = runCatching {
        prefs()?.getString(KEY_STEPS, null)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun prefs() = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
