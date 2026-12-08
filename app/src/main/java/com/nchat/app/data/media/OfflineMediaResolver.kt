package com.nchat.app.data.media

import android.content.Context
import com.nchat.app.network.MediaFiles
import java.io.File

/** Result of offline resolution — what to show in the bubble. */
data class ResolvedMedia(
    val file: File?,
    val thumbnail: File?,
    val state: MediaDownloadState,
    val reason: String? = null
)

/**
 * Offline Media Resolver — single choke point for MessageBubble / ConversationScreen.
 *
 * Order: permanent NChat/Media/* → MediaMetadataDatabase → legacy MediaFiles cache → thumbnail → not-downloaded.
 * Never returns Downloaded when only a URL exists.
 */
class OfflineMediaResolver(
    private val context: Context,
    private val store: NChatMediaStore,
    private val db: MediaMetadataDatabase
) {
    fun resolve(
        ownerId: String,
        messageId: String,
        remoteUrl: String?,
        thumbnailUrl: String?,
        fileName: String?
    ): ResolvedMedia {
        // 1. Permanent store by messageId
        if (ownerId.isNotBlank() && messageId.isNotBlank()) {
            store.resolveByMessageId(ownerId, messageId)?.let { f ->
                return ResolvedMedia(f, store.thumbnailFor(ownerId, messageId), MediaDownloadState.Downloaded)
            }
            db.findByMessageId(ownerId, messageId)?.let { rec ->
                when (val v = MediaIntegrityValidator.verifyRecord(rec)) {
                    MediaDownloadState.Corrupted -> return ResolvedMedia(null, null, MediaDownloadState.Corrupted, "File corrupted")
                    MediaDownloadState.MissingLocally -> return ResolvedMedia(null, null, MediaDownloadState.MissingLocally, "File missing locally")
                    else -> {}
                }
            }
        }
        // 2. By remoteUrl in permanent store
        if (!remoteUrl.isNullOrBlank() && ownerId.isNotBlank()) {
            store.resolveByRemoteUrl(ownerId, remoteUrl)?.let { f ->
                return ResolvedMedia(f, null, MediaDownloadState.Downloaded)
            }
        }
        // 3. Legacy cache (MediaFiles 192M) — still valid offline until evicted
        if (!remoteUrl.isNullOrBlank()) {
            MediaFiles.cached(remoteUrl)?.let { f ->
                return ResolvedMedia(f, null, MediaDownloadState.Downloaded)
            }
            MediaFiles.existingLocal(remoteUrl)?.let { f ->
                return ResolvedMedia(f, null, MediaDownloadState.Downloaded)
            }
        }
        // 4. Thumbnail only
        if (!thumbnailUrl.isNullOrBlank()) {
            if (thumbnailUrl.startsWith("data:image/")) {
                // Inline base64 thumbnail is content, not a file — treat as preview available
                return ResolvedMedia(null, null, MediaDownloadState.NotDownloaded, "Tap to download")
            }
            // Could have thumbnail cached in Coil / thumbnailsRoot
            val thumbFile = if (ownerId.isNotBlank() && messageId.isNotBlank()) store.thumbnailFor(ownerId, messageId) else null
            if (thumbFile != null) return ResolvedMedia(null, thumbFile, MediaDownloadState.NotDownloaded)
            return ResolvedMedia(null, null, MediaDownloadState.NotDownloaded, "Tap to download")
        }
        // 5. Nothing
        return ResolvedMedia(null, null, MediaDownloadState.NotDownloaded)
    }

    /** Convenience for StorageReport / gallery. */
    fun bestThumbnail(ownerId: String, messageId: String, remoteUrl: String?): File? {
        if (ownerId.isNotBlank() && messageId.isNotBlank()) {
            store.thumbnailFor(ownerId, messageId)?.let { return it }
        }
        if (!remoteUrl.isNullOrBlank()) MediaFiles.cached(remoteUrl)?.let { return it }
        return null
    }
}
