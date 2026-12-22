package com.nchat.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.rememberPressSource
import com.nchat.app.core.navigation.HomeTab

private val NavBarMaxWidth = 420.dp
private val NavItemHeight = 48.dp
private val NavIconSize = 21.dp
private const val NavActiveWeight = 2.6f
private const val NavInactiveWeight = 1.0f

// Light-mode tokens matched to the Expanding Label Pill reference (Style 06).
private val LightGlassTop = Color(0xE0FFFFFF)
private val LightGlassBottom = Color(0xCCFFFFFF)
private val LightGlassBorder = Color(0xF0FFFFFF)
private val LightOuterShadow = Color(0x338B5CF6)
private val LightInactiveTint = Color(0xFF5B6678)
private val LightSelectedGradient = listOf(Color(0xFF8B5CF6), Color(0xFFD946EF))
private val LightSelectedShadow = Color(0x73A855F7)

// Dark-mode equivalents tuned for Obsidian Aurora and AMOLED readability.
private val DarkOuterShadow = Color(0x668B5CF6)
private val DarkSelectedGradient = listOf(Color(0xFF7C3AED), Color(0xFFC026D3))
private val DarkSelectedShadow = Color(0x80A855F7)

/**
 * Floating glass bottom navigation bar with an expanding label pill for the
 * active destination (port of the Style 06 Expanding Label Pill reference).
 *
 * Uses translucent frosted fill, specular border sheen, and lightweight Compose
 * shadows instead of expensive per-frame platform blur so scrolling and tab
 * switches stay smooth across API 24+ and lower-end devices.
 *
 * System navigation bar insets sit outside the capsule so the pill floats
 * cleanly above both gesture navigation and three-button navigation bars.
 */
@Composable
fun NcBottomBar(
    selected: HomeTab,
    onSelect: (HomeTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val extra = NcTheme.extra
    val isDark = extra.isDark

    val containerBrush = remember(isDark, extra.glassFill) {
        if (isDark) {
            val baseAlpha = (extra.glassFill.alpha + 0.14f).coerceAtMost(0.94f)
            val fill = extra.glassFill.copy(alpha = baseAlpha)
            Brush.verticalGradient(listOf(fill, fill))
        } else {
            Brush.verticalGradient(listOf(LightGlassTop, LightGlassBottom))
        }
    }
    val containerBorder = remember(isDark, extra.glassSheenTop, extra.glassSheenBottom) {
        if (isDark) {
            Brush.verticalGradient(listOf(extra.glassSheenTop, extra.glassSheenBottom))
        } else {
            Brush.verticalGradient(listOf(LightGlassBorder, LightGlassBorder))
        }
    }
    val outerShadowColor = if (isDark) DarkOuterShadow else LightOuterShadow
    val selectedBrush = remember(isDark) {
        Brush.linearGradient(if (isDark) DarkSelectedGradient else LightSelectedGradient)
    }
    val selectedShadowColor = if (isDark) DarkSelectedShadow else LightSelectedShadow
    val inactiveTint = if (isDark) extra.textTertiary else LightInactiveTint

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = NavBarMaxWidth)
                .fillMaxWidth()
                .shadow(
                    elevation = if (isDark) 16.dp else 14.dp,
                    shape = CircleShape,
                    clip = false,
                    ambientColor = outerShadowColor,
                    spotColor = outerShadowColor
                )
                .clip(CircleShape)
                .background(containerBrush)
                .border(width = 1.5.dp, brush = containerBorder, shape = CircleShape)
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HomeTab.entries.forEach { tab ->
                    val isSelected = tab == selected
                    val weight by animateFloatAsState(
                        targetValue = if (isSelected) NavActiveWeight else NavInactiveWeight,
                        animationSpec = spring(
                            dampingRatio = 0.78f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "navWeight"
                    )
                    NavItem(
                        tab = tab,
                        selected = isSelected,
                        selectedBrush = selectedBrush,
                        selectedShadowColor = selectedShadowColor,
                        inactiveTint = inactiveTint,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(weight.coerceAtLeast(0.5f))
                    )
                }
            }
        }
    }
}

@Composable
private fun NavItem(
    tab: HomeTab,
    selected: Boolean,
    selectedBrush: Brush,
    selectedShadowColor: Color,
    inactiveTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = rememberPressSource()
    val pressed by interaction.collectIsPressedAsState()
    val density = LocalDensity.current
    val maxShadowPx = remember(density) { with(density) { 10.dp.toPx() } }

    val tint by animateColorAsState(
        targetValue = if (selected) Color.White else inactiveTint,
        animationSpec = tween(160),
        label = "navTint"
    )
    val bgAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(180),
        label = "navBgAlpha"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = tween(90),
        label = "navPress"
    )

    Box(
        modifier = modifier
            .height(NavItemHeight)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                shadowElevation = maxShadowPx * bgAlpha
                shape = CircleShape
                clip = false
                ambientShadowColor = selectedShadowColor
                spotShadowColor = selectedShadowColor
            }
            .clip(CircleShape)
            .drawBehind {
                if (bgAlpha > 0.01f) {
                    val radius = size.height / 2f
                    drawRoundRect(
                        brush = selectedBrush,
                        cornerRadius = CornerRadius(radius, radius),
                        alpha = bgAlpha
                    )
                }
            }
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = if (selected) null else tab.label,
                tint = tint,
                modifier = Modifier.size(NavIconSize)
            )
            AnimatedVisibility(
                visible = selected,
                enter = expandHorizontally(
                    animationSpec = spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessMedium
                    ),
                    expandFrom = Alignment.Start
                ) + fadeIn(animationSpec = tween(180)),
                exit = shrinkHorizontally(
                    animationSpec = tween(140),
                    shrinkTowards = Alignment.Start
                ) + fadeOut(animationSpec = tween(90))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = tab.label,
                        color = Color.White,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
