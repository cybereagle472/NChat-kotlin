package com.nchat.app.core.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import com.nchat.app.core.diagnostics.CallTrace

/**
 * The three tones of a call being placed: ringing, busy, calling.
 *
 * The owner's decision of 2026-12-03: **all three loop for as long as their state lasts**, and stop
 * the moment the state changes. So this is one player, replaced rather than layered — starting a
 * second tone stops the first, and [stop] is called from the call repository on every transition.
 *
 * The sounds live in `res/raw` under the names the owner gave them:
 * `ringingcall` (their phone is ringing), `busyline` (they are on another call),
 * `callingtone` (the other side is still offline — the "Calling…" wait). They are looked up **by name**, not through `R`, so a
 * build that does not carry them yet plays silence instead of failing to compile — and dropping the
 * files in later needs no code at all. Missing is a trace line, never an exception.
 */
object CallTonePlayer {

    enum class Tone(val resource: String) {
        /** The other side's phone is ringing. */
        Ringing("ringingcall"),

        /** The other side is on another call. */
        Busy("busyline"),

        /** The other side has not come online yet: the "Calling…" wait tone. */
        Calling("callingtone")
    }

    private var player: MediaPlayer? = null
    private var playing: Tone? = null

    @Synchronized
    fun play(context: Context, tone: Tone) {
        if (playing == tone && player?.isPlaying == true) return
        stop()
        val id = resourceId(context, tone.resource)
        if (id == 0) {
            CallTrace.step("tone: ${tone.resource} not in this build")
            return
        }
        player = runCatching {
            val created = MediaPlayer.create(context.applicationContext, id) ?: return@runCatching null
            created.isLooping = true
            created.setVolume(TONE_VOLUME, TONE_VOLUME)
            created.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            created.start()
            created
        }.onFailure { failure ->
            CallTrace.step("tone: ${tone.resource} failed (${failure.javaClass.simpleName})")
        }.getOrNull()
        playing = if (player != null) tone else null
    }

    @Synchronized
    fun stop() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playing = null
    }

    /**
     * How long one pass of a tone lasts, in milliseconds; 0 when the file is not in this build.
     *
     * The three tones are very different lengths — the busy line is a second, the unreachable tone
     * is twenty — so the call cannot close on a fixed timer without cutting one of them off.
     */
    fun durationMs(context: Context, tone: Tone): Long {
        val id = resourceId(context, tone.resource)
        if (id == 0) return 0L
        return runCatching {
            MediaPlayer.create(context.applicationContext, id)?.let { probe ->
                val length = probe.duration.toLong()
                probe.release()
                length
            }
        }.getOrNull() ?: 0L
    }

    /** The name of the tone currently sounding, for the trace. */
    fun current(): String? = playing?.resource

    private fun resourceId(context: Context, name: String): Int =
        runCatching { context.resources.getIdentifier(name, "raw", context.packageName) }.getOrDefault(0)

    /**
     * The phone's own ringback, used only when this build carries none of the three — a call with a
     * silent line feels broken, and the system tone at least says "it is ringing".
     */
    fun fallbackRingback(context: Context) {
        if (resourceId(context, Tone.Ringing.resource) != 0) return
        runCatching {
            RingtoneManager.getRingtone(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
                ?.play()
        }.onFailure { CallTrace.step("tone: no system ringback either") }
    }

    private const val TONE_VOLUME = 0.7f
}
