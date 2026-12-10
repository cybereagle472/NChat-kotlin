package com.nchat.app.feature.status

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.ui.components.NcTabHeader

/**
 * Minimal Status landing screen — from scratch rebuild placeholder.
 *
 * Retains navigation + header + My Status entry. Tap shows "Coming soon"
 * until the new Status experience is built.
 */
@Composable
fun StatusScreen(
    myAvatarUrl: String? = null,
    myName: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        NcTabHeader(title = "Status")

        // My Status entry — tap shows Coming soon until rebuild
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NcSpace.md, vertical = NcSpace.sm)
                .clip(RoundedCornerShape(16.dp))
                .background(NcTheme.extra.surfaceElevated)
                .clickable { NcToaster.show("Coming soon") }
                .padding(horizontal = NcSpace.md, vertical = NcSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NcSpace.md)
        ) {
            NcAvatar(
                name = myName ?: "My status",
                imageUrl = myAvatarUrl,
                size = 48.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "My status",
                    style = MaterialTheme.typography.titleMedium,
                    color = NcTheme.extra.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap to add status update",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NcTheme.extra.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
