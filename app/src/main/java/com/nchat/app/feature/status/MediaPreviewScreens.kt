package com.nchat.app.feature.status

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Pause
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
 * Photo Preview — 1:1 with Photo Preview.png.
 * Full image, X top-left, right vertical tools Crop/Text/Draw/Sticker,
 * bottom caption + Status pill + send.
 */
@Composable
fun PhotoPreviewScreen(
    photoUrl: String,
    caption: String = "",
    onCaptionChange: (String) -> Unit = {},
    onClose: () -> Unit,
    onSend: (String) -> Unit = {},
) {
    var discard by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(caption) }
    fun reqClose() { if (text.isNotEmpty()) discard = true else onClose() }
    BackHandler { reqClose() }
    if (discard) ConfirmDiscardDiscardContinue(onDiscard = { discard = false; onClose() }, onContinue = { discard = false })

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(photoUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xCC1A0D2E)).clickable { reqClose() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, null, tint = Color.White)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.End) {
                listOf("Crop", "Text", "Draw", "Sticker").forEach { label ->
                    Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xCC1A0D2E)).clickable {}.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xFF1A0D2E)).padding(12.dp)) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color(0xFF2A1A4A)).padding(horizontal = 16.dp, vertical = 12.dp)
            ) { Text(if (text.isEmpty()) "Add a caption..." else text, color = if (text.isEmpty()) Color(0xFFA79DC9) else Color.White, fontSize = 14.sp) }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("●  Status · My contacts", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0xFFE93A8D)).clickable { onSend(text) }, contentAlignment = Alignment.Center) {
                    Text("→", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Video Preview — 1:1 with Video Preview.png.
 * Top X / duration / mute, center pause, bottom trim timeline + caption + send.
 */
@Composable
fun VideoPreviewScreen(
    videoUrl: String,
    duration: String = "0:24",
    caption: String = "",
    onClose: () -> Unit,
    onSend: (String) -> Unit = {},
) {
    var discard by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(caption) }
    fun reqClose() { discard = true } // video always confirm
    BackHandler { reqClose() }
    if (discard) ConfirmDiscardDiscardContinue(onDiscard = { discard = false; onClose() }, onContinue = { discard = false })

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(videoUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        // Top
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xCC1A0D2E)).clickable { reqClose() }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, null, tint = Color.White) }
            Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xCC1A0D2E)).padding(horizontal = 18.dp, vertical = 8.dp)) { Text(duration, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xCC1A0D2E)).clickable {}, contentAlignment = Alignment.Center) { Text("🔇", fontSize = 16.sp) }
        }
        // Center pause
        Box(Modifier.align(Alignment.Center).size(72.dp).clip(CircleShape).background(Color(0xCC1A0D2E)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Pause, null, tint = Color.White, modifier = Modifier.size(40.dp))
        }
        // Bottom
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xFF1A0D2E)).padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Trim video", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Max 30 seconds", color = Color(0xFFA79DC9), fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
            // Filmstrip placeholder
            Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A1A4A))) {
                Row(Modifier.fillMaxSize()) { repeat(7) { Box(Modifier.weight(1f).background(Color(0x33FFFFFF))) } }
                Box(Modifier.fillMaxSize().padding(2.dp).background(Color.Transparent))
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text("0:00", color = Color(0xFFA79DC9), fontSize = 11.sp); Text(duration, color = Color(0xFFA79DC9), fontSize = 11.sp) }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(Color(0xFF2A1A4A)).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(if (text.isEmpty()) "Add a caption..." else text, color = if (text.isEmpty()) Color(0xFFA79DC9) else Color.White, fontSize = 13.sp)
                }
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0xFFE93A8D)).clickable { onSend(text) }, contentAlignment = Alignment.Center) {
                    Text("→", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text("Status · My contacts", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun ConfirmDiscardDiscardContinue(onDiscard: () -> Unit, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = onContinue,
        title = { Text("Discard?") },
        text = { Text("Your changes will be lost.") },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Discard", color = Color(0xFFDC2626)) } },
        dismissButton = { TextButton(onClick = onContinue) { Text("Continue") } }
    )
}
