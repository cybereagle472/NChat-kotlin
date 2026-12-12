package com.nchat.app.feature.status

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.util.MediaPreparer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Screen 1 of the media flow — capture or pick, then arrange.
 *
 * The picks live in [StatusComposeSession] so this editor and the preview are
 * separate screens: change the caption, swap an item, trim a video, then Next
 * for the full-screen preview. Close discards (with a confirm once there is
 * something to lose); the system back keeps the picks. Camera permission is
 * requested with the action that was actually asked for, videos are re-encoded
 * like single picks, and Retake returns to whichever recorder was last used.
 */
@Composable
fun StatusMediaComposeScreen(
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = StatusComposeSession

    var preparing by remember { mutableStateOf(false) }
    var galleryPicking by remember { mutableStateOf(false) }
    var showTrimOffer by remember { mutableStateOf(false) }
    var pendingTrimUri by remember { mutableStateOf<Uri?>(null) }
    var pendingTrimDuration by remember { mutableStateOf(0L) }
    var showPhotoEditor by remember { mutableStateOf(false) }
    var showVideoEditor by remember { mutableStateOf(false) }
    var statusEditBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var mediaSourceUri by remember { mutableStateOf<Uri?>(null) }
    var showAudiencePicker by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    /** The capture that is waiting on the permission answer (photo or video). */
    var pendingCameraAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val current = session.current

    // ---------------------------------------------------------------- prepare

    fun replaceCurrent(item: PickedStatusMedia) {
        if (session.currentIndex in session.media.indices) session.media[session.currentIndex] = item
        else session.addMedia(item)
    }

    fun prepareFromEditedBitmap(bmp: android.graphics.Bitmap, hd: Boolean) {
        scope.launch {
            val quality = if (hd) 92 else 88
            val bytes = withContext(Dispatchers.IO) {
                runCatching { com.nchat.app.feature.media.editor.bitmapToJpeg(bmp, quality = quality) }.getOrNull()
            } ?: return@launch
            val thumb = withContext(Dispatchers.IO) {
                runCatching { MediaPreparer.prepareFromBytes(context, bytes, "status.jpg", hd = hd) }.getOrNull()
            }
            replaceCurrent(
                PickedStatusMedia(
                    bytes = bytes,
                    mimeType = thumb?.mimeType ?: "image/jpeg",
                    fileName = thumb?.fileName ?: "status.jpg",
                    isVideo = false,
                    durationMs = 0L,
                    preview = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap(),
                    thumbnailBytes = thumb?.thumbnail ?: bytes
                )
            )
            NcToaster.show("Photo edited")
        }
    }

    fun prepareEditedVideo(uri: Uri) {
        scope.launch {
            val dur = withContext(Dispatchers.IO) {
                runCatching { videoDurationMs(context, uri) }.getOrNull() ?: 0L
            }
            if (dur > MAX_VIDEO_STATUS_MS) { NcToaster.show("Trimmed video still over 18 seconds"); return@launch }
            val raw = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (raw == null || raw.size > MAX_STATUS_BYTES) { NcToaster.show("Edited video too large"); return@launch }
            val poster = withContext(Dispatchers.IO) { MediaPreparer.videoPoster(context, uri) }
            val frame = withContext(Dispatchers.IO) { videoFrame(context, uri) }
            replaceCurrent(
                PickedStatusMedia(
                    bytes = raw,
                    mimeType = "video/mp4",
                    fileName = "status.mp4",
                    isVideo = true,
                    durationMs = dur,
                    preview = frame,
                    thumbnailBytes = poster,
                    sourceUri = uri
                )
            )
            mediaSourceUri = uri
            NcToaster.show("Video edited")
        }
    }

    fun prepare(uri: Uri) {
        preparing = true
        scope.launch {
            val result = prepareStatusMedia(context, uri, session.hd)
            preparing = false
            when (result) {
                is PrepareResult.Ready -> session.addMedia(result.media)
                is PrepareResult.TooLong -> {
                    pendingTrimUri = uri
                    pendingTrimDuration = result.durationMs
                    showTrimOffer = true
                }
                PrepareResult.TooLarge -> NcToaster.show("That file is over 48MB — try a smaller photo or shorter video")
                PrepareResult.Unreadable -> NcToaster.show("Couldn't read that file")
            }
        }
    }

    // ----------------------------------------------------------------- launchers

    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    var videoTarget by remember { mutableStateOf<Uri?>(null) }

    val cameraCapture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = cameraTarget
        if (captured && uri != null) prepare(uri) else NcToaster.show("No photo taken")
    }
    val videoCapture = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { captured ->
        val uri = videoTarget
        if (captured && uri != null) prepare(uri) else NcToaster.show("No video taken")
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
        val action = pendingCameraAction
        pendingCameraAction = null
        if (granted && action != null) action()
        else if (!granted) NcToaster.show("Camera permission is needed to take a photo or video")
    }

    val galleryMultiPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 7)
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        galleryPicking = true
        scope.launch {
            var failed = 0
            val prepared = mutableListOf<PickedStatusMedia>()
            for (uri in uris) {
                when (val result = prepareStatusMedia(context, uri, session.hd)) {
                    is PrepareResult.Ready -> prepared.add(result.media)
                    is PrepareResult.TooLong -> { failed++; NcToaster.show("Skipped — status videos are 18s or under (Trim is available per video)") }
                    PrepareResult.TooLarge -> { failed++; NcToaster.show("Skipped — that file is over 48MB") }
                    PrepareResult.Unreadable -> failed++
                }
            }
            withContext(Dispatchers.Main) {
                galleryPicking = false
                prepared.forEach { session.addMedia(it) }
                if (prepared.isEmpty() && failed > 0) NcToaster.show("Nothing could be added — check size (48MiB) / duration (18s)")
            }
        }
    }

    fun takePhoto() {
        val directory = java.io.File(context.cacheDir, "captures").apply { mkdirs() }
        val target = java.io.File(directory, "status_${System.currentTimeMillis()}.jpg")
        val uri = runCatching { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target) }.getOrNull()
        if (uri == null) { NcToaster.show("The camera is not available on this device"); return }
        cameraTarget = uri
        session.lastCameraVideo = false
        runCatching { cameraCapture.launch(uri) }.onFailure { NcToaster.show("The camera is not available on this device") }
    }

    fun takeVideo() {
        val directory = java.io.File(context.cacheDir, "captures").apply { mkdirs() }
        val target = java.io.File(directory, "status_${System.currentTimeMillis()}.mp4")
        val uri = runCatching { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target) }.getOrNull()
        if (uri == null) { NcToaster.show("Video capture not available"); return }
        videoTarget = uri
        session.lastCameraVideo = true
        runCatching { videoCapture.launch(uri) }.onFailure { NcToaster.show("Video capture not available") }
    }

    /** Ask for the camera, remembering which capture was asked for (fix: not always photo). */
    fun withCameraPermission(action: () -> Unit) {
        if (hasCameraPermission) { action(); return }
        pendingCameraAction = action
        cameraPermission.launch(android.Manifest.permission.CAMERA)
    }

    /** Ordered multi-pick — every item goes through the same prepare rules. */
    fun launchGalleryMulti() {
        runCatching {
            galleryMultiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }.onFailure { NcToaster.show("Gallery not available") }
    }

    // Auto-open the picker when the gallery entry is used and nothing is picked yet.
    LaunchedEffect(Unit) {
        if (session.entry == "gallery" && session.media.isEmpty() && !galleryPicking) launchGalleryMulti()
    }

    fun discard() {
        session.discardMedia()
        onBack()
    }

    // ------------------------------------------------------------------- layout

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B1220))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header: close / title / audience / Next
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NcSpace.md, vertical = NcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x1AFFFFFF))
                        .clickable {
                            if (session.media.isEmpty()) discard() else showDiscardConfirm = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Discard", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Text("New status", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0x1AFFFFFF))
                        .clickable { showAudiencePicker = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Text(
                            text = when (session.privacy) {
                                "contacts_except" -> "Except ${session.audienceIds.size}"
                                "only_share_with" -> "Only ${session.audienceIds.size}"
                                else -> "All friends"
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                NextButton(enabled = session.media.isNotEmpty() && !preparing, onClick = onNext)
            }

            // Preview box — what will post, per pick
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 300.dp, max = 520.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF1E293B), Color(0xFF0F172A))))
                    .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (current == null) {
                    // Empty state — capture or pick, nothing can post until there is media.
                    Column(
                        modifier = Modifier.fillMaxSize().padding(18.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (!hasCameraPermission) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = Color(0x99FFFFFF), modifier = Modifier.size(48.dp))
                            Text("Camera permission needed", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                            Text("Tap Allow to capture photo or video", color = Color(0x99FFFFFF), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            Box(
                                modifier = Modifier
                                    .padding(top = 14.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(Brush.linearGradient(NcTheme.extra.brandGradient))
                                    .clickable { withCameraPermission { takePhoto() } }
                                    .padding(horizontal = 18.dp, vertical = 10.dp)
                            ) { Text("Allow camera", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        } else {
                            Icon(Icons.Rounded.Collections, contentDescription = null, tint = Color(0x99FFFFFF), modifier = Modifier.size(48.dp))
                            Text("Capture or choose your media", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                            Text("Photos, videos or mixed — up to 7 in order · video 18s max", color = Color(0x99FFFFFF), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                            Row(modifier = Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MediaEntryButton(Icons.Rounded.CameraAlt, "Photo") { withCameraPermission { takePhoto() } }
                                MediaEntryButton(Icons.Rounded.Videocam, "Video") { withCameraPermission { takeVideo() } }
                                MediaEntryButton(Icons.Rounded.Collections, "Gallery") { launchGalleryMulti() }
                            }
                        }
                    }
                } else {
                    val picked = current!!
                    if (picked.isVideo && picked.sourceUri != null) {
                        StatusPreviewVideo(
                            uri = picked.sourceUri!!,
                            durationMs = picked.durationMs,
                            onTrim = {
                                showVideoEditor = true
                                pendingTrimDuration = picked.durationMs
                                mediaSourceUri = picked.sourceUri
                            },
                            muted = picked.muted,
                            onMutedChange = { mutedNow -> replaceCurrent(picked.copy(muted = mutedNow)) }
                        )
                    } else if (picked.preview != null) {
                        Image(
                            bitmap = picked.preview!!,
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Text(
                        text = buildString {
                            append(if (picked.isVideo) "Video" else "Photo")
                            if (picked.isVideo && picked.durationMs > 0) { append(" · "); append(formatDuration(picked.durationMs)) }
                            val sizeMb = picked.bytes.size / (1024 * 1024.0)
                            if (sizeMb >= 0.1) append(" · %.1f MB".format(sizeMb))
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(NcSpace.sm)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0x99000000))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                    // Edit — pencil over the preview
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(NcSpace.sm)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF7C3AED))
                            .clickable(enabled = !preparing) {
                                if (picked.isVideo) {
                                    val src = mediaSourceUri ?: picked.sourceUri
                                    if (src != null) {
                                        mediaSourceUri = src
                                        pendingTrimDuration = 0L
                                        showVideoEditor = true
                                    } else {
                                        scope.launch(Dispatchers.IO) {
                                            val tmp = java.io.File(context.cacheDir, "status-edit-${System.nanoTime()}.mp4").also { it.writeBytes(picked.bytes) }
                                            val u = runCatching { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", tmp) }.getOrNull()
                                            withContext(Dispatchers.Main) {
                                                if (u == null) NcToaster.show("Couldn't open for editing")
                                                else { mediaSourceUri = u; pendingTrimDuration = 0L; showVideoEditor = true }
                                            }
                                        }
                                    }
                                } else {
                                    scope.launch(Dispatchers.IO) {
                                        val bmp = android.graphics.BitmapFactory.decodeByteArray(picked.bytes, 0, picked.bytes.size)
                                        withContext(Dispatchers.Main) {
                                            if (bmp == null) NcToaster.show("Couldn't open for editing")
                                            else { statusEditBitmap = bmp; showPhotoEditor = true }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = Color.White, modifier = Modifier.size(16.dp)) }
                    // Remove this pick
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = NcSpace.sm, end = 44.dp)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(0x99000000))
                            .clickable { session.removeMediaAt(session.currentIndex) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remove the chosen ${if (picked.isVideo) "video" else "photo"}",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // Ordered strip of picks — tap to preview each one
            if (session.media.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(72.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(session.media.size) { idx ->
                        val item = session.media[idx]
                        val selected = idx == session.currentIndex
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(if (selected) 2.dp else 1.dp, if (selected) Color(0xFF7C3AED) else Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                                .clickable { session.currentIndex = idx }
                        ) {
                            if (item.preview != null) {
                                Image(bitmap = item.preview, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF1E293B)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Image, contentDescription = null, tint = Color(0x66FFFFFF), modifier = Modifier.size(18.dp))
                                }
                            }
                            if (item.isVideo) {
                                Box(modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                                    Text(formatDuration(item.durationMs), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            Text(
                                "${idx + 1}",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(4.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) Color(0xFF7C3AED) else Color(0x66000000))
                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    "${session.media.size} selected · tap to preview · ordered",
                    color = Color(0x66FFFFFF),
                    fontSize = 10.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    textAlign = TextAlign.Center
                )
            }

            // HD toggle for photos (re-prepares the current pick)
            if (current != null && current?.isVideo == false) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        if (session.hd) "HD 2800 · 92% · high-res" else "Standard 1600 · 85% · smart <200KB skip",
                        color = Color(0x66FFFFFF),
                        fontSize = 10.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (session.hd) Brush.linearGradient(NcTheme.extra.brandGradient) else Brush.linearGradient(listOf(Color(0x22FFFFFF), Color(0x22FFFFFF))))
                            .clickable {
                                session.hd = !session.hd
                                val src = mediaSourceUri ?: current?.sourceUri
                                if (src != null) { preparing = true; prepare(src) }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) { Text(if (session.hd) "HD ON" else "HD OFF", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                }
            }

            // Caption for this post
            if (current != null) {
                BasicTextField(
                    value = session.caption,
                    onValueChange = { if (it.length <= MAX_STATUS_TEXT) session.caption = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = NcSpace.sm)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x1AFFFFFF))
                        .padding(horizontal = NcSpace.md, vertical = NcSpace.sm),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                    cursorBrush = SolidColor(Color.White),
                    maxLines = 3,
                    decorationBox = { inner ->
                        if (session.caption.isEmpty()) Text("Add a caption…", color = Color(0x99FFFFFF), fontSize = 13.sp)
                        inner()
                    }
                )
            }

            // Action row: capture, gallery, retake, remove-all
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ComposerAction(icon = Icons.Rounded.CameraAlt, label = "Photo", enabled = !preparing && !galleryPicking, onClick = { withCameraPermission { takePhoto() } })
                ComposerAction(icon = Icons.Rounded.Videocam, label = "Video ≤18s", enabled = !preparing && !galleryPicking, onClick = { withCameraPermission { takeVideo() } })
                ComposerAction(
                    icon = Icons.Rounded.Collections,
                    label = if (session.media.isEmpty()) "Pick up to 7" else "Change",
                    enabled = !preparing && !galleryPicking,
                    onClick = { launchGalleryMulti() }
                )
                if (current != null && session.lastCameraVideo) {
                    ComposerAction(icon = Icons.Rounded.Refresh, label = "Retake", enabled = !preparing, onClick = {
                        session.removeMediaAt(session.currentIndex)
                        // Retake goes back to whichever recorder was last used, not always photo.
                        withCameraPermission { if (session.lastCameraVideo) takeVideo() else takePhoto() }
                    })
                }
                if (session.media.isNotEmpty()) {
                    ComposerAction(icon = Icons.Rounded.DeleteOutline, label = "Remove all", enabled = !preparing, onClick = { session.discardMedia() })
                }
            }
            Text(
                "Photo · Video max 18s · retake before Next",
                color = Color(0x66FFFFFF),
                fontSize = 10.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                textAlign = TextAlign.Center
            )

            if (preparing || galleryPicking) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    Text(
                        text = if (galleryPicking) "Preparing selected…" else "Preparing…",
                        color = Color(0xCCFFFFFF),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(NcSpace.sm))
        }

        // ---------------------------------------------------------------- dialogs

        if (showPhotoEditor && statusEditBitmap != null) {
            com.nchat.app.feature.media.editor.PhotoEditorDialog(
                source = statusEditBitmap!!,
                onDone = { edited, hd -> prepareFromEditedBitmap(edited, hd) },
                onDismiss = { showPhotoEditor = false }
            )
        }
        if (showVideoEditor && mediaSourceUri != null) {
            com.nchat.app.feature.media.editor.VideoEditorDialog(
                uri = mediaSourceUri!!,
                durationMs = pendingTrimDuration.takeIf { it > 0 } ?: current?.durationMs ?: 0L,
                maxDurationMs = if (pendingTrimDuration > 0) MAX_VIDEO_STATUS_MS else 0L,
                onDone = { exportedUri, _, _, _, _, _ -> prepareEditedVideo(exportedUri) },
                onDismiss = { showVideoEditor = false; pendingTrimDuration = 0L }
            )
        }
        if (showTrimOffer && pendingTrimUri != null) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showTrimOffer = false },
                title = { Text("Video too long", color = Color.White) },
                text = { Text("This video is ${formatDuration(pendingTrimDuration)} — status videos can be up to 18 seconds. Trim it now?", color = Color(0xCCFFFFFF)) },
                containerColor = Color(0xFF111827),
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = {
                        val uri = pendingTrimUri
                        showTrimOffer = false
                        if (uri != null) {
                            mediaSourceUri = uri
                            showVideoEditor = true
                        }
                    }) { Text("Trim", color = Color(0xFF7C3AED)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { showTrimOffer = false; NcToaster.show("Please pick a shorter video") }) { Text("Cancel", color = Color(0x99FFFFFF)) }
                }
            )
        }
        if (showAudiencePicker) {
            StatusAudiencePicker(
                privacy = session.privacy,
                audienceIds = session.audienceIds,
                onPrivacyChange = { value -> session.privacy = value },
                onAudienceChange = { value -> session.audienceIds = value },
                onDismiss = { showAudiencePicker = false }
            )
        }
        if (showDiscardConfirm) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { showDiscardConfirm = false },
                title = { Text("Discard this status?", color = Color.White) },
                text = { Text("Your picks and caption will be thrown away.", color = Color(0xCCFFFFFF)) },
                containerColor = Color(0xFF111827),
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { showDiscardConfirm = false; discard() }) { Text("Discard", color = Color(0xFFF87171)) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { showDiscardConfirm = false }) { Text("Keep", color = Color(0x99FFFFFF)) }
                }
            )
        }
    }
}

/** One entry button of the empty capture state. */
@Composable
private fun MediaEntryButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x1AFFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The pill action under the editor (Photo / Video / Change / Retake / Remove all). */
@Composable
private fun ComposerAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(if (enabled) Color(0x22FFFFFF) else Color(0x12FFFFFF))
            .border(1.dp, if (enabled) Color(0x30FFFFFF) else Color(0x18FFFFFF), RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) Color.White else Color(0x66FFFFFF), modifier = Modifier.size(16.dp))
        Text(label, color = if (enabled) Color.White else Color(0x66FFFFFF), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
