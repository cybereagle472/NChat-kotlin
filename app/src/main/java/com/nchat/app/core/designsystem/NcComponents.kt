@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.nchat.app.core.designsystem

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.ui.unit.sp

/** The translucent "glass-card" surface used by nav bars, sheets and empty states. */
@Composable
fun NcGlassSurface(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp),
    fill: Color = NcTheme.extra.glassFill,
    borderColor: Color = NcTheme.extra.glassBorder,
    content: @Composable () -> Unit
) {
    val extra = NcTheme.extra
    val borderModifier = if (extra.isDark && borderColor == extra.glassBorder) {
        Modifier.border(
            1.dp,
            Brush.verticalGradient(listOf(extra.glassSheenTop, extra.glassSheenBottom)),
            shape
        )
    } else {
        Modifier.border(1.dp, borderColor, shape)
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(fill)
            .then(borderModifier)
    ) {
        content()
    }
}

/**
 * The list row from the reference `.chat-list-item`: translucent white fill, a
 * hairline highlight border, and the web `:active { scale(.98) }` press feel.
 *
 * Deliberately free of elevation and ripples: on device a shadow layer drawn
 * under a translucent fill composites as an opaque white plate, and the ripple
 * overlay smeared bright bands across the glass cards when scrolling.
 */
@Composable
fun NcGlassRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(NcSize.rowRadius),
    fill: Color = NcTheme.extra.rowFill,
    borderColor: Color = NcTheme.extra.rowBorder,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = NcSpace.md),
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(NcSpace.md),
    content: @Composable RowScope.() -> Unit
) {
    val interaction = rememberPressSource()
    val pressModifier = if (onClick != null) Modifier.pressFeedback(interaction) else Modifier
    val clickModifier = when {
        onClick != null && onLongClick != null -> Modifier.combinedClickable(
            interactionSource = interaction,
            indication = null,
            onLongClick = onLongClick,
            onClick = onClick
        )

        onClick != null -> Modifier.clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick
        )

        else -> Modifier
    }

    val extra = NcTheme.extra
    val rowBorderModifier = if (extra.isDark && borderColor == extra.rowBorder) {
        Modifier.border(
            1.dp,
            Brush.verticalGradient(listOf(extra.glassSheenTop, extra.glassSheenBottom)),
            shape
        )
    } else {
        Modifier.border(1.dp, borderColor, shape)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(pressModifier)
            .clip(shape)
            .background(fill)
            .then(rowBorderModifier)
            .then(clickModifier)
            .padding(contentPadding),
        verticalAlignment = verticalAlignment,
        horizontalArrangement = horizontalArrangement,
        content = content
    )
}

/**
 * Circular avatar with the brand gradient and an optional presence dot, exactly like
 * the chat list rows and chat header in the reference app.
 */
@Composable
fun NcAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = NcSize.rowAvatar,
    emoji: String? = null,
    /** Server-hosted avatar; the default silhouette remains visible while it loads or fails. */
    imageUrl: String? = null,
    isOnline: Boolean = false,
    showPresence: Boolean = false,
    onGradient: Boolean = false
) {
    val extra = NcTheme.extra
    Box(modifier = modifier.size(size)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    if (onGradient) {
                        Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
                    } else {
                        Brush.linearGradient(extra.brandGradient)
                    }
                )
                .then(if (onGradient) Modifier.border(2.dp, Color(0x4DFFFFFF), CircleShape) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            if (emoji != null) {
                Text(text = emoji, fontSize = (size.value * 0.4f).sp)
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(size * 0.6f)
                )
            }
            // Draw the image above the fallback: a missing or failed URL never becomes a blank
            // circle, and a custom picture still takes precedence over a group emoji.
            if (!imageUrl.isNullOrBlank()) {
                // Stable cache key survives signed-URL rotation (?token=…); otherwise every
                // refresh invalidates the avatar disk cache and offline shows blank.
                val context = androidx.compose.ui.platform.LocalContext.current
                val stableKey = remember(imageUrl, size) {
                    com.nchat.app.network.MediaCacheKeys.stableAvatarKey(imageUrl) + "-${size.value}"
                }
                val request = remember(imageUrl, stableKey) {
                    coil.request.ImageRequest.Builder(context)
                        .data(imageUrl)
                        .memoryCacheKey(stableKey)
                        .diskCacheKey(stableKey)
                        .size((size.value * 2.75f).toInt())
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size).clip(CircleShape),
                    /*
                     * What arrives is kept in the sealed per-account store (see AvatarCache), so
                     * the next launch — or the next time the system clears the plaintext cache —
                     * still knows these faces. The interception is the read side; this is the
                     * write side, and it only ever stores a picture that actually decoded.
                     */
                    onSuccess = { state ->
                        com.nchat.app.data.AvatarCache.keep(imageUrl, state.result.drawable)
                    }
                )
            }
        }
        if (showPresence && isOnline) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.25f)
                    .clip(CircleShape)
                    .background(extra.online)
                    .border(2.5.dp, extra.onlineRing, CircleShape)
            )
        }
    }
}

