package com.nchat.app.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcBackdrop
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.designsystem.NcToaster
import com.nchat.app.core.designsystem.NcToggle
import com.nchat.app.core.designsystem.pressFeedback
import com.nchat.app.core.designsystem.rememberPressSource
import com.nchat.app.data.ServiceLocator
import com.nchat.app.data.local.StorageEntry
import com.nchat.app.data.model.BlockedContact
import androidx.compose.foundation.lazy.items
import com.nchat.app.network.E2eeBackup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.nchat.app.data.repository.ActiveSession
import com.nchat.app.data.repository.AppearanceSettings
import com.nchat.app.data.repository.AuthResult
import com.nchat.app.data.repository.DarkStyle
import com.nchat.app.core.media.ChatSounds
import com.nchat.app.core.media.TonePreview
import com.nchat.app.feature.chats.ChatBackdrop
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.NotificationsActive
import com.nchat.app.data.repository.NotificationSettings
import com.nchat.app.data.repository.PrivacySettings
import com.nchat.app.data.repository.ThemeMode
import com.nchat.app.data.repository.validatePasswordChange
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.LightMode

private val PaneTitle: Color
    @Composable get() = NcTheme.extra.textPrimary
private val PaneBody: Color
    @Composable get() = NcTheme.extra.textTertiary
private val PaneValue: Color
    @Composable get() = NcTheme.extra.accentText

/** Shared chrome for the settings sub-pages: gradient header with a back pill + list body. */
@Composable
private fun SettingsPaneScaffold(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    content: LazyListScope.() -> Unit
) {
    NcBackdrop(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(NcTheme.extra.brandGradient))
                    .statusBarsPadding()
                    .padding(horizontal = NcSpace.md, vertical = NcSpace.md)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val interaction = rememberPressSource()
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .pressFeedback(interaction)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.2f))
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                                onClick = onBack
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = NcSpace.md)
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = subtitle,
                            color = Color(0xCCFFFFFF),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(NcSpace.md),
                verticalArrangement = Arrangement.spacedBy(NcSpace.sm),
                content = content
            )
        }
    }
}

/** Glass card that groups related rows with a specular vertical rim in Dark Mode. */
@Composable
private fun PaneSection(title: String? = null, content: @Composable () -> Unit) {
    val extra = NcTheme.extra
    val shape = RoundedCornerShape(16.dp)
    val borderMod = if (extra.isDark) {
        Modifier.border(
            1.dp,
            Brush.verticalGradient(listOf(extra.glassSheenTop, extra.glassSheenBottom)),
            shape
        )
    } else {
        Modifier.border(1.dp, extra.sectionBorder, shape)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                text = title.uppercase(),
                color = PaneBody,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                modifier = Modifier.padding(start = NcSpace.xs, top = NcSpace.xs, bottom = 6.dp)
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(extra.sectionFill)
                .then(borderMod)
        ) {
            content()
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    last: Boolean = false
) {
    val interaction = rememberPressSource()
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier
                            .pressFeedback(interaction, pressedScale = 0.99f)
                            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = PaneTitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        color = PaneBody,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            if (value != null) {
                Text(
                    text = value,
                    color = PaneValue,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (onClick != null) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = NcTheme.extra.textMuted,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(18.dp)
                )
            }
        }
        if (!last) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 14.dp),
                thickness = 1.dp,
                color = NcTheme.extra.divider
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    last: Boolean = false
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = PaneTitle,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = PaneBody,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            Spacer(modifier = Modifier.size(NcSpace.sm))
            NcToggle(checked = checked, onCheckedChange = onCheckedChange)
        }
        if (!last) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 14.dp),
                thickness = 1.dp,
                color = NcTheme.extra.divider
            )
        }
    }
}

/** Settings ▸ Privacy: who can see what, plus the two behaviour switches. */
@Composable
fun PrivacyPane(
    settings: PrivacySettings,
    onBack: () -> Unit,
    onLastSeenChange: () -> Unit,
    onProfilePhotoChange: () -> Unit,
    onAboutChange: () -> Unit,
    onStatusChange: () -> Unit,
    onReadReceiptsChange: (Boolean) -> Unit,
    blockedCount: Int = 0,
    onOpenBlocked: () -> Unit = {}
) {
    SettingsPaneScaffold(
        title = "Privacy",
        subtitle = "Who can see my info",
        onBack = onBack
    ) {
        item(key = "visibility") {
            PaneSection(title = "Who can see my info") {
                SettingRow(
                    title = "Last seen and online",
                    subtitle = "When you were last online, and whether the green dot shows",
                    value = settings.lastSeen.label,
                    onClick = onLastSeenChange
                )
                SettingRow(
                    title = "Profile photo",
                    subtitle = "Your avatar in search results",
                    value = settings.profilePhoto.label,
                    onClick = onProfilePhotoChange
                )
                SettingRow(
                    title = "About",
                    subtitle = "Your bio on your profile",
                    value = settings.about.label,
                    onClick = onAboutChange
                )
                SettingRow(
                    title = "Status",
                    subtitle = "Who can view your status updates",
                    value = settings.status.label,
                    onClick = onStatusChange,
                    last = true
                )
            }
        }

        item(key = "other") {
            PaneSection(title = "Other") {
                SwitchRow(
                    title = "Read receipts",
                    subtitle = "Show blue ticks when you read a message",
                    checked = settings.readReceipts,
                    onCheckedChange = onReadReceiptsChange
                )
                SettingRow(
                    title = "Blocked contacts",
                    subtitle = if (blockedCount == 0) {
                        "Nobody is blocked"
                    } else {
                        "$blockedCount ${if (blockedCount == 1) "person" else "people"} blocked"
                    },
                    onClick = onOpenBlocked,
                    last = true
                )
            }
        }

        item(key = "privacy-footer") {
            Text(
                text = "Changing these settings affects what other people see about you. " +
                    "Existing chats keep their own history.",
                color = PaneBody,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = NcSpace.xs, vertical = NcSpace.xs)
            )
        }
    }
}

