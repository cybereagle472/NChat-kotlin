package com.nchat.app.data.calls

/**
 * One rung of the video ladder, and the rule that walks up and down it.
 *
 * WhatsApp's picture is not better because it always sends more; it is better because it sends a
 * *small* picture on a bad line instead of a big one that arrives as a slideshow. NChat used to
 * capture 720p at 30 fps and hope — with three coarse bitrate steps that only ever changed after the
 * connection had already been reported as weak.
 *
 * The ladder below is expressed as a fraction of the captured picture rather than a new capture
 * size: scaling happens in the encoder, so a rung costs no camera restart, no frozen frame and no
 * permission dialog. [CallQualityGovernor] walks it using the numbers `CallQualityReader` already
 * produces.
 */
data class VideoProfile(
    val name: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val maxKbps: Int,
    /** What to multiply the captured 1280×720 by on its way to the encoder. */
    val scale: Double
) {
    companion object {
        val HD = VideoProfile("720p", 1280, 720, 30, 1_400, 1.0)
        val SD = VideoProfile("540p", 960, 540, 24, 900, 1.35)
        val LOW = VideoProfile("360p", 640, 360, 24, 450, 2.0)
        val MINI = VideoProfile("180p", 320, 180, 15, 200, 4.0)

        /** Worst first: the governor falls to the first rung the line can actually carry. */
        val ladder = listOf(MINI, LOW, SD, HD)
    }
}

/**
 * Decides which rung a call should be on, given what the line just did.
 *
 * Two rules that matter more than the thresholds themselves:
 *
 * 1. **Drop immediately, climb slowly.** A call breaks up within a second of a bad sample; sending
 *    one big frame too many is what turns "blurry" into "frozen". Climbing, on the other hand, must
 *    wait for several good samples in a row, or the picture will flap between rungs and look worse
 *    than staying low.
 * 2. **Never go below what the audio needs.** The video budget is a ceiling for video only; audio
 *    is a few dozen kilobits and is never sacrificed.
 */
object CallQualityGovernor {

    /** How many consecutive good samples before climbing one rung. At two samples a second: 6 s. */
    const val CLIMB_AFTER_GOOD_SAMPLES = 3

    fun decide(current: VideoProfile, quality: CallQuality, goodStreak: Int): VideoProfile {
        val target = rung(quality)
        return when {
            target.maxKbps < current.maxKbps -> target
            target.maxKbps > current.maxKbps && goodStreak >= CLIMB_AFTER_GOOD_SAMPLES ->
                VideoProfile.ladder.first { it.maxKbps > current.maxKbps }
            else -> current
        }
    }

    /** The best rung this sample supports. */
    fun rung(quality: CallQuality): VideoProfile = when {
        quality.lossPercent >= 8.0 || quality.rttMs >= 400 || (quality.inboundKbps in 1..120) ->
            VideoProfile.MINI
        quality.lossPercent >= 4.0 || quality.rttMs >= 250 -> VideoProfile.LOW
        quality.lossPercent >= 1.5 || quality.rttMs >= 150 -> VideoProfile.SD
        else -> VideoProfile.HD
    }

    /** True when the sample counts towards climbing. */
    fun isGood(quality: CallQuality): Boolean = rung(quality) == VideoProfile.HD
}
