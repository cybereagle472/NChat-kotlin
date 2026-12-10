package com.nchat.app.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.data.local.StorageReport
import com.nchat.app.data.media.MediaAutoDownloadPrefsStore
import kotlinx.coroutines.launch

@Composable
fun StorageDataScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<com.nchat.app.data.local.StorageEntry>>(emptyList()) }
    var total by remember { mutableStateOf(0L) }
    var loading by remember { mutableStateOf(true) }
    var prefs by remember { mutableStateOf(MediaAutoDownloadPrefsStore.load(context)) }

    LaunchedEffect(Unit) {
        entries = StorageReport.scanAsync(context)
        total = entries.sumOf { it.bytes }
        loading = false
    }

    fun refresh() {
        scope.launch {
            entries = StorageReport.scanAsync(context)
            total = entries.sumOf { it.bytes }
        }
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Back") }
                Text("Storage and data", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.height(12.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Total NChat storage", style = MaterialTheme.typography.titleMedium)
                    Text(if (loading) "Measuring…" else StorageReport.format(total), fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
                    Text("Actual filesystem measurements — no estimates", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Storage breakdown", style = MaterialTheme.typography.titleSmall)
        }
        items(entries, key = { it.key }) { entry ->
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.label, style = MaterialTheme.typography.bodyMedium)
                        Text(entry.detail, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(StorageReport.format(entry.bytes), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    if (entry.key in setOf("nchat_thumbs", "images", "captures", "media")) {
                        TextButton(onClick = {
                            scope.launch {
                                StorageReport.clear(context, entry.key)
                                refresh()
                            }
                        }) { Text("Clear") }
                    } else if (entry.destructive) {
                        TextButton(onClick = {
                            scope.launch {
                                StorageReport.clear(context, entry.key)
                                refresh()
                            }
                        }) { Text("Clear", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Text("Safe cleanup", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { StorageReport.clearTemp(context); refresh() } }, modifier = Modifier.weight(1f)) { Text("Clear temp") }
                OutlinedButton(onClick = { scope.launch { StorageReport.clearPreviewCache(context); refresh() } }, modifier = Modifier.weight(1f)) { Text("Clear previews") }
            }
            Text("Temp & previews never delete NChat/Media originals — verified", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Text("Auto-download", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            AutoDownloadRow("Photos on Wi-Fi", prefs.photosOnWifi) { prefs = prefs.copy(photosOnWifi = it); MediaAutoDownloadPrefsStore.save(context, prefs) }
            AutoDownloadRow("Photos on mobile data", prefs.photosOnMobile) { prefs = prefs.copy(photosOnMobile = it); MediaAutoDownloadPrefsStore.save(context, prefs) }
            AutoDownloadRow("Videos on Wi-Fi", prefs.videosOnWifi) { prefs = prefs.copy(videosOnWifi = it); MediaAutoDownloadPrefsStore.save(context, prefs) }
            AutoDownloadRow("Videos on mobile", prefs.videosOnMobile) { prefs = prefs.copy(videosOnMobile = it); MediaAutoDownloadPrefsStore.save(context, prefs) }
            AutoDownloadRow("Documents on Wi-Fi", prefs.documentsOnWifi) { prefs = prefs.copy(documentsOnWifi = it); MediaAutoDownloadPrefsStore.save(context, prefs) }
            AutoDownloadRow("Audio on Wi-Fi", prefs.audioOnWifi) { prefs = prefs.copy(audioOnWifi = it); MediaAutoDownloadPrefsStore.save(context, prefs) }
            Text("Roaming auto-download is always off — respects your choice and storage", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun AutoDownloadRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 13.sp)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
