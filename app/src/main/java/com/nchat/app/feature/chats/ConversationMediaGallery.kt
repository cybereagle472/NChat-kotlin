package com.nchat.app.feature.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.nchat.app.data.model.Message
import com.nchat.app.data.model.MessageKind
import java.io.File

enum class GalleryTab(val label: String) { Media("Media"), Documents("Documents"), Links("Links"), Audio("Audio") }

@Composable
fun ConversationMediaGallery(
    messages: List<Message>,
    onBack: () -> Unit,
    onOpenMessage: (Message) -> Unit
) {
    var tab by remember { mutableStateOf(GalleryTab.Media) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Back") }
            Text("Media, links and docs", style = MaterialTheme.typography.titleMedium)
        }
        TabRow(selectedTabIndex = tab.ordinal) {
            GalleryTab.entries.forEach { t ->
                Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) })
            }
        }
        val filtered = remember(messages, tab) {
            messages.filter {
                when (tab) {
                    GalleryTab.Media -> it.kind in setOf(MessageKind.Photo, MessageKind.Video) && !it.deleted
                    GalleryTab.Documents -> it.kind == MessageKind.Document && !it.deleted
                    GalleryTab.Links -> it.text.contains("http", true) && !it.deleted
                    GalleryTab.Audio -> it.kind == MessageKind.Voice && !it.deleted
                }
            }
        }
        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No ${tab.label.lowercase()} yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(filtered, key = { it.id }) { msg ->
                    GalleryRow(msg, onOpenMessage)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun GalleryRow(msg: Message, onOpen: (Message) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onOpen(msg) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            msg.mediaUrl != null || msg.thumbnailUrl != null -> AsyncImage(
                model = msg.thumbnailUrl ?: msg.mediaUrl,
                contentDescription = null,
                modifier = Modifier.size(48.dp)
            )
            else -> Icon(
                when (msg.kind) {
                    MessageKind.Document -> Icons.Rounded.Description
                    MessageKind.Voice -> Icons.Rounded.MusicNote
                    else -> Icons.Rounded.Link
                },
                contentDescription = null,
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(msg.fileName ?: msg.text.take(40), maxLines = 1)
            Text(
                "${msg.kind} • ${java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date(msg.timestamp))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
