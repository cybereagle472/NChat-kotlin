package com.nchat.app.core.util

import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * Pure-JVM atomic writer for cached status media and its `.meta` completion marker.
 *
 * Guarantees that:
 * - temporary files live alongside [target] and are always deleted on exit;
 * - any stale `.meta` marker is removed *before* [target] is replaced, so a
 *   failed replacement or marker write can never leave an old length describing
 *   new bytes (especially a larger file whose prefix would look complete);
 * - all I/O failures propagate as [IOException] rather than being swallowed.
 *
 * Callers synchronize concurrent access (e.g. `StatusMediaStore.fileLock`).
 */
internal object StatusMediaSeed {

    const val META_SUFFIX = ".meta"
    private const val STREAM_BUFFER_BYTES = 64 * 1024

    fun defaultReplace(from: File, to: File): Boolean {
        if (from.renameTo(to)) return true
        if (to.exists() && !to.delete()) return false
        return from.renameTo(to)
    }

    fun writeAtomically(
        target: File,
        bytes: ByteArray,
        replace: (File, File) -> Boolean = ::defaultReplace
    ) {
        val parent = requireParentDir(target)
        val temp = File.createTempFile("status-tmp-", ".tmp", parent)
        try {
            temp.writeBytes(bytes)
            if (!replace(temp, target)) {
                throw IOException("Could not move cached status file into place")
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    fun writeMarker(
        target: File,
        totalBytes: Long,
        replace: (File, File) -> Boolean = ::defaultReplace
    ) {
        require(totalBytes > 0L) { "Status completion length must be positive" }
        val marker = File(target.path + META_SUFFIX)
        writeAtomically(marker, totalBytes.toString().toByteArray(Charsets.UTF_8), replace)
    }

    fun writeSeed(
        target: File,
        bytes: ByteArray,
        replace: (File, File) -> Boolean = ::defaultReplace
    ) {
        if (bytes.isEmpty()) throw IOException("Cannot seed empty status media")
        val parent = requireParentDir(target)
        val mediaTemp = File.createTempFile("status-seed-", ".tmp", parent)
        val marker = File(target.path + META_SUFFIX)
        val markerTemp = File.createTempFile("status-meta-", ".tmp", parent)
        try {
            mediaTemp.writeBytes(bytes)
            markerTemp.writeText(bytes.size.toString(), Charsets.UTF_8)
            publishWithMarker(mediaTemp, target, markerTemp, marker, replace)
        } finally {
            if (mediaTemp.exists()) mediaTemp.delete()
            if (markerTemp.exists()) markerTemp.delete()
        }
    }

    fun writeSeedStream(
        target: File,
        input: InputStream,
        expectedLength: Long,
        replace: (File, File) -> Boolean = ::defaultReplace
    ) {
        if (expectedLength <= 0L) throw IOException("Cannot seed empty status media stream")
        val parent = requireParentDir(target)
        val mediaTemp = File.createTempFile("status-seed-", ".tmp", parent)
        val marker = File(target.path + META_SUFFIX)
        val markerTemp = File.createTempFile("status-meta-", ".tmp", parent)
        try {
            var copied = 0L
            mediaTemp.outputStream().use { out ->
                val buffer = ByteArray(STREAM_BUFFER_BYTES)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read > 0) {
                        out.write(buffer, 0, read)
                        copied += read
                    }
                }
            }
            if (copied <= 0L || copied != expectedLength) {
                throw IOException("Status media seed length mismatch (expected=$expectedLength actual=$copied)")
            }
            markerTemp.writeText(copied.toString(), Charsets.UTF_8)
            publishWithMarker(mediaTemp, target, markerTemp, marker, replace)
        } finally {
            if (mediaTemp.exists()) mediaTemp.delete()
            if (markerTemp.exists()) markerTemp.delete()
        }
    }

    private fun publishWithMarker(
        mediaTemp: File,
        target: File,
        markerTemp: File,
        marker: File,
        replace: (File, File) -> Boolean
    ) {
        // Clear any previous length before replacing the media file so a failed
        // rename or marker publish can never expose stale completion metadata.
        if (marker.exists() && !marker.delete()) {
            throw IOException("Cannot remove stale status completion marker")
        }
        if (!replace(mediaTemp, target)) {
            throw IOException("Cannot publish status media")
        }
        if (!replace(markerTemp, marker)) {
            throw IOException("Cannot publish status completion marker")
        }
    }

    private fun requireParentDir(target: File): File {
        val parent = target.parentFile ?: throw IOException("Missing status cache directory")
        if (!parent.isDirectory && !parent.mkdirs()) {
            throw IOException("Cannot create status cache directory")
        }
        return parent
    }
}
