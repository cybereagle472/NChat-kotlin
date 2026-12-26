package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The twenty regression scenarios for the Status reliability repair, as far as they are logic
 * rather than layout. The composables are covered by `StatusFixesContractTest`, which reads the
 * viewer's own source; everything decidable without a screen, a player or a network is decided
 * here.
 *
 * Text (1–6)
 *  1. A row with a key and a readable payload is [StatusTextPhase.Ready].
 *  2. A row with the key but an unreadable payload is [StatusTextPhase.Unreadable], never
 *     "still loading" — the "key opened" spinner that never ended.
 *  3. A row without the key is [StatusTextPhase.WaitingForKey] (the only spinning state).
 *  4. The first pass with the key in hand is still "decrypting", not a failure.
 *  5. Recovery spends more than one pass — one failed refresh must not end it.
 *  6. Recovery is bounded, so a permanently unreadable payload does not refresh forever.
 * Photo (7–11)
 *  7. A decoded picture is [StatusPhotoPhase.Ready] and starts the clock.
 *  8. A failed picture is [StatusPhotoPhase.Failed] and does NOT start the clock.
 *  9. A keyless picture is [StatusPhotoPhase.WaitingForKey], not a bare spinner.
 * 10. A decoded picture wins over a stale failure flag (states are one-way).
 * 11. Nothing but Ready starts the clock, so nothing else can advance the run.
 * Video (12–17)
 * 12. No frame yet is [StatusVideoPhase.Buffering] and does not advance the bar.
 * 13. A rendered first frame is [StatusVideoPhase.Playing].
 * 14. The bar advances only while the player says it is playing.
 * 15. A playback error is [StatusVideoPhase.Failed] and never a silent skip.
 * 16. A clip still waiting for its key says so, with a Retry.
 * 17. A finished clip is [StatusVideoPhase.Ended].
 * Stall watch (18–20, plus the 4G case)
 * 18. A 1 KB/s link that keeps delivering bytes never trips the stall watch.
 * 19. A stream that delivers nothing trips it after the window, and only then.
 * 20. Pausing or re-arming resets the window; a retry starts from a clean one.
 */
class StatusReliabilityUnitTest {

    // ── 1–6: text ────────────────────────────────────────────────────────────

    @Test
    fun aReadableRowIsReady() {
        assertEquals(
            StatusTextPhase.Ready,
            textPhaseFor(keyCached = true, keyMissing = false, recoveryRefreshes = 3)
        )
        assertEquals(
            StatusTextPhase.Ready,
            textPhaseFor(keyCached = false, keyMissing = false, recoveryRefreshes = 0)
        )
    }

    @Test
    fun aKeyWithAnUnreadablePayloadIsUnreadableAndNeverWaiting() {
        assertEquals(
            "the key is here and a pass has failed: say so",
            StatusTextPhase.Unreadable,
            textPhaseFor(keyCached = true, keyMissing = true, recoveryRefreshes = 1)
        )
        assertEquals(
            StatusTextPhase.Unreadable,
            textPhaseFor(keyCached = true, keyMissing = true, recoveryRefreshes = 20)
        )
    }

    @Test
    fun aRowWithoutItsKeyIsTheOnlyWaitingState() {
        assertEquals(
            StatusTextPhase.WaitingForKey,
            textPhaseFor(keyCached = false, keyMissing = true, recoveryRefreshes = 0)
        )
        assertEquals(
            "waiting is not a pass count: no key, still waiting",
            StatusTextPhase.WaitingForKey,
            textPhaseFor(keyCached = false, keyMissing = true, recoveryRefreshes = 7)
        )
    }

    @Test
    fun theFirstPassWithTheKeyIsDecryptingNotFailed() {
        assertEquals(
            StatusTextPhase.Decrypting,
            textPhaseFor(keyCached = true, keyMissing = true, recoveryRefreshes = 0)
        )
    }

    @Test
    fun recoverySpendsMoreThanOnePassButIsStillBounded() {
        assertTrue(
            "one refresh with the key in hand must not be the whole budget",
            STATUS_TEXT_RECOVERY_ATTEMPTS > 1
        )
        assertTrue(
            "a bounded budget, so a broken payload cannot refresh a feed forever",
            STATUS_TEXT_RECOVERY_ATTEMPTS in 2..120
        )
        assertTrue(
            "passes are spaced, not a tight loop",
            STATUS_TEXT_RECOVERY_INTERVAL_MS >= 1_000L
        )
        assertTrue(
            "the key poll is quicker than the recovery cadence",
            STATUS_TEXT_KEY_POLL_INTERVAL_MS < STATUS_TEXT_RECOVERY_INTERVAL_MS
        )
    }

    // ── 7–11: photo ──────────────────────────────────────────────────────────

    @Test
    fun aDecodedPhotoIsReadyAndStartsTheClock() {
        val phase = photoPhaseFor(waitingForKey = false, decoded = true, failed = false)
        assertEquals(StatusPhotoPhase.Ready, phase)
        assertTrue("a decoded picture starts the segment's clock", photoStartsClock(phase))
    }

