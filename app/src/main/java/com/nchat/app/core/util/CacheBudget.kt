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
     *
     * When [sidecarSuffix] is set (for example `".meta"`), each data file and
     * its sidecar are evicted as a single unit ordered by the data file's
     * [File.lastModified] so a live cached file never loses its completion
     * marker. Orphan sidecars whose data file is missing are removed first.
     */
    fun trim(files: List<File>, limitBytes: Long, sidecarSuffix: String? = null): Int {
        if (sidecarSuffix.isNullOrEmpty()) {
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

        val byPath = files.associateBy { it.path }
        val dataFiles = mutableListOf<File>()
        val orphanSidecars = mutableListOf<File>()
        for (file in files) {
            if (file.name.endsWith(sidecarSuffix)) {
                val dataPath = file.path.removeSuffix(sidecarSuffix)
                if (dataPath !in byPath) orphanSidecars += file
            } else {
                dataFiles += file
            }
        }
        var deleted = 0
        for (orphan in orphanSidecars) {
            if (orphan.delete()) deleted++
        }
        var total = 0L
        for (data in dataFiles) {
            total += data.length() + (byPath[data.path + sidecarSuffix]?.length() ?: 0L)
        }
        if (total <= limitBytes) return deleted
        for (data in dataFiles.sortedBy { it.lastModified() }) {
            if (total <= limitBytes) break
            val sidecar = byPath[data.path + sidecarSuffix]
            val sidecarLen = sidecar?.length() ?: 0L
            val dataLen = data.length()
            // Remove sidecar first so an interrupted delete never leaves a
            // completion marker pointing at a missing data file.
            val sidecarGone = sidecar == null || !sidecar.exists() || sidecar.delete()
            if (sidecarGone && sidecar != null) {
                total -= sidecarLen
                deleted++
            }
            if (sidecarGone && data.delete()) {
                total -= dataLen
                deleted++
            }
        }
        return deleted
    }
}
