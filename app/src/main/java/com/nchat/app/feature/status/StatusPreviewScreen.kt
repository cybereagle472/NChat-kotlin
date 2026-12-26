@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nchat.app.feature.status

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nchat.app.data.ServiceLocator
import com.nchat.app.data.repository.StatusMediaItem
import com.nchat.app.data.repository.StatusPost
import kotlinx.coroutines.delay

/**
 * Screen 2 of either flow — the real preview, as a viewer will see it, with
 * the post action underneath. Nothing is sent until Post: text shows on its
 * background with its font, media plays through a story-style pager with the
 * caption. A failure keeps this screen open with Retry, and a retry reuses the
 * post's client id, so the server can never end up with two copies.
 */
@Composable
fun StatusPreviewScreen(
    onBack: () -> Unit,
    onPosted: () -> Unit
) {
    val session = StatusComposeSession
    val repo = ServiceLocator.statusRepository
    val postState by repo.post.collectAsStateWithLifecycle()
    val isMediaFlow = session.media.isNotEmpty()
    val isBusy = postState is StatusPost.Busy
    val failure = (postState as? StatusPost.Failed)?.message

    var wasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(postState) {
        when (postState) {
            is StatusPost.Busy -> wasBusy = true
            // Busy then Idle without a failure: the post is on the server.
            is StatusPost.Idle -> if (wasBusy) {
                wasBusy = false
                session.clearPosted()
                onPosted()
            }
            // A dismissed failure is not a success — the draft stays put.
            is StatusPost.Failed -> wasBusy = false
        }
    }

    fun post() {
        repo.clearPostError()
        if (!isMediaFlow) {
            if (session.text.isNotBlank()) {
                repo.createText(
                    text = session.text,
                    backgroundColor = session.background,
                    fontStyle = session.font,
                    privacy = session.privacy,
                    audienceIds = session.audienceIds.toList(),
                    clientId = session.textClientId
                )
            }
        } else {
            val items = session.media.mapIndexed { index, media ->
                StatusMediaItem(
                    bytes = media.bytes,
                    mimeType = media.mimeType,
                    contentType = if (media.isVideo) "video" else "image",
                    caption = session.caption.trim(),
                    fileName = media.fileName,
                    durationMs = media.durationMs,
                    thumbnailBytes = media.thumbnailBytes,
                    clientId = session.mediaClientIds.getOrElse(index) { "" },
                    muted = media.muted,
                    localFile = media.localFile
                )
            }
            repo.createMediaBatch(items, session.privacy, session.audienceIds.toList())
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Story canvas
        if (isMediaFlow) {
            MediaStory(session = session, modifier = Modifier.fillMaxSize())
        } else {
            TextStory(session = session, modifier = Modifier.fillMaxSize())
        }

        // Top: back + author + who-can-see
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = com.nchat.app.core.designsystem.NcSpace.md, vertical = com.nchat.app.core.designsystem.NcSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(com.nchat.app.core.designsystem.NcSpace.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0x33000000))
                    .clickable(enabled = !isBusy, onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Text("Your status", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0x33000000))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    Text(
                        text = when (session.privacy) {
                            "contacts_except" -> "Except ${session.audienceIds.size}"
                            "only_share_with" -> "Only ${session.audienceIds.size}"
                            else -> "All friends"
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Bottom: progress, failure, Post
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(horizontal = com.nchat.app.core.designsystem.NcSpace.lg, vertical = com.nchat.app.core.designsystem.NcSpace.md)
        ) {
            if (isBusy) {
                if (isMediaFlow) {
                    // A real upload gets a real bar — its bytes are travelling.
                    val progress = (postState as StatusPost.Busy).progress
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Posting your status…", color = Color(0xCCFFFFFF), fontSize = 12.sp)
                        if (progress != null) Text("${(progress * 100).toInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(modifier = Modifier.height(com.nchat.app.core.designsystem.NcSpace.xs))
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                            color = com.nchat.app.core.designsystem.NcTheme.extra.brandGradient[1],
                            trackColor = Color(0x33FFFFFF)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                            color = com.nchat.app.core.designsystem.NcTheme.extra.brandGradient[1],
                            trackColor = Color(0x33FFFFFF)
                        )
                    }
                } else {
                    // Text is one request and lands in milliseconds: a quiet
                    // "Posting…" is the whole ceremony — no progress bar.
                    Text("Posting…", color = Color(0xCCFFFFFF), fontSize = 12.sp)
                }
            }
            if (failure != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x33EF4444))
                        .padding(horizontal = com.nchat.app.core.designsystem.NcSpace.md, vertical = com.nchat.app.core.designsystem.NcSpace.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(failure, color = Color(0xFFFECACA), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    androidx.compose.material3.TextButton(onClick = { repo.clearPostError(); post() }) {
                        Text("Retry", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    androidx.compose.material3.TextButton(onClick = { repo.clearPostError() }) {
                        Text("Dismiss", color = Color(0x99FFFFFF), fontSize = 12.sp)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = com.nchat.app.core.designsystem.NcSpace.sm),
                horizontalArrangement = Arrangement.spacedBy(com.nchat.app.core.designsystem.NcSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Only friends can see this status",
                    color = Color(0x99FFFFFF),
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(
                            if (isBusy) Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
                            else Brush.linearGradient(com.nchat.app.core.designsystem.NcTheme.extra.brandGradient)
                        )
                        .clickable(enabled = !isBusy && (isMediaFlow || session.text.isNotBlank()), onClick = { post() })
                        .padding(horizontal = 34.dp, vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Post", color = if (isBusy) Color(0x66FFFFFF) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** The text half of the preview: the colour, font and alignment the viewer will get. */
@Composable
private fun TextStory(session: StatusComposeSession, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(Brush.verticalGradient(listOf(colorOf(session.background), colorOf(session.background)))),
        contentAlignment = Alignment.Center
    ) {
        if (session.text.isBlank()) {
            Text("Nothing to preview", color = Color(0x99FFFFFF), fontSize = 16.sp)
        } else {
            Text(
                text = session.text,
                color = Color.White,
                fontSize = 26.sp,
                lineHeight = 34.sp,
                fontFamily = fontOf(session.font),
                textAlign = session.textAlign(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
            )
        }
    }
}

/** The media half: a story-style pager over the picks, video where there is video. */
@Composable
private fun MediaStory(session: StatusComposeSession, modifier: Modifier = Modifier) {
    val media = session.media
    if (media.isEmpty()) {
        Box(modifier = modifier.background(Color(0xFF1E293B)), contentAlignment = Alignment.Center) {
            Text("Nothing to preview", color = Color(0x99FFFFFF), fontSize = 16.sp)
        }
        return
    }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { media.size })
    val total = media.size

    // Story-style auto-advance: videos by their length, photos by five seconds.
    LaunchedEffect(pagerState.currentPage) {
        val item = media.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        delay(if (item.isVideo) item.durationMs + 1_500 else 5_000)
        if (pagerState.currentPage < total - 1) {
            pagerState.animateScrollToPage(pagerState.currentPage + 1)
        }
    }

    Box(modifier = modifier) {
        HorizontalPager(state = pagerState) { page ->
            val item = media[page]
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    item.isVideo && item.sourceUri != null -> StatusPreviewVideo(
                        uri = item.sourceUri!!,
                        durationMs = item.durationMs,
                        onTrim = null,
                        muted = item.muted,
                        // The choice lives on the pick, so the upload can carry it.
                        onMutedChange = { mutedNow -> media[page] = item.copy(muted = mutedNow) }
                    )
                    item.preview != null -> Image(
                        bitmap = item.preview!!,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    else -> Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0F172A)))
                }
            }
        }
        // Segment bars
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            repeat(total) { index ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (index <= pagerState.currentPage) Color.White else Color(0x44FFFFFF))
                )
            }
        }
        // Caption over the bottom of the story
        session.caption.takeIf { it.isNotBlank() }?.let { caption ->
            Text(
                text = caption,
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 72.dp)
            )
        }
        // Kind + duration chip
        media.getOrNull(pagerState.currentPage)?.let { item ->
            Text(
                text = if (item.isVideo) "Video · ${formatDuration(item.durationMs)}" else "Photo",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 28.dp, start = 12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x66000000))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}
