package com.nchat.app.data.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Overlay showing download state — used on photo/video/document bubbles.
 * Never shows Downloaded when only thumbnail exists (resolver guarantees it).
 */
@Composable
fun DownloadStateOverlay(
    state: MediaDownloadState,
    progress: Float? = null,
    fileSizeLabel: String? = null,
    onDownload: () -> Unit = {},
    onRetry: () -> Unit = {},
    onCancel: () -> Unit = {},
    dark: Boolean = true
) {
    val bg = if (dark) Color(0x66000000) else Color(0x22000000)
    val fg = if (dark) Color.White else Color.Black
    Box(modifier = Modifier.fillMaxSize().background(Color.Transparent), contentAlignment = Alignment.Center) {
        when (state) {
            MediaDownloadState.NotDownloaded, MediaDownloadState.MissingLocally -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onDownload, modifier = Modifier.size(44.dp).clip(CircleShape).background(bg)) {
                    Icon(Icons.Rounded.Download, contentDescription = "Download", tint = fg, modifier = Modifier.size(22.dp))
                }
                if (fileSizeLabel != null) {
                    Text(fileSizeLabel, fontSize = 11.sp, color = fg, modifier = Modifier.padding(top = 4.dp).background(bg, shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                } else {
                    Text("Tap to download", fontSize = 11.sp, color = fg, modifier = Modifier.padding(top = 4.dp))
                }
            }
            MediaDownloadState.Waiting -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = fg, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                Text("Waiting…", fontSize = 10.sp, color = fg, modifier = Modifier.padding(top = 4.dp))
            }
            MediaDownloadState.Downloading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = { progress ?: 0f }, color = fg, strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
                    Text("${((progress ?: 0f) * 100).toInt()}%", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = fg)
                }
                Text("Downloading", fontSize = 10.sp, color = fg, modifier = Modifier.padding(top = 4.dp))
            }
            MediaDownloadState.Paused -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onRetry, modifier = Modifier.size(44.dp).clip(CircleShape).background(bg)) {
                    Icon(Icons.Rounded.Download, contentDescription = "Resume", tint = fg)
                }
                Text("Paused — tap to resume", fontSize = 10.sp, color = fg)
            }
            MediaDownloadState.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onRetry, modifier = Modifier.size(44.dp).clip(CircleShape).background(bg)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Retry", tint = fg)
                }
                Text("Failed — tap to retry", fontSize = 10.sp, color = fg)
            }
            MediaDownloadState.Verifying -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = fg, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                Text("Verifying…", fontSize = 10.sp, color = fg)
            }
            MediaDownloadState.Corrupted -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(28.dp))
                Text("Corrupted — tap to re-download", fontSize = 10.sp, color = fg, modifier = Modifier.padding(top = 2.dp))
            }
            MediaDownloadState.Downloaded -> { /* no overlay — content is visible */ }
        }
    }
}

fun formatFileSize(bytes: Long?): String? {
    if (bytes == null || bytes <= 0) return null
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0)
        bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024L -> String.format(java.util.Locale.US, "%d KB", bytes / 1024L)
        else -> "$bytes B"
    }
}