/** Settings ▸ Notifications: the five switches from the reference notification pane. */
@Composable
fun NotificationsPane(
    settings: NotificationSettings,
    onBack: () -> Unit,
    onMessagesChange: (Boolean) -> Unit,
    onCallsChange: (Boolean) -> Unit,
    onPreviewChange: (Boolean) -> Unit,
    onSoundChange: (Boolean) -> Unit,
    onVibrateChange: (Boolean) -> Unit,
    onBackgroundChange: (Boolean) -> Unit,
    onBatterySettings: () -> Unit
) {
    // The tones live on this page as well as being played by it — a sound setting that cannot
    // choose the sound sends the user hunting through another screen (owner, 2026-11-30).
    val ringtoneRes by ServiceLocator.sounds.ringtone.collectAsState()
    val notificationRes by ServiceLocator.sounds.notification.collectAsState()
    val chatSounds by ServiceLocator.sounds.chatSounds.collectAsState()
    val previewContext = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(Unit) { onDispose { TonePreview.stop() } }

    SettingsPaneScaffold(
        title = "Notifications",
        subtitle = "Messages, calls, sounds",
        onBack = onBack
    ) {
        item(key = "messages") {
            PaneSection(title = "Message notifications") {
                SwitchRow(
                    title = "Messages",
                    subtitle = "Alert me for new messages",
                    checked = settings.messages,
                    onCheckedChange = onMessagesChange
                )
                SwitchRow(
                    title = "Show preview",
                    subtitle = "Include the message text in the alert",
                    checked = settings.preview,
                    onCheckedChange = onPreviewChange
                )
                SwitchRow(
                    title = "Sound",
                    subtitle = "Play a tone for new messages",
                    checked = settings.sound,
                    onCheckedChange = onSoundChange
                )
                HorizontalDivider(color = NcTheme.extra.sectionBorder)
                SoundToneRow(
                    title = "Message tone",
                    subtitle = "For a message that arrives while the chat is closed. Tap to hear it.",
                    options = listOf(
                        com.nchat.app.R.raw.notification_1 to "Tone 1",
                        com.nchat.app.R.raw.notification_2 to "Tone 2"
                    ),
                    selected = notificationRes,
                    onPick = { res ->
                        ServiceLocator.sounds.setNotification(res)
                        TonePreview.play(previewContext, res)
                        ServiceLocator.notifications.rebuildSoundChannels()
                    }
                )
                HorizontalDivider(color = NcTheme.extra.sectionBorder)
                SoundToggleRow(
                    title = "Sounds in chats",
                    subtitle = "A soft pop when a message arrives in the open chat, and one for your own message.",
                    checked = chatSounds,
                    onChange = { on ->
                        ServiceLocator.sounds.setChatSounds(on)
                        ChatSounds.setEnabled(on)
                    }
                )
                HorizontalDivider(color = NcTheme.extra.sectionBorder)
                SwitchRow(
                    title = "Vibrate",
                    subtitle = "Buzz when a message arrives",
                    checked = settings.vibrate,
                    onCheckedChange = onVibrateChange,
                    last = true
                )
            }
        }

        item(key = "calls") {
            PaneSection(title = "Call notifications") {
                SwitchRow(
                    title = "Calls",
                    subtitle = "Ring for incoming voice and video calls",
                    checked = settings.calls,
                    onCheckedChange = onCallsChange
                )
                HorizontalDivider(color = NcTheme.extra.sectionBorder)
                SoundToneRow(
                    title = "Ringtone",
                    subtitle = "NChat's own ring. Tap a tone to hear it.",
                    options = listOf(
                        com.nchat.app.R.raw.ringtone_1 to "Ring 1",
                        com.nchat.app.R.raw.ringtone_2 to "Ring 2"
                    ),
                    selected = ringtoneRes,
                    onPick = { res ->
                        ServiceLocator.sounds.setRingtone(res)
                        TonePreview.play(previewContext, res)
                        ServiceLocator.notifications.rebuildSoundChannels()
                    }
                )
            }
        }

        /*
         * The one row that decides whether NChat behaves like a messenger at all when it is not
         * on screen. It is a switch rather than a hidden default because the cost is visible: a
         * permanent (quiet) line in the shade, and a little battery.
         */
        item(key = "background") {
            PaneSection(title = "While the app is closed") {
                SwitchRow(
                    title = "Deliver in the background",
                    subtitle = "Keep NChat connected — the only way to get messages without Google",
                    checked = settings.background,
                    onCheckedChange = onBackgroundChange
                )
                SettingRow(
                    title = "Battery usage",
                    subtitle = "Let NChat stay awake so alerts are not delayed",
                    onClick = onBatterySettings,
                    last = true
                )
            }
        }
    }
}

/**
 * Settings ▸ Storage and data.
 *
 * Every row is measured from a directory this app owns (`StorageReport`), so the numbers are real
 * instead of a guess, and clearing one only ever touches that directory. Rows whose loss is
 * *invisible* — the message cache, the drafts-and-lists file — are marked and confirmed, because
 * "free up 40 MB" should not quietly cost somebody their unsent paragraph.
 */
