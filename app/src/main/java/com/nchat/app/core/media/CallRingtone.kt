package com.nchat.app.core.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

/**
 * The incoming-call tone, looping, until the call is answered, declined or ends.
 *
 * It is one of NChat's own two ringtones — never the phone's default, which belongs to some other
 * app (owner, 2026-11-30). [start] is idempotent (a second `showIncomingCall` must not start a
 * second player) and [stop] releases the player before returning, so "answered" is silent on the
 * same tap that answers it — no tail of ringtone over the first second of the call.
 *
 * `USAGE_NOTIFICATION_RINGTONE` is what lets the phone duck music and treat this as a call, and
 * `isLooping` is what makes it ring rather than chime once.
 */
object CallRingtone {

    private var player: MediaPlayer? = null

    @Volatile
    private var playing = false

    fun start(context: Context, res: Int) {
        if (playing) return
        // Silent mode and Do Not Disturb mean silent. A ringtone is a notification, and an app that
        // ignores the ringer switch is the app people uninstall.
        val audio = context.getSystemService(android.media.AudioManager::class.java)
        if (audio != null && audio.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT) return
        val interruptions = context.getSystemService(android.app.NotificationManager::class.java)
        if (interruptions != null &&
            interruptions.currentInterruptionFilter == android.app.NotificationManager.INTERRUPTION_FILTER_NONE
        ) {
            return
        }
        playing = true
        runCatching {
            val created = MediaPlayer.create(context.applicationContext, res)
            if (created == null) {
                playing = false
                return
            }
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            created.isLooping = true
            created.start()
            player = created
        }.onFailure { playing = false }
    }

    fun stop() {
        playing = false
        val current = player ?: return
        player = null
        runCatching { if (current.isPlaying) current.stop() }
        runCatching { current.release() }
    }

    fun isPlaying(): Boolean = playing
}
