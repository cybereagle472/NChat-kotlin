package com.nchat.app.data.media

import android.content.Context
import com.nchat.app.core.util.CrashLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Phase 2 — ties upload/download to permanent NChat/Media storage.
 * Called from RemoteChatRepository (sent) and from UI download handlers (received).
 */
object MediaLifecycle {

    /**
     * Persist an outgoing file into NChat/Media/.../Sent and register it.
     * Called right after successful upload, before the message is sent.
     */
    suspend fun persistSent(
        context: Context,
        db: MediaMetadataDatabase,
        store: NChatMediaStore,
        ownerId: String,
        messageId: String,
        chatId: String,
        remoteUrl: String?,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        senderId: String?
    ) = withContext(Dispatchers.IO) {
        runCatching {
            store.store(
                ownerId = ownerId,
                messageId = messageId,
                chatId = chatId,
                remoteUrl = remoteUrl,
                bytes = bytes,
                fileName = fileName,
                mimeType = mimeType,
                senderId = senderId,
                isMine = true
            )
        }.onFailure { CrashLog.note("persistSent failed", it) }
    }

    /**
     * Register a remote file that exists on server but not yet downloaded.
     * Creates a DB placeholder with state NotDownloaded so storage screen counts it as pending.
     */
    suspend fun registerRemote(
        db: MediaMetadataDatabase,
        ownerId: String,
        messageId: String,
        chatId: String,
        remoteUrl: String,
        fileName: String?,
        mimeType: String?,
        senderId: String?
    ) = withContext(Dispatchers.IO) {
        if (ownerId.isBlank() || messageId.isBlank() || remoteUrl.isBlank()) return@withContext
        val existing = db.findByMessageId(ownerId, messageId)
        if (existing != null && existing.downloadState == MediaDownloadState.Downloaded.name) return@withContext
        runCatching {
            val category = mimeType?.let { MediaCategory.fromMimeType(it, fileName) } ?: fileName?.let { MediaCategory.fromFileName(it) } ?: MediaCategory.Other
            val placeholder = MediaRecord(
                id = messageId,
                ownerId = ownerId,
                messageId = messageId,
                chatId = chatId,
                category = category.name,
                direction = MediaDirection.Private.name,
                remoteUrl = remoteUrl,
                remoteKey = remoteUrl.substringBefore('?').substringBefore('#'),
                localPath = "",
                fileName = fileName ?: "file",
                mimeType = mimeType ?: "application/octet-stream",
                extension = fileName?.substringAfterLast('.', "") ?: "",
                fileSize = 0L,
                senderId = senderId,
                timestamp = System.currentTimeMillis(),
                downloadState = MediaDownloadState.NotDownloaded.name
            )
            db.insert(ownerId, placeholder)
        }.onFailure { CrashLog.note("registerRemote failed", it) }
    }

    /**
     * Called after a successful download — moves bytes into permanent Private store.
     * If the task already registered a placeholder, it is replaced with a Downloaded record.
     */
    suspend fun onDownloadComplete(
        context: Context,
        db: MediaMetadataDatabase,
        store: NChatMediaStore,
        ownerId: String,
        messageId: String,
        chatId: String,
        remoteUrl: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        senderId: String?
    ) = withContext(Dispatchers.IO) {
        runCatching {
            store.store(ownerId, messageId, chatId, remoteUrl, bytes, fileName, mimeType, senderId, isMine = false)
        }.onFailure { CrashLog.note("onDownloadComplete failed", it) }
    }

    /** Best-effort: persist any downloaded media file into Private, even without message metadata. */
    fun persistDownloadedFile(context: Context, remoteUrl: String, file: java.io.File) {
        runCatching {
            val ownerId = com.nchat.app.data.ServiceLocator.tokens.userId.orEmpty()
            if (ownerId.isBlank()) return@runCatching
            val bytes = file.readBytes()
            val name = remoteUrl.substringBefore('?').substringAfterLast('/').ifBlank { file.name }
            val mime = when {
                name.endsWith(".mp4", true) || name.endsWith(".mov", true) -> "video/mp4"
                name.endsWith(".mp3", true) -> "audio/mpeg"
                name.endsWith(".ogg", true) -> "audio/ogg"
                name.endsWith(".pdf", true) -> "application/pdf"
                else -> "application/octet-stream"
            }
            val messageId = remoteUrl.hashCode().toString()
            val db = com.nchat.app.data.ServiceLocator.mediaDatabase
            val store = com.nchat.app.data.ServiceLocator.mediaStore
            // Don't duplicate if already tracked.
            if (db.findByRemoteUrl(ownerId, remoteUrl) != null) return@runCatching
            store.store(ownerId, messageId, "", remoteUrl, bytes, name, mime, senderId = null, isMine = false)
        }.onFailure { CrashLog.note("persistDownloadedFile failed", it) }
    }
}
