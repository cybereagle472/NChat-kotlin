package com.nchat.app.data.media

/**
 * Media categories — one folder each under NChat/Media/, each with Private/ and Sent/.
 * Mirrors the spec's 8-way split (plus Other for fallback).
 */
enum class MediaCategory(val dirName: String, val mimePrefixes: List<String> = emptyList()) {
    Images("NChat Images", listOf("image/")),
    Videos("NChat Videos", listOf("video/")),
    Documents("NChat Documents", listOf("application/pdf", "application/msword", "application/vnd.", "text/")),
    Audio("NChat Audio", listOf("audio/")),
    VoiceNotes("NChat Voice Notes", listOf("audio/ogg", "audio/mp4", "audio/mpeg")),
    Stickers("NChat Stickers", listOf("image/webp", "image/png")),
    Gifs("NChat GIFs", listOf("image/gif")),
    Other("NChat Other", emptyList());

    companion object {
        fun fromMimeType(mime: String, fileName: String? = null): MediaCategory {
            val lower = mime.lowercase()
            val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
            if (lower == "image/gif" || ext == "gif") return Gifs
            if (lower.contains("webp") && fileName != null && fileName.contains("sticker", true)) return Stickers
            return entries.firstOrNull { cat ->
                cat.mimePrefixes.any { lower.startsWith(it.lowercase()) }
            } ?: if (ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "zip", "rar", "txt")) Documents
            else if (lower.startsWith("image/")) Images
            else if (lower.startsWith("video/")) Videos
            else if (lower.startsWith("audio/")) Audio
            else Other
        }

        fun fromFileName(fileName: String): MediaCategory {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "avif" -> Images
                "mp4", "mkv", "mov", "avi", "webm", "3gp" -> Videos
                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "zip", "rar", "txt" -> Documents
                "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr" -> Audio
                "gif" -> Gifs
                else -> Other
            }
        }
    }
}

/** Incoming vs outgoing — Private = received, Sent = sent by current user. */
enum class MediaDirection(val dirName: String) {
    Private("Private"),
    Sent("Sent")
}

/** Download lifecycle — never show Downloaded when only a URL exists. */
enum class MediaDownloadState {
    NotDownloaded,
    Waiting,
    Downloading,
    Paused,
    Failed,
    Downloaded,
    Verifying,
    Corrupted,
    MissingLocally
}
