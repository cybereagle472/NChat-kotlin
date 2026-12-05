package com.nchat.app.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.data.ServiceLocator
import com.nchat.app.data.model.FriendRelation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nchat.app.core.designsystem.rememberPressSource
import com.nchat.app.core.designsystem.pressFeedback

/**
 * Port of `ProfileView.tsx`: gradient title bar, the 96dp avatar inside a violet ring,
 * name / @handle / presence line, the slate-50 "About" card and the three round
 * Message / Call / Video actions.
 */
@Composable
fun ProfileViewScreen(
    name: String,
    /** The person's user id. Blocking is keyed on this, never on the display name. */
    id: String = "",
    handle: String,
    about: String,
    isOnline: Boolean,
    emoji: String?,
    /** Server-hosted profile photo, when the account has one. */
    imageUrl: String? = null,
    onBack: () -> Unit,
    onMessage: () -> Unit,
    onCall: (video: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    var menuOpen by remember { mutableStateOf(false) }
    // Same device block list Settings ▸ Blocked Users shows. Keyed by id, so two contacts with
    // the same display name can never be confused — and blocking never deletes the friendship
    // or the conversation.
    val blockedIds by ServiceLocator.friendRepository.blockedIds.collectAsStateWithLifecycle()
    val blocked = id in blockedIds
    // Friendship is the server's answer, not the chat's existence: a conversation
    // survives unfriending, so only the graph decides whether Unfriend is offered.
    val friendGraph by ServiceLocator.friendRepository.friends.collectAsStateWithLifecycle()
    val graphPerson = friendGraph.firstOrNull { it.id == id }
    val relation = graphPerson?.relation
    val deleted = graphPerson?.deleted == true
    val isFriend = !deleted && id.isNotBlank() && relation == FriendRelation.Friend
    // A request this device sent is shown as sent at once; Discover does the same, and a tap
    // that waits for the round trip looks like a dead button.
    val pendingSent by ServiceLocator.friendRepository.pendingSent.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxSize().background(Brush.linearGradient(extra.bodyGradient))) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(10.dp)
                .background(Brush.linearGradient(extra.brandGradient))
                .statusBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NcSpace.sm, vertical = NcSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Text(
                    text = "Profile",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "More options",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }
                ) {
                    // Unfriend sits beside Block: before 2026-11-23 no screen offered
                    // it at all (the Friends list had no button and the confirm
                    // dialog existed but nothing opened it).
                    if (isFriend) DropdownMenuItem(
                        text = {
                            Text(
                                text = "Unfriend",
                                fontSize = 14.sp,
                                color = extra.textPrimary
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.PersonRemove,
                                contentDescription = null,
                                tint = extra.textTertiary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            ServiceLocator.friendRepository.unfriend(id)
                            NcToaster.show("$name unfriended")
                            menuOpen = false
                        }
                    )
                    // Groups have no 1:1 block; only real people do.
                    if (id.isNotBlank()) DropdownMenuItem(
                        text = {
                            Text(
                                text = if (blocked) "Unblock user" else "Block user",
                                fontSize = 14.sp,
                                color = if (blocked) Color(0xFF22C55E) else extra.textPrimary
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Block,
                                contentDescription = null,
                                tint = if (blocked) Color(0xFF16A34A) else extra.textTertiary,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            if (blocked) {
                                ServiceLocator.friendRepository.unblock(id)
                                NcToaster.show("$name unblocked — your chat is back")
                            } else {
                                ServiceLocator.friendRepository.block(
                                    id = id,
                                    name = name,
                                    avatarUrl = imageUrl
                                )
                                NcToaster.show("$name blocked")
                            }
                            menuOpen = false
                        }
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .padding(top = NcSpace.xxl)
                    .size(104.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFEDE9FE))
                    .padding(4.dp),
                contentAlignment = Alignment.Center
            ) {
                NcAvatar(name = name, emoji = emoji, imageUrl = imageUrl, size = 96.dp)
            }

            Text(
                text = name,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                // The page is a dark gradient; the old slate-800 was chosen for a white card
                // and left the name almost invisible on it.
                color = extra.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = NcSpace.md)
            )
            // Only a handle that is one. The line used to print whatever it was handed — on a
            // profile reached from the call log that was the account id, forty hex characters of
            // it, which reads as a bug to anybody who sees it.
            readableHandle(handle, id, name)?.let { shown ->
                Text(
                    text = "@$shown",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF7C3AED),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (isOnline) "online" else "last seen recently",
                fontSize = 12.sp,
                color = extra.textSecondary,
                modifier = Modifier.padding(top = 2.dp)
            )

            if (blocked) {
                Text(
                    text = "You blocked $name",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = extra.dangerText,
                    modifier = Modifier
                        .padding(horizontal = NcSpace.xl, vertical = NcSpace.lg)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(extra.dangerSurface)
                        .border(1.dp, extra.dangerBorder, RoundedCornerShape(16.dp))
                        .padding(NcSpace.md),
                    textAlign = TextAlign.Center
                )
            }

            Column(
                modifier = Modifier
                    .padding(horizontal = NcSpace.xl, vertical = NcSpace.lg)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(extra.sectionFill)
                    .border(1.dp, extra.sectionBorder, RoundedCornerShape(16.dp))
                    .padding(NcSpace.lg)
            ) {
                Text(
                    text = "ABOUT",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = extra.textMuted,
                    letterSpacing = 0.6.sp
                )
                Text(
                    text = about,
                    fontSize = 14.sp,
                    color = extra.textPrimary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            /*
             * Message / Call / Video are what being friends *buys*. Shown to a stranger — the
             * Discover preview of somebody who has not accepted — they were three dead ends:
             * the server refuses a call to a non-friend and the chat would be the request
             * itself. A stranger gets one honest button instead, and the three come back the
             * moment the request is accepted.
             */
            if (isFriend) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = NcSpace.md),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProfileAction(Icons.Rounded.ChatBubbleOutline, "Message", onClick = onMessage)
                    ProfileAction(Icons.Rounded.Call, "Call", onClick = { onCall(false) })
                    ProfileAction(Icons.Rounded.Videocam, "Video", onClick = { onCall(true) })
                }
            } else if (!deleted && id.isNotBlank()) {
                val requested = relation == FriendRelation.Outgoing || id in pendingSent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = NcSpace.xl, vertical = NcSpace.md),
                    horizontalArrangement = Arrangement.Center
                ) {
                    when (relation) {
                        // They asked first: answering is the only thing left to do here.
                        FriendRelation.Incoming -> FriendPill(
                            label = "Accept request",
                            icon = Icons.Rounded.PersonAdd,
                            filled = true,
                            onClick = {
                                ServiceLocator.friendRepository.accept(id)
                                NcToaster.show("$name is now your friend")
                            }
                        )

                        else -> FriendPill(
                            label = if (requested) "Request sent" else "Add friend",
                            icon = if (requested) Icons.Rounded.Check else Icons.Rounded.PersonAdd,
                            filled = !requested,
                            onClick = {
                                if (requested) {
                                    ServiceLocator.friendRepository.cancelRequest(id)
                                    NcToaster.show("Request to $name cancelled")
                                } else {
                                    ServiceLocator.friendRepository.sendRequest(id)
                                    NcToaster.show("Friend request sent to $name")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

/** The one action a profile of somebody who is not a friend offers. */
@Composable
private fun FriendPill(
    label: String,
    icon: ImageVector,
    filled: Boolean,
    onClick: () -> Unit
) {
    val extra = NcTheme.extra
    val interaction = rememberPressSource()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressFeedback(interaction)
            .clip(RoundedCornerShape(26.dp))
            .then(
                if (filled) Modifier.background(Brush.linearGradient(extra.brandGradient))
                else Modifier
                    .background(extra.accentSurface)
                    .border(1.dp, extra.accentText.copy(alpha = 0.45f), RoundedCornerShape(26.dp))
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (filled) Color.White else extra.accentText,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = if (filled) Color.White else extra.accentText,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

@Composable
private fun ProfileAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val extra = NcTheme.extra
    val interaction = rememberPressSource()
    Column(
        modifier = Modifier.padding(horizontal = NcSpace.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .pressFeedback(interaction)
                .clip(CircleShape)
                .background(extra.accentSurface)
                .border(1.dp, extra.accentText.copy(alpha = 0.3f), CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color(0xFF7C3AED),
                modifier = Modifier.size(20.dp)
            )
        }
        Text(text = label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Color(0xFF7C3AED))
    }
}


/**
 * The handle worth printing under a name, or null when there is none.
 *
 * Three things used to reach this line: a real `@username`, the account's UUID when the server
 * had no username (call-log profiles were built as `@<personId>`), and a name squeezed into a
 * handle (`"usa"` for "USA"). The first is a handle; the other two are noise, and the middle one
 * is actively alarming. Anything of that shape is refused here, so no screen can print it.
 */
internal fun readableHandle(handle: String, id: String, name: String): String? {
    val raw = handle.trim().removePrefix("@").trim()
    if (raw.isEmpty() || raw.length > 32) return null
    if (id.isNotBlank() && raw.equals(id, ignoreCase = true)) return null
    // 15ab856d-c463-4418-a7eb-7ee45c2d8e90
    if (raw.matches(Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"))) return null
    if (!raw.all { it.isLetterOrDigit() || it == '_' || it == '.' }) return null
    // A handle that is only the display name with the spaces taken out was made up here, not
    // by the account: no real username is derived from a name.
    if (raw.equals(name.filterNot { it.isWhitespace() }, ignoreCase = true)) return null
    return raw
}