    @Test
    fun aFailedPhotoDoesNotStartTheClockAndIsNotAView() {
        val phase = photoPhaseFor(waitingForKey = false, decoded = false, failed = true)
        assertEquals(StatusPhotoPhase.Failed, phase)
        assertFalse(
            "a failed image load must neither advance the run nor count as seen",
            photoStartsClock(phase)
        )
    }

    @Test
    fun aKeylessPhotoWaitsForKeyInsteadOfSpinning() {
        assertEquals(
            StatusPhotoPhase.WaitingForKey,
            photoPhaseFor(waitingForKey = true, decoded = false, failed = false)
        )
        assertFalse(
            photoStartsClock(photoPhaseFor(waitingForKey = true, decoded = false, failed = false))
        )
    }

    @Test
    fun aPhotoStillArrivingIsLoadingWithoutAClock() {
        val phase = photoPhaseFor(waitingForKey = false, decoded = false, failed = false)
        assertEquals(StatusPhotoPhase.Loading, phase)
        assertFalse(photoStartsClock(phase))
    }

    @Test
    fun aDecodedPhotoOutranksAStaleFailureFlag() {
        assertEquals(
            StatusPhotoPhase.Ready,
            photoPhaseFor(waitingForKey = false, decoded = true, failed = true)
        )
    }

    @Test
    fun onlyTheReadyPhaseStartsTheClock() {
        for (phase in listOf(
            StatusPhotoPhase.WaitingForKey,
            StatusPhotoPhase.Loading,
            StatusPhotoPhase.Failed
        )) {
            assertFalse("$phase must not start the clock", photoStartsClock(phase))
        }
        assertTrue(photoStartsClock(StatusPhotoPhase.Ready))
    }

    // ── 12–17: video ─────────────────────────────────────────────────────────

    @Test
    fun aClipWithoutAFrameIsBufferingAndHoldsTheBar() {
        val phase = videoPhaseFor(
            stage = StatusPlaybackStage.Buffering,
            firstFrameRendered = false,
            failed = false
        )
        assertEquals(StatusVideoPhase.Buffering, phase)
        assertFalse(videoAdvancesProgress(phase, isPlaying = false))
        assertFalse(
            "no frame on screen means no progress, whatever the player claims",
            videoAdvancesProgress(phase, isPlaying = true)
        )
    }

    @Test
    fun aRenderedFirstFrameIsPlaying() {
        assertEquals(
            StatusVideoPhase.Playing,
            videoPhaseFor(
                stage = StatusPlaybackStage.Ready,
                firstFrameRendered = true,
                failed = false
            )
        )
    }

    @Test
    fun theBarAdvancesOnlyWhileTheClipIsActuallyPlaying() {
        val playing = videoPhaseFor(
            stage = StatusPlaybackStage.Ready,
            firstFrameRendered = true,
            failed = false
        )
        assertTrue(videoAdvancesProgress(playing, isPlaying = true))
        assertFalse("paused holds the bar still", videoAdvancesProgress(playing, isPlaying = false))
        assertFalse(
            "a ready player that is rebuffering is not playing",
            videoAdvancesProgress(playing, isPlaying = false)
        )
    }

    @Test
    fun aPlaybackErrorIsAFailureNotASkip() {
        val phase = videoPhaseFor(
            stage = StatusPlaybackStage.Buffering,
            firstFrameRendered = false,
            failed = true
        )
        assertEquals(StatusVideoPhase.Failed, phase)
        assertFalse(
            "a failed clip never advances its own bar",
            videoAdvancesProgress(phase, isPlaying = true)
        )
    }

    @Test
    fun aKeylessClipSaysSoBeforeItLooksLikeBuffering() {
        assertEquals(
            StatusVideoPhase.WaitingForKey,
            videoPhaseFor(
                stage = StatusPlaybackStage.Idle,
                firstFrameRendered = false,
                failed = false,
                waitingForKey = true
            )
        )
        assertEquals(
            "a failure outranks the key wait",
            StatusVideoPhase.Failed,
            videoPhaseFor(
                stage = StatusPlaybackStage.Idle,
                firstFrameRendered = false,
                failed = true,
                waitingForKey = true
            )
        )
    }

    @Test
    fun aFinishedClipIsEnded() {
        assertEquals(
            StatusVideoPhase.Ended,
            videoPhaseFor(
                stage = StatusPlaybackStage.Ended,
                firstFrameRendered = true,
                failed = false
            )
        )
    }

    // ── 18–20: the stall watch ───────────────────────────────────────────────

    @Test
    fun aSlowLinkThatKeepsDeliveringBytesNeverTripsTheWatch() {
        // 1 KB/s, one byte-counter step every second, for five minutes — ten times the 30s
        // deadline this replaced, and the case that deadline killed.
        val watch = StatusStallWatch(stallMs = 20_000L)
        var now = 0L
        var bytes = 0L
        watch.arm(now)
        repeat(300) {
            now += 1_000L
            bytes += 1_024L
            val stalled = watch.observe(
                nowMs = now,
                signatureNow = statusProgressSignature(
                    positionMs = 0L,
                    bufferedPositionMs = 0L,
                    totalBufferedDurationMs = 0L,
                    networkBytes = bytes
                )
            )
            assertFalse("a delivering link must never be called stalled (at ${now}ms)", stalled)
        }
        assertTrue(
            "the watch measured real silence, not elapsed time",
            watch.silentForMs(now) <= 1_000L
        )
    }

