package com.nchat.app.feature.chats

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.pressFeedback
import com.nchat.app.core.designsystem.rememberPressSource
import com.nchat.app.data.model.MessageKind

/**
 * A picked photo or video, shown before it goes anywhere.
 *
 * Until now a pick in the gallery uploaded and sent in one step: the first time you saw the
 * picture was after somebody else had it. WhatsApp shows the file full-screen with a caption
 * field, a view-once switch and one Send button, and this is the same idea with this app's own
 * shapes — the photo is the page, the controls are a bar under it, and nothing is sent until
 * Send says so.
 *
 * Documents and voice notes do not come through here: a document has no frame worth filling the
 * screen with, and a voice note is recorded in place.
 */
@Composable
fun MediaPreviewScreen(
    uri: Uri,
    kind: MessageKind,
    /** View-once is a 1:1 photo/video feature; a group has no switch. */
    allowViewOnce: Boolean,
    onCancel: () -> Unit,
    onSend: (caption: String, viewOnce: Boolean) -> Unit
) {
    val extra = NcTheme.extra
    var caption by remember(uri) { mutableStateOf("") }
    var viewOnce by remember(uri) { mutableStateOf(false) }

    BackHandler(onBack = onCancel)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF120B20), Color(0xFF07040D))))
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onCancel),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = if (kind == MessageKind.Video) "Video" else "Photo",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp)
                )
                if (allowViewOnce) {
                    ViewOnceSwitch(armed = viewOnce, onToggle = { viewOnce = !viewOnce })
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                if (kind == MessageKind.Video) {
                    // A clip has no frame this app can decode into the page yet (the poster is
                    // made on the way out), so the page shows the fact — with the switch that
                    // decides whether the other side gets to keep it.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(extra.surfaceElevated)
                            .border(1.dp, extra.glassBorder, RoundedCornerShape(18.dp))
                            .padding(vertical = 54.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Videocam,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "Video ready to send",
                            color = extra.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    AsyncImage(
                        model = uri,
                        contentDescription = "The photo you picked",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(extra.surfaceElevated)
                        .border(1.dp, extra.glassBorder, RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (caption.isEmpty()) {
                        Text(
                            text = "Add a caption…",
                            color = extra.textMuted,
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = caption,
                        onValueChange = { if (it.length <= 1024) caption = it },
                        textStyle = TextStyle(color = extra.textPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(Color(0xFFA78BFA)),
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val interaction = rememberPressSource()
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .pressFeedback(interaction)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(extra.brandGradient))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { onSend(caption.trim(), viewOnce) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Send,
                        contentDescription = "Send",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

/**
 * The "1" of a view-once photo, beside the title.
 *
 * It started life in the attachment list, where it armed the *next* pick — a switch you set and
 * then hoped you had not forgotten. Here it describes the file that is on screen, which is the
 * only moment the decision can be made without a memory of an earlier tap.
 */
@Composable
private fun ViewOnceSwitch(armed: Boolean, onToggle: () -> Unit) {
    val extra = NcTheme.extra
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (armed) extra.accentSurface else Color(0x22FFFFFF))
            .border(
                width = 1.dp,
                color = if (armed) extra.accentText.copy(alpha = 0.7f) else Color(0x33FFFFFF),
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (armed) Color.White else Color.Transparent)
                .border(1.5.dp, if (armed) Color.White else Color(0x99FFFFFF), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "1",
                color = if (armed) Color(0xFF6D28D9) else Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = if (armed) "View once: ON" else "View once",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
