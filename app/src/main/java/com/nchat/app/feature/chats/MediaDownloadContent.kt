package com.nchat.app.feature.chats

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.nchat.app.data.media.MediaDownloadState
import com.nchat.app.data.media.formatFileSize
import com.nchat.app.core.util.CrashLog
import kotlinx.coroutines.launch

/**
 * Download-aware photo bubble — shows thumbnail + download state overlay.
 * Integrates OfflineMediaResolver + MediaDownloadManager for reliable lifecycle.
 */
@Composable
fun DownloadablePhotoContent(
    messageId: String,
    chatId: String,
    mediaUrl: String?,
    thumbnailUrl: String?,
    fileName: String?,
    fileSize: String? = null,
    uploadProgress: Float? = null,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    isOffline: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Don't cache ownerId — it changes after login; read live from TokenStore
    fun currentOwnerId(): String = runCatching { com.nchat.app.data.ServiceLocator.tokens.userId.orEmpty() }.getOrDefault("")
    val resolver = remember { runCatching { com.nchat.app.data.ServiceLocator.mediaResolver }.getOrNull() }
    val manager = remember { runCatching { com.nchat.app.data.ServiceLocator.mediaDownloads }.getOrNull() }

    var downloadState by remember(messageId, mediaUrl) { mutableStateOf(MediaDownloadState.NotDownloaded) }
    var progress by remember(messageId) { mutableStateOf(0f) }
    var localFile by remember(messageId, mediaUrl) { mutableStateOf<java.io.File?>(null) }

    // Initial resolution: check permanent store first — re-run when ownerId changes (login)
    LaunchedEffect(messageId, mediaUrl, currentOwnerId()) {
        if (mediaUrl.isNullOrBlank()) return@LaunchedEffect
        val ownerId = currentOwnerId()
        val resolved = resolver?.resolve(ownerId, messageId, mediaUrl, thumbnailUrl, fileName)
        if (resolved != null) {
            downloadState = resolved.state
            localFile = resolved.file
        } else {
            // Fallback to legacy cache check
            localFile = com.nchat.app.network.MediaFiles.cached(mediaUrl) ?: com.nchat.app.network.MediaFiles.existingLocal(mediaUrl)
            downloadState = if (localFile != null) MediaDownloadState.Downloaded else MediaDownloadState.NotDownloaded
        }
    }

    val frame = Modifier
        .width(210.dp)
        .height(140.dp)
        .clip(RoundedCornerShape(12.dp))
        .clickable(onClick = {
            when (downloadState) {
                MediaDownloadState.Downloaded -> onClick()
                MediaDownloadState.NotDownloaded, MediaDownloadState.Failed, MediaDownloadState.Paused, MediaDownloadState.MissingLocally, MediaDownloadState.Corrupted -> {
                    if (mediaUrl.isNullOrBlank()) return@clickable
                    if (manager == null) { onClick(); return@clickable }
                    downloadState = MediaDownloadState.Downloading
                    scope.launch {
                        val task = com.nchat.app.data.media.MediaDownloadManager.Task(
                            ownerId = currentOwnerId(),
                            messageId = messageId,
                            chatId = chatId,
                            remoteUrl = mediaUrl,
                            fileName = fileName,
                            mimeType = null,
                            senderId = null,
                            isMine = false
                        )
                        val result = manager.download(task) { p -> progress = p }
                        result.fold(
                            onSuccess = { file -> localFile = file; downloadState = MediaDownloadState.Downloaded },
                            onFailure = { e ->
                                if (e is kotlinx.coroutines.CancellationException) return@fold
                                downloadState = if (com.nchat.app.network.MediaFiles.isGone(e)) MediaDownloadState.MissingLocally else MediaDownloadState.Failed
                                CrashLog.note("photo download failed", e)
                            }
                        )
                    }
                }
                else -> {}
            }
        })

    if (uploadProgress != null) {
        Box(modifier = frame.background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFD946EF)))), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = { uploadProgress.coerceIn(0f, 1f) }, color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
        }
        return
    }

    // Downloaded — show actual image (prefer local file path for offline)
    if (downloadState == MediaDownloadState.Downloaded && localFile != null) {
        val data = localFile!!.absolutePath
        val ctx = LocalContext.current
        val request = remember(data) {
            coil.request.ImageRequest.Builder(ctx).data(java.io.File(data)).crossfade(false).build()
        }
        SubcomposeAsyncImage(
            model = request,
            contentDescription = "Photo",
            contentScale = ContentScale.Crop,
            modifier = frame,
            loading = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp)) } },
            error = {
                AsyncImage(model = mediaUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        )
        return
    }

    // Not yet downloaded — show thumbnail + overlay
    val thumb = thumbnailUrl?.takeIf { it.isNotBlank() }
    Box(modifier = frame.background(Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF334155)))), contentAlignment = Alignment.Center) {
        if (thumb != null && thumb.startsWith("data:image/").not()) {
            val stable = remember(thumb) { com.nchat.app.network.MediaCacheKeys.stableKey(thumb) }
            val ctx2 = LocalContext.current
            val req = remember(thumb, stable) { coil.request.ImageRequest.Builder(ctx2).data(thumb).memoryCacheKey(stable).diskCacheKey(stable).crossfade(false).build() }
            AsyncImage(model = req, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (thumb != null && thumb.startsWith("data:image/")) {
            val bmp = remember(thumb) { runCatching { android.util.Base64.decode(thumb.substringAfter(","), android.util.Base64.DEFAULT)?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull() }
            if (bmp != null) {
                androidx.compose.foundation.Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        // Dark scrim for overlay readability
        Box(Modifier.fillMaxSize().background(Color(0x40000000)))
        com.nchat.app.data.media.DownloadStateOverlay(
            state = downloadState,
            progress = progress,
            fileSizeLabel = fileSize ?: formatFileSize(localFile?.length()),
            onDownload = {
                if (mediaUrl.isNullOrBlank() || manager == null) return@DownloadStateOverlay
                downloadState = MediaDownloadState.Downloading
                scope.launch {
                    val task = com.nchat.app.data.media.MediaDownloadManager.Task(currentOwnerId(), messageId, chatId, mediaUrl, fileName, null, null, false)
                    val r = manager.download(task) { p -> progress = p }
                    r.fold({ file -> localFile = file; downloadState = MediaDownloadState.Downloaded }, { e ->
                        if (e is kotlinx.coroutines.CancellationException) return@fold
                        downloadState = if (com.nchat.app.network.MediaFiles.isGone(e)) MediaDownloadState.MissingLocally else MediaDownloadState.Failed
                    })
                }
            },
            onRetry = {
                if (mediaUrl.isNullOrBlank() || manager == null) return@DownloadStateOverlay
                downloadState = MediaDownloadState.Downloading
                scope.launch {
                    val task = com.nchat.app.data.media.MediaDownloadManager.Task(currentOwnerId(), messageId, chatId, mediaUrl, fileName, null, null, false)
                    val r = manager.download(task) { p -> progress = p }
                    r.fold({ file -> localFile = file; downloadState = MediaDownloadState.Downloaded }, { e ->
                        if (e is kotlinx.coroutines.CancellationException) return@fold
                        downloadState = MediaDownloadState.Failed
                    })
                }
            }
        )
        if (isOffline && downloadState == MediaDownloadState.NotDownloaded) {
            Text("Offline — tap when online", fontSize = 10.sp, color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).background(Color(0x66000000), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}

// Placeholder for document download UI — reused for Phase 3
@Composable
fun DownloadableDocumentContent(
    messageId: String,
    chatId: String,
    mediaUrl: String?,
    fileName: String,
    fileSize: String?,
    onOpen: (java.io.File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun currentOwnerId(): String = runCatching { com.nchat.app.data.ServiceLocator.tokens.userId.orEmpty() }.getOrDefault("")
    val resolver = remember { runCatching { com.nchat.app.data.ServiceLocator.mediaResolver }.getOrNull() }
    val manager = remember { runCatching { com.nchat.app.data.ServiceLocator.mediaDownloads }.getOrNull() }
    var state by remember(messageId, mediaUrl) { mutableStateOf(MediaDownloadState.NotDownloaded) }
    var progress by remember { mutableStateOf(0f) }
    var file by remember { mutableStateOf<java.io.File?>(null) }

    LaunchedEffect(messageId, mediaUrl, currentOwnerId()) {
        if (mediaUrl.isNullOrBlank()) return@LaunchedEffect
        val r = resolver?.resolve(currentOwnerId(), messageId, mediaUrl, null, fileName)
        if (r != null) { state = r.state; file = r.file } else { state = MediaDownloadState.NotDownloaded }
    }

    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFF1F5F9)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(fileName, maxLines = 1, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            Text(fileSize ?: formatFileSize(file?.length()) ?: "Tap to download", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state == MediaDownloadState.Downloading) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        when (state) {
            MediaDownloadState.Downloaded -> Text("Open", color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { file?.let(onOpen) }.padding(8.dp))
            MediaDownloadState.Downloading -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            MediaDownloadState.Failed, MediaDownloadState.NotDownloaded, MediaDownloadState.MissingLocally, MediaDownloadState.Corrupted, MediaDownloadState.Paused -> Text("Download", color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable {
                if (mediaUrl.isNullOrBlank() || manager == null) return@clickable
                state = MediaDownloadState.Downloading
                scope.launch {
                    val task = com.nchat.app.data.media.MediaDownloadManager.Task(currentOwnerId(), messageId, chatId, mediaUrl, fileName, null, null, false)
                    val r = manager.download(task) { p -> progress = p }
                    r.fold({ f -> file = f; state = MediaDownloadState.Downloaded }, { e ->
                        if (e is kotlinx.coroutines.CancellationException) return@fold
                        state = MediaDownloadState.Failed
                    })
                }
            }.padding(8.dp))
            else -> {}
        }
    }
}
