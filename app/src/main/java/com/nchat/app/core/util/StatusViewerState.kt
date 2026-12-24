package com.nchat.app.core.util

/**
 * The states the status viewer is allowed to be in, stated once, as plain Kotlin.
 *
 * The viewer used to work these out inline as a handful of booleans, and the booleans drifted
 * apart: a key that had opened ("key opened") while the payload behind it had not was still
 * drawn as "still loading", a photo that had failed to decode still started the segment's
 * clock, and a clip whose first frame never arrived spun behind a spinner forever. Each of
 * those is a *state*, and each has one honest screen:
 *
 * * text — [StatusTextPhase]: waiting for the key, decrypting, the real text, or "the key is
 *   here but this update will not open". A spinner is drawn only while the key is genuinely
 *   absent; the last phase offers Retry instead of pretending to still be loading.
 * * photo — [StatusPhotoPhase]: the clock starts in [StatusPhotoPhase.Ready] only, so a failed
 *   picture neither advances the run nor counts as a view.
 * * video — [StatusVideoPhase], derived from the player's own reports, with the poster held
 *   until the first rendered frame.
 *
 * Nothing here imports `android.*` or Compose: the transitions are pinned by a plain JVM test,
 * and the composables only draw what these functions answer.
 */

/**
 * What a text status shows.
 *
 * The distinction the old code was missing is between a **missing key** and a **key that
 * arrived but whose payload will not open**: the first is a wait, the second is a failure with
 * a Retry, and no amount of waiting turns the second into the first.
 */
internal sealed interface StatusTextPhase {
    /** Sealed, and this phone does not have the key yet: the only phase that spins. */
    data object WaitingForKey : StatusTextPhase
    /** The key is here; the row is being opened (first recovery pass not finished). */
    data object Decrypting : StatusTextPhase
    /** The real text is on screen. */
    data object Ready : StatusTextPhase
    /** The key is here, the row still will not open: say so, and offer Retry. */
    data object Unreadable : StatusTextPhase
}

/**
 * Which text phase this row is in.
 *
 * [recoveryRefreshes] counts the refresh passes already spent with the key in hand. Zero means
 * the first pass has not finished, so the screen may still honestly say "decrypting"; one or
 * more means decryption was attempted and failed, so the screen says so.
 */
internal fun textPhaseFor(
    keyCached: Boolean,
    keyMissing: Boolean,
    recoveryRefreshes: Int
): StatusTextPhase = when {
    !keyMissing -> StatusTextPhase.Ready
    !keyCached -> StatusTextPhase.WaitingForKey
    recoveryRefreshes <= 0 -> StatusTextPhase.Decrypting
    else -> StatusTextPhase.Unreadable
}

/**
 * How many refresh passes a text status spends with the key in hand before the screen stops
 * retrying on its own. Not one — the old single pass is exactly what left a decryptable status
 * blank forever — and not forever, because the repository's own key retry keeps running in the
 * background and the user has a Retry button.
 */
internal const val STATUS_TEXT_RECOVERY_ATTEMPTS = 20

/** The pause between those passes: long enough not to hammer the feed, short enough to heal. */
internal const val STATUS_TEXT_RECOVERY_INTERVAL_MS = 3_000L

/** A text status waiting for its key checks the local hand-off this often. */
internal const val STATUS_TEXT_KEY_POLL_INTERVAL_MS = 1_200L

/** What a photo status shows. */
internal sealed interface StatusPhotoPhase {
    /** Sealed and keyless: the poster plus the sentence, never a bare spinner. */
    data object WaitingForKey : StatusPhotoPhase
    /** Key in hand, bytes being fetched and decoded: one spinner over the poster. */
    data object Loading : StatusPhotoPhase
    /** The decoded picture is on screen. The only phase that starts the clock. */
    data object Ready : StatusPhotoPhase
    /** The bytes would not decode, or the key never opened them: a Retry, no clock. */
    data object Failed : StatusPhotoPhase
}

internal fun photoPhaseFor(
    waitingForKey: Boolean,
    decoded: Boolean,
    failed: Boolean
): StatusPhotoPhase = when {
    decoded -> StatusPhotoPhase.Ready
    failed -> StatusPhotoPhase.Failed
    waitingForKey -> StatusPhotoPhase.WaitingForKey
    else -> StatusPhotoPhase.Loading
}

