package com.nchat.app.feature.status

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.nchat.app.core.designsystem.NcToaster
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * FAB → Gallery opens the system picker straight away — no "capture or choose your
 * media" stop in between (WhatsApp's timing). The editor screen appears only when
 * there is something to edit; cancelling the picker stays on the status list.
 *
 * The prepare rules are the composer's own, byte for byte: 18s / 48MB with the same
 * skip toasts, single-flight so a double-tap can never stack two galleries. The
 * composer's auto-open guard (`entry == "gallery" && media.isEmpty()`) stays quiet
 * because the draft is already populated when it mounts.
 */
@Composable
fun rememberStatusGalleryEntry(onAttached: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = StatusComposeSession
    var launching by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 7)
    ) { uris ->
        launching = false
        // Cancelled: stay on the status list — no empty composer ever appears.
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        picking = true
        scope.launch {
            var failed = 0
            val prepared = mutableListOf<PickedStatusMedia>()
            for (uri in uris) {
                when (val result = prepareStatusMedia(context, uri, session.hd)) {
                    is PrepareResult.Ready -> prepared.add(result.media)
                    is PrepareResult.TooLong -> {
                        failed++
                        NcToaster.show("Skipped — status videos are 18s or under (Trim is available per video)")
                    }
                    PrepareResult.TooLarge -> {
                        failed++
                        NcToaster.show("Skipped — that file is over 48MB")
                    }
                    PrepareResult.Unreadable -> failed++
                }
            }
            withContext(Dispatchers.Main) {
                picking = false
                if (prepared.isEmpty()) {
                    if (failed > 0) {
                        NcToaster.show("Nothing could be added — check size (48MiB) / duration (18s)")
                    }
                    // Nothing to edit: never show the empty composer.
                    return@withContext
                }
                prepared.forEach { session.addMedia(it) }
                onAttached()
            }
        }
    }

    return {
        // Single-flight: while a picker is open (or its files are still preparing)
        // further taps are ignored, so a double-tap can never stack two galleries.
        if (!launching && !picking) {
            launching = true
            runCatching {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            }.onFailure {
                launching = false
                NcToaster.show("Gallery not available")
            }
        }
    }
}
