package com.nchat.app.feature.status

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nchat.app.core.designsystem.NcToaster

/**
 * Gallery Picker — keeps the dark violet header, All/Photos/Videos tabs, 3-column grid with
 * numbered selection badges and bottom count + pink arrow, backed by real fresh device picks.
 *
 * Up to [STATUS_MAX_PICKS] items are kept in pick order; each becomes its own status update.
 * Already-posted `http(s)` status URLs are never offered or accepted here.
 */
@Composable
fun GalleryPickerScreen(
    initialSelected: List<StatusPick> = emptyList(),
    initialTab: String = "All",
    onClose: () -> Unit,
    onConfirm: (List<StatusPick>) -> Unit = {}
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    var selected by remember { mutableStateOf(initialSelected.take(STATUS_MAX_PICKS)) }
    var discard by remember { mutableStateOf(false) }
    var autoLaunched by rememberSaveable { mutableStateOf(false) }

    fun requestClose() {
        if (selected.isNotEmpty()) discard = true else onClose()
    }
    BackHandler { requestClose() }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Discard selection?") },
            text = {
                Text(
                    "${selected.size} selected update${if (selected.size == 1) "" else "s"} will be cleared.",
                    color = Color(0xFF94A3B8)
                )
            },
            confirmButton = {
                TextButton(onClick = { discard = false; selected = emptyList(); onClose() }) {
                    Text("Discard", color = Color(0xFFDC2626))
                }
            },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep selecting") } }
        )
    }

    fun classify(uris: List<Uri>): Pair<List<String>, Set<String>> {
        val videos = uris.mapNotNull { uri ->
            val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
            uri.toString().takeIf { mime?.startsWith("video/") == true }
        }.toSet()
        return uris.map { it.toString() } to videos
    }

    fun mergeUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val (strings, detectedVideos) = classify(uris)
        val existingVideos = selected.filter { it.isVideo }.map { it.uri }.toSet()
        val allowed = when (tab) {
            "Photos" -> strings.filterNot { it in detectedVideos }
            "Videos" -> strings.filter { it in detectedVideos }
            else -> strings
        }
        if (allowed.isEmpty()) {
            NcToaster.show(if (tab == "Videos") "Pick a video file" else "Pick a photo")
            return
        }
        val merged = sanitizeStatusPicks(
            selected.map { it.uri } + allowed,
            videoUris = existingVideos + detectedVideos
        )
        if (merged.size < selected.size + allowed.distinct().size && merged.size == STATUS_MAX_PICKS) {
            NcToaster.show("Up to $STATUS_MAX_PICKS updates at a time")
        }
        selected = merged
    }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(STATUS_MAX_PICKS)
    ) { uris -> mergeUris(uris) }

    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris -> mergeUris(uris) }

    fun openPicker() {
        if (selected.size >= STATUS_MAX_PICKS) {
            NcToaster.show("Up to $STATUS_MAX_PICKS updates at a time")
            return
        }
        val mediaType = when (tab) {
            "Photos" -> ActivityResultContracts.PickVisualMedia.ImageOnly
            "Videos" -> ActivityResultContracts.PickVisualMedia.VideoOnly
            else -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
        }
        val mime = when (tab) {
            "Photos" -> "image/*"
            "Videos" -> "video/*"
            else -> "*/*"
        }
        runCatching {
            if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
                photoPicker.launch(PickVisualMediaRequest(mediaType))
            } else {
                documentPicker.launch(mime)
            }
        }.onFailure {
            runCatching { documentPicker.launch(mime) }.onFailure {
                NcToaster.show("No gallery picker is available on this device")
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!autoLaunched && selected.isEmpty()) {
            autoLaunched = true
            openPicker()
        }
    }

    val shown = when (tab) {
        "Photos" -> selected.filter { !it.isVideo }
        "Videos" -> selected.filter { it.isVideo }
        else -> selected
    }
    val photoCount = selected.count { !it.isVideo }
    val videoCount = selected.count { it.isVideo }

    Column(Modifier.fillMaxSize().background(Color(0xFF0F0A1E))) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).clickable { requestClose() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ArrowBack, "Close gallery", tint = Color.White)
                }
                Text("Gallery", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("${selected.size}/$STATUS_MAX_PICKS", color = Color(0xFFC4B5FD), fontSize = 12.sp)
            }
            Text(
                "Add",
                color = if (selected.size < STATUS_MAX_PICKS) Color(0xFFE93A8D) else Color(0xFF7B70A1),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = selected.size < STATUS_MAX_PICKS) { openPicker() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            listOf("All", "Photos", "Videos").forEach { t ->
                val sel = tab == t
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { tab = t }) {
                    Text(
                        t,
                        color = if (sel) Color.White else Color(0xFF7B70A1),
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 14.sp
                    )
                    if (sel) Box(Modifier.padding(top = 4.dp).height(3.dp).fillMaxWidth().background(Color(0xFFE93A8D), RoundedCornerShape(2.dp)))
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (selected.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2A1A4A))
                        .clickable { openPicker() },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Collections, null, tint = Color(0xFFC4B5FD), modifier = Modifier.size(30.dp)) }
                Spacer(Modifier.height(14.dp))
                Text("Choose photos or videos", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Pick up to $STATUS_MAX_PICKS items from this device. Each is posted as its own 24-hour update.",
                    color = Color(0xFFA79DC9),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
                TextButton(onClick = { openPicker() }) { Text("Open device picker", color = Color(0xFFE93A8D)) }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (selected.size < STATUS_MAX_PICKS) {
                    item(key = "add-more") {
                        Box(
                            Modifier
                                .aspectRatio(1f)
                                .background(Color(0xFF1A0D2E))
                                .clickable { openPicker() },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.Add, "Add more", tint = Color(0xFFE93A8D), modifier = Modifier.size(26.dp))
                                Text("Add", color = Color(0xFFC4B5FD), fontSize = 11.sp)
                            }
                        }
                    }
                }
                itemsIndexed(shown, key = { _, pick -> pick.uri }) { _, pick ->
                    val order = selected.indexOfFirst { it.uri == pick.uri } + 1
                    Box(
                        Modifier
                            .aspectRatio(1f)
                            .border(3.dp, Color(0xFFE93A8D))
                            .clickable { selected = selected.filterNot { it.uri == pick.uri } }
                    ) {
                        AsyncImage(pick.uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (pick.isVideo) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xAA000000)),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.PlayArrow, "Video", tint = Color.White, modifier = Modifier.size(14.dp)) }
                        }
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFE93A8D))
                                .border(1.5.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (order > 0) Text("$order", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Color(0xAA000000)),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.Close, "Remove", tint = Color.White, modifier = Modifier.size(12.dp)) }
                    }
                }
            }
        }

        // Bottom bar: real count + thumbnails + confirm into Preview.
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xFF1A0D2E))
                .navigationBarsPadding()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("${selected.size} of $STATUS_MAX_PICKS selected", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    buildString {
                        append("$photoCount photo${if (photoCount == 1) "" else "s"}")
                        append(" · ")
                        append("$videoCount video${if (videoCount == 1) "" else "s"}")
                    },
                    color = Color(0xFFA79DC9),
                    fontSize = 12.sp
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                selected.take(3).forEach { pick ->
                    AsyncImage(
                        pick.uri,
                        null,
                        Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(if (selected.isEmpty()) Color(0x55E93A8D) else Color(0xFFE93A8D))
                        .clickable(enabled = selected.isNotEmpty()) { onConfirm(selected) },
                    contentAlignment = Alignment.Center
                ) { Text("→", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
