package com.nchat.app.feature.status

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.data.model.Friend
import com.nchat.app.data.repository.StatusPost

/**
 * Text Status editor — 1:1 with Text Status.png.
 *
 * Full-screen purple→magenta gradient, centered white editable text with
 * blinking cursor, placeholder "Tap to edit your text", 4 fonts
 * (Sans/Serif/Script/Bold), 7 background colors, bottom
 * "Status (Contacts)" pill + white send FAB.
 *
 * Lifecycle is fully reliable: validation, loading, progress, error preserve,
 * offline handling via repository, discard confirmation.
 */
private val TextBackgrounds = listOf(
    BackgroundOption("#7C5CFF", Color(0xFF7C5CFF)),   // violet
    BackgroundOption("#E93A8D", Color(0xFFE93A8D)),   // hot pink (default selected in ref)
    BackgroundOption("#3B2BB8", Color(0xFF3B2BB8)),   // deep indigo
    BackgroundOption("#C06EB5", Color(0xFFC06EB5)),   // muted rose
    BackgroundOption("#1A1033", Color(0xFF1A1033)),   // near-black navy
    BackgroundOption("#D99FCF", Color(0xFFD99FCF)),   // soft pink
    BackgroundOption("#8A8DFF", Color(0xFF8A8DFF)),   // lavender
)

private data class BackgroundOption(val hex: String, val color: Color)

private enum class TextFont(val label: String, val family: FontFamily, val weight: FontWeight = FontWeight.Normal) {
    Sans("Sans", FontFamily.SansSerif),
    Serif("Serif", FontFamily.Serif),
    Script("Script", FontFamily.Cursive),
    Bold("Bold", FontFamily.SansSerif, FontWeight.Bold)
}

