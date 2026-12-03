package com.nchat.app.feature.chats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.data.repository.GroupCallInvite
import com.nchat.app.data.repository.GroupCallPeer
import com.nchat.app.data.repository.GroupCallState
import com.nchat.app.data.repository.GroupCallUi
import kotlinx.coroutines.delay

/**
 * A group call in progress — a voice call with names, or a video call with tiles.
 *
 * Group video sends **one small camera** (320×240@15) to every peer connection, so four people
 * cost four light encoders instead of four full-size streams. When nobody's camera has arrived
 * yet the screen is exactly the voice call it used to be: names, who is connected, who is muted.
 *
 * The state lives in `CallRepository` (the overlay is drawn once by `HomeRoot`), so the call
 * survives navigating away from the chat, exactly like a 1:1 call does.
 */
@Composable
fun GroupCallOverlay(
    call: GroupCallUi,
    onHangUp: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleSpeaker: () -> Unit,
    localTrack: org.webrtc.VideoTrack? = null,
    egl: org.webrtc.EglBase.Context? = null,
    onFlipCamera: () -> Unit = {}
) {
    // Tiles appear as soon as there is a picture to show — including for someone who joined a
    // video call from a voice-only session and is only receiving.
    val showTiles = call.video || call.videos.isNotEmpty()

    // A call screen that lets the phone sleep is not a call screen (same rule as 1:1).
    val hostView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(hostView) {
        val previous = hostView.keepScreenOn
        hostView.keepScreenOn = true
        onDispose { hostView.keepScreenOn = previous }
    }

    var elapsed by remember(call.startedAt) { mutableStateOf(0L) }
    LaunchedEffect(call.startedAt, call.state) {
        if (call.state != GroupCallState.Live) return@LaunchedEffect
        while (true) {
            elapsed = (System.currentTimeMillis() - call.startedAt) / 1000L
            delay(1_000)
        }
    }

    Dialog(
        onDismissRequest = { /* a call is only left by hanging up */ },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1E1B4B), Color(0xFF0F172A))))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = NcSpace.lg, vertical = NcSpace.lg),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(Color(0x33FFFFFF)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = call.groupName,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                    Text(
                        text = when {
                            call.note != null -> call.note
                            call.state == GroupCallState.Ended -> "Call ended"
                            call.state == GroupCallState.Connecting -> "Connecting…"
                            else -> "${call.peers.size} in call · ${clock(elapsed)}"
                        },
                        color = Color(0xB3FFFFFF),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                if (showTiles) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = NcSpace.md)
                    ) {
                        GroupVideoGrid(
                            peers = call.peers,
                            videos = call.videos,
                            egl = egl,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (localTrack != null && egl != null) {
                            // Our own camera, mirrored, in the corner — the same convention as
                            // every phone's video call.
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(NcSpace.sm)
                                    .size(width = 92.dp, height = 124.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF111827))
                            ) {
                                VideoSurface(
                                    track = localTrack,
                                    egl = egl,
                                    mirror = true,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                } else if (call.peers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "You're the first one here.\nWhoever joins will be listed below.",
                            color = Color(0x99FFFFFF),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = NcSpace.lg,
                            vertical = NcSpace.sm
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items = call.peers, key = { it.id }) { peer ->
                            GroupPeerRow(peer = peer)
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = NcSpace.lg, vertical = NcSpace.lg),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GroupControl(
                        icon = if (call.micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                        label = if (call.micMuted) "Unmute" else "Mute",
                        background = if (call.micMuted) Color(0xFFFFFFFF) else Color(0x33FFFFFF),
                        tint = if (call.micMuted) Color(0xFF0F172A) else Color.White,
                        onClick = onToggleMic
                    )
                    GroupControl(
                        icon = if (call.speakerOn) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                        label = if (call.speakerOn) "Speaker" else "Earpiece",
                        background = Color(0x33FFFFFF),
                        tint = Color.White,
                        onClick = onToggleSpeaker
                    )
                    if (showTiles) {
                        GroupControl(
                            icon = Icons.Rounded.FlipCameraAndroid,
                            label = "Camera",
                            background = Color(0x33FFFFFF),
                            tint = Color.White,
                            onClick = onFlipCamera
                        )
                    }
                    GroupControl(
                        icon = Icons.Rounded.CallEnd,
                        label = "Leave",
                        background = Color(0xFFDC2626),
                        tint = Color.White,
                        onClick = onHangUp
                    )
                }
            }
        }
    }
}

