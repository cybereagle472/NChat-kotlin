package com.nchat.app.data.media

import android.content.Context
import android.webkit.MimeTypeMap
import com.nchat.app.core.util.CrashLog
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Local Media Storage Manager — reliable permanent storage under NChat/Media.
 *
 * - Writes to `.part` temp first, then atomic rename into Private/Sent.
 * - Registers every file in [MediaMetadataDatabase].
 * - Validates MIME/size/hash via [MediaIntegrityValidator].
 * - Account-isolated index, file tree is global per spec (user-visible gallery).
 */
class NChatMediaStore(
    private val context: Context,
    private val db: MediaMetadataDatabase
) {
    private val thumbnailsRoot get() = MediaDirectoryOrganizer.thumbnailsRoot(context)

    /** Store raw bytes as a permanent file. Returns the registered MediaRecord. */
    fun store(
        ownerId: String,
        messageId: String,
        chatId: String,
        remoteUrl: String?,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        senderId: String?,
        isMine: Boolean,
        categoryOverride: MediaCategory? = null
    ): MediaRecord {
        val category = categoryOverride
            ?: MediaCategory.fromMimeType(mimeType, fileName).let {
                if (it == MediaCategory.Other) MediaCategory.fromFileName(fileName) else it
            }
        val direction = if (isMine) MediaDirection.Sent else MediaDirection.Private
        val dest = MediaDirectoryOrganizer.destinationFile(context, category, direction, fileName)
        // Insufficient storage check — fail fast with clear error instead of corrupt write.
        val available = try { dest.parentFile?.let { android.os.StatFs(it.absolutePath).availableBytes } ?: Long.MAX_VALUE } catch (_: Exception) { Long.MAX_VALUE }
        if (bytes.size.toLong() > available) throw java.io.IOException("Not enough storage — ${bytes.size} bytes needed, $available available")
        // Atomic write via .part
        val tmp = File(dest.parentFile, "${dest.name}.part")
        try {
            FileOutputStream(tmp).use { it.write(bytes) }
            if (!tmp.renameTo(dest)) {
                dest.delete()
                tmp.renameTo(dest)
            }
        } catch (e: Exception) {
            CrashLog.note("NChatMediaStore write failed", e)
            runCatching { tmp.delete() }
            throw e
        }
        val hash = sha256(bytes)
        val ext = dest.extension
        val record = MediaRecord(
            id = messageId.ifBlank { hash },
            ownerId = ownerId,
            messageId = messageId,
            chatId = chatId,
            category = category.name,
            direction = direction.name,
            remoteUrl = remoteUrl,
            remoteKey = remoteUrl?.substringBefore('?')?.substringBefore('#'),
            localPath = dest.absolutePath,
            fileName = dest.name,
            originalFileName = fileName,
            mimeType = mimeType.ifBlank { guessMime(fileName) },
            extension = ext,
            fileSize = bytes.size.toLong(),
            senderId = senderId,
            timestamp = System.currentTimeMillis(),
            downloadState = MediaDownloadState.Downloaded.name,
            integrityHash = hash
        )
        if (ownerId.isNotBlank()) db.insert(ownerId, record)
        return record
    }

    /** Store an already-existing file (e.g. captured photo, copied from cache) into permanent tree. */
    fun storeFile(
        ownerId: String,
        messageId: String,
        chatId: String,
        remoteUrl: String?,
        source: File,
        mimeType: String? = null,
        senderId: String?,
        isMine: Boolean
    ): MediaRecord {
        val bytes = source.readBytes()
        return store(ownerId, messageId, chatId, remoteUrl, bytes, source.name, mimeType ?: guessMime(source.name), senderId, isMine)
    }

    /** Resolve best local file for a messageId (offline resolver helper). */
    fun resolveByMessageId(ownerId: String, messageId: String): File? {
        if (ownerId.isBlank() || messageId.isBlank()) return null
        val rec = db.findByMessageId(ownerId, messageId) ?: return null
        val f = File(rec.localPath)
        return if (f.isFile && f.length() > 0) f else null
    }

    fun resolveByRemoteUrl(ownerId: String, remoteUrl: String): File? {
        if (ownerId.isBlank() || remoteUrl.isBlank()) return null
        val rec = db.findByRemoteUrl(ownerId, remoteUrl) ?: return null
        val f = File(rec.localPath)
        return if (f.isFile && f.length() > 0) f else null
    }

    /** Validate and return existing local file, or null if missing/corrupt. */
    fun existingLocal(ownerId: String, remoteUrl: String): File? {
        val f = resolveByRemoteUrl(ownerId, remoteUrl) ?: return null
        if (!MediaIntegrityValidator.isValid(f, null)) return null
        // Touch lastAccess
        runCatching {
            val rec = db.findByRemoteUrl(ownerId, remoteUrl)
            if (rec != null) db.insert(ownerId, rec.copy(lastAccess = System.currentTimeMillis()))
        }
        return f
    }

    /** All files for an owner, for gallery / storage screen. */
    fun allRecords(ownerId: String): List<MediaRecord> = db.allForOwner(ownerId)

    fun totalBytes(ownerId: String): Long = db.sizeBytes(ownerId)

    /** Thumbnail persistence helper. */
    fun saveThumbnail(ownerId: String, messageId: String, bytes: ByteArray): File? = runCatching {
        if (!thumbnailsRoot.isDirectory) thumbnailsRoot.mkdirs()
        val file = File(thumbnailsRoot, "$messageId.jpg")
        FileOutputStream(file).use { it.write(bytes) }
        // Update record if exists
        if (ownerId.isNotBlank() && messageId.isNotBlank()) {
            db.findByMessageId(ownerId, messageId)?.let { rec ->
                db.insert(ownerId, rec.copy(thumbnailPath = file.absolutePath))
            }
        }
        file
    }.getOrNull()

    fun thumbnailFor(ownerId: String, messageId: String): File? {
        val cached = File(thumbnailsRoot, "$messageId.jpg").takeIf { it.isFile && it.length() > 0 }
        if (cached != null) return cached
        return db.findByMessageId(ownerId, messageId)?.thumbnailPath?.let { File(it) }?.takeIf { it.isFile }
    }

    private fun sha256(bytes: ByteArray): String = runCatching {
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }.getOrDefault(bytes.hashCode().toString(16))

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }
}