/**
 * A photo's five-second clock starts only here. It is a function rather than a condition inside
 * the composable so the rule "a failed picture is not a view and does not advance" is tested.
 */
internal fun photoStartsClock(phase: StatusPhotoPhase): Boolean = phase == StatusPhotoPhase.Ready

/** The player's own report, reduced to the four stages the viewer draws differently. */
internal enum class StatusPlaybackStage { Idle, Buffering, Ready, Ended }

/** What a video status shows. */
internal sealed interface StatusVideoPhase {
    /** Sealed and keyless: sentence, note and Retry — no player yet. */
    data object WaitingForKey : StatusVideoPhase
    /** Preparing or rebuffering before the first frame: poster plus one spinner. */
    data object Buffering : StatusVideoPhase
    /** The first frame has rendered; the clip is on screen. */
    data object Playing : StatusVideoPhase
    /** The clip ended on its own. */
    data object Ended : StatusVideoPhase
    /** A playback error or a genuine stall: say so and offer Retry, never skip. */
    data object Failed : StatusVideoPhase
}

internal fun videoPhaseFor(
    stage: StatusPlaybackStage,
    firstFrameRendered: Boolean,
    failed: Boolean,
    waitingForKey: Boolean = false
): StatusVideoPhase = when {
    failed -> StatusVideoPhase.Failed
    waitingForKey -> StatusVideoPhase.WaitingForKey
    stage == StatusPlaybackStage.Ended -> StatusVideoPhase.Ended
    // `READY` alone is not "on screen": the surface can be ready with nothing drawn yet.
    firstFrameRendered -> StatusVideoPhase.Playing
    else -> StatusVideoPhase.Buffering
}

/** True while the clip is genuinely playing, which is the only time its bar may advance. */
internal fun videoAdvancesProgress(phase: StatusVideoPhase, isPlaying: Boolean): Boolean =
    phase == StatusVideoPhase.Playing && isPlaying

/**
 * A stall detector, not a stopwatch.
 *
 * The old rule was "if no frame has arrived in 30 seconds, give up". On a 4G link moving at
 * 1–8 KB/s the first sealed pull legitimately takes longer than that, so a slow-but-alive clip
 * was killed; a clip whose bytes had genuinely stopped kept a spinner turning forever. This
 * watch measures *progress* instead of elapsed time: every new byte, buffer or playhead value
 * restarts the window, and only a window that expires without any of them fails the clip.
 *
 * [observe] is deterministic for a given sequence of (now, signature) pairs, so the slow-link
 * and dead-stream cases are both pinned by the JVM test.
 */
internal class StatusStallWatch(private val stallMs: Long) {

    private var signature: Long = UNSET
    private var progressAtMs: Long = 0L
    private var armed: Boolean = false

    /** Begin watching; the first observation always counts as progress. */
    fun arm(nowMs: Long) {
        armed = true
        signature = UNSET
        progressAtMs = nowMs
    }

    /** Stop watching (the clip is playing, or the viewer is paused). */
    fun disarm() {
        armed = false
        signature = UNSET
    }

    /**
     * Feed one observation. Returns `true` only when [stallMs] have passed with no change in
     * [signatureNow] — a slow feed that is still delivering bytes never trips.
     */
    fun observe(nowMs: Long, signatureNow: Long): Boolean {
        if (!armed) return false
        if (signatureNow != signature) {
            signature = signatureNow
            progressAtMs = nowMs
            return false
        }
        return nowMs - progressAtMs >= stallMs
    }

    /** How long the current window has gone without progress; for diagnostics and the test. */
    fun silentForMs(nowMs: Long): Long = if (!armed) 0L else (nowMs - progressAtMs).coerceAtLeast(0L)

    private companion object {
        const val UNSET = Long.MIN_VALUE
    }
}

/**
 * One number that changes whenever the player or the network makes progress: the playhead, the
 * buffered position, the buffered duration, and the bytes the transport has actually delivered.
 *
 * The byte count is what keeps a 1 KB/s link out of the stall branch: a sealed clip is pulled
 * in units, and between two units the player's positions do not move at all.
 */
