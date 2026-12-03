package com.nchat.app.calls

import com.nchat.app.data.calls.OpusTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two Opus settings that decide how a voice call behaves on a real network, checked as text.
 *
 * Rewriting the session description cannot crash a codec, which is precisely why the audio work is
 * done this way on the phone whose native initialisation was the reason for four failed releases.
 */
class OpusTuningTest {

    private val sdp = listOf(
        "v=0",
        "m=audio 9 UDP/TLS/RTP/SAVPF 111 63",
        "a=rtpmap:111 opus/48000/2",
        "a=rtpmap:63 red/48000/2",
        "a=fmtp:63 111/111",
        "m=video 9 UDP/TLS/RTP/SAVPF 96",
        "a=rtpmap:96 VP8/90000"
    ).joinToString("\r\n") + "\r\n"

    @Test
    fun opusAdvertisesInBandFecAndDtx() {
        val tuned = OpusTuning.apply(sdp)
        assertTrue("FEC must be requested", tuned.contains("useinbandfec=1"))
        assertTrue("DTX must be requested", tuned.contains("usedtx=1"))
        assertTrue(
            "and on the opus payload, not on the redundancy payload",
            tuned.contains("a=fmtp:111 useinbandfec=1;usedtx=1")
        )
    }

    @Test
    fun theRestOfTheDescriptionIsUntouched() {
        val tuned = OpusTuning.apply(sdp)
        assertEquals(
            "the red payload's own fmtp must survive unchanged",
            true,
            tuned.contains("a=fmtp:63 111/111")
        )
        assertTrue(tuned.contains("a=rtpmap:96 VP8/90000"))
        assertTrue("line endings must be preserved", tuned.contains("\r\n"))
        assertFalse("no stray blank line at the end", tuned.endsWith("\r\n\r\n"))
    }

    @Test
    fun anExistingFmtpIsMergedNotDuplicated() {
        val withFmtp = sdp.replace(
            "a=rtpmap:111 opus/48000/2",
            "a=rtpmap:111 opus/48000/2\r\na=fmtp:111 minptime=10;useinbandfec=0"
        )
        val tuned = OpusTuning.apply(withFmtp)
        assertTrue("the old value is replaced", tuned.contains("minptime=10;useinbandfec=1;usedtx=1"))
        assertEquals("exactly one fmtp line for opus", 1, Regex("a=fmtp:111 ").findAll(tuned).count())
    }

    @Test
    fun tuningTwiceChangesNothing() {
        val once = OpusTuning.apply(sdp)
        assertEquals(once, OpusTuning.apply(once))
    }

    @Test
    fun aDescriptionWithoutOpusIsLeftAlone() {
        val noOpus = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\na=rtpmap:96 VP8/90000\r\n"
        assertEquals(noOpus, OpusTuning.apply(noOpus))
    }
}
