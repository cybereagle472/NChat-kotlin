package com.nchat.app.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules behind the two sideways gestures, tested without a phone.
 *
 * Both of them live inside a vertically scrolling list, so the interesting cases are the ones
 * that are *not* a clean swipe: a fast flick that drifts a few degrees off vertical, a slow
 * diagonal drag, and a deliberate horizontal pull that must still work exactly as before.
 */
class GestureTuningTest {

    private val horizontalSlop = 16f
    private val verticalSlop = 8f

    private fun axis(dx: Float, dy: Float) =
        dragAxisAfterMove(dx, dy, horizontalSlop, verticalSlop)

    private fun assertNear(expected: Float, actual: Float, what: String = "") {
        assertTrue("$what: expected $expected but was $actual", kotlin.math.abs(expected - actual) < 0.001f)
    }

    // ── the axis decision ────────────────────────────────────────────────────────────

    @Test
    fun nothingIsClaimedBeforeEitherSlopIsCrossed() {
        assertEquals(DragAxis.Pending, axis(0f, 0f))
        assertEquals(DragAxis.Pending, axis(6f, 5f))
        assertEquals(DragAxis.Pending, axis(-11f, 7f))
    }

    @Test
    fun aFastFlickDownTheListIsAVerticalDragEvenWithSidewaysDrift() {
        // The complaint in one line: 9 px of drift while the finger travels 60 px down.
        assertEquals(DragAxis.Vertical, axis(9f, 60f))
        assertEquals(DragAxis.Vertical, axis(-22f, 90f))
        // Past both slops and still undecided is fine: the finger has not committed, and the
        // list keeps the gesture until it does.
        assertEquals(DragAxis.Pending, axis(30f, 26f))
        assertEquals(DragAxis.Vertical, axis(30f, 34f))
    }

    @Test
    fun aSlowDiagonalDragBelongsToTheList() {
        assertEquals(DragAxis.Vertical, axis(4f, 12f))
        assertEquals(DragAxis.Vertical, axis(-10f, 14f))
    }

    @Test
    fun aDeliberateSwipeIsHorizontal() {
        assertEquals(DragAxis.Horizontal, axis(40f, 3f))
        assertEquals(DragAxis.Horizontal, axis(-48f, -6f))
        assertEquals(DragAxis.Horizontal, axis(60f, 20f))
    }

    @Test
    fun sidewaysMovementThatIsNotYetDominantStaysUndecided() {
        // Past the horizontal slop, but the finger is also travelling vertically: keep waiting
        // rather than snatching the gesture from the scroll.
        assertEquals(DragAxis.Pending, axis(20f, 16f))
        assertEquals(DragAxis.Vertical, axis(20f, 30f))
    }

    @Test
    fun theAngleTestIsSymmetric() {
        for (dx in listOf(50f, -50f)) {
            for (dy in listOf(0f, 10f, -10f)) {
                assertEquals(
                    "dx=$dx dy=$dy",
                    DragAxis.Horizontal,
                    axis(dx, dy)
                )
            }
        }
    }

    // ── the chat row ────────────────────────────────────────────────────────────────

    @Test
    fun aRowReleasedShortOfTheThresholdDoesNothing() {
        val threshold = 88f
        assertEquals(ChatRowSwipe.None, chatRowSwipeOnRelease(0f, threshold))
        assertEquals(ChatRowSwipe.None, chatRowSwipeOnRelease(87f, threshold))
        assertEquals(ChatRowSwipe.None, chatRowSwipeOnRelease(-87f, threshold))
        assertEquals(ChatRowSwipe.None, chatRowSwipeOnRelease(40f, threshold))
    }

    @Test
    fun aRowReleasedPastTheThresholdAsksForItsAction() {
        val threshold = 88f
        assertEquals(ChatRowSwipe.Archive, chatRowSwipeOnRelease(88f, threshold))
        assertEquals(ChatRowSwipe.Archive, chatRowSwipeOnRelease(140f, threshold))
        assertEquals(ChatRowSwipe.ToggleRead, chatRowSwipeOnRelease(-88f, threshold))
        assertEquals(ChatRowSwipe.ToggleRead, chatRowSwipeOnRelease(-200f, threshold))
    }

    @Test
    fun aRowCannotBeDraggedFurtherThanItsCeiling() {
        assertNear(120f, chatRowOffsetFor(100f, 60f, 120f), "past the ceiling")
        assertNear(-120f, chatRowOffsetFor(-100f, -60f, 120f), "past the ceiling")
        assertNear(30f, chatRowOffsetFor(10f, 20f, 120f), "inside it")
        assertNear(0f, chatRowOffsetFor(0f, 0f, 120f), "no drag")
    }

    // ── the message bubble ──────────────────────────────────────────────────────────

    @Test
    fun incomingMessagesTravelRightAndOutgoingMessagesTravelLeft() {
        assertNear(1f, replySwipeSign(isMine = false), "incoming")
        assertNear(-1f, replySwipeSign(isMine = true), "outgoing")

        assertNear(60f, replySwipeOffset(60f, isMine = false, ceilingPx = 96f), "incoming")
        assertNear(-60f, replySwipeOffset(-60f, isMine = true, ceilingPx = 96f), "outgoing")
    }

    @Test
    fun aBubbleDoesNotMoveTheWrongWay() {
        assertNear(0f, replySwipeOffset(-60f, isMine = false, ceilingPx = 96f), "incoming, wrong way")
        assertNear(0f, replySwipeOffset(60f, isMine = true, ceilingPx = 96f), "outgoing, wrong way")
    }

    @Test
    fun aBubbleStopsAtItsCeiling() {
        assertNear(96f, replySwipeOffset(300f, isMine = false, ceilingPx = 96f), "incoming")
        assertNear(-96f, replySwipeOffset(-300f, isMine = true, ceilingPx = 96f), "outgoing")
    }

    @Test
    fun quotingNeedsDistanceInTheRightDirection() {
        val trigger = 72f
        assertTrue(shouldQuoteOnRelease(dx = 80f, dy = 4f, isMine = false, triggerPx = trigger))
        assertTrue(shouldQuoteOnRelease(dx = -80f, dy = 4f, isMine = true, triggerPx = trigger))
        assertFalse("short pull", shouldQuoteOnRelease(40f, 2f, isMine = false, triggerPx = trigger))
        assertFalse("wrong way", shouldQuoteOnRelease(-80f, 2f, isMine = false, triggerPx = trigger))
        assertFalse("wrong way (mine)", shouldQuoteOnRelease(80f, 2f, isMine = true, triggerPx = trigger))
    }

    @Test
    fun aDiagonalPullPastTheTriggerStillScrolls() {
        val trigger = 72f
        // 80 px sideways but 90 px down: the finger was scrolling, not replying.
        assertFalse(shouldQuoteOnRelease(80f, 90f, isMine = false, triggerPx = trigger))
        assertFalse(shouldQuoteOnRelease(-80f, -95f, isMine = true, triggerPx = trigger))
        // Just under the 0.7 ratio is still a reply.
        assertTrue(shouldQuoteOnRelease(100f, 60f, isMine = false, triggerPx = trigger))
    }
}
