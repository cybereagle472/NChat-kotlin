package com.nchat.app.feature.chats

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forward
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.rememberPressSource

/** Quick reactions from the reference `MessageActions.tsx`. */
private val QuickReactions = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

/** The full 32-emoji palette from `GroupMessageActions.tsx`, shown 8 per row. */
private val AllReactions = listOf(
    "👍", "👎", "❤️", "🧡", "💛", "💚", "💙", "💜",
    "😀", "😂", "🤣", "😊", "😍", "🥰", "😘", "😎",
    "😮", "😯", "😲", "😱", "😢", "😭", "😤", "😡",
    "🙏", "👏", "🎉", "🔥", "💯", "✨", "💪", "🤝"
)

/**
 * The long-press message menu, ported from `MessageActions.tsx`: a black/30 scrim over
 * a blurred page, then a white 16dp-radius card with a quick-reaction strip on top and
 * the action list below it. It is anchored to the pressed bubble and clamped so it can
 * never leave the screen — the reference does the same with `max-w-[min(15.5rem,…)]`.
 */
@Composable
fun MessageActionMenu(
    anchor: Rect?,
    showCopy: Boolean,
    showReply: Boolean,
    showEdit: Boolean = false,
    showReactions: Boolean = true,
    onEdit: () -> Unit = {},
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
    onDelete: () -> Unit,
    /** Star / un-star this message — the label flips with [isStarred]. */
    onStar: () -> Unit = {},
    isStarred: Boolean = false,
    /** Puts the chat into selection mode with this message already ticked. */
    onSelect: () -> Unit = {},
    /** Pin this message as the conversation's banner; the label flips with [isPinned]. */
    onPin: () -> Unit = {},
    isPinned: Boolean = false,
    /** Delivery details for this one message. */
    onInfo: () -> Unit = {},
    /** Groups only: send this message to its author in their direct chat. */
    onReplyPrivately: () -> Unit = {},
    showReplyPrivately: Boolean = false,
    reactedEmojis: Set<String> = emptySet(),
    onShowAllReactions: () -> Unit = {}
) {
    val extra = NcTheme.extra
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = true,
            dismissOnBackPress = true
        )
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val cardWidth = 248.dp
            // A ~55 dp reaction strip, full rows (forward and delete always, reply/copy/edit and
            // reply-privately when they apply), then the pin/star/select/info tiles and two
            // dividers. The anchor maths below needs an honest total or the card can land
            // half off-screen on the last message.
            val rowCount = 2 +
                (if (showReplyPrivately) 1 else 0) +
                (if (showReply) 1 else 0) +
                (if (showCopy) 1 else 0) +
                (if (showEdit) 1 else 0)
            val estimatedHeight = (if (showReactions) 55.dp else 0.dp) + (rowCount * 38).dp + 76.dp

            val anchorCenterX = anchor?.let { with(density) { it.center.x.toDp() } } ?: (maxWidth / 2)
            val anchorTop = anchor?.let { with(density) { it.top.toDp() } }
            val anchorBottom = anchor?.let { with(density) { it.bottom.toDp() } }

            val placeAbove = anchorBottom != null && anchorBottom > estimatedHeight + 24.dp
            val rawY = if (placeAbove) {
                (anchorTop ?: 0.dp) - estimatedHeight - 6.dp
            } else {
                (anchorBottom ?: (maxHeight / 2)) + 6.dp
            }
            val y = rawY.coerceIn(NcSpace.sm, (maxHeight - estimatedHeight - NcSpace.sm).coerceAtLeast(NcSpace.sm))
            val x = (anchorCenterX - cardWidth / 2)
                .coerceIn(NcSpace.sm, (maxWidth - cardWidth - NcSpace.sm).coerceAtLeast(NcSpace.sm))

            // Scrim: bg-black/30 + backdrop-blur-sm in the reference.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.3f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )

            AnimatedVisibility(
                visible = appeared,
                enter = fadeIn(tween(120)) + scaleIn(tween(220), initialScale = 0.9f),
                modifier = Modifier
                    .offset(x, y)
                    .width(cardWidth)
            ) {
                Column(
                    modifier = Modifier
                        .shadow(16.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(extra.surfaceElevated)
                        .border(1.dp, extra.glassBorder, RoundedCornerShape(16.dp))
                ) {
                    if (showReactions) {
                        ReactionStrip(
                            onReact = onReact,
                            reactedEmojis = reactedEmojis,
                            onShowAllReactions = onShowAllReactions
                        )
                        HorizontalDivider(thickness = 1.dp, color = extra.divider)
                    }
                    /*
                     * WhatsApp's options, arranged its own way.
                     *
                     * The list used to be ten full-width rows one under another, which is taller
                     * than the card can politely be and gives Star the same weight as Delete.
                     * The things you do to a message — reply, copy, forward, edit, answer the
                     * author privately — stay as rows; the things you switch on it — pin, star,
                     * select, delivery info — are a strip of small tiles under them, so the card
                     * reads in one glance and the destructive row sits alone at the bottom.
                     */
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        if (showReply) {
                            MenuAction(Icons.Rounded.Reply, "Reply", extra.textSecondary, onClick = onReply)
                        }
                        if (showCopy) {
                            MenuAction(Icons.Rounded.ContentCopy, "Copy", extra.textSecondary, onClick = onCopy)
                        }
                        MenuAction(Icons.Rounded.Forward, "Forward", extra.textSecondary, onClick = onForward)
                        if (showEdit) {
                            MenuAction(Icons.Rounded.Edit, "Edit", extra.textSecondary, onClick = onEdit)
                        }
                        if (showReplyPrivately) {
                            MenuAction(
                                icon = Icons.Rounded.Person,
                                label = "Reply privately",
                                tint = extra.textSecondary,
                                onClick = onReplyPrivately
                            )
                        }

                        HorizontalDivider(
                            thickness = 1.dp,
                            color = extra.divider,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            MenuTile(
                                icon = Icons.Rounded.PushPin,
                                label = if (isPinned) "Unpin" else "Pin",
                                active = isPinned,
                                onClick = onPin
                            )
                            MenuTile(
                                icon = if (isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                label = if (isStarred) "Unstar" else "Star",
                                active = isStarred,
                                onClick = onStar
                            )
                            MenuTile(
                                icon = Icons.Rounded.Checklist,
                                label = "Select",
                                onClick = onSelect
                            )
                            MenuTile(
                                icon = Icons.Rounded.Info,
                                label = "Info",
                                onClick = onInfo
                            )
                        }
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = extra.divider,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                        MenuAction(
                            icon = Icons.Rounded.Delete,
                            label = "Delete",
                            tint = Color(0xFFDC2626),
                            destructive = true,
                            onClick = onDelete
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionStrip(
    onReact: (String) -> Unit,
    reactedEmojis: Set<String>,
    onShowAllReactions: () -> Unit
) {
    Row(
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QuickReactions.forEach { emoji ->
            val interaction = rememberPressSource()
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (emoji in reactedEmojis) Color(0xFFEDE9FE) else Color.Transparent
                    )
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = { onReact(emoji) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(text = emoji, fontSize = 18.sp)
            }
        }

        // The reference caps the quick strip and puts the rest behind a smiley button.
        val interaction = rememberPressSource()
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onShowAllReactions
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Mood,
                contentDescription = "More reactions",
                tint = NcTheme.extra.textTertiary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * The "All Reactions" bottom sheet from `GroupMessageActions.tsx`: scrim, rounded white
 * sheet sliding up, a Reactions header with a close button and the 8-column emoji grid.
 */
@Composable
fun ReactionPickerSheet(
    reactedEmojis: Set<String>,
    onReact: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val offset by animateFloatAsState(
        targetValue = if (appeared) 0f else 40f,
        animationSpec = tween(240),
        label = "reactionsOffset"
    )
    val alpha by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(180),
        label = "reactionsAlpha"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = true,
            dismissOnBackPress = true
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f * alpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )

            val extra = NcTheme.extra
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = offset.dp.toPx()
                        this.alpha = alpha
                    }
                    .shadow(18.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(extra.surfaceElevated)
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = NcSpace.lg, end = NcSpace.sm, top = NcSpace.md, bottom = NcSpace.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Reactions",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = extra.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close reactions",
                            tint = extra.textTertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = extra.divider)

                Column(modifier = Modifier.padding(NcSpace.md)) {
                    AllReactions.chunked(8).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            row.forEach { emoji ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (emoji in reactedEmojis) {
                                                extra.accentSurface
                                            } else {
                                                Color.Transparent
                                            }
                                        )
                                        .clickable { onReact(emoji) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(text = emoji, fontSize = 22.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One of the four small actions under the rows: icon over a short label, in a square that is a
 * third of the width it would take as a row. Selected states (a starred or pinned message) keep
 * the accent colour, so the popup still says what is already true.
 */
@Composable
private fun MenuTile(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val extra = NcTheme.extra
    val interaction = rememberPressSource()
    Column(
        modifier = Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) extra.accentText else extra.textTertiary,
            modifier = Modifier.size(17.dp)
        )
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) extra.accentText else extra.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun MenuAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = rememberPressSource()
    val extra = NcTheme.extra
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (destructive) tint else extra.textTertiary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = tint
        )
    }
}