    @Test
    fun aStreamThatStopsDeliveringFailsAfterTheWindow() {
        val watch = StatusStallWatch(stallMs = 20_000L)
        var now = 0L
        watch.arm(now)
        val frozen = statusProgressSignature(0L, 0L, 0L, 8L * 1_024L)

        // The first observation only establishes the baseline; the window runs from there.
        assertFalse(watch.observe(now, frozen))
        // Before the window: not stalled, however many observations go by.
        while (now < 19_000L) {
            now += 400L
            assertFalse("under the window the clip is still allowed to arrive", watch.observe(now, frozen))
        }
        now = 20_000L
        assertTrue(
            "a silent stream must fail visibly instead of spinning forever",
            watch.observe(now, frozen)
        )
    }

    @Test
    fun aDisarmedWatchNeverTripsAndReArmingStartsAFreshWindow() {
        val watch = StatusStallWatch(stallMs = 20_000L)
        watch.arm(0L)
        assertFalse("the first observation sets the baseline", watch.observe(0L, 1L))
        assertFalse("no silence to measure yet", watch.observe(19_999L, 1L))
        assertTrue("the first window expired", watch.observe(20_000L, 1L))

        watch.arm(20_000L)
        assertFalse("re-arming clears the expired window", watch.observe(20_000L, 1L))
        assertFalse(watch.observe(39_999L, 1L))
        assertTrue(watch.observe(40_000L, 1L))

        watch.disarm()
        assertFalse("a disarmed watch (a paused viewer) never fails the clip", watch.observe(99_000L, 1L))
        assertEquals(0L, watch.silentForMs(99_000L))
    }

    @Test
    fun theSignatureMovesForBytesBufferAndPlayheadAlike() {
        val none = statusProgressSignature(0L, 0L, 0L, 0L)
        assertNotEquals(none, statusProgressSignature(1L, 0L, 0L, 0L))
        assertNotEquals(none, statusProgressSignature(0L, 1L, 0L, 0L))
        assertNotEquals(none, statusProgressSignature(0L, 0L, 1L, 0L))
        assertNotEquals(
            "delivered bytes alone keep a sealed pull alive",
            none,
            statusProgressSignature(0L, 0L, 0L, 512L)
        )
    }

    @Test
    fun theBarNeverRunsPastTheSegmentOrBelowZero() {
        // Every value below is exactly representable, so plain equality is the right check.
        assertEquals(0f, statusProgressFraction(0L, 10_000L))
        assertEquals(0.5f, statusProgressFraction(5_000L, 10_000L))
        assertEquals(1f, statusProgressFraction(10_000L, 10_000L))
        assertEquals("a position past the duration clamps", 1f, statusProgressFraction(99_000L, 10_000L))
        assertEquals("a negative position clamps", 0f, statusProgressFraction(-5L, 10_000L))
        assertEquals("an unknown duration is no progress at all", 0f, statusProgressFraction(5_000L, 0L))
    }

    // ── sender key delivery: neutral, per status, never a false success ──────

    @Test
    fun theHandoffShortfallIsNeutralAndPluralCorrect() {
        assertEquals("", statusHandoffShortfall(0))
        assertEquals(
            "1 friend's encryption keys are currently unavailable",
            statusHandoffShortfall(1)
        )
        assertEquals(
            "3 friends' encryption keys are currently unavailable",
            statusHandoffShortfall(3)
        )
        for (count in listOf(1, 2, 7)) {
            val text = statusHandoffShortfall(count)
            assertFalse(
                "no claim about whether the friend ever registered keys: $text",
                text.contains("no key bundle") || text.contains("has not registered") ||
                    text.contains("never registered")
            )
            assertFalse("no internals on screen: $text", text.contains("SealDiag"))
        }
    }

    @Test
    fun theHandoffNoteCombinesDetailWithTheRetryCountdown() {
        assertEquals("1 friend's encryption keys are currently unavailable · retry 1 of 5 in 2s",
            statusHandoffNote(
                statusHandoffShortfall(1),
                statusHandoffRetry(attempt = 1, maxAttempts = 5, waitMs = 2_000L)
            )
        )
        assertEquals(
            "retry 2 of 5 in 8s",
            statusHandoffNote("", statusHandoffRetry(attempt = 2, maxAttempts = 5, waitMs = 8_000L))
        )
        assertEquals(
            "sent to all 4 friend(s)",
            statusHandoffNote("sent to all 4 friend(s)", "")
        )
        assertFalse(
            "a sub-second wait still reads as a second, never as 0s",
            statusHandoffRetry(attempt = 1, maxAttempts = 5, waitMs = 400L).contains("in 0s")
        )
    }
}
