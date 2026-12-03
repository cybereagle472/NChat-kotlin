package com.nchat.app.data.calls

/**
 * Tuning the voice codec by text, without touching a single native call.
 *
 * Opus carries two settings that decide how a call behaves on a real mobile network, and libwebrtc
 * only sends them when the session description asks for them:
 *
 * - **in-band FEC** — each packet carries a low-bitrate copy of the previous one, so a single lost
 *   packet is repaired instead of being heard as a click or a gap;
 * - **DTX** — during silence, almost nothing is sent, which saves battery and data and, on a busy
 *   uplink, leaves room for the packets that matter.
 *
 * Both are advertised in the `fmtp` line of the Opus payload. Rewriting that line is plain text:
 * no factory, no codec, no device-specific behaviour — which is exactly why it is safe to do here,
 * on the phone that spent four releases being closed by native initialisation. The rewrite is
 * idempotent and leaves every other line of the SDP exactly as libwebrtc wrote it.
 */
object OpusTuning {

    private const val FEC = "useinbandfec=1"
    private const val DTX = "usedtx=1"

    fun apply(sdp: String): String {
        val lines = sdp.split("\r\n", "\n")
        val separator = if (sdp.contains("\r\n")) "\r\n" else "\n"

        // Which payload types are Opus, and where their rtpmap line sits.
        val opusPayloads = lines.mapNotNull { line ->
            val match = Regex("^a=rtpmap:(\\d+) opus/48000", RegexOption.IGNORE_CASE).find(line)
            match?.groupValues?.get(1)
        }.toSet()
        if (opusPayloads.isEmpty()) return sdp

        val out = mutableListOf<String>()
        val handled = mutableSetOf<String>()
        lines.forEach { line ->
            val fmtp = Regex("^a=fmtp:(\\d+) (.*)$", RegexOption.IGNORE_CASE).find(line)
            val payload = fmtp?.groupValues?.get(1)
            if (payload != null && payload in opusPayloads) {
                handled += payload
                out += "a=fmtp:$payload " + merge(fmtp.groupValues[2])
            } else {
                out += line
                // No fmtp line for this payload at all: one is added right after its rtpmap.
                val rtpmap = Regex("^a=rtpmap:(\\d+) opus/48000", RegexOption.IGNORE_CASE).find(line)
                val missing = rtpmap?.groupValues?.get(1)
                if (missing != null && missing !in handled && lines.none { it.startsWith("a=fmtp:$missing ") }) {
                    out += "a=fmtp:$missing $FEC;$DTX"
                    handled += missing
                }
            }
        }
        val joined = out.joinToString(separator)
        // `split` drops a trailing empty element, so the final line ending is restored by hand:
        // a description that lost its last CRLF is still valid, but there is no reason to change
        // anything about the SDP beyond the two parameters this class exists for.
        return if (sdp.endsWith(separator)) joined + separator else joined
    }

    /** Adds the two settings to an existing fmtp list, without duplicating or reordering it. */
    private fun merge(params: String): String {
        val parts = params.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        val kept = parts.filterNot {
            val key = it.substringBefore('=')
            key.equals("useinbandfec", true) || key.equals("usedtx", true)
        }
        return (kept + FEC + DTX).joinToString(";")
    }
}
