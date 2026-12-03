package com.nchat.app.data.calls

/**
 * What a call is doing, in numbers.
 *
 * Until 1.0.89 the app could tell you a call had connected and how long it lasted, and nothing
 * else: no bitrate, no packet loss, no round-trip time, no idea whether the media went direct or
 * through the relay. Every quality decision was therefore a guess. This file turns one WebRTC
 * statistics snapshot into the handful of numbers that describe a call — and it is written so the
 * arithmetic can be tested without an Android device anywhere in sight.
 */
data class CallQuality(
    val outboundKbps: Int,
    val inboundKbps: Int,
    val lossPercent: Double,
    val rttMs: Int,
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: String,
    /** True when the media had to go through TURN — the usual reason a call feels worse. */
    val relay: Boolean,
    val audioOnly: Boolean
) {
    /**
     * 3 = good, 2 = fair, 1 = poor.
     *
     * Both halves matter: a call can be lossless and still feel broken because the round trip is a
     * quarter of a second, and it can be quick and still stutter through lost packets.
     */
    val bars: Int
        get() = when {
            lossPercent >= 8.0 || rttMs >= 400 -> 1
            lossPercent >= 2.0 || rttMs >= 180 -> 2
            else -> 3
        }

    /** One short line for the call screen: "Wi-Fi direct · 640 kbps" style, never a paragraph. */
    val summary: String
        get() {
            val rate = if (audioOnly) outboundKbps else inboundKbps
            val size = if (audioOnly) "" else " · ${width}×${height}"
            return "${if (relay) "relay" else "direct"} · ${rate} kbps$size"
        }
}

/** One row of a statistics snapshot, with no Android type in it. */
data class StatRow(val id: String, val type: String, val values: Map<String, Any?>)

/**
 * Reads snapshots. Deliberately stateless: [parse] turns a snapshot into cumulative counters, and
 * [quality] turns two of those into the numbers a human understands. Bitrate needs two samples;
 * everything else needs one.
 */
object CallQualityReader {

    data class Snapshot(
        val bytesSent: Long = 0,
        val bytesReceived: Long = 0,
        val packetsLost: Long = 0,
        val packetsReceived: Long = 0,
        val rttSeconds: Double = 0.0,
        val width: Int = 0,
        val height: Int = 0,
        val fps: Int = 0,
        val codec: String = "",
        val relay: Boolean = false,
        val at: Long = 0L
    )

    fun parse(rows: List<StatRow>, now: Long = System.currentTimeMillis()): Snapshot {
        var bytesSent = 0L
        var bytesReceived = 0L
        var packetsLost = 0L
        var packetsReceived = 0L
        var rtt = 0.0
        var width = 0
        var height = 0
        var fps = 0
        var codecId: String? = null
        var relay = false

        val byId = rows.associateBy { it.id }

        rows.forEach { row ->
            when (row.type) {
                "outbound-rtp" -> bytesSent += long(row.values["bytesSent"])
                "inbound-rtp" -> {
                    bytesReceived += long(row.values["bytesReceived"])
                    packetsLost += long(row.values["packetsLost"])
                    packetsReceived += long(row.values["packetsReceived"])
                    val w = int(row.values["frameWidth"])
                    val h = int(row.values["frameHeight"])
                    if (w > width) {
                        width = w
                        height = h
                        fps = int(row.values["framesPerSecond"])
                        codecId = row.values["codec"] as? String ?: codecId
                    }
                }
                "candidate-pair" -> {
                    val selected = row.values["selected"] == true || row.values["nominated"] == true
                    if (selected) {
                        rtt = double(row.values["currentRoundTripTime"])
                        val local = row.values["localCandidateId"] as? String
                        val candidate = local?.let { byId[it] }
                        relay = candidate?.values?.get("candidateType") == "relay"
                    }
                }
            }
        }

        val codec = codecId
            ?.let { byId[it] }
            ?.values
            ?.get("mimeType")
            ?.toString()
            ?.substringAfter('/')
            ?.uppercase()
            ?: ""

        return Snapshot(
            bytesSent = bytesSent,
            bytesReceived = bytesReceived,
            packetsLost = packetsLost,
            packetsReceived = packetsReceived,
            rttSeconds = rtt,
            width = width,
            height = height,
            fps = fps,
            codec = codec,
            relay = relay,
            at = now
        )
    }

    /** The human numbers, from the previous sample to this one. */
    fun quality(
        previous: Snapshot?,
        current: Snapshot,
        elapsedMs: Long,
        audioOnly: Boolean
    ): CallQuality {
        val gap = if (elapsedMs > 0) elapsedMs else 1
        val outKbps = if (previous == null) 0 else rate(previous.bytesSent, current.bytesSent, gap)
        val inKbps = if (previous == null) 0 else rate(previous.bytesReceived, current.bytesReceived, gap)
        // Loss is measured over the whole call, not the sample: a burst that ends is still real.
        val total = current.packetsLost + current.packetsReceived
        val loss = if (total <= 0) 0.0 else (current.packetsLost * 100.0) / total
        return CallQuality(
            outboundKbps = outKbps,
            inboundKbps = inKbps,
            lossPercent = (loss * 10).toInt() / 10.0,
            rttMs = (current.rttSeconds * 1000).toInt(),
            width = current.width,
            height = current.height,
            fps = current.fps,
            codec = current.codec,
            relay = current.relay,
            audioOnly = audioOnly
        )
    }

    private fun rate(before: Long, now: Long, elapsedMs: Long): Int {
        val delta = now - before
        if (delta <= 0) return 0
        return ((delta * 8) / elapsedMs).toInt()
    }

    private fun long(value: Any?): Long = when (value) {
        is Long -> value
        is Int -> value.toLong()
        is Double -> value.toLong()
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: 0L
        else -> 0L
    }

    private fun int(value: Any?): Int = when (value) {
        is Int -> value
        is Long -> value.toInt()
        is Double -> value.toInt()
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: 0
        else -> 0
    }

    private fun double(value: Any?): Double = when (value) {
        is Double -> value
        is Float -> value.toDouble()
        is Number -> value.toDouble()
        is String -> value.toDoubleOrNull() ?: 0.0
        else -> 0.0
    }
}
