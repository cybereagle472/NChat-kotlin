package com.nchat.app.core.util

import java.io.File

/**
 * Keeps a cache folder inside a byte budget (owner decision: a 200 MB ceiling
 * on the opened-status cache — Phase B of the WhatsApp-parity work).
 *
 * Eviction is least-recently-used by [File.lastModified]: every read of a
 * cached status touches the file, so the pictures still being looked at stay
 * and the stale ones go first. Pure JVM on purpose — the behaviour is unit
 * tested without a device.
 */
object CacheBudget {

    /**
     * Deletes the oldest files of [files] until their total length fits
     * [limitBytes]. Returns how many files were deleted. Never deletes a file
     * when the folder already fits; never throws away the newest file to make
     * room for itself.
     */
    fun trim(files: List<File>, limitBytes: Long): Int {
        var total = 0L
        for (file in files) total += file.length()
        if (total <= limitBytes) return 0
        var deleted = 0
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= limitBytes) break
            val length = file.length()
            if (file.delete()) {
                total -= length
                deleted++
            }
        }
        return deleted
    }
}
