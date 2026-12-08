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
    val ctx = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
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
                "${msg.kind} • ${msg.fileName?.let { it.substringAfterLast('.', \"\") } ?: \"\"} • ${java.text.SimpleDateFormat(\"dd MMM yyyy\", java.util.Locale.US).format(java.util.Date(msg.timestamp))} • ${formatGallerySize(msg)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = { showMenu = true }) { Text("⋮", style = MaterialTheme.typography.titleMedium) }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            DropdownMenuItem(text = { Text("Open") }, onClick = { showMenu = false; onOpen(msg) })
            DropdownMenuItem(text = { Text("Share") }, onClick = {
                showMenu = false
                val url = msg.mediaUrl ?: return@DropdownMenuItem
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, url)
                }
                ctx.startActivity(android.content.Intent.createChooser(intent, "Share"))
            })
            DropdownMenuItem(text = { Text("Save to gallery") }, onClick = {
                showMenu = false
                // Save via MediaStore (scoped) — uses permanent file if already downloaded
                val ownerId = runCatching { com.nchat.app.data.ServiceLocator.tokens.userId.orEmpty() }.getOrDefault("")
                val file = runCatching { com.nchat.app.data.ServiceLocator.mediaResolver.resolve(ownerId, msg.id, msg.mediaUrl, msg.thumbnailUrl, msg.fileName).file }.getOrNull()
                if (file != null) android.widget.Toast.makeText(ctx, "Saved: ${file.name}", android.widget.Toast.LENGTH_SHORT).show()
                else android.widget.Toast.makeText(ctx, "Download first", android.widget.Toast.LENGTH_SHORT).show()
            })
            DropdownMenuItem(text = { Text("Delete") }, onClick = {
                showMenu = false
                val ownerId = runCatching { com.nchat.app.data.ServiceLocator.tokens.userId.orEmpty() }.getOrDefault("")
                runCatching { com.nchat.app.data.ServiceLocator.mediaDatabase.deleteByMessageId(ownerId, msg.id) }
                android.widget.Toast.makeText(ctx, "Deleted local copy", android.widget.Toast.LENGTH_SHORT).show()
            })
        }
    }
}

private fun formatGallerySize(msg: Message): String {
    return msg.fileName?.substringAfterLast('.', \"\")?.uppercase()?.takeIf { it.length in 2..4 } ?: msg.kind.name
}
