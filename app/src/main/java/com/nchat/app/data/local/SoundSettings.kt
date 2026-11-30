package com.nchat.app.data.local

import android.content.Context
import android.net.Uri
import com.nchat.app.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which of the app's own tones this phone rings and beeps with.
 *
 * The owner's instruction of 2026-11-30: NChat ships with its own sounds and uses **only** those —
 * `ringtone_1.mp3` for an incoming call with `ringtone_2.mp3` as the alternative, and
 * `notification_1.mp3` for a message with `notification_2.mp3` as the alternative. Nothing here is
 * the system's default tone: before this, a call rang with whatever the phone had chosen, which is
 * another app's sound.
 *
 * The two in-chat effects are not a choice — WhatsApp has one pop for a message arriving while the
 * chat is open and one for your own message leaving — but they can be silenced with [chatSounds].
 *
 * Device-local, like the wallpaper: no account data, no sync, one string pair in SharedPreferences.
 */
class SoundSettings(context: Context) {

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _ringtone = MutableStateFlow(readInt(KEY_RINGTONE, R.raw.ringtone_1))
    /** The call tone that is ringing: `R.raw.ringtone_1` or `R.raw.ringtone_2`. */
    val ringtone: StateFlow<Int> = _ringtone.asStateFlow()

    private val _notification = MutableStateFlow(readInt(KEY_NOTIFICATION, R.raw.notification_1))
    /** The message tone: `R.raw.notification_1` or `R.raw.notification_2`. */
    val notification: StateFlow<Int> = _notification.asStateFlow()

    private val _chatSounds = MutableStateFlow(prefs.getBoolean(KEY_CHAT_SOUNDS, true))
    /** The pop for a message arriving in the open chat, and the whoosh for your own. */
    val chatSounds: StateFlow<Boolean> = _chatSounds.asStateFlow()

    fun setRingtone(res: Int) {
        if (res != R.raw.ringtone_1 && res != R.raw.ringtone_2) return
        _ringtone.value = res
        prefs.edit().putInt(KEY_RINGTONE, res).apply()
    }

    fun setNotification(res: Int) {
        if (res != R.raw.notification_1 && res != R.raw.notification_2) return
        _notification.value = res
        prefs.edit().putInt(KEY_NOTIFICATION, res).apply()
    }

    fun setChatSounds(on: Boolean) {
        _chatSounds.value = on
        prefs.edit().putBoolean(KEY_CHAT_SOUNDS, on).apply()
    }

    /** `android.resource://<package>/<res>` — what a NotificationChannel wants for its sound. */
    fun uri(res: Int): Uri = Uri.parse("android.resource://${app.packageName}/$res")

    /** `1` or `2`, used in channel ids so a new tone gets a channel of its own. */
    fun ringtoneNumber(): Int = if (_ringtone.value == R.raw.ringtone_2) 2 else 1

    fun notificationNumber(): Int = if (_notification.value == R.raw.notification_2) 2 else 1

    private fun readInt(key: String, fallback: Int): Int {
        val stored = prefs.getInt(key, fallback)
        return if (stored == R.raw.ringtone_1 || stored == R.raw.ringtone_2 ||
            stored == R.raw.notification_1 || stored == R.raw.notification_2
        ) {
            stored
        } else {
            fallback
        }
    }

    private companion object {
        const val PREFS = "nchat_sounds"
        const val KEY_RINGTONE = "ringtone"
        const val KEY_NOTIFICATION = "notification"
        const val KEY_CHAT_SOUNDS = "chat_sounds"
    }
}
