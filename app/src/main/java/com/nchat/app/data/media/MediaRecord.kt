package com.nchat.app.data.media

import kotlinx.serialization.Serializable

/**
 * One row of the media metadata database.
 * Every stored file is registered here and associated with its message.
 */
@Serializable
data class MediaRecord(
    val id: String,
    val ownerId: String,
    val messageId: String,
    val chatId: String,
    val conversationId: String = chatId,
    val category: String,
    val direction: String,
    val remoteUrl: String? = null,
    val remoteKey: String? = null,
    val localPath: String,
    val fileName: String,
    val originalFileName: String? = null,
    val mimeType: String,
    val extension: String,
    val fileSize: Long,
    val senderId: String? = null,
    val timestamp: Long,
    val downloadState: String = MediaDownloadState.Downloaded.name,
    val integrityHash: String? = null,
    val thumbnailPath: String? = null,
    val createdAt: Long = timestamp,
    val lastAccess: Long = timestamp
) {
    val categoryEnum: MediaCategory get() = runCatching { MediaCategory.valueOf(category) }.getOrDefault(MediaCategory.Other)
    val directionEnum: MediaDirection get() = runCatching { MediaDirection.valueOf(direction) }.getOrDefault(MediaDirection.Private)
    val stateEnum: MediaDownloadState get() = runCatching { MediaDownloadState.valueOf(downloadState) }.getOrDefault(MediaDownloadState.Downloaded)
}
