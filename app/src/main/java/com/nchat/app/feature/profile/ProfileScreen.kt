package com.nchat.app.feature.profile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nchat.app.core.designsystem.NcBackdrop
import com.nchat.app.core.designsystem.NcAvatar
import com.nchat.app.core.designsystem.NcSpace
import com.nchat.app.core.designsystem.NcTheme
import com.nchat.app.core.util.ImageCrop
import com.nchat.app.core.util.UsernamePolicy
import com.nchat.app.data.repository.UsernameChange
import kotlinx.coroutines.launch
import com.nchat.app.data.model.UserProfile

private val Violet: Color
    @Composable get() = NcTheme.extra.accentText
private val Slate900: Color
    @Composable get() = NcTheme.extra.textPrimary
private val Slate800: Color
    @Composable get() = NcTheme.extra.textPrimary
private val Slate500: Color
    @Composable get() = NcTheme.extra.textTertiary
private val Slate400: Color
    @Composable get() = NcTheme.extra.textMuted

/**
 * The `profile` section of `Settings.tsx`: big avatar with the camera upload button
 * (which routes through [ImageCropperScreen]) and the inline-editable Name and About
 * fields, with Username / Phone shown read-only.
 */
@Composable
fun ProfileScreen(
    profile: UserProfile,
    avatar: ImageBitmap?,
    onBack: () -> Unit,
    onUpdateName: (String) -> Unit,
    onUpdateAbout: (String) -> Unit,
    onAvatarChanged: (ImageBitmap) -> Unit,
    onChangeUsername: suspend (String) -> UsernameChange = { UsernameChange.Failed },
    onCheckUsername: suspend (String) -> Boolean = { true },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var editingName by remember { mutableStateOf(false) }
    var editingAbout by remember { mutableStateOf(false) }
    var nameDraft by remember(profile.fullName) { mutableStateOf(profile.fullName) }
    var aboutDraft by remember(profile.about) { mutableStateOf(profile.about) }
    var pendingCrop by remember { mutableStateOf<ImageBitmap?>(null) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingCrop = ImageCrop.loadFromUri(context, uri)
        }
    }

    pendingCrop?.let { image ->
        ImageCropperScreen(
            image = image,
            onCancel = { pendingCrop = null },
            onCrop = { cropped ->
                onAvatarChanged(cropped)
                pendingCrop = null
            }
        )
        return
    }

    val extra = NcTheme.extra
    NcBackdrop(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Subheader bar adapting to Obsidian Aurora / AMOLED / Light glass
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(extra.surfaceElevated)
                    .statusBarsPadding()
                    .padding(horizontal = NcSpace.md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(extra.surfaceMuted)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Slate800,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = "Profile",
                    color = Slate900,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
                Box(modifier = Modifier.size(36.dp))
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = NcSpace.md, vertical = NcSpace.lg)
            ) {
                // Hero: a soft aurora band with the photo lifted onto its lower edge, then the
                // name, handle and bio exactly as a friend will read them at the top of a chat.
                // The band makes the section a *thing* rather than a floating circle in whitespace.
                val bandBrush = if (extra.isDark) {
                    Brush.linearGradient(
                        listOf(Color(0xFF2A1B4A), Color(0xFF3B1E52), Color(0xFF1B2440))
                    )
                } else {
                    Brush.linearGradient(
                        listOf(Color(0xFFEDE9FE), Color(0xFFFCE7F3), Color(0xFFE0F2FE))
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(122.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .background(bandBrush)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(
                                        (if (extra.isDark) Color(0xFF7C3AED) else Color(0xFFFFFFFF))
                                            .copy(alpha = 0.35f),
                                        Color.Transparent
                                    )
                                ),
                                radius = size.minDimension * 0.42f,
                                center = Offset(size.width * 0.18f, size.height * 0.2f)
                            )
                            drawCircle(
                                brush = Brush.radialGradient(
                                    listOf(
                                        (if (extra.isDark) Color(0xFFD946EF) else Color(0xFFF0ABFC))
                                            .copy(alpha = 0.3f),
                                        Color.Transparent
                                    )
                                ),
                                radius = size.minDimension * 0.38f,
                                center = Offset(size.width * 0.86f, size.height * 0.75f)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 26.dp),
                        contentAlignment = Alignment.BottomEnd
                    ) {
                        Box(
                            modifier = Modifier
                                .size(116.dp)
                                .clip(CircleShape)
                                .background(extra.surfaceElevated)
                                .shadow(14.dp, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            ProfileAvatar(
                                name = profile.fullName,
                                image = avatar,
                                size = 106.dp,
                                imageUrl = profile.avatarUrl
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFD946EF)))
                                )
                                .border(3.dp, extra.surfaceElevated, CircleShape)
                                .clickable {
                                    picker.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.ImageOnly
                                        )
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = "Change photo",
                                tint = Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = NcSpace.lg),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = profile.fullName,
                        color = Slate900,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                    Text(
                        text = profile.handle,
                        color = Violet,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    if (profile.about.isNotBlank()) {
                        Text(
                            text = profile.about,
                            color = Slate500,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, start = NcSpace.lg, end = NcSpace.lg)
                        )
                    }
                }

                // Name and About card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(extra.sectionFill)
                        .border(1.dp, extra.sectionBorder, RoundedCornerShape(20.dp))
                ) {
                    ProfileField(
                        icon = Icons.Rounded.Person,
                        label = "Name",
                        editing = editingName,
                        value = profile.fullName,
                        draft = nameDraft,
                        onDraftChange = { nameDraft = it },
                        onEdit = {
                            nameDraft = profile.fullName
                            editingName = true
                        },
                        onSave = {
                            onUpdateName(nameDraft)
                            editingName = false
                        },
                        onCancel = {
                            nameDraft = profile.fullName
                            editingName = false
                        }
                    )

                    FieldDivider()

                    ProfileField(
                        icon = Icons.Rounded.Edit,
                        label = "About",
                        editing = editingAbout,
                        value = profile.about.ifBlank { "Add a bio" },
                        draft = aboutDraft,
                        onDraftChange = { if (it.length <= 150) aboutDraft = it },
                        multiline = true,
                        counter = "${aboutDraft.length}/150",
                        onEdit = {
                            aboutDraft = profile.about
                            editingAbout = true
                        },
                        onSave = {
                            onUpdateAbout(aboutDraft)
                            editingAbout = false
                        },
                        onCancel = {
                            aboutDraft = profile.about
                            editingAbout = false
                        }
                    )

                    FieldDivider()

                    UsernameField(
                        handle = profile.handle,
                        allowedAtIso = profile.usernameChangeAllowedAt,
                        lastChangedIso = profile.usernameLastChanged,
                        onChange = onChangeUsername,
                        onCheck = onCheckUsername
                    )

                    FieldDivider()

                    ReadOnlyField(
                        icon = Icons.Rounded.Lock,
                        label = "Phone",
                        value = profile.phoneNumber
                    )
                }

                Text(
                    text = "Your profile is how friends find and recognise you on NChat.",
                    color = Slate400,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = NcSpace.lg, bottom = NcSpace.xxl)
                )
            }
        }
    }
}