/** Gradient unread counter (min 22dp tall, 11dp radius). */
@Composable
fun NcUnreadBadge(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Box(
        modifier = modifier
            .shadow(2.dp, CircleShape)
            .clip(CircleShape)
            .background(Brush.linearGradient(NcTheme.extra.unreadBadgeGradient))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

/** Three bouncing dots used by the "typing" indicator. */
@Composable
fun NcTypingDots(
    modifier: Modifier = Modifier,
    color: Color = NcTheme.extra.typing,
    dotSize: Dp = 5.dp
) {
    val transition = rememberInfiniteTransition(label = "typing")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val lift by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1400, delayMillis = index * 150),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot$index"
            )
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .graphicsLayer { translationY = -lift * dotSize.toPx() * 0.8f }
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

/**
 * Full-screen violet/purple/fuchsia backdrop with the slow drifting blobs from the
 * reference `animate-blob` layers.
 */
@Composable
fun NcBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val extra = NcTheme.extra
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.linearGradient(extra.bodyGradient))
    ) {
        // The three ambient blobs are painted once, in a single draw pass. They used to
        // be composables driven by an infinite transition, which re-rasterised three
        // large radial gradients every frame and made every screen feel sluggish.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val primary = extra.auroraOrbPrimary
            val secondary = extra.auroraOrbSecondary
            val tertiary = extra.auroraOrbTertiary
            val peakAlpha = extra.auroraAlpha

            fun blob(color: Color, radius: Float, center: Offset, alphaScale: Float = 1f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = peakAlpha * alphaScale), color.copy(alpha = 0f)),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
            }

            blob(primary, 170.dp.toPx(), Offset(-20.dp.toPx(), 78.dp.toPx()), 1f)
            blob(
                secondary,
                155.dp.toPx(),
                Offset(size.width + 26.dp.toPx(), size.height - 56.dp.toPx()),
                0.92f
            )
            blob(tertiary, 130.dp.toPx(), Offset(-18.dp.toPx(), size.height * 0.46f), 0.85f)
            if (extra.isDark) {
                // Soft top-right cosmic glow so glass headers and cards catch luminous edge reflections.
                blob(secondary, 120.dp.toPx(), Offset(size.width * 0.88f, size.height * 0.22f), 0.55f)
            }
        }
        content()
    }
}

/** Glass empty state with the gradient emoji tile from the reference chat list. */
@Composable
fun NcGlassEmptyState(
    emoji: String,
    title: String,
    message: String,
    modifier: Modifier = Modifier
) {
    NcGlassSurface(
        modifier = modifier
            .padding(NcSpace.md)
            .fillMaxSize(),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(NcSpace.xxxl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .shadow(4.dp, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(NcTheme.extra.brandGradient)),
                contentAlignment = Alignment.Center
            ) {
                Text(text = emoji, fontSize = 30.sp)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = NcTheme.extra.textSecondary,
                modifier = Modifier.padding(top = NcSpace.lg)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = NcTheme.extra.textTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = NcSpace.xs)
            )
        }
    }
}
