package com.nchat.app.calls

import com.nchat.app.data.calls.CallQuality
import com.nchat.app.data.calls.CallQualityGovernor
import com.nchat.app.data.calls.VideoProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Walking the video ladder.
 *
 * The rule that makes a call usable on mobile data is asymmetric: fall at once, climb slowly. These
 * tests pin both halves, because a symmetric rule produces a picture that flaps between rungs and
 * looks worse than simply staying low.
 */
class CallQualityGovernorTest {

    private fun quality(loss: Double = 0.0, rtt: Int = 30, inKbps: Int = 800): CallQuality =
        CallQuality(
            outboundKbps = 400,
            inboundKbps = inKbps,
            lossPercent = loss,
            rttMs = rtt,
            width = 1280,
            height = 720,
            fps = 30,
            codec = "VP8",
            relay = false,
            audioOnly = false
        )

    @Test
    fun aHealthyLineEarnsTheTopRung() {
        assertEquals(VideoProfile.HD, CallQualityGovernor.rung(quality()))
        assertTrue(CallQualityGovernor.isGood(quality()))
    }

    @Test
    fun lossAndDelayWalkDownTheLadder() {
        assertEquals(VideoProfile.SD, CallQualityGovernor.rung(quality(loss = 2.0)))
        assertEquals(VideoProfile.LOW, CallQualityGovernor.rung(quality(loss = 5.0)))
        assertEquals(VideoProfile.MINI, CallQualityGovernor.rung(quality(loss = 9.0)))
        assertEquals(VideoProfile.SD, CallQualityGovernor.rung(quality(rtt = 180)))
        assertEquals(VideoProfile.LOW, CallQualityGovernor.rung(quality(rtt = 300)))
        assertEquals(VideoProfile.MINI, CallQualityGovernor.rung(quality(rtt = 450)))
    }

    @Test
    fun aCallThatReceivesAlmostNothingGoesToTheSmallestRung() {
        assertEquals(VideoProfile.MINI, CallQualityGovernor.rung(quality(inKbps = 40)))
        // Zero is "not measured yet", not "no bandwidth": it must not punish the first sample.
        assertEquals(VideoProfile.HD, CallQualityGovernor.rung(quality(inKbps = 0)))
    }

    @Test
    fun degradationIsImmediate() {
        val next = CallQualityGovernor.decide(VideoProfile.HD, quality(loss = 12.0), goodStreak = 0)
        assertEquals(VideoProfile.MINI, next)
    }

    @Test
    fun promotionWaitsForSeveralGoodSamples() {
        val low = VideoProfile.LOW
        assertEquals(
            "one good sample is not enough",
            low,
            CallQualityGovernor.decide(low, quality(), goodStreak = 1)
        )
        assertEquals(
            "after the streak, one rung — never a jump to the top",
            VideoProfile.SD,
            CallQualityGovernor.decide(low, quality(), goodStreak = CallQualityGovernor.CLIMB_AFTER_GOOD_SAMPLES)
        )
    }

    @Test
    fun theLadderIsOrderedAndEachRungFitsInThePrevious() {
        val ladder = VideoProfile.ladder
        assertEquals(listOf("180p", "360p", "540p", "720p"), ladder.map { it.name })
        ladder.zipWithNext().forEach { (smaller, bigger) ->
            assertTrue(
                "${smaller.name} must be cheaper than ${bigger.name}",
                smaller.maxKbps < bigger.maxKbps && smaller.scale > bigger.scale
            )
        }
    }
}
