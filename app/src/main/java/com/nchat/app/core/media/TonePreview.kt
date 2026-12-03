package com.nchat.app.core.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

/**
 * A single tap-to-hear preview of a tone, in Settings ▸ Chats ▸ Sounds.
 *
 * Choosing a ringtone by name is choosing blind — the point of a preview is that the choice is
 * made with the ear. Each tap stops whatever was previewing first, plays the tone through once,
 * and releases the player on completion, so nothing keeps a decoder alive after the sound ends.
 */
object TonePreview {

    private var player: MediaPlayer? = null

    fun play(context: Context, res: Int) {
        stop()
        runCatching {
            val created = MediaPlayer.create(context.applicationContext, res) ?: return
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            created.setOnCompletionListener {
                stop()
            }
            created.start()
            player = created
        }
    }

    fun stop() {
        val current = player ?: return
        player = null
        runCatching { if (current.isPlaying) current.stop() }
        runCatching { current.release() }
    }
}
