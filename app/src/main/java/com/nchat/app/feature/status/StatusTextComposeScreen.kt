package com.nchat.app.feature.status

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Screen 1 of the text flow — writing.
 *
 * A full-screen canvas on the chosen background: type, pick the colour, the
 * font and the alignment, choose who can see it, then Next for a look at the
 * real preview before anything is posted. Close throws the draft away; the
 * system back keeps it, exactly as the old composer did.
 */
@Composable
fun StatusTextComposeScreen(
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    val session = StatusComposeSession
    var showAudiencePicker by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(colorOf(session.background), colorOf(session.background))))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header: close / title / privacy / Next
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NcSpace.md, vertical = NcSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x33FFFFFF))
                        .clickable { session.discardText(); onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Discard", tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = "Text status",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0x33FFFFFF))
                        .clickable { showAudiencePicker = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        Text(
                            text = when (session.privacy) {
                                "contacts_except" -> "Except ${session.audienceIds.size}"
                                "only_share_with" -> "Only ${session.audienceIds.size}"
                                else -> "All friends"
                            },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                NextButton(enabled = session.text.isNotBlank(), onClick = onNext)
            }

            // The canvas — what the viewer will read, on the colour it will read it on.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = NcSpace.lg),
                contentAlignment = Alignment.Center
            ) {
                BasicTextField(
                    value = session.text,
                    onValueChange = { if (it.length <= MAX_STATUS_TEXT) session.text = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        color = Color.White,
                        fontFamily = fontOf(session.font),
                        fontSize = 26.sp,
                        lineHeight = 34.sp,
                        textAlign = session.textAlign()
                    ),
                    cursorBrush = SolidColor(Color.White),
                    decorationBox = { inner ->
                        if (session.text.isEmpty()) {
                            Text(
                                text = "Type a status",
                                color = Color(0x99FFFFFF),
                                fontSize = 24.sp,
                                textAlign = TextAlign.Center,
                                fontFamily = fontOf(session.font),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        inner()
                    }
                )
            }

            // Style controls: palette, fonts, alignment, counter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NcSpace.md, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                TEXT_BACKGROUNDS.forEach { (hex, color) ->
                    val selected = hex == session.background
                    Box(
                        modifier = Modifier
                            .size(if (selected) 38.dp else 34.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(
                                width = if (selected) 3.dp else 1.5.dp,
                                color = if (selected) Color.White else Color(0x33FFFFFF),
                                shape = CircleShape
                            )
                            .clickable { session.background = hex }
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NcSpace.md),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TEXT_FONTS.forEach { (id, spec) ->
                    val selected = id == session.font
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color(0x33FFFFFF) else Color.Transparent)
                            .clickable { session.font = id }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = spec.second,
                            color = if (selected) Color.White else Color(0x99FFFFFF),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = spec.first
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NcSpace.md, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(TextAlign.Start to "Left", TextAlign.Center to "Center", TextAlign.End to "Right").forEach { (a, label) ->
                    val index = when (a) {
                        TextAlign.Start -> 0
                        TextAlign.End -> 2
                        else -> 1
                    }
                    val selected = index == session.textAlignIndex
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color(0x33FFFFFF) else Color.Transparent)
                            .clickable { session.textAlignIndex = index }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            label,
                            color = if (selected) Color.White else Color(0x99FFFFFF),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    "${session.text.length}/$MAX_STATUS_TEXT",
                    color = Color(0x99FFFFFF),
                    fontSize = 11.sp
                )
            }
            Spacer(modifier = Modifier.height(NcSpace.sm))
        }

        if (showAudiencePicker) {
            StatusAudiencePicker(
                privacy = session.privacy,
                audienceIds = session.audienceIds,
                onPrivacyChange = { value -> session.privacy = value },
                onAudienceChange = { value -> session.audienceIds = value },
                onDismiss = { showAudiencePicker = false }
            )
        }
    }
}

/** The gradient Next button shared by both editors. */
@Composable
fun NextButton(enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (enabled) Brush.linearGradient(NcTheme.extra.brandGradient)
                else Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x33FFFFFF)))
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("Next", color = if (enabled) Color.White else Color(0x66FFFFFF), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}
