package com.nchat.app.core.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the "jump to latest" button is offered.
 *
 * The old rule was `!canScrollForward`, which is true after a single pixel: a thumb resting on
 * the screen summoned a floating circle over the conversation. These cases pin the two things
 * that replaced it — a real distance, and only after the chat has parked itself.
 */
class ScrollToLatestTest {

    @Test
    fun aFreshlyOpenedChatOffersNothing() {
        // The first frame is drawn before the list parks itself at the bottom.
        assertFalse(scrollToLatestVisible(totalItems = 40, lastVisibleIndex = 12, atBottom = false, arrived = false))
    }

    @Test
    fun beingAtTheBottomOffersNothing() {
        assertFalse(scrollToLatestVisible(totalItems = 40, lastVisibleIndex = 39, atBottom = true, arrived = true))
    }

    @Test
    fun oneNudgedRowIsNotBeingLost() {
        for (after in 1..3) {
            assertFalse(
                "only $after rows below the viewport",
                scrollToLatestVisible(totalItems = 40, lastVisibleIndex = 39 - after, atBottom = false, arrived = true)
            )
        }
    }

    @Test
    fun halfAScreenAwayOffersTheShortcut() {
        assertTrue(scrollToLatestVisible(totalItems = 40, lastVisibleIndex = 35, atBottom = false, arrived = true))
        assertTrue("far above, deep in history", scrollToLatestVisible(totalItems = 400, lastVisibleIndex = 12, atBottom = false, arrived = true))
    }

    @Test
    fun anEmptyOrUnmeasuredListOffersNothing() {
        assertFalse(scrollToLatestVisible(totalItems = 0, lastVisibleIndex = -1, atBottom = false, arrived = true))
        assertFalse(scrollToLatestVisible(totalItems = 30, lastVisibleIndex = -1, atBottom = false, arrived = true))
    }

    @Test
    fun theThresholdIsTheDocumentedOne() {
        // The number the tests above rely on, stated once so a silent change is a failure.
        assertTrue(SCROLL_TO_LATEST_MIN_ITEMS == 4)
    }
}
