package com.nchat.app.calls

import com.nchat.app.data.calls.CallQualityReader
import com.nchat.app.data.calls.StatRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The arithmetic behind the call-quality numbers, tested without an Android device.
 *
 * The point of keeping [CallQualityReader] free of Android types is exactly this file: bitrate,
 * loss, round trip, relay detection and the bars are the things that decide what the app reports
 * and what the owner sees, so they must be checkable in a plain JVM job rather than only on a phone.
 */
class CallQualityReaderTest {

    private fun snapshot(
        outBytes: Long = 1_000,
        inBytes: Long = 1_000,
        lost: Long = 0,
        received: Long = 100,
        rtt: Double = 0.05,
        relay: Boolean = false,
        width: Int = 640,
        height: Int = 480,
        fps: Int = 30,
        codec: String = "video/VP8",
        at: Long = 0L
    ): CallQualityReader.Snapshot = CallQualityReader.Snapshot(
        bytesSent = outBytes,
        bytesReceived = inBytes,
        packetsLost = lost,
        packetsReceived = received,
        rttSeconds = rtt,
        width = width,
        height = height,
        fps = fps,
        codec = codec.substringAfter('/').uppercase(),
        relay = relay,
        at = at
    )

    @Test
    fun readsASnapshotTheWayWebRtcWritesIt() {
        val rows = listOf(
            StatRow("OUT", "outbound-rtp", mapOf("bytesSent" to 50_000L)),
            StatRow(
                "IN",
                "inbound-rtp",
                mapOf(
                    "bytesReceived" to 200_000L,
                    "packetsLost" to 5L,
                    "packetsReceived" to 95L,
                    "frameWidth" to 640,
                    "frameHeight" to 480,
                    "framesPerSecond" to 24,
                    "codec" to "COT"
                )
            ),
            StatRow("COT", "codec", mapOf("mimeType" to "video/VP8")),
            StatRow(
                "PAIR",
                "candidate-pair",
                mapOf("selected" to true, "currentRoundTripTime" to 0.05, "localCandidateId" to "LOCAL")
            ),
            StatRow("LOCAL", "local-candidate", mapOf("candidateType" to "relay"))
        )

        val parsed = CallQualityReader.parse(rows, now = 1_000L)

        assertEquals(50_000L, parsed.bytesSent)
        assertEquals(200_000L, parsed.bytesReceived)
        assertEquals(5L, parsed.packetsLost)
        assertEquals(95L, parsed.packetsReceived)
        assertEquals(640, parsed.width)
        assertEquals(480, parsed.height)
        assertEquals(24, parsed.fps)
        assertEquals("VP8", parsed.codec)
        assertTrue("a relayed call must be recognisable", parsed.relay)
    }

    @Test
    fun turnsTwoSnapshotsIntoABitrateAndACondition() {
        val previous = snapshot(outBytes = 1_000, inBytes = 1_000, at = 0L)
        val current = snapshot(outBytes = 50_000, inBytes = 200_000, lost = 5, received = 95, at = 2_000L)

        val quality = CallQualityReader.quality(previous, current, elapsedMs = 2_000L, audioOnly = false)

        // (49 000 bytes × 8) / 2 000 ms = 196 kbps out, 796 kbps in
        assertEquals(196, quality.outboundKbps)
        assertEquals(796, quality.inboundKbps)
        assertEquals(5.0, quality.lossPercent, 0.05)
        assertEquals(50, quality.rttMs)
        assertEquals(640, quality.width)
        assertEquals("VP8", quality.codec)
        // 5% loss is "fair", not "good": two bars, not three.
        assertEquals(2, quality.bars)
        assertEquals("direct · 796 kbps · 640×480", quality.summary)
    }

    @Test
    fun theFirstSampleHasNoBitrate() {
        val first = CallQualityReader.quality(previous = null, current = snapshot(), elapsedMs = 0L, audioOnly = false)
        assertEquals(0, first.outboundKbps)
        assertEquals(0, first.inboundKbps)
        // Nothing measured yet is not a bad call.
        assertEquals(3, first.bars)
    }

    @Test
    fun aRelayedCallIsShownAsRelayed() {
        val quality = CallQualityReader.quality(
            previous = snapshot(at = 0L),
            current = snapshot(outBytes = 9_000, inBytes = 9_000, relay = true, at = 2_000L),
            elapsedMs = 2_000L,
            audioOnly = false
        )
        assertTrue(quality.relay)
        assertTrue(quality.summary.startsWith("relay"))
    }

    @Test
    fun anAudioCallDoesNotPretendToHaveAPicture() {
        val quality = CallQualityReader.quality(
            previous = snapshot(width = 0, height = 0, fps = 0, codec = "audio/opus", at = 0L),
            current = snapshot(outBytes = 6_000, inBytes = 6_000, width = 0, height = 0, fps = 0, codec = "audio/opus", at = 2_000L),
            elapsedMs = 2_000L,
            audioOnly = true
        )
        assertTrue(quality.audioOnly)
        assertEquals("OPUS", quality.codec)
        assertFalse("an audio call has no resolution to show", quality.summary.contains("×"))
    }

    @Test
    fun lossAndDelayBothDecideTheBars() {
        val badLoss = CallQualityReader.quality(snapshot(at = 0L), snapshot(lost = 20, received = 80, at = 2_000L), 2_000L, false)
        assertEquals(1, badLoss.bars)

        val slowLine = CallQualityReader.quality(snapshot(at = 0L), snapshot(rtt = 0.9, at = 2_000L), 2_000L, false)
        assertEquals(1, slowLine.bars)

        val fine = CallQualityReader.quality(snapshot(at = 0L), snapshot(rtt = 0.02, at = 2_000L), 2_000L, false)
        assertEquals(3, fine.bars)
    }

    @Test
    fun nonsenseInASnapshotDoesNotThrow() {
        val parsed = CallQualityReader.parse(
            listOf(
                StatRow("A", "inbound-rtp", mapOf("bytesReceived" to "not a number", "packetsLost" to null)),
                StatRow("B", "candidate-pair", mapOf("selected" to false))
            )
        )
        assertEquals(0L, parsed.bytesReceived)
        assertEquals(0L, parsed.packetsLost)
        assertFalse(parsed.relay)
    }
}
