package com.nchat.app.core.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

/** A trimmed (and optionally muted) Status clip, read and ready for `uploadMedia(..., "status")`. */
data class EditedStatusVideo(
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
    val durationMs: Long
)

/** Duration and small real frames for the preview filmstrip — never a static placeholder. */
data class StatusVideoPreviewInfo(
    val durationMs: Long,
    val frames: List<ImageBitmap>
)

/**
 * Applies the Status video trim window (<= 18 s) and mute choice with AndroidX Media3, using the
 * same main-looper `Transformer` pattern as [VideoCompressor].
 *
 * Unlike chat compression there is NO "send the original anyway" fallback: sending an untrimmed
 * or unmuted file when the user asked for a cut or silence would post something they did not
 * approve. If this device cannot export the clip, an [IllegalStateException] explains that and
 * the editor stays open with its caption, window and mute choice intact.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
object StatusVideoEditor {

    const val MAX_OUTPUT_BYTES: Int = 48 * 1024 * 1024
    private const val EXPORT_TIMEOUT_MS = 3 * 60 * 1_000L
    private const val VIDEO_BITRATE = 2_000_000

    suspend fun inspect(context: Context, uri: Uri): StatusVideoPreviewInfo = withContext(Dispatchers.IO) {
        val duration = VideoCompressor.describe(context, uri).durationMs.coerceAtLeast(0L)
        val frames = mutableListOf<ImageBitmap>()
        val retriever = MediaMetadataRetriever()
        try {
            runCatching { retriever.setDataSource(context, uri) }.getOrElse {
                return@withContext StatusVideoPreviewInfo(duration, emptyList())
            }
            val spanUs = if (duration > 0L) duration * 1_000L else 6_000_000L
            for (i in 0 until 6) {
                val atUs = (spanUs * i / 6L).coerceAtLeast(0L)
                val frame = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
                            ?: retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } else {
                        retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                }.getOrNull() ?: continue
                val thumb = frame.centerCropThumb()
                frames += thumb.asImageBitmap()
                // createBitmap/createScaledBitmap may return `this`; recycle only when the
                // ImageBitmap above owns a distinct bitmap.
                if (thumb !== frame) runCatching { frame.recycle() }
            }
        } finally {
            runCatching { retriever.release() }
        }
        StatusVideoPreviewInfo(duration, frames)
    }

    private fun Bitmap.centerCropThumb(maxSide: Int = 160): Bitmap {
        val side = minOf(width, height)
        if (side <= 0) return this
        return runCatching {
            val left = ((width - side) / 2).coerceAtLeast(0)
            val top = ((height - side) / 2).coerceAtLeast(0)
            val cropped = if (width != side || height != side) {
                Bitmap.createBitmap(this, left, top, side, side)
            } else {
                this
            }
            val target = minOf(maxSide, side).coerceAtLeast(1)
            val scaled = if (side > target) Bitmap.createScaledBitmap(cropped, target, target, true) else cropped
            if (cropped !== this && cropped !== scaled) runCatching { cropped.recycle() }
            scaled
        }.getOrDefault(this)
    }

    suspend fun export(
        context: Context,
        source: Uri,
        startMs: Long,
        endMs: Long,
        muted: Boolean,
        maxDurationMs: Long = 18_000L
    ): EditedStatusVideo = withContext(Dispatchers.IO) {
        val windowMs = endMs - startMs
        require(startMs >= 0L && windowMs in 1L..maxDurationMs) {
            "Choose a video clip between 1 and ${maxDurationMs / 1_000} seconds."
        }
        val app = context.applicationContext
        val info = VideoCompressor.describe(app, source)
        val targetHeight = scaleHeightForShortSide(info.width, info.height, info.rotation, shortSide = 720)

        val directory = File(app.cacheDir, "status-edits").apply { mkdirs() }
        val output = File(directory, "status_${System.nanoTime()}.mp4")
        try {
            var ok = transform(app, source, startMs, endMs, muted, targetHeight, output)
            if (!ok) {
                // Some hardware encoders refuse a scaled size; retry at the source size while
                // still honouring the exact trim window and mute choice.
                runCatching { output.delete() }
                ok = transform(app, source, startMs, endMs, muted, targetHeight = 0, output = output)
            }
            if (!ok || output.length() <= 0L) {
                throw IllegalStateException(
                    if (muted) "Couldn't mute this video on this device. Try unmuting or another clip."
                    else "Couldn't trim this video on this device. Try another clip."
                )
            }
            if (output.length() > MAX_OUTPUT_BYTES) {
                throw IllegalStateException("Trimmed video is still over 48 MB. Pick a shorter or smaller clip.")
            }
            val measured = VideoCompressor.describe(app, Uri.fromFile(output)).durationMs
            // Container rounding can add a frame past endMs; never report more than the window.
            val durationMs = minOf(if (measured > 0L) measured else windowMs, windowMs)
                .coerceIn(1L, maxDurationMs)
            EditedStatusVideo(
                bytes = output.readBytes(),
                mimeType = "video/mp4",
                fileName = "status.mp4",
                durationMs = durationMs
            )
        } finally {
            runCatching { output.delete() }
        }
    }

    private fun scaleHeightForShortSide(width: Int, height: Int, rotation: Int, shortSide: Int): Int {
        if (width <= 0 || height <= 0) return 0
        val turned = rotation % 180 != 0
        val shownWidth = if (turned) height else width
        val shownHeight = if (turned) width else height
        val side = minOf(shownWidth, shownHeight)
        if (side <= shortSide || shownHeight <= 0) return 0
        return maxOf(2, (Math.round(shownHeight.toLong() * shortSide / side.toDouble()) / 2L * 2L).toInt())
    }

    private suspend fun transform(
        app: Context,
        source: Uri,
        startMs: Long,
        endMs: Long,
        muted: Boolean,
        targetHeight: Int,
        output: File
    ): Boolean {
        val main = Handler(Looper.getMainLooper())
        val finished = withTimeoutOrNull(EXPORT_TIMEOUT_MS) {
            suspendCancellableCoroutine<Boolean> { continuation ->
                var running: Transformer? = null
                main.post {
                    try {
                        val transformer = Transformer.Builder(app)
                            .setVideoMimeType(MimeTypes.VIDEO_H264)
                            .setAudioMimeType(MimeTypes.AUDIO_AAC)
                            .setEncoderFactory(
                                DefaultEncoderFactory.Builder(app)
                                    .setRequestedVideoEncoderSettings(
                                        VideoEncoderSettings.Builder().setBitrate(VIDEO_BITRATE).build()
                                    )
                                    .build()
                            )
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                    if (continuation.isActive) continuation.resume(true)
                                }

                                override fun onError(
                                    composition: Composition,
                                    exportResult: ExportResult,
                                    exportException: ExportException
                                ) {
                                    if (continuation.isActive) continuation.resume(false)
                                }
                            })
                            .build()
                        val mediaItem = MediaItem.Builder()
                            .setUri(source)
                            .setClippingConfiguration(
                                MediaItem.ClippingConfiguration.Builder()
                                    .setStartPositionMs(startMs)
                                    .setEndPositionMs(endMs)
                                    .build()
                            )
                            .build()
                        val builder = EditedMediaItem.Builder(mediaItem).setRemoveAudio(muted)
                        if (targetHeight >= 2) {
                            builder.setEffects(
                                Effects(
                                    emptyList(),
                                    listOf<androidx.media3.common.Effect>(Presentation.createForHeight(targetHeight))
                                )
                            )
                        }
                        running = transformer
                        transformer.start(builder.build(), output.absolutePath)
                    } catch (_: Throwable) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }
                continuation.invokeOnCancellation { main.post { runCatching { running?.cancel() } } }
            }
        }
        return finished == true && output.length() > 0L
    }
}
