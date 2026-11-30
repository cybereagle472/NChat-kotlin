package com.nchat.app.feature.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.util.TimeFormat

/**
 * One message this phone cannot show yet, drawn where that message belongs.
 *
 * The owner's screenshot of 2026-11-30 showed a 340 dp card centred across the chat, reporting a
 * count and offering a backup. He asked for WhatsApp's shape instead: a message he cannot read yet
 * keeps its own place in the thread, in its own short bubble — *"it should show for each message
 * like WhatsApp, it should not show in one big box for all combine unavailable msgs … and later it
 * should recover … like WhatsApp is showing after some time"*.
 *
 * So: the same grey bubble an incoming message has, two short lines, the message's own time in the
 * corner, nothing red, nothing centred, no button. The recovery is not this file's job — the chat
 * re-reads the conversation a few times on its own (see `ConversationViewModel`) and the bubble
 * becomes the real message the moment the key is there.
 */
@Composable
internal fun LockedNotice(timestamp: Long, modifier: Modifier = Modifier) {
    val extra = NcTheme.extra
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(extra.sectionFill)
                .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = RestoreText.WAITING_TITLE,
                color = extra.textSecondary,
                fontSize = 13.sp,
                lineHeight = 17.sp
            )
            Text(
                text = RestoreText.WAITING_BODY,
                color = extra.textTertiary,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = TimeFormat.clock(timestamp),
                    color = extra.textMuted,
                    fontSize = 10.sp
                )
            }
        }
    }
}
