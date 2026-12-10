package com.nchat.app.feature.status

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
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

data class GalleryItem(val uri: String, val isVideo: Boolean = false, val duration: String? = null)

/**
 * Gallery Picker — 1:1 with Gallery Picker.png.
 * Header Recent dropdown, All/Photos/Videos tabs, 3-column grid,
 * numbered selection border, bottom bar with count + thumbnails + arrow.
 * Each screen opens separately; discard shows confirmation.
 */
@Composable
fun GalleryPickerScreen(
    items: List<GalleryItem>,
    onClose: () -> Unit,
    onConfirm: (List<GalleryItem>) -> Unit = {},
) {
    var tab by remember { mutableStateOf("All") }
    var selected by remember { mutableStateOf<List<GalleryItem>>(emptyList()) }
    var discard by remember { mutableStateOf(false) }

    fun requestClose() { if (selected.isNotEmpty()) discard = true else onClose() }
    BackHandler { requestClose() }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Discard selection?") },
            text = { Text("${selected.size} items selected will be cleared.") },
            confirmButton = { TextButton(onClick = { discard = false; onClose() }) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Continue") } }
        )
    }

    val filtered = when (tab) {
        "Photos" -> items.filter { !it.isVideo }
        "Videos" -> items.filter { it.isVideo }
        else -> items
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0F0A1E))) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(36.dp).clip(CircleShape).clickable { requestClose() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.ArrowBack, null, tint = Color.White)
                }
                Text("Recent", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("▼", color = Color(0xFFC4B5FD), fontSize = 12.sp)
            }
            Text("Select", color = Color(0xFFE93A8D), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            listOf("All", "Photos", "Videos").forEach { t ->
                val sel = tab == t
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { tab = t }) {
                    Text(t, color = if (sel) Color.White else Color(0xFF7B70A1), fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
                    if (sel) Box(Modifier.padding(top = 4.dp).height(3.dp).fillMaxWidth().background(Color(0xFFE93A8D), RoundedCornerShape(2.dp)))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(columns = GridCells.Fixed(3), contentPadding = PaddingValues(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
            itemsIndexed(filtered) { _, item ->
                val idx = selected.indexOf(item)
                val isSel = idx >= 0
                Box(
                    Modifier.height(120.dp).border(if (isSel) 3.dp else 0.dp, if (isSel) Color(0xFFE93A8D) else Color.Transparent).clickable {
                        selected = if (isSel) selected - item else selected + item
                    }
                ) {
                    AsyncImage(item.uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (item.isVideo && item.duration != null) {
                        Box(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xAA000000)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(item.duration, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    // checkbox / number
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                            .background(if (isSel) Color(0xFFE93A8D) else Color(0x66000000))
                            .border(1.5.dp, Color.White.copy(0.6f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) { if (isSel) Text("${idx + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
        // Bottom bar
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF1A0D2E)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column { Text("${selected.size} selected", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp); Text("${selected.count { !it.isVideo }} photos", color = Color(0xFFA79DC9), fontSize = 12.sp) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                selected.take(2).forEach { s -> AsyncImage(s.uri, null, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop) }
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(Color(0xFFE93A8D)).clickable(enabled = selected.isNotEmpty()) { onConfirm(selected) },
                    contentAlignment = Alignment.Center
                ) { Text("→", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
