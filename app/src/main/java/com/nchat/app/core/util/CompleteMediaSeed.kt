package com.nchat.app.core.util

import java.io.File
import java.io.IOException

/** Publish complete upload bytes before the completion marker; never expose a partial seed. */
internal object CompleteMediaSeed {
    fun write(file: File, bytes: ByteArray, replace: (File, File) -> Boolean = { from, to -> from.renameTo(to) }) {
        require(bytes.isNotEmpty())
        val parent = file.parentFile ?: throw IOException("Missing cache directory")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("Cannot create cache directory")
        val temporary = File.createTempFile("status-seed-", ".tmp", parent)
        val marker = File(file.path + ".meta")
        val markerTemporary = File.createTempFile("status-complete-", ".tmp", parent)
        try {
            temporary.writeBytes(bytes)
            markerTemporary.writeText(bytes.size.toString())
            // Old metadata must not describe a replacement with a different length.
            if (marker.exists() && !marker.delete()) throw IOException("Cannot replace completion marker")
            if (!replace(temporary, file)) throw IOException("Cannot publish status media")
            if (!replace(markerTemporary, marker)) throw IOException("Cannot publish completion marker")
        } finally {
            temporary.delete()
            markerTemporary.delete()
        }
    }
}