@Composable
fun TextStatusEditor(
    postState: StatusPost = StatusPost.Idle,
    friends: List<Friend> = emptyList(),
    initialAudience: StatusAudience = StatusAudience(),
    onAudienceChange: (StatusAudience) -> Unit = {},
    onPost: (text: String, backgroundHex: String, font: String, privacy: String, audienceIds: List<String>) -> Unit = { _, _, _, _, _ -> },
    onClose: () -> Unit,
    onClearError: () -> Unit = {}
) {
    var text by remember { mutableStateOf("") }
    var background by remember { mutableStateOf(TextBackgrounds[1]) } // pink selected in reference
    var font by remember { mutableStateOf(TextFont.Sans) }
    val friendIds = remember(friends) { selectableStatusFriends(friends).map { it.id }.toSet() }
    var audience by remember { mutableStateOf(initialAudience.normalized(friendIds)) }
    var showDiscard by remember { mutableStateOf(false) }
    var showAudience by remember { mutableStateOf(false) }

    val busy = postState is StatusPost.Busy
    val failure = (postState as? StatusPost.Failed)?.message
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(friendIds) { audience = audience.normalized(friendIds) }

    // Busy -> Idle means the server accepted the update; a failure keeps text, colour and font.
    var wasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(postState) {
        when (postState) {
            is StatusPost.Busy -> wasBusy = true
            is StatusPost.Idle -> if (wasBusy) {
                wasBusy = false
                onClose()
            }
            is StatusPost.Failed -> wasBusy = false
        }
    }

    val hasContent = text.trim().isNotEmpty()

    fun requestClose() {
        if (hasContent && !busy) showDiscard = true else onClose()
    }

    BackHandler(enabled = true) { requestClose() }

    // Discard confirmation — required by spec
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("Discard text status?") },
            text = { Text("Your text and edits will be lost. This cannot be undone.", color = Color(0xFF64748B)) },
            confirmButton = {
                TextButton(onClick = { showDiscard = false; onClose() }) {
                    Text("Discard", color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) {
                    Text("Keep editing", fontWeight = FontWeight.SemiBold)
                }
            }
        )
    }

    // Reference violet -> magenta shape, tinted by the chosen swatch so palette taps are visible
    // while typing as well as in the posted update's background_color.
    val gradient = Brush.verticalGradient(
        colors = listOf(
            lerp(Color(0xFF6D28D9), background.color, 0.55f),
            lerp(Color(0xFF7C3AED), background.color, 0.80f),
            background.color,
            lerp(background.color, Color(0xFFE93A8D), 0.35f),
            lerp(background.color, Color(0xFF1A1033), 0.35f)
        ),
        startY = 0f,
        endY = 1200f
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(gradient)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // ── Top bar: X · Aa + palette ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(enabled = !busy) { requestClose() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // Aa font toggle
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable { font = nextFont(font) },
                    contentAlignment = Alignment.Center
                ) {
                    Text("Aa", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                // Background palette toggle
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable { background = nextBackground(background) },
                    contentAlignment = Alignment.Center
                ) {
                    // 3-dot palette icon
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White.copy(0.95f)))
                            Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White.copy(0.7f)))
                        }
                        Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White.copy(0.5f)))
                    }
                }
            }
        }

        // ── Center editable text ──
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp)
                .padding(bottom = 220.dp, top = 60.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicTextField(
                value = text,
                onValueChange = { if (it.length <= STATUS_TEXT_MAX_CHARS) { text = it; onClearError() } },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                textStyle = TextStyle(
                    color = Color.White,
                    fontFamily = font.family,
                    fontWeight = font.weight,
                    fontSize = 38.sp,
                    lineHeight = 44.sp,
                    textAlign = TextAlign.Center
                ),
                cursorBrush = SolidColor(Color.White),
                maxLines = 8,
                decorationBox = { innerTextField ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (text.isEmpty()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                // blinking cursor line hint
                                Box(Modifier.width(3.dp).height(28.dp).background(Color.White.copy(0.9f)))
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Tap to edit your text",
                                    color = Color.White.copy(alpha = 0.75f),
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        innerTextField()
                    }
                }
            )
            if (failure != null) {
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x33FF0000)).padding(10.dp)
                ) {
                    Text(failure, color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
            }
        }

        // ── Bottom controls: fonts + colors + Status pill + send ──
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Font pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextFont.values().forEach { f ->
                    val selected = f == font
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (selected) Color.White else Color.White.copy(alpha = 0.18f))
                            .clickable { font = f },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            f.label,
                            color = if (selected) Color(0xFF6D28D9) else Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            fontFamily = f.family
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // Color circles - 7
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextBackgrounds.forEach { bg ->
                    val selected = bg == background
                    Box(
                        modifier = Modifier
                            .size(if (selected) 44.dp else 40.dp)
                            .clip(CircleShape)
                            .background(bg.color)
                            .then(
                                if (selected) Modifier.border(3.dp, Color.White, CircleShape) else Modifier
                            )
                            .clickable { background = bg },
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            // Status (Contacts) + Send FAB
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Pill — reference shows "Status (Contacts)" centered in translucent pill
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White.copy(alpha = 0.22f))
                        .clickable { showAudience = true },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Status · ${audience.summary()}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }

                // Send circular button — white with purple arrow, or loading
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(if (hasContent && !busy) Color.White else Color.White.copy(alpha = 0.5f))
                        .clickable(enabled = hasContent && !busy) {
                            val ready = audience.normalized(friendIds)
                            if (!ready.isReady) {
                                showAudience = true
                            } else {
                                focusManager.clearFocus()
                                onClearError()
                                onAudienceChange(ready)
                                onPost(text.trim(), background.hex, font.name.lowercase(), ready.wirePrivacy, ready.wireAudienceIds)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(24.dp), color = Color(0xFF6D28D9), strokeWidth = 2.5.dp)
                    } else {
                        Text("→", color = Color(0xFF6D28D9), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Upload progress detail (busy with fraction)
            if (busy) {
                val progress = (postState as? StatusPost.Busy)?.progress
                Spacer(Modifier.height(8.dp))
                if (progress != null) {
                    Text("${(progress * 100).toInt()}% uploading...", color = Color.White.copy(0.9f), fontSize = 11.sp)
                } else {
                    Text("Posting...", color = Color.White.copy(0.9f), fontSize = 11.sp)
                }
            }

        }
    }

    if (showAudience) {
        StatusAudienceDialog(
            initial = audience,
            friends = friends,
            onDismiss = { showAudience = false },
            onConfirm = {
                audience = it.normalized(friendIds)
                onClearError()
                showAudience = false
            }
        )
    }
}

private fun nextFont(current: TextFont): TextFont = when (current) {
    TextFont.Sans -> TextFont.Serif
    TextFont.Serif -> TextFont.Script
    TextFont.Script -> TextFont.Bold
    TextFont.Bold -> TextFont.Sans
}

private fun nextBackground(current: BackgroundOption): BackgroundOption {
    val idx = TextBackgrounds.indexOf(current).coerceAtLeast(0)
    return TextBackgrounds[(idx + 1) % TextBackgrounds.size]
}
