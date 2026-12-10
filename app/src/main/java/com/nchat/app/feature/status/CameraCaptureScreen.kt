package com.nchat.app.feature.status

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Title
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.nchat.app.core.designsystem.NcToaster
import java.io.File

/**
 * Camera Capture — keeps the dark violet camera layout (top X, Video/Photo pills, large shutter,
 * gallery thumbnail + text shortcut) while capturing through the device camera into
 * `FileProvider` (`cache/captures`) instead of showing a stock mountain or no-op zoom/flash/flip.
 *
 * Tap the shutter for the selected mode; hold it for video from either mode. A captured file
 * returns straight into Photo/Video Preview for caption, 18 s trim/mute and audience.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CameraCaptureScreen(
    lastThumbnailUrl: String? = null,
    onClose: () -> Unit,
    onCapturedPhoto: (String) -> Unit = {},
    onCapturedVideo: (String) -> Unit = {},
    onPickFromGallery: () -> Unit = {},
    onOpenText: () -> Unit = {}
) {
    val context = LocalContext.current
    var discard by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf("Photo") }
    var launching by remember { mutableStateOf(false) }
    var photoTarget by remember { mutableStateOf<Uri?>(null) }
    var videoTarget by remember { mutableStateOf<Uri?>(null) }

    fun requestClose() {
        if (!launching) discard = true
    }
    BackHandler { requestClose() }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Leave camera?") },
            text = { Text("Exit camera without capturing an update?") },
            confirmButton = { TextButton(onClick = { discard = false; onClose() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Stay") } }
        )
    }

    fun newCaptureUri(extension: String): Uri? = runCatching {
        val directory = File(context.cacheDir, "captures").apply { mkdirs() }
        val target = File(directory, "status_${System.currentTimeMillis()}.$extension")
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
    }.getOrNull()

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        launching = false
        val target = photoTarget
        if (ok && target != null) onCapturedPhoto(target.toString())
    }
    // TakeVideo returns a thumbnail Bitmap? (not Boolean), and some camera apps return null
    // even after writing the clip — accept when either a thumbnail or >= 1 captured byte exists.
    val takeVideo = rememberLauncherForActivityResult(ActivityResultContracts.TakeVideo()) { thumbnail ->
        launching = false
        val target = videoTarget
        val wroteBytes = target != null && runCatching {
            context.contentResolver.openInputStream(target)?.use { it.read() != -1 } == true
        }.getOrDefault(false)
        if (target != null && (thumbnail != null || wroteBytes)) {
            onCapturedVideo(target.toString())
        }
    }

    fun openPhotoCamera() {
        if (launching) return
        val uri = newCaptureUri("jpg")
        if (uri == null) {
            NcToaster.show("The camera is not available on this device")
            return
        }
        photoTarget = uri
        launching = true
        runCatching { takePicture.launch(uri) }.onFailure {
            launching = false
            NcToaster.show("The camera is not available on this device")
        }
    }

    fun openVideoCamera() {
        if (launching) return
        val uri = newCaptureUri("mp4")
        if (uri == null) {
            NcToaster.show("No video camera is available on this device")
            return
        }
        videoTarget = uri
        launching = true
        runCatching { takeVideo.launch(uri) }.onFailure {
            launching = false
            NcToaster.show("No video camera is available on this device")
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF07040F), Color(0xFF140B26), Color(0xFF1A0D2E))
                )
            )
    ) {
        // Honest capture stage: frame guides + clear action instead of a stock photo or fake zoom.
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp)
                .padding(bottom = 170.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(220.dp)
                    .border(1.5.dp, Color(0x33C4B5FD), RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    tint = Color(0xFFC4B5FD),
                    modifier = Modifier.size(52.dp)
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = if (mode == "Photo") "Take a photo for your status" else "Record a video for your status",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Your camera opens when you tap the shutter. You can caption, trim and choose who sees it before posting.",
                color = Color(0xFFA79DC9),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        // Top bar: real close only (no non-functional flash toggle).
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0xCC1A0D2E))
                    .clickable(enabled = !launching) { requestClose() },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Close, "Close camera", tint = Color.White, modifier = Modifier.size(24.dp)) }
            Text("Camera", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.size(44.dp))
        }

        // Bottom sheet
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0xFF1A0D2E))
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Video", "Photo").forEach { label ->
                    val sel = mode == label
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (sel) Color(0xFFE93A8D) else Color(0xFF2A1A4A))
                            .clickable(enabled = !launching) { mode = label }
                            .padding(horizontal = 22.dp, vertical = 10.dp)
                    ) {
                        Text(
                            label,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (mode == "Photo") "Tap for photo · Hold for video" else "Tap to record video · up to 18s after trim",
                color = Color(0xFFA79DC9),
                fontSize = 12.sp
            )
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Thumbnail -> real device gallery multi-pick
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF2A1A4A))
                        .clickable(enabled = !launching, onClick = onPickFromGallery),
                    contentAlignment = Alignment.Center
                ) {
                    if (lastThumbnailUrl != null) {
                        AsyncImage(
                            lastThumbnailUrl,
                            "Last pick",
                            Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(Icons.Rounded.Collections, "Pick from gallery", tint = Color(0xFFC4B5FD), modifier = Modifier.size(22.dp))
                    }
                }
                // Shutter: tap uses the selected mode, long-press records video.
                Box(
                    Modifier
                        .size(76.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(4.dp, if (launching) Color(0x66FFFFFF) else Color.White, CircleShape)
                        .combinedClickable(
                            enabled = !launching,
                            onClick = { if (mode == "Photo") openPhotoCamera() else openVideoCamera() },
                            onLongClick = { openVideoCamera() }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(if (mode == "Video") RoundedCornerShape(18.dp) else CircleShape)
                            .background(if (mode == "Video") Color(0xFFE93A8D) else Color(0xFFB84DFF))
                    )
                }
                // Text status shortcut (real navigation, replaces the no-op flip button).
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF2A1A4A))
                        .clickable(enabled = !launching, onClick = onOpenText),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Title, "Write a text status", tint = Color.White, modifier = Modifier.size(24.dp)) }
            }
        }
    }
}
