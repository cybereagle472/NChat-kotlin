package com.nchat.app.core.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Turns a picked photo into something worth sending.
 *
 * Two things happen here, and both matter:
 *
 * 1. **Privacy** — a phone photo carries EXIF (GPS coordinates, device model, sometimes a
 *    thumbnail of the original). Re-encoding through a Bitmap drops all of it; only the
 *    pixels survive.
 * 2. **Speed** — a modern camera JPEG is 4–8 MB. Downscaling to [MAX_DIMENSION] and
 *    compressing at 85% lands around 150–300 KB, which is what makes a chat list scroll
 *    smoothly and an upload finish before the user changes screens.
 *
 * A thumbnail is produced alongside so the bubble and the media viewer can paint instantly
 * while the full file streams in.
 */
object MediaPreparer {

    /** Longest side of the uploaded image — adaptive profiles (Standard / Screenshots / High-Res). */
    private const val MAX_DIMENSION = 1600
    private const val MAX_DIMENSION_HD = 2800
    private const val MAX_DIMENSION_STANDARD = 1280
    private const val MAX_DIMENSION_SCREENSHOT = 1600
    private const val MAX_DIMENSION_HIGH_RES = 2800
    private const val QUALITY_STANDARD = 80
    private const val QUALITY_SCREENSHOT = 85
    private const val THUMB_DIMENSION = 320
    private const val QUALITY = 85
    private const val QUALITY_HD = 92
    private const val THUMB_QUALITY = 70
    /** Smart decision: skip compression if already small — preserves original quality + saves CPU. */
    const val SKIP_COMPRESSION_BYTES = 200 * 1024
    /** Profiles for adaptive engine. */
    enum class Profile { STANDARD, SCREENSHOT, HIGH_RES }

    data class Prepared(
        val bytes: ByteArray,
        val thumbnail: ByteArray?,
        val fileName: String,
        val mimeType: String
    )

    /** True when the pick is an image we can re-encode (everything else is sent untouched). Preserves HEIC/WebP/PNG via decode. */
    fun canCompress(mimeType: String): Boolean = mimeType.startsWith("image/") || mimeType == "image/heic" || mimeType == "image/heif"

    /** Smart decision: skip if <200KB or already under cap — never upscale. */
    fun shouldCompress(mimeType: String, bytesSize: Long, alreadyUnderCap: Boolean = false): Boolean {
        if (!canCompress(mimeType)) return false
        if (bytesSize in 1..SKIP_COMPRESSION_BYTES) return false
        if (alreadyUnderCap) return false
        return true
    }
    /** Adaptive profile: screenshots (tall >2:1) vs standard vs high-res (user HD toggle). */
    fun adaptiveProfile(width: Int, height: Int, hdRequested: Boolean): Profile = when {
        hdRequested -> Profile.HIGH_RES
        max(width, height) > 3000 -> Profile.HIGH_RES
        (max(width, height).toFloat() / kotlin.math.min(width, height).coerceAtLeast(1) > 2.0f) -> Profile.SCREENSHOT
        else -> Profile.STANDARD
    }
    fun profileDimensions(profile: Profile): Pair<Int, Int> = when (profile) {
        Profile.STANDARD -> MAX_DIMENSION_STANDARD to QUALITY_STANDARD
        Profile.SCREENSHOT -> MAX_DIMENSION_SCREENSHOT to QUALITY_SCREENSHOT
        Profile.HIGH_RES -> MAX_DIMENSION_HIGH_RES to QUALITY_HD
    }

