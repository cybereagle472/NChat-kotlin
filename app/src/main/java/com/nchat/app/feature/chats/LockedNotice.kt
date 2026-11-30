package com.nchat.app.feature.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcTheme

/**
 * In a conversation, where messages this phone has no key for would stand.
 *
 * It used to be a 340 dp card with a title, two lines of explanation and a button, centred across
 * the whole chat — the owner's screenshot of it is why this file changed: *"this pop up is very
 * frustrating… make it professional"*. A missing key is not an error and should not look like
 * one, so the notice is now a small incoming-style bubble, the same size as a one-line message,
 * with WhatsApp's own wording ("Waiting for this message. This may take a while.") and the way to
 * a backup as one quiet link underneath. Nothing is red, nothing is bold-at-you, nothing is
 * centred, and it takes no more room than the message it stands for.
 *
 * It is still a notice and not a message: no sender, no selection, no reply, no forward.
 */
@Composable
internal fun LockedNotice(count: Int, onRestore: () -> Unit, modifier: Modifier = Modifier) {
    val extra = NcTheme.extra
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        // Left, where a received message sits — the place a waiting message belongs.
        contentAlignment = Alignment.CenterStart
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(extra.sectionFill)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = extra.textTertiary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = RestoreText.waitingTitle(count),
                    color = extra.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Text(
                text = RestoreText.WAITING_BODY,
                color = extra.textTertiary,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
            Text(
                text = RestoreText.WAITING_WHY,
                color = extra.textMuted,
                fontSize = 10.sp,
                lineHeight = 14.sp
            )
            Text(
                text = RestoreText.RESTORE,
                color = extra.accentText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onRestore)
                    .padding(horizontal = 2.dp, vertical = 2.dp)
            )
        }
    }
}
