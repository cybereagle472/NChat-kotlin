package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The status viewer's clock, as the rules rather than as a composable.
 *
 * The bug these pin: a story kept playing while its reply was being typed, because the single
 * `paused` flag was cleared by whatever finished last — usually the finger that had just been
 * lifted off the screen. Each reason now owns its own entry, and this is what "owns" means.
 */
class StatusPlaybackTest {

    private val none = emptySet<StatusPauseSource>()

    @Test
    fun aStoryNobodyStoppedIsPlaying() {
        assertFalse(statusPaused(none))
    }

    @Test
    fun everyReasonOnItsOwnStopsTheClock() {
        for (source in StatusPauseSource.values()) {
            assertTrue("$source must pause", statusPaused(setOf(source)))
        }
    }

    @Test
    fun aSecondReasonDoesNotReplaceTheFirst() {
        val held = statusPauseWith(none, StatusPauseSource.Hold)
        val heldAndTyping = statusPauseWith(held, StatusPauseSource.Composer)
        assertEquals(setOf(StatusPauseSource.Hold, StatusPauseSource.Composer), heldAndTyping)
    }

    @Test
    fun addingTheSameReasonTwiceChangesNothing() {
        val typing = statusPauseWith(none, StatusPauseSource.Composer)
        assertEquals(typing, statusPauseWith(typing, StatusPauseSource.Composer))
    }

    /**
     * The regression itself: focus and finger-up arrive in that order, and before this rule the
     * second one resumed the story behind the keyboard.
     */
    @Test
    fun releasingTheFingerDoesNotResumeAStoryBeingRepliedTo() {
        var held = statusPauseWith(none, StatusPauseSource.Composer)
        held = statusPauseWith(held, StatusPauseSource.Hold)
        val afterRelease = statusPauseWithout(held, StatusPauseSource.Hold)
        assertEquals(setOf(StatusPauseSource.Composer), afterRelease)
        assertTrue(statusPaused(afterRelease))
    }

    @Test
    fun aCancelledDragLeavesTheComposerPaused() {
        var held = statusPauseWith(none, StatusPauseSource.Composer)
        held = statusPauseWith(held, StatusPauseSource.Drag)
        val afterCancel = statusPauseWithout(held, StatusPauseSource.Drag)
        assertTrue(statusPaused(afterCancel))
        assertEquals(setOf(StatusPauseSource.Composer), afterCancel)
    }

    @Test
    fun clearingTheLastReasonResumesTheStory() {
        val typing = statusPauseWith(none, StatusPauseSource.Composer)
        assertFalse(statusPaused(statusPauseWithout(typing, StatusPauseSource.Composer)))
    }

    @Test
    fun removingAReasonThatIsNotHeldChangesNothing() {
        val typing = statusPauseWith(none, StatusPauseSource.Composer)
        assertEquals(typing, statusPauseWithout(typing, StatusPauseSource.Hold))
        assertEquals(none, statusPauseWithout(none, StatusPauseSource.Viewers))
    }

    @Test
    fun goingToTheBackgroundPausesAndComingBackIsTheOnlyThingThatResumesIt() {
        var held = statusPauseWith(none, StatusPauseSource.Composer)
        held = statusPauseWith(held, StatusPauseSource.Background)
        assertTrue(statusPaused(held))
        val resumed = statusPauseWithout(held, StatusPauseSource.Background)
        assertEquals("the reply must stay paused", setOf(StatusPauseSource.Composer), resumed)
    }

    @Test
    fun theViewersSheetPausesTheSegmentItWasOpenedOn() {
        val viewing = statusPauseWith(none, StatusPauseSource.Viewers)
        assertTrue(statusPaused(viewing))
        assertFalse(statusPaused(statusPauseWithout(viewing, StatusPauseSource.Viewers)))
    }

    /** The chip explains typing, not a hold or a sheet somebody can already see. */
    @Test
    fun onlyTheComposerShowsThePausedChip() {
        assertTrue(statusShowsPausedChip(setOf(StatusPauseSource.Composer)))
        assertFalse(statusShowsPausedChip(none))
        assertFalse(statusShowsPausedChip(setOf(StatusPauseSource.Hold)))
        assertFalse(statusShowsPausedChip(setOf(StatusPauseSource.Viewers)))
        assertFalse(statusShowsPausedChip(setOf(StatusPauseSource.Drag)))
        assertFalse(statusShowsPausedChip(setOf(StatusPauseSource.Background)))
        // …and a hold on top of typing does not hide it.
        assertTrue(
            statusShowsPausedChip(
                setOf(StatusPauseSource.Composer, StatusPauseSource.Hold)
            )
        )
    }

    /**
     * Moving to the next update starts from nothing: the pause state is remembered per status
     * id, so a fresh segment never inherits the previous one's reasons.
     */
    @Test
    fun aNewSegmentStartsPlaying() {
        val previous = setOf(
            StatusPauseSource.Composer,
            StatusPauseSource.Hold,
            StatusPauseSource.Drag,
            StatusPauseSource.Background
        )
        assertTrue(statusPaused(previous))
        assertFalse(statusPaused(none))
    }
}
