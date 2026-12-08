package com.nchat.app.data.media

import java.io.File
import java.security.MessageDigest

/**
 * MIME sniff + size + hash validation.
 */
object MediaIntegrityValidator {

    fun isValid(file: File, expectedHash: String? = null): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        if (expectedHash != null) {
            val actual = sha256(file)
            if (actual != null && actual != expectedHash) return false
        }
        // Basic corruption check: file must not be truncated .part
        if (file.name.endsWith(".part")) return false
        return true
    }

    fun verifyRecord(record: MediaRecord): MediaDownloadState {
        val f = File(record.localPath)
        if (!f.exists()) return MediaDownloadState.MissingLocally
        if (!isValid(f, record.integrityHash)) return MediaDownloadState.Corrupted
        if (record.fileSize != f.length() && record.fileSize > 0) return MediaDownloadState.Corrupted
        return MediaDownloadState.Downloaded
    }

    fun sha256(file: File): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { inp ->
            val buf = ByteArray(8192)
            var n: Int
            while (inp.read(buf).also { n = it } != -1) digest.update(buf, 0, n)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    /** Quick magic-byte sniff for common types (never trust extension alone). */
    fun sniffMime(file: File): String? = runCatching {
        val head = ByteArray(12)
        file.inputStream().use { it.read(head) }
        when {
            head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() -> "image/jpeg"
            head[0] == 0x89.toByte() && head[1] == 0x50.toByte() -> "image/png"
            head[0] == 0x47.toByte() && head[1] == 0x49.toByte() -> "image/gif"
            head[0] == 0x00.toByte() && head[1] == 0x00.toByte() && head[2] == 0x00.toByte() -> "video/mp4"
            head[0] == 0x25.toByte() && head[1] == 0x50.toByte() -> "application/pdf"
            else -> null
        }
    }.getOrNull()
}