internal fun statusProgressSignature(
    positionMs: Long,
    bufferedPositionMs: Long,
    totalBufferedDurationMs: Long,
    networkBytes: Long
): Long =
    positionMs * 7L + bufferedPositionMs * 13L + totalBufferedDurationMs * 31L + networkBytes

/**
 * A segment's own length as a 0..1 fraction, clamped: a player that reports a position past its
 * duration (or a duration that changes under it) must never fill the bar past the segment.
 */
internal fun statusProgressFraction(positionMs: Long, durationMs: Long): Float {
    if (durationMs <= 0L) return 0f
    return (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0).toFloat()
}

/**
 * The owner's own key-delivery line for one status, in neutral words.
 *
 * The server answers 404 both for "this friend never registered keys" and for "this friend
 * withdrew them", so the app cannot say which — and it used to say the first, loudly, as
 * "could not seal for 1: this friend's account has no key bundle on the server". What it can
 * say, truthfully, is that a friend's keys are unavailable right now.
 */
internal fun statusHandoffShortfall(friends: Int): String = when {
    friends <= 0 -> ""
    friends == 1 -> "1 friend's encryption keys are currently unavailable"
    else -> "$friends friends' encryption keys are currently unavailable"
}

/** Whose hand-off this is: only ever the status being looked at. */
internal fun statusHandoffNote(detail: String, retrySuffix: String): String = when {
    retrySuffix.isBlank() -> detail
    detail.isBlank() -> retrySuffix
    else -> "$detail · $retrySuffix"
}

/** "retry 3 of 5 in 20s" — the same words the sender already shows, kept for continuity. */
internal fun statusHandoffRetry(attempt: Int, maxAttempts: Int, waitMs: Long): String =
    "retry $attempt of $maxAttempts in ${(waitMs / 1_000L).coerceAtLeast(1L)}s"

/**
 * Why a story is standing still — one entry per reason, never one boolean.
 *
 * The viewer used to keep a single `paused` flag that five different places wrote: the hold
 * gesture set it and cleared it again on finger-up, the vertical drag did the same, the reply
 * field set it from its focus, the viewers sheet set it, and every one of them could undo a
 * pause another had asked for. That is how a story went on playing while somebody was typing a
 * reply: the field paused it, the finger that left the screen unpaused it, and no further focus
 * event ever came to pause it again.
 *
 * Naming the reasons makes the rule the whole thing needs explicit: the run is paused while
 * **any** reason holds, and a reason only ever removes itself. The mapping is plain Kotlin so
 * the interleavings that broke it can be pinned by a test.
 */
internal enum class StatusPauseSource {
    /** A finger is down on the story (WhatsApp's hold-to-pause). */
    Hold,
    /** A vertical drag is in progress — the swipe that dismisses or cancels. */
    Drag,
    /** The reply field has the keyboard. */
    Composer,
    /** The "who saw this" sheet is open over the story. */
    Viewers,
    /** The app or the viewer is in the background; nothing should be burning 24-hour clock. */
    Background
}

/** Paused while any reason applies; anything else is playing. */
internal fun statusPaused(sources: Set<StatusPauseSource>): Boolean = sources.isNotEmpty()

/**
 * The quiet "Paused" chip belongs to the composer alone.
 *
 * Holding to pause is its own feedback (the story stops under the finger) and the viewers sheet
 * covers the screen, so a chip there would be a second explanation of the same thing.
 */
internal fun statusShowsPausedChip(sources: Set<StatusPauseSource>): Boolean =
    StatusPauseSource.Composer in sources

/** Adds one reason without disturbing the others. */
internal fun statusPauseWith(
    sources: Set<StatusPauseSource>,
    source: StatusPauseSource
): Set<StatusPauseSource> = if (source in sources) sources else sources + source

/**
 * Removes exactly one reason — the one its owner asked for.
 *
 * A release that arrives while the composer is focused must leave the composer's pause in
 * place; that asymmetry is the bug this function exists to prevent.
 */
internal fun statusPauseWithout(
    sources: Set<StatusPauseSource>,
    source: StatusPauseSource
): Set<StatusPauseSource> = if (source !in sources) sources else sources - source