@Composable
fun StoragePane(onBack: () -> Unit) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf<List<StorageEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var pendingClear by remember { mutableStateOf<StorageEntry?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        entries = com.nchat.app.data.local.StorageReport.scanAsync(context)
        loading = false
    }

    val total = entries.sumOf { it.bytes }

    SettingsPaneScaffold(
        title = "Storage and data",
        subtitle = if (loading) "Measuring…" else "${com.nchat.app.data.local.StorageReport.format(total)} on this device",
        onBack = onBack
    ) {
        item(key = "summary") {
            PaneSection(title = "Used by NChat") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = com.nchat.app.data.local.StorageReport.format(total),
                            color = PaneTitle,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Media, message history and updates",
                            color = PaneBody,
                            fontSize = 11.sp
                        )
                    }
                    if (total > 0L) {
                        Text(
                            text = "Clear all",
                            color = Color(0xFFDC2626),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    scope.launch {
                                        busy = "all"
                                        entries.forEach { entry ->
                                            com.nchat.app.data.local.StorageReport.clear(context, entry.key)
                                        }
                                        entries = com.nchat.app.data.local.StorageReport.scanAsync(context)
                                        busy = null
                                        NcToaster.show("Storage cleared")
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        items(items = entries, key = { it.key }) { entry ->
            PaneSection {
                StorageRow(
                    entry = entry,
                    busy = busy == entry.key,
                    onClear = {
                        if (entry.destructive) pendingClear = entry else {
                            scope.launch {
                                busy = entry.key
                                com.nchat.app.data.local.StorageReport.clear(context, entry.key)
                                entries = com.nchat.app.data.local.StorageReport.scanAsync(context)
                                busy = null
                                NcToaster.show("Cleared ${entry.label.lowercase()}")
                            }
                        }
                    }
                )
            }
        }

        item(key = "safe-cleanup") {
            PaneSection(title = "Safe cleanup") {
                Column(modifier = Modifier.padding(NcSpace.md)) {
                    Text(
                        text = "Temp files and preview caches never delete your originals in NChat/Media — verified by StorageReport guards",
                        color = PaneBody, fontSize = 11.sp, lineHeight = 15.sp
                    )
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val freed = com.nchat.app.data.local.StorageReport.clearTemp(context)
                                    entries = com.nchat.app.data.local.StorageReport.scanAsync(context)
                                    NcToaster.show("Temp cleared — freed ${com.nchat.app.data.local.StorageReport.format(freed)}")
                                }
                            }, modifier = Modifier.weight(1f)
                        ) { Text("Clear temp", fontSize = 12.sp) }
                        androidx.compose.material3.OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val freed = com.nchat.app.data.local.StorageReport.clearPreviewCache(context)
                                    entries = com.nchat.app.data.local.StorageReport.scanAsync(context)
                                    NcToaster.show("Previews cleared — originals kept (${com.nchat.app.data.local.StorageReport.format(freed)})")
                                }
                            }, modifier = Modifier.weight(1f)
                        ) { Text("Clear previews", fontSize = 12.sp) }
                    }
                }
            }
        }

        item(key = "auto-download") {
            var prefs by remember { mutableStateOf(com.nchat.app.data.media.MediaAutoDownloadPrefsStore.load(context)) }
            fun save(next: com.nchat.app.data.media.AutoDownloadPrefs) {
                prefs = next; com.nchat.app.data.media.MediaAutoDownloadPrefsStore.save(context, next)
            }
            PaneSection(title = "Auto-download") {
                SettingRow(title = "Photos on Wi-Fi", subtitle = "Auto-download images when on Wi-Fi", value = if (prefs.photosOnWifi) "On" else "Off", onClick = { save(prefs.copy(photosOnWifi = !prefs.photosOnWifi)) })
                SettingRow(title = "Photos on mobile data", subtitle = "Auto-download images on mobile", value = if (prefs.photosOnMobile) "On" else "Off", onClick = { save(prefs.copy(photosOnMobile = !prefs.photosOnMobile)) })
                SettingRow(title = "Videos on Wi-Fi", subtitle = "Auto-download videos when on Wi-Fi", value = if (prefs.videosOnWifi) "On" else "Off", onClick = { save(prefs.copy(videosOnWifi = !prefs.videosOnWifi)) })
                SettingRow(title = "Videos on mobile", subtitle = "Videos are large — off recommended", value = if (prefs.videosOnMobile) "On" else "Off", onClick = { save(prefs.copy(videosOnMobile = !prefs.videosOnMobile)) })
                SettingRow(title = "Documents on Wi-Fi", subtitle = "Auto-download PDFs & files", value = if (prefs.documentsOnWifi) "On" else "Off", onClick = { save(prefs.copy(documentsOnWifi = !prefs.documentsOnWifi)) })
                SettingRow(title = "Audio on Wi-Fi", subtitle = "Voice notes & audio clips", value = if (prefs.audioOnWifi) "On" else "Off", onClick = { save(prefs.copy(audioOnWifi = !prefs.audioOnWifi)) }, last = true)
            }
            Text(
                text = "Roaming auto-download is always off — respects storage & data saver. Changes apply immediately; media already downloaded stays.",
                color = PaneBody, fontSize = 11.sp, lineHeight = 15.sp,
                modifier = Modifier.padding(horizontal = NcSpace.xs, vertical = 6.dp)
            )
        }
    }

    pendingClear?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingClear = null },
            title = { Text("Clear ${entry.label.lowercase()}?", fontWeight = FontWeight.SemiBold) },
            text = { Text(entry.detail, fontSize = 13.sp) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = null
                        scope.launch {
                            busy = entry.key
                            com.nchat.app.data.local.StorageReport.clear(context, entry.key)
                            entries = com.nchat.app.data.local.StorageReport.scanAsync(context)
                            busy = null
                            NcToaster.show("Cleared ${entry.label.lowercase()}")
                        }
                    }
                ) {
                    Text("Clear", color = Color(0xFFDC2626), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = null }) {
                    Text("Cancel", color = PaneBody)
                }
            }
        )
    }
}

