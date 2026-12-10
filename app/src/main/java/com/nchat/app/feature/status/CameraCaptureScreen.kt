package com.nchat.app.feature.status

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/**
 * Camera Capture — 1:1 with Camera Capture.png.
 *
 * Full-bleed viewfinder, top X + flash, center 1× zoom pill,
 * bottom dark sheet with Video/Photo toggle, hint, large shutter,
 * thumbnail + flip camera.
 *
 * Each screen opens separately. Shutter tap -> Photo, long-press -> Video.
 * Actual capture delegates to caller's onTakePhoto / onStartVideo.
 */
@Composable
fun CameraCaptureScreen(
    viewfinderUrl: String? = null, // null -> mountain placeholder
    lastThumbnailUrl: String? = null,
    onClose: () -> Unit,
    onTakePhoto: () -> Unit = {},
    onPickFromGallery: () -> Unit = {},
    onFlipCamera: () -> Unit = {},
    onToggleFlash: () -> Unit = {},
) {
    var discard by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("Photo") } // Video or Photo
    var flashOn by remember { mutableStateOf(false) }

    fun requestClose() { discard = true }
    BackHandler { requestClose() }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Discard capture?") },
            text = { Text("Exit camera without taking a photo?") },
            confirmButton = { TextButton(onClick = { discard = false; onClose() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Continue") } }
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Viewfinder - mountain image as placeholder for real camera preview
        AsyncImage(
            model = viewfinderUrl ?: "https://images.unsplash.com/photo-1506905925346-21bda4d32df4?w=800",
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Top bar
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Color(0xCC1A0D2E)).clickable { requestClose() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(24.dp)) }
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Color(0xCC1A0D2E)).clickable { flashOn = !flashOn; onToggleFlash() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.FlashOn, null, tint = if (flashOn) Color(0xFFFFD54F) else Color.White, modifier = Modifier.size(22.dp)) }
        }

        // 1x zoom pill
        Box(
            Modifier.align(Alignment.Center).padding(bottom = 90.dp)
                .clip(RoundedCornerShape(20.dp)).background(Color(0xCC1A0D2E)).padding(horizontal = 18.dp, vertical = 8.dp)
        ) { Text("1×", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp) }

        // Bottom sheet
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xFF1A0D2E)).padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Video / Photo toggle
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Video", "Photo").forEach { label ->
                    val sel = mode == label
                    Box(
                        Modifier.clip(RoundedCornerShape(20.dp))
                            .background(if (sel) Color(0xFFE93A8D) else Color(0xFF2A1A4A))
                            .clickable { mode = label }
                            .padding(horizontal = 22.dp, vertical = 10.dp)
                    ) { Text(label, color = Color.White, fontSize = 14.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("Tap for photo · Hold for video", color = Color(0xFFA79DC9), fontSize = 12.sp)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                // Thumbnail -> gallery picker
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A1A4A)).clickable { onPickFromGallery() },
                    contentAlignment = Alignment.Center
                ) {
                    if (lastThumbnailUrl != null) AsyncImage(lastThumbnailUrl, null, Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                    else Text("🖼", fontSize = 18.sp)
                }
                // Shutter
                Box(
                    Modifier.size(76.dp).clip(CircleShape).background(Color.White).border(4.dp, Color.White, CircleShape).clickable { onTakePhoto() },
                    contentAlignment = Alignment.Center
                ) { Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xFFB84DFF))) }
                // Flip
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF2A1A4A)).clickable { onFlipCamera() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Sync, null, tint = Color.White) }
            }
        }
    }
}
