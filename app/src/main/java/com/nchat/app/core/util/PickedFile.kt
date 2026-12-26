package com.nchat.app.core.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * A file the user picked, already read into memory and ready for `POST /media/upload`.
 *
 * Chat attachments are photos, clips and documents — bounded by [MAX_BYTES] so a huge video
 * cannot exhaust the heap. Anything larger is refused by the caller with a toast rather than
 * half-uploaded.
 */
data class PickedFile(
    val name: String,
    val mimeType: String,
    val bytes: ByteArray,
    /** Small preview uploaded separately and sent as `thumbnail_url`. */
    val thumbnail: ByteArray? = null
) {
    val size: Long get() = bytes.size.toLong()

    companion object {
        /** 24 MB — comfortably above a phone photo or a short clip, well under a heap crash. */
        const val MAX_BYTES = 24 * 1024 * 1024
    }
}

/**
 * Copies [input] to [output], failing cleanly (returning `-1L`) the moment more
 * than [maxBytes] bytes are seen so oversized inputs never consume unbounded
 * heap or disk.
 */
fun copyStreamCapped(input: InputStream, output: OutputStream, maxBytes: Long): Long {
    if (maxBytes < 0L) return -1L
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) return total
        if (read == 0) continue
        total += read
        if (total > maxBytes) return -1L
        output.write(buffer, 0, read)
    }
}

/** Reads [input] into memory up to [maxBytes], returning null if larger. */
fun readBytesCapped(input: InputStream, maxBytes: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    return if (copyStreamCapped(input, out, maxBytes.toLong()) >= 0L) out.toByteArray() else null
}

/** Reads the picked [uri] into a [PickedFile], or null when it is too big or unreadable. */
fun readPickedFile(context: Context, uri: Uri, maxBytes: Int = PickedFile.MAX_BYTES): PickedFile? = runCatching {
    val resolver = context.contentResolver
    val mime = resolver.getType(uri) ?: "application/octet-stream"

    var name: String? = null
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) name = cursor.getString(0)
            }
    }

    val bytes = resolver.openInputStream(uri)?.use { stream -> readBytesCapped(stream, maxBytes) }
        ?: return null

    PickedFile(
        name = name?.takeIf { it.isNotBlank() } ?: "attachment",
        mimeType = mime,
        bytes = bytes
    )
}.getOrNull()
