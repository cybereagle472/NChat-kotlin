package com.nchat.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Generates thumbnails without decoding full-res.
 * Uses inSampleSize, bounded dimensions, JPEG 70–80%.
 */
object ThumbnailGenerator {

    const val AVATAR_SIZE = 128
    const val GRID_SIZE = 320
    const val PREVIEW_SIZE = 640

    /** Decode sampled thumbnail from file bytes. */
    fun fromBytes(bytes: ByteArray, maxDim: Int = GRID_SIZE): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
        val sample = maxOf(1, minOf(opts.outWidth, opts.outHeight) / maxDim)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        scaleDown(bmp, maxDim)
    }.getOrNull()

    fun fromFile(file: File, maxDim: Int = GRID_SIZE): Bitmap? = runCatching {
        if (!file.isFile) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        if (opts.outWidth <= 0) return null
        val sample = maxOf(1, minOf(opts.outWidth, opts.outHeight) / maxDim)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
        val bmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        scaleDown(bmp, maxDim)
    }.getOrNull()

    /** Video frame thumbnail via MediaMetadataRetriever (no full decode). */
    fun videoThumbnail(context: Context, uri: Uri, maxDim: Int = GRID_SIZE): Bitmap? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val frame = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            scaleDown(frame, maxDim)
        } finally { runCatching { retriever.release() } }
    }.getOrNull()

    fun toJpegBytes(bitmap: Bitmap, quality: Int = 75): ByteArray? = runCatching {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        out.toByteArray()
    }.getOrNull()

    private fun scaleDown(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width; val h = bitmap.height
        if (w <= 0 || h <= 0) return bitmap
        val longest = maxOf(w, h)
        if (longest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / longest
        val nw = (w * scale).toInt().coerceAtLeast(1)
        val nh = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, nw, nh, true)
    }
}