    /**
     * The first frame of a picked video, as a small JPEG — the clip's poster.
     *
     * `thumbnail_url` is what a bubble paints before (and instead of) streaming the file, so a
     * video sent without one showed as a black rectangle until it was played. Android can read
     * the frame without decoding the whole clip, so this is cheap enough to run on send.
     * Returns null when the file cannot be read; the bubble then falls back to its dark tile.
     */
    fun videoPoster(context: Context, uri: Uri): ByteArray? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@runCatching null
            encode(scaleDown(frame, THUMB_DIMENSION), THUMB_QUALITY)
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    /**
     * A thumbnail small enough to travel *inside* a sealed message.
     *
     * A readable message points at a thumbnail file on the server. A sealed one cannot — the
     * server would hold a readable picture of an encrypted photo — so the preview goes into
     * the message itself, and has to be small: [INLINE_DIMENSION] on its longest side and at
     * most [INLINE_BYTES]. Returns null when [jpeg] is not a picture or will not fit; the
     * bubble then shows its plain tile until the file itself is there.
     */
    fun inlinePreview(jpeg: ByteArray?): ByteArray? {
        if (jpeg == null || jpeg.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, INLINE_DIMENSION)
            }
            val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options) ?: return null
            val small = scaleDown(decoded, INLINE_DIMENSION)
            for (quality in intArrayOf(INLINE_QUALITY, INLINE_QUALITY - 20, INLINE_QUALITY - 35)) {
                val encoded = encode(small, quality) ?: return null
                if (encoded.size <= INLINE_BYTES) return encoded
            }
            null
        }.getOrNull()
    }

    private const val INLINE_DIMENSION = 256
    private const val INLINE_QUALITY = 60
    private const val INLINE_BYTES = 20 * 1024

    /**
     * Decodes [uri], applies its EXIF rotation, downscales it and returns JPEG bytes plus a
     * thumbnail. Returns null when the image cannot be decoded (the caller then falls back to
     * uploading the original file).
     */
    fun prepare(context: Context, uri: Uri, fileName: String, hd: Boolean = false): Prepared? {
        val resolver = context.contentResolver

        // Pass 1: bounds only, so a 50 MP photo is never fully decoded.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        }.getOrNull() ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        // The profile fits the target to the picture's own shape — a square or a
        // wide frame needs less side than a tall one at the same quality budget
        // (owner decision 2B: adaptive, with no new settings or flags).
        val (maxDim, quality) = profileDimensions(adaptiveProfile(bounds.outWidth, bounds.outHeight, hd))

        // Pass 2: decode at the smallest power-of-two sample that is still >= the target.
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxDim)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull() ?: return null

        val rotated = rotate(decoded, exifRotation(context, uri))
        val main = scaleDown(rotated, maxDim)
        val thumb = scaleDown(main, THUMB_DIMENSION)

        val jpeg = encode(main, quality) ?: return null
        val thumbnail = encode(thumb, THUMB_QUALITY)

        val stem = fileName.substringBeforeLast('.', fileName).ifBlank { "photo" }
        return Prepared(
            bytes = jpeg,
            thumbnail = thumbnail,
            fileName = "$stem.jpg",
            mimeType = "image/jpeg"
        )
    }

    private fun sampleSize(width: Int, height: Int, target: Int): Int {
        var sample = 1
        while (max(width, height) / (sample * 2) >= target) {
            sample *= 2
        }
        return sample
    }

    private fun exifRotation(context: Context, uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            when (ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDown(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest
        val width = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val height = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    /**
     * Generates a bounded JPEG thumbnail from already-encoded image bytes
     * (e.g. photos under [SKIP_COMPRESSION_BYTES] where full re-encode is
     * skipped). Uses bounds-first sampling to stay gentle on low-RAM phones.
     */
    fun thumbnailFromBytes(bytes: ByteArray): ByteArray? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, THUMB_DIMENSION)
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                ?: return@runCatching null
            encode(scaleDown(decoded, THUMB_DIMENSION), THUMB_QUALITY)
        }.getOrNull()
    }

    /** Re-encode already-decoded bytes (e.g. collage/layout edit) without re-reading a Uri. */
    fun prepareFromBytes(context: Context, bytes: ByteArray, fileName: String, hd: Boolean = false): Prepared? {
        val maxDim = if (hd) MAX_DIMENSION_HD else MAX_DIMENSION
        val quality = if (hd) QUALITY_HD else QUALITY
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val main = scaleDown(decoded, maxDim)
        val thumb = scaleDown(main, THUMB_DIMENSION)
        val jpeg = encode(main, quality) ?: return null
        val thumbnail = encode(thumb, THUMB_QUALITY)
        val stem = fileName.substringBeforeLast('.', fileName).ifBlank { "photo" }
        return Prepared(bytes = jpeg, thumbnail = thumbnail, fileName = "$stem.jpg", mimeType = "image/jpeg")
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray? = runCatching {
        ByteArrayOutputStream().use { sink ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, sink)
            sink.toByteArray()
        }
    }.getOrNull()
}