@Composable
private fun StorageRow(entry: StorageEntry, busy: Boolean, onClear: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.label,
                color = PaneTitle,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${com.nchat.app.data.local.StorageReport.format(entry.bytes)} · ${entry.detail}",
                color = PaneBody,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Spacer(modifier = Modifier.size(NcSpace.sm))
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = PaneTitle
            )
        } else if (entry.bytes > 0L) {
            Text(
                text = "Clear",
                color = if (entry.destructive) Color(0xFFDC2626) else MaterialTheme.colorScheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

/** Settings ▸ Blocked users: everyone the user has blocked, with a one-tap unblock. */
@Composable
fun BlockedUsersPane(
    blockedPeople: List<BlockedContact>,
    onBack: () -> Unit,
    onUnblock: (BlockedContact) -> Unit
) {
    SettingsPaneScaffold(
        title = "Blocked Users",
        subtitle = "Manage blocked contacts",
        onBack = onBack
    ) {
        if (blockedPeople.isEmpty()) {
            item(key = "blocked-empty") {
                val extra = NcTheme.extra
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(extra.sectionFill)
                        .border(1.dp, extra.sectionBorder, RoundedCornerShape(16.dp))
                        .padding(vertical = 40.dp, horizontal = NcSpace.lg),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(extra.accentSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = null,
                            tint = extra.accentText,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text(
                        text = "No blocked users",
                        color = PaneTitle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = NcSpace.md)
                    )
                    Text(
                        text = "Blocking pauses the conversation — nothing is deleted. " +
                            "Unblock and you both continue exactly where you left off.",
                        color = PaneBody,
                        fontSize = 11.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        } else {
            item(key = "blocked-list") {
                PaneSection {
                    blockedPeople.forEachIndexed { index, person ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NcAvatar(name = person.name, imageUrl = person.avatarUrl, size = 40.dp)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = NcSpace.md)
                            ) {
                                Text(
                                    text = person.name,
                                    color = PaneTitle,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Blocked — chat and history kept",
                                    color = PaneBody,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                            Text(
                                text = "Unblock",
                                color = PaneColorAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onUnblock(person) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        if (index != blockedPeople.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 66.dp),
                                thickness = 1.dp,
                                color = NcTheme.extra.divider
                            )
                        }
                    }
                }
            }

            item(key = "blocked-footer") {
                Spacer(modifier = Modifier.height(NcSpace.xs))
                Text(
                    text = "Blocked contacts cannot call you or see your status updates.",
                    color = PaneBody,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = NcSpace.xs)
                )
            }
        }
    }
}

private val PaneColorAccent: Color
    @Composable get() = NcTheme.extra.accentText

/** A small filled pill used for primary actions in settings panes. */
@Composable
private fun PaneButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = rememberPressSource()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF7C3AED))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .pressFeedback(interaction)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Text(text = label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Settings ▸ Chats — the wallpaper picker.
 *
 * The row that opens this has always said "wallpapers" and never did anything. A background is
 * the cheapest real personalisation a messenger can offer: it is drawn by Compose, stored as one
 * string, and applies to every conversation at once, so there is nothing to download and nothing
 * to go wrong. The tiles are the wallpapers themselves rather than names, because "Sand" means
 * nothing until you see it.
 */
@Composable
fun ChatsPane(onBack: () -> Unit) {
    val store = com.nchat.app.data.ServiceLocator.wallpapers
    val selected by store.selection.collectAsState()
    val current = com.nchat.app.data.local.Wallpaper.entries
        .firstOrNull { it.id == selected } ?: com.nchat.app.data.local.Wallpaper.Default
    SettingsPaneScaffold(
        title = "Chats",
        subtitle = "Wallpaper for every conversation",
        onBack = onBack
    ) {
        item(key = "preview") {
            PaneSection(title = "Preview") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    ChatBackdrop(wallpaper = current)
                    // Two sample bubbles, so the choice is judged the way it will be seen: behind
                    // a conversation, not as a colour chip in a list.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(NcSpace.md),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = 190.dp)
                                .clip(RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp))
                                .background(NcTheme.extra.bubbleIncoming)
                                .border(1.dp, NcTheme.extra.bubbleIncomingBorder, RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "How does this one look?",
                                color = NcTheme.extra.bubbleIncomingText,
                                fontSize = 12.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.End)
                                .widthIn(max = 170.dp)
                                .clip(RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp))
                                .background(Brush.linearGradient(NcTheme.extra.brandGradient))
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(text = "Like this", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item(key = "wallpapers") {
            PaneSection(title = "Wallpapers") {
                Column(modifier = Modifier.padding(NcSpace.sm)) {
                    com.nchat.app.data.local.Wallpaper.entries.chunked(4).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(NcSpace.sm)
                        ) {
                            row.forEach { wallpaper ->
                                WallpaperTile(
                                    wallpaper = wallpaper,
                                    selected = wallpaper == current,
                                    onClick = {
                                        store.set(wallpaper.id)
                                        NcToaster.show("Wallpaper: ${wallpaper.label}")
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = NcSpace.xs)
                                )
                            }
                            // Keeps the last row the same tile size as the others.
                            repeat(4 - row.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        item(key = "note") {
            PaneSection {
                Column(modifier = Modifier.padding(NcSpace.md)) {
                    Text(
                        text = "The wallpaper applies to every chat. It is stored on this phone only — " +
                            "the other person sees their own.",
                        color = PaneBody,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                    if (current != com.nchat.app.data.local.Wallpaper.Default) {
                        Text(
                            text = "Reset to the default",
                            color = Color(0xFF7C3AED),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .padding(top = NcSpace.sm)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    store.set(com.nchat.app.data.local.Wallpaper.Default.id)
                                    NcToaster.show("Wallpaper reset")
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        item(key = "storage") {
            PaneSection(title = "Chat history") {
                Column(modifier = Modifier.padding(NcSpace.md)) {
                    Text(
                        text = "Messages are kept on this device and on the server. To see how much " +
                            "space they take, or to clear the media cache, open Storage and data.",
                        color = PaneBody,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}

/**
 * One tone choice: the two files named so they can be told apart, and a tap that both picks and
 * plays — choosing a ringtone by name alone is choosing blind.
 */
@Composable
private fun SoundToneRow(
    title: String,
    subtitle: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    onPick: (Int) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp)) {
        Text(text = title, color = PaneTitle, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            text = subtitle,
            color = PaneBody,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(top = 2.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (res, label) ->
                val active = res == selected
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) Color(0xFF7C3AED).copy(alpha = 0.12f) else NcTheme.extra.surfaceMuted)
                        .border(
                            1.dp,
                            if (active) Color(0xFF7C3AED) else Color.Transparent,
                            RoundedCornerShape(12.dp)
                        )
                        .clickable { onPick(res) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.PlayCircle,
                        contentDescription = null,
                        tint = if (active) Color(0xFF7C3AED) else PaneBody,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = label,
                        color = if (active) Color(0xFF7C3AED) else PaneTitle,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.padding(start = 7.dp)
                    )
                }
            }
        }
    }
}

/** A plain on/off row, for "Sounds in chats". */
@Composable
private fun SoundToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = PaneTitle, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                color = PaneBody,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 2.dp, end = 10.dp)
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Color(0xFF7C3AED),
                uncheckedThumbColor = Color(0xFFF8FAFC),
                uncheckedTrackColor = Color(0xFFCBD5E1),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

/** One wallpaper: the gradient itself, ringed when chosen. */
@Composable
private fun WallpaperTile(
    wallpaper: com.nchat.app.data.local.Wallpaper,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(shape)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) Color(0xFF7C3AED) else Color(0x1A0F172A),
                    shape = shape
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            // The tile *is* the wallpaper — the mesh, the painting, the gradient — not a swatch of
            // its average colour. Beating inside the same clip keeps the drift from bleeding out.
            Box(modifier = Modifier.fillMaxSize().clip(shape)) {
                ChatBackdrop(wallpaper = wallpaper)
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(NcTheme.extra.brandGradient)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
        Text(
            text = wallpaper.label,
            color = if (selected) Color(0xFF7C3AED) else PaneBody,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

/**
 * Settings ▸ Chat backup.
 *
 * A phone that is new to an account, and one the account was erased from, hold none of the keys
 * its encrypted messages were opened with. This page is how the messages get there all the
 * same: one file, sealed under a passphrase, stored at a predictable Download/NChat/Backups
 * location so manual and scheduled backups use the same place. Older Android versions need
 * the platform's legacy write permission; newer versions use MediaStore.
 *
 * A manual passphrase is cleared after the operation. The separately enabled daily backup
 * keeps a protected passphrase copy on this phone. Leaving the page waits for backup or restore.
 */
@Composable
fun BackupPane(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val backup = ServiceLocator.chatBackup
    val scope = rememberCoroutineScope()
    var passphrase by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var restorePassphrase by remember { mutableStateOf("") }
    var automaticPassphrase by remember { mutableStateOf("") }
    var automaticRepeated by remember { mutableStateOf("") }
    var automaticNotice by remember { mutableStateOf<String?>(null) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }
    val signedInAccount = ServiceLocator.tokens.userId
    var backupStatus by remember(signedInAccount) {
        mutableStateOf(com.nchat.app.data.backup.AutomaticBackupWorker.statusText(context, signedInAccount))
    }
    val requestLegacyStorage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionNotice = if (granted) "Storage access granted. Tap your backup action again to continue."
        else "Storage permission is needed on Android 9 and older to save backups in Downloads."
    }
    var shown by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var saveNotice by remember { mutableStateOf<String?>(null) }
    var restoreNotice by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = busy != null) { }

    val restoreFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source ->
        if (source == null) return@rememberLauncherForActivityResult
        val secret = restorePassphrase
        if (secret.isBlank()) {
            restoreNotice = BackupText.NO_PASSPHRASE
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            busy = BackupText.RESTORING
            restoreNotice = try {
                BackupText.restored(backup.restore(source, secret.toCharArray())).also { restorePassphrase = "" }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: E2eeBackup.Failure) {
                BackupText.failed(failure)
            } catch (_: Throwable) {
                BackupText.NOT_READ
            }
            busy = null
        }
    }

    SettingsPaneScaffold(
        title = "Chat backup",
        subtitle = BackupText.SUBTITLE,
        onBack = { if (busy == null) onBack() }
    ) {
        item(key = "about") {
            PaneSection {
                Text(
                    text = BackupText.ABOUT,
                    color = PaneBody,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(14.dp)
                )
                if (com.nchat.app.data.backup.AutomaticBackupWorker.requiresLegacyStoragePermission()) {
                    BackupNote("On Android 9 and older, Android will ask for storage permission so NChat can save the backup in Downloads. No other storage access is requested.")
                }
                backupStatus?.let { BackupNotice(it) }
                permissionNotice?.let { BackupNotice(it) }
            }
        }

        item(key = "automatic") {
            PaneSection(title = "Automatic daily backup") {
                Column(modifier = Modifier.padding(14.dp)) {
                    BackupNote("NChat keeps one encrypted backup in ${BackupText.BACKUP_LOCATION}, with a separate account folder. It remains available if NChat is uninstalled. Android runs the daily backup when it can; keep the passphrase safe because NChat cannot recover it.")
                    PassphraseField("Backup passphrase", automaticPassphrase, shown, busy == null) { automaticPassphrase = it }
                    PassphraseField("The same passphrase again", automaticRepeated, shown, busy == null) { automaticRepeated = it }
                    PaneButton(label = "Turn on daily backup", modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        val account = ServiceLocator.tokens.userId
                        val problem = BackupText.passphraseProblem(automaticPassphrase, automaticRepeated)
                        if (!ServiceLocator.tokens.signedIn.value || account.isNullOrBlank()) {
                            automaticNotice = "Sign in before setting up automatic backup."
                        } else if (problem != null) {
                            automaticNotice = problem
                        } else if (!com.nchat.app.data.backup.AutomaticBackupWorker.hasRequiredStoragePermission(context)) {
                            requestLegacyStorage.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            automaticNotice = "Grant storage permission, then tap Turn on daily backup again."
                        } else {
                            automaticNotice = try {
                                com.nchat.app.data.backup.AutomaticBackupWorker.enable(
                                    context, account, automaticPassphrase
                                )
                                automaticPassphrase = ""
                                automaticRepeated = ""
                                "Daily encrypted backup is on. Find it in ${BackupText.BACKUP_LOCATION}."
                            } catch (_: Throwable) { "Automatic backup could not be enabled on this device." }
                        }
                    }
                    automaticNotice?.let { BackupNotice(it) }
                }
            }
        }

        item(key = "save") {
            PaneSection(title = "Back up") {
                Column(modifier = Modifier.padding(14.dp)) {
                    PassphraseField("Passphrase", passphrase, shown, busy == null) { passphrase = it }
                    PassphraseField("The same passphrase again", repeated, shown, busy == null) { repeated = it }
                    BackupNote(BackupText.PASSPHRASE_ADVICE + " The latest copy is saved in ${BackupText.BACKUP_LOCATION}. It replaces this account's previous copy only after the new backup succeeds.")
                    PaneButton(
                        label = "Back up now",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        if (busy != null) return@PaneButton
                        val problem = BackupText.passphraseProblem(passphrase, repeated)
                        saveNotice = problem
                        if (problem == null) {
                            if (!com.nchat.app.data.backup.AutomaticBackupWorker.hasRequiredStoragePermission(context)) {
                                requestLegacyStorage.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                saveNotice = "Grant storage permission, then tap Back up now again."
                                return@PaneButton
                            }
                            val account = ServiceLocator.tokens.userId
                            if (!ServiceLocator.tokens.signedIn.value || account.isNullOrBlank()) {
                                saveNotice = "Sign in before creating a backup."
                            } else {
                                scope.launch {
                                    busy = BackupText.SAVING
                                    saveNotice = try {
                                        BackupText.written(
                                            com.nchat.app.data.backup.AutomaticBackupWorker.saveLatest(
                                                context, account, passphrase.toCharArray()
                                            )
                                        )
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (_: Throwable) {
                                        BackupText.NOT_SAVED
                                    }
                                    backupStatus = com.nchat.app.data.backup.AutomaticBackupWorker.statusText(context, account)
                                    passphrase = ""
                                    repeated = ""
                                    busy = null
                                }
                            }
                        }
                    }
                    saveNotice?.let { BackupNotice(it) }
                }
            }
        }

        item(key = "restore") {
            PaneSection(title = "Restore") {
                Column(modifier = Modifier.padding(14.dp)) {
                    PassphraseField("Passphrase of the backup", restorePassphrase, shown, busy == null) { restorePassphrase = it }
                    BackupNote(BackupText.RESTORE_ADVICE)
                    PaneButton(
                        label = "Choose backup file…",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        if (busy != null) return@PaneButton
                        if (restorePassphrase.isBlank()) {
                            restoreNotice = BackupText.NO_PASSPHRASE
                        } else {
                            restoreNotice = null
                            restoreFrom.launch(arrayOf("*/*"))
                        }
                    }
                    restoreNotice?.let { BackupNotice(it) }
                }
            }
        }

        item(key = "state") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = NcSpace.xs, vertical = NcSpace.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val working = busy
                if (working != null) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = PaneValue)
                    Text(
                        text = working,
                        color = PaneBody,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = NcSpace.sm)
                    )
                } else {
                    Text(
                        text = if (shown) "Hide what I type" else "Show what I type",
                        color = PaneValue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { shown = !shown }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

/** One line for a passphrase: no suggestions, nothing learned by the keyboard, hidden unless asked for. */
@Composable
private fun PassphraseField(label: String, value: String, shown: Boolean, enabled: Boolean, onValueChange: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
    ) {
        Text(
            text = label,
            color = PaneBody,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 2.dp, bottom = 4.dp)
        )
        val extra = NcTheme.extra
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(extra.surfaceMuted)
                .border(1.dp, extra.inputBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = PaneTitle),
                cursorBrush = SolidColor(PaneValue),
                visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun BackupNote(text: String) {
    Text(text = text, color = PaneBody, fontSize = 11.sp, lineHeight = 15.sp)
}

/** What the last backup or restore came to. */
@Composable
private fun BackupNotice(text: String) {
    val extra = NcTheme.extra
    Text(
        text = text,
        color = PaneTitle,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(extra.accentSurface)
            .padding(10.dp)
    )
}

/**
 * Settings ▸ Account security: password change, active session management, and
 * self-service account deletion.
 */
@Composable
fun AccountSecurityPane(onBack: () -> Unit) {
    val auth = ServiceLocator.authRepository
    val scope = rememberCoroutineScope()

    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPasswords by remember { mutableStateOf(false) }
    var changingPassword by remember { mutableStateOf(false) }
    var passwordNotice by remember { mutableStateOf<String?>(null) }

    var sessions by remember { mutableStateOf<List<ActiveSession>>(emptyList()) }
    var loadingSessions by remember { mutableStateOf(true) }
    var sessionsError by remember { mutableStateOf<String?>(null) }
    var revokingId by remember { mutableStateOf<String?>(null) }
    var revokingOthers by remember { mutableStateOf(false) }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var deletePassword by remember { mutableStateOf("") }
    var showDeletePassword by remember { mutableStateOf(false) }
    var deletingAccount by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }

    fun reloadSessions() {
        scope.launch {
            loadingSessions = true
            sessionsError = null
            val result = auth.activeSessions()
            result.onSuccess { list ->
                sessions = list
            }.onFailure { err ->
                sessionsError = com.nchat.app.core.util.UserMessages.cause(err)
            }
            loadingSessions = false
        }
    }

    LaunchedEffect(Unit) { reloadSessions() }

    SettingsPaneScaffold(
        title = "Account security",
        subtitle = "Password, active sessions, delete account",
        onBack = onBack
    ) {
        item(key = "change-password") {
            PaneSection(title = "Change password") {
                Column(modifier = Modifier.padding(NcSpace.md)) {
                    PassphraseField(
                        label = "Current password",
                        value = currentPassword,
                        shown = showPasswords,
                        enabled = !changingPassword,
                        onValueChange = { currentPassword = it; passwordNotice = null }
                    )
                    PassphraseField(
                        label = "New password (min 6 characters)",
                        value = newPassword,
                        shown = showPasswords,
                        enabled = !changingPassword,
                        onValueChange = { newPassword = it; passwordNotice = null }
                    )
                    PassphraseField(
                        label = "Confirm new password",
                        value = confirmPassword,
                        shown = showPasswords,
                        enabled = !changingPassword,
                        onValueChange = { confirmPassword = it; passwordNotice = null }
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (showPasswords) "Hide passwords" else "Show passwords",
                            color = PaneValue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showPasswords = !showPasswords }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                        if (changingPassword) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = PaneValue
                            )
                        } else {
                            PaneButton(
                                label = "Update password",
                                modifier = Modifier.widthIn(min = 148.dp)
                            ) {
                                val error = validatePasswordChange(currentPassword, newPassword, confirmPassword)
                                if (error != null) {
                                    passwordNotice = error
                                    return@PaneButton
                                }
                                scope.launch {
                                    changingPassword = true
                                    passwordNotice = null
                                    when (val res = auth.changePassword(currentPassword, newPassword)) {
                                        is AuthResult.Success -> {
                                            currentPassword = ""
                                            newPassword = ""
                                            confirmPassword = ""
                                            passwordNotice = "Password updated. All other sessions were signed out."
                                            NcToaster.show("Password updated")
                                            reloadSessions()
                                        }
                                        is AuthResult.Failure -> {
                                            passwordNotice = res.message
                                        }
                                    }
                                    changingPassword = false
                                }
                            }
                        }
                    }

                    passwordNotice?.let { BackupNotice(it) }
                }
            }
        }

        item(key = "active-sessions") {
            PaneSection(title = "Active sessions") {
                Column(modifier = Modifier.padding(NcSpace.md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                loadingSessions -> "Checking active sessions…"
                                sessionsError != null -> sessionsError!!
                                else -> "${sessions.size} active session${if (sessions.size == 1) "" else "s"}"
                            },
                            color = if (sessionsError != null) Color(0xFFDC2626) else PaneBody,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Refresh",
                            color = PaneValue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !loadingSessions) { reloadSessions() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    if (sessions.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        sessions.forEachIndexed { index, session ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = session.deviceLabel,
                                            color = PaneTitle,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (session.isCurrent) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "This device",
                                                color = PaneValue,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(NcTheme.extra.accentSurface)
                                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "Signed in ${formatSessionTimestamp(session.createdAt)}",
                                        color = PaneBody,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                if (!session.isCurrent) {
                                    Spacer(Modifier.width(8.dp))
                                    val busy = revokingId == session.id
                                    Text(
                                        text = if (busy) "…" else "Sign out",
                                        color = Color(0xFFDC2626),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(enabled = !busy && !revokingOthers) {
                                                scope.launch {
                                                    revokingId = session.id
                                                    when (val res = auth.revokeSession(session.id)) {
                                                        is AuthResult.Success -> {
                                                            sessions = sessions.filterNot { it.id == session.id }
                                                            NcToaster.show("Session signed out")
                                                        }
                                                        is AuthResult.Failure -> NcToaster.show(res.message)
                                                    }
                                                    revokingId = null
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (index < sessions.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = NcTheme.extra.divider)
                            }
                        }

                        if (sessions.count { !it.isCurrent } > 0) {
                            Spacer(Modifier.height(10.dp))
                            val extra = NcTheme.extra
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(extra.dangerSurface)
                                    .border(1.dp, extra.dangerBorder, RoundedCornerShape(12.dp))
                                    .clickable(enabled = !revokingOthers) {
                                        scope.launch {
                                            revokingOthers = true
                                            when (val res = auth.revokeOtherSessions()) {
                                                is AuthResult.Success -> {
                                                    NcToaster.show("Other sessions signed out")
                                                    reloadSessions()
                                                }
                                                is AuthResult.Failure -> NcToaster.show(res.message)
                                            }
                                            revokingOthers = false
                                        }
                                    }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = if (revokingOthers) "Signing out other sessions…" else "Sign out all other sessions",
                                    color = extra.dangerText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "delete-account") {
            PaneSection(title = "Danger zone") {
                Column(modifier = Modifier.padding(NcSpace.md)) {
                    Text(
                        text = "Delete account",
                        color = Color(0xFFDC2626),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Permanently deletes your account and profile, and erases NChat data and encryption keys from this phone. Other people keep their messages, shown as from a deleted account. This cannot be undone.",
                        color = PaneBody,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFDC2626))
                            .clickable {
                                deletePassword = ""
                                deleteError = null
                                showDeletePassword = false
                                showDeleteDialog = true
                            }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "Delete my account",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!deletingAccount) showDeleteDialog = false
            },
            title = { Text("Delete account permanently?", color = Color(0xFFDC2626)) },
            text = {
                Column {
                    Text(
                        text = "Enter your password to confirm. Your account and NChat data on this phone will be erased and cannot be recovered. Other people keep their messages, shown as from a deleted account.",
                        fontSize = 13.sp,
                        color = PaneBody,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    PassphraseField(
                        label = "Account password",
                        value = deletePassword,
                        shown = showDeletePassword,
                        enabled = !deletingAccount,
                        onValueChange = { deletePassword = it; deleteError = null }
                    )
                    Text(
                        text = if (showDeletePassword) "Hide password" else "Show password",
                        color = PaneValue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showDeletePassword = !showDeletePassword }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    deleteError?.let { err ->
                        Text(
                            text = err,
                            color = Color(0xFFDC2626),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deletingAccount,
                    onClick = {
                        if (deletePassword.isEmpty()) {
                            deleteError = "Enter your password to confirm"
                            return@TextButton
                        }
                        scope.launch {
                            deletingAccount = true
                            deleteError = null
                            when (val res = auth.deleteAccount(deletePassword)) {
                                is AuthResult.Success -> {
                                    showDeleteDialog = false
                                }
                                is AuthResult.Failure -> {
                                    deleteError = res.message
                                }
                            }
                            deletingAccount = false
                        }
                    }
                ) {
                    Text(
                        text = if (deletingAccount) "Deleting…" else "Delete permanently",
                        color = Color(0xFFDC2626),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !deletingAccount,
                    onClick = { showDeleteDialog = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun formatSessionTimestamp(raw: String): String {
    val clean = raw.trim().replace('T', ' ').removeSuffix("Z")
    return if (clean.length >= 16) clean.substring(0, 16) + " UTC" else clean.ifEmpty { "recently" }
}

/**
 * Settings ▸ Appearance: System / Light / Dark selector plus Obsidian Aurora vs AMOLED Black
 * glassmorphism styles, with a live mini chat preview card that updates on every tap.
 */
@Composable
fun AppearancePane(
    settings: AppearanceSettings,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDarkStyleChange: (DarkStyle) -> Unit,
    onBack: () -> Unit
) {
    val extra = NcTheme.extra

    SettingsPaneScaffold(
        title = "Appearance",
        subtitle = "Theme & glassmorphic dark mode",
        onBack = onBack
    ) {
        item(key = "live-preview") {
            PaneSection(title = "Live preview") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(174.dp)
                        .background(Brush.linearGradient(extra.bodyGradient))
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Mini brand glass header bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Brush.linearGradient(extra.brandGradient))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.24f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("N", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(modifier = Modifier.padding(start = 10.dp)) {
                                Text(
                                    text = "NChat Preview",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (extra.isDark) settings.darkStyle.label else "Light Violet Glass",
                                    color = Color.White.copy(alpha = 0.8f),
                                    fontSize = 10.sp
                                )
                            }
                        }

                        // Sample incoming & outgoing bubbles over the active backdrop
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 220.dp)
                                    .clip(RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp))
                                    .background(extra.bubbleIncoming)
                                    .border(
                                        1.dp,
                                        extra.bubbleIncomingBorder,
                                        RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = "This frosted midnight glass looks awesome ✨",
                                    color = extra.bubbleIncomingText,
                                    fontSize = 12.sp
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .widthIn(max = 210.dp)
                                    .clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                                    .background(Brush.linearGradient(extra.bubbleMineGradient))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Zero compromise on beauty!",
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                                Icon(
                                    imageVector = Icons.Rounded.DoneAll,
                                    contentDescription = "Read",
                                    tint = Color(0xFFE0F2FE),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "theme-mode") {
            PaneSection(title = "Theme mode") {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    val selected = settings.themeMode == mode
                    val icon = when (mode) {
                        ThemeMode.System -> Icons.Rounded.BrightnessAuto
                        ThemeMode.Light -> Icons.Rounded.LightMode
                        ThemeMode.Dark -> Icons.Rounded.DarkMode
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onThemeModeChange(mode)
                                NcToaster.show("Theme: ${mode.label}")
                            }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (selected) extra.accentSurface else extra.surfaceMuted)
                                .border(
                                    1.dp,
                                    if (selected) extra.accentText.copy(alpha = 0.55f) else extra.divider,
                                    RoundedCornerShape(11.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = if (selected) extra.accentText else extra.textTertiary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = mode.label,
                                color = PaneTitle,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                            Text(
                                text = mode.subtitle,
                                color = PaneBody,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(extra.brandGradient)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    if (index != ThemeMode.entries.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 64.dp),
                            thickness = 1.dp,
                            color = extra.divider
                        )
                    }
                }
            }
        }

        item(key = "dark-style") {
            PaneSection(title = "Dark glass style") {
                Column(
                    modifier = Modifier.padding(NcSpace.md),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DarkStyle.entries.forEach { style ->
                        val selected = settings.darkStyle == style
                        val swatchColors = when (style) {
                            DarkStyle.Aurora -> listOf(Color(0xFF070514), Color(0xFF1F1147), Color(0xFF7C3AED))
                            DarkStyle.Amoled -> listOf(Color(0xFF000000), Color(0xFF090514), Color(0xFFA78BFA))
                        }
                        val cardShape = RoundedCornerShape(14.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .background(if (selected) extra.accentSurface else extra.surfaceMuted)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) extra.accentText else extra.divider,
                                    shape = cardShape
                                )
                                .clickable {
                                    onDarkStyleChange(style)
                                    NcToaster.show("Dark style: ${style.label}")
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(swatchColors))
                                    .border(1.5.dp, Color(0x80DDD6FE), CircleShape)
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 12.dp)
                            ) {
                                Text(
                                    text = style.label,
                                    color = PaneTitle,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = style.subtitle,
                                    color = PaneBody,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(extra.brandGradient)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Selected",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
