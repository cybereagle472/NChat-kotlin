package com.nchat.app.core.media

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.nchat.app.R

/**
 * The two sounds an open conversation makes, played the instant the event happens.
 *
 * Owner, 2026-11-30: *"in any opened chat when msg is arriving ... and other one is for own message
 * sent ... play/pause must be accurate and instant matching with the event in UI. No delayed not too
 * fast."*
 *
 * `MediaPlayer` has a startup cost of tens of milliseconds per play and cannot overlap, which is
 * exactly what "delayed" feels like. `SoundPool` preloads both clips into memory once and `play()`
 * returns in microseconds — so the pop lands with the bubble rather than after it. Both clips are
 * a second long and small (65 KB and 23 KB), so holding them decoded is cheap.
 *
 * Loading is idempotent and one-shot; the clips are kept for the whole life of the process on
 * purpose, because a chat that opens must not wait for a decoder.
 */
object ChatSounds {

    private var pool: SoundPool? = null
    private var incomingId = 0
    private var sentId = 0
    private var loading = false

    @Volatile
    private var enabled: Boolean = true

    /** Reads the user's choice of "Sounds in chats". Called when the app starts and on change. */
    fun setEnabled(on: Boolean) {
        enabled = on
    }

    /** Loads the clips once. Safe to call from every chat the user opens. */
    fun ensure(context: Context) {
        if (pool != null || loading) return
        loading = true
        runCatching {
            val created = SoundPool.Builder()
                .setMaxStreams(2)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            incomingId = created.load(context.applicationContext, R.raw.chat_incoming, 1)
            sentId = created.load(context.applicationContext, R.raw.chat_sent, 1)
            pool = created
        }.onFailure { loading = false }
    }

    /** A message arrived in the conversation on screen. */
    fun incoming() = play(incomingId)

    /** Your own message left the composer. */
    fun sent() = play(sentId)

    private fun play(id: Int) {
        if (!enabled || id == 0) return
        runCatching { pool?.play(id, 0.9f, 0.9f, 1, 0, 1f) }
    }

    fun release() {
        runCatching { pool?.release() }
        pool = null
        incomingId = 0
        sentId = 0
        loading = false
    }
}