/** A selected photo, or the same default avatar used throughout the app. */
@Composable
fun ProfileAvatar(
    name: String,
    image: ImageBitmap?,
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    imageUrl: String? = null
) {
    Box(modifier = modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        NcAvatar(name = name, size = size, imageUrl = if (image == null) imageUrl else null)
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun ProfileField(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    editing: Boolean,
    value: String,
    draft: String,
    onDraftChange: (String) -> Unit,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    multiline: Boolean = false,
    counter: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NcSpace.md, vertical = NcSpace.md),
        verticalAlignment = Alignment.Top
    ) {
        FieldIcon(icon)

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(text = label, color = Slate500, fontSize = 11.sp, fontWeight = FontWeight.Medium)

            if (editing) {
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    singleLine = !multiline,
                    textStyle = TextStyle(fontSize = 15.sp, color = Slate800),
                    cursorBrush = SolidColor(Violet),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .heightIn(min = if (multiline) 52.dp else 30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(NcTheme.extra.surfaceMuted)
                        .border(1.dp, NcTheme.extra.inputBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )

                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (counter != null) {
                        Text(
                            text = counter,
                            color = Slate400,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Box(modifier = Modifier.weight(1f))
                    }

                    SmallPill(label = "Save", filled = true, onClick = onSave)
                    Box(modifier = Modifier.size(8.dp))
                    SmallPill(label = "Cancel", filled = false, onClick = onCancel)
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = value,
                        color = Slate800,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onEdit),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit $label",
                            tint = Violet,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * The @handle: unique, and changeable **once every seven days** (the owner's rule of 2026-11-30,
 * enforced by the server).
 *
 * While the week is running the row carries a lock and the date it lifts, not a pencil that fails
 * on press. When it is open, the pencil turns the row into a field that checks availability as you
 * type and reports the server's answer in a quiet line — taken, too soon, or not a valid shape —
 * never a red banner and never a value that appears and then snaps back.
 */
@Composable
private fun UsernameField(
    handle: String,
    allowedAtIso: String?,
    lastChangedIso: String?,
    onChange: suspend (String) -> UsernameChange,
    onCheck: suspend (String) -> Boolean
) {
    val current = handle.removePrefix("@")
    val allowedAt = remember(allowedAtIso, lastChangedIso) {
        UsernamePolicy.allowedAt(allowedAtIso, lastChangedIso)
    }
    val locked = !UsernamePolicy.canChange(allowedAt)
    var editing by remember { mutableStateOf(false) }
    var draft by remember(current) { mutableStateOf(current) }
    var checking by remember { mutableStateOf(false) }
    var available by remember { mutableStateOf<Boolean?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(editing, draft) {
        if (!editing) return@LaunchedEffect
        available = null
        val value = draft
        if (value == current || !UsernamePolicy.isValid(value)) return@LaunchedEffect
        checking = true
        kotlinx.coroutines.delay(350)
        available = runCatching { onCheck(value) }.getOrNull()
        checking = false
    }

    fun save() {
        if (saving) return
        val value = UsernamePolicy.sanitize(draft)
        if (value == current) {
            editing = false
            notice = null
            return
        }
        if (!UsernamePolicy.isValid(value)) {
            notice = "A username is 3–20 letters, numbers or underscores."
            return
        }
        saving = true
        notice = null
        scope.launch {
            when (val result = onChange(value)) {
                UsernameChange.Changed -> {
                    editing = false
                    draft = value
                }
                UsernameChange.Taken -> notice = "That username is already taken."
                is UsernameChange.TooSoon -> {
                    notice = result.allowedAtMillis
                        ?.let { UsernamePolicy.lockedMessage(it) }
                        ?: "A username can be changed once every 7 days."
                }
                UsernameChange.NotAllowed ->
                    notice = "A username is 3–20 letters, numbers or underscores."
                UsernameChange.Failed ->
                    notice = "Could not save that username. Check your connection and try again."
            }
            saving = false
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NcSpace.md, vertical = NcSpace.md),
        verticalAlignment = Alignment.Top
    ) {
        FieldIcon(if (locked) Icons.Rounded.Lock else Icons.Rounded.AlternateEmail, muted = locked)

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(text = "Username", color = Slate500, fontSize = 11.sp, fontWeight = FontWeight.Medium)

            if (editing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .heightIn(min = 40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(NcTheme.extra.surfaceMuted)
                        .border(1.dp, NcTheme.extra.inputBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "@", color = Slate400, fontSize = 15.sp)
                    BasicTextField(
                        value = draft,
                        onValueChange = { raw ->
                            draft = UsernamePolicy.sanitize(raw).take(UsernamePolicy.MAX_LENGTH)
                            notice = null
                        },
                        singleLine = true,
                        enabled = !saving,
                        textStyle = TextStyle(fontSize = 15.sp, color = Slate800),
                        cursorBrush = SolidColor(Violet),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp)
                            .padding(vertical = 8.dp)
                    )
                    when {
                        checking -> CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp,
                            color = Slate400
                        )
                        available == true -> Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Available",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(16.dp)
                        )
                        available == false -> Text(
                            text = "Taken",
                            color = Slate500,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                val line = notice ?: when {
                    draft == current -> "This is your current username."
                    !UsernamePolicy.isValid(draft) -> "3–20 letters, numbers or underscores."
                    available == false -> "Somebody already has this one."
                    available == true -> "This one is free."
                    else -> null
                }
                if (line != null) {
                    Text(
                        text = line,
                        color = Slate400,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.padding(top = 6.dp, start = 2.dp)
                    )
                }

                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f))
                    SmallPill(
                        label = if (saving) "Saving…" else "Save",
                        filled = true,
                        onClick = { save() }
                    )
                    Box(modifier = Modifier.size(8.dp))
                    SmallPill(
                        label = "Cancel",
                        filled = false,
                        onClick = {
                            editing = false
                            draft = current
                            notice = null
                            available = null
                        }
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = handle.ifBlank { "No username yet" },
                        color = Slate800,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    if (!locked) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable {
                                    draft = current
                                    notice = null
                                    available = null
                                    editing = true
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Change username",
                                tint = Violet,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
                Text(
                    text = if (locked && allowedAt != null) {
                        UsernamePolicy.lockedMessage(allowedAt)
                    } else {
                        "Unique to you. You can change it once every 7 days."
                    },
                    color = Slate400,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (notice != null) {
                    Text(
                        text = notice.orEmpty(),
                        color = Slate500,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadOnlyField(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NcSpace.md, vertical = NcSpace.md),
        verticalAlignment = Alignment.Top
    ) {
        FieldIcon(icon, muted = true)
        Column(modifier = Modifier
            .weight(1f)
            .padding(start = 12.dp)) {
            Text(text = label, color = Slate500, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Text(
                text = value,
                color = Slate500,
                fontSize = 15.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun FieldIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    muted: Boolean = false
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (muted) Color(0xFFF1F5F9) else Color(0xFFEDE9FE)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (muted) Slate500 else Violet,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SmallPill(label: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (filled) {
                    Brush.linearGradient(NcTheme.extra.brandGradient)
                } else {
                    SolidColor(Color(0xFFF1F5F9))
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (filled) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(13.dp)
                        .padding(end = 0.dp)
                )
                Box(modifier = Modifier.size(4.dp))
            } else {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = Slate500,
                    modifier = Modifier.size(13.dp)
                )
                Box(modifier = Modifier.size(4.dp))
            }
            Text(
                text = label,
                color = if (filled) Color.White else Slate500,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun FieldDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 62.dp)
            .height(1.dp)
            .background(NcTheme.extra.divider)
    )
}