/**
 * Two tiles per row, as many rows as there are people.
 *
 * A plain Column rather than a lazy grid: a call has a handful of participants, and a
 * `SurfaceView` inside a lazy container is a renderer that gets recycled mid-picture.
 */
@Composable
private fun GroupVideoGrid(
    peers: List<GroupCallPeer>,
    videos: Map<String, org.webrtc.VideoTrack>,
    egl: org.webrtc.EglBase.Context?,
    modifier: Modifier = Modifier
) {
    val rows = peers.chunked(2)
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(NcSpace.sm)
    ) {
        rows.forEach { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
            ) {
                pair.forEach { peer ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF111827))
                    ) {
                        val track = videos[peer.id]
                        if (track != null && egl != null) {
                            VideoSurface(
                                track = track,
                                egl = egl,
                                mirror = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                NcAvatar(
                                    name = peer.name,
                                    size = 64.dp
                                )
                            }
                        }
                        Text(
                            text = peer.name,
                            color = Color.White,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                                .background(
                                    Color(0x99000000),
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun GroupPeerRow(peer: GroupCallPeer) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x1FFFFFFF))
            .padding(horizontal = NcSpace.md, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NcSpace.md)
    ) {
        NcAvatar(name = peer.name, size = 34.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = peer.name,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (peer.connected) "Connected" else "Connecting…",
                color = if (peer.connected) Color(0xFF86EFAC) else Color(0x99FFFFFF),
                fontSize = 11.sp
            )
        }
        Icon(
            imageVector = if (peer.connected) Icons.Rounded.Mic else Icons.Rounded.MicOff,
            contentDescription = null,
            tint = Color(0x99FFFFFF),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun GroupControl(
    icon: ImageVector,
    label: String,
    background: Color,
    tint: Color,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(background)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.size(6.dp))
        Text(text = label, color = Color(0xCCFFFFFF), fontSize = 11.sp)
    }
}

private fun clock(seconds: Long): String =
    String.format(java.util.Locale.US, "%02d:%02d", seconds / 60, seconds % 60)

/**
 * `group-call:incoming` — somebody started a call in one of our groups.
 *
 * A card, not a full-screen ring: a group call has no single person being called, so blocking the
 * whole app to announce one would be wrong. Joining is one tap; ignoring it costs nothing and the
 * call carries on without us.
 */
@Composable
fun GroupCallInviteDialog(
    invite: GroupCallInvite,
    onJoin: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF131A24))
                .padding(horizontal = NcSpace.lg, vertical = NcSpace.lg),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1F8A5B)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.size(NcSpace.md))
            Text(
                text = invite.groupName,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.size(4.dp))
            Text(
                text = "${invite.fromName} started a ${if (invite.video) "video" else "voice"} call",
                color = Color(0xCCFFFFFF),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.size(NcSpace.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(NcSpace.lg)) {
                GroupControl(
                    icon = Icons.Rounded.CallEnd,
                    label = "Not now",
                    background = Color(0x33FFFFFF),
                    tint = Color.White,
                    onClick = onDismiss
                )
                GroupControl(
                    icon = Icons.Rounded.Call,
                    label = "Join",
                    background = Color(0xFF1F8A5B),
                    tint = Color.White,
                    onClick = onJoin
                )
            }
        }
    }
}
