package com.instagrum.local.ui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instagrum.local.model.*
import kotlin.math.roundToInt

@Composable
fun CreateScreen(state: AppState, onAction: (Action) -> Unit, flight: Flight, frontLens: MutableState<Boolean>) {
    var draft by remember { mutableStateOf(state.draft) }
    var front by frontLens
    var flash by rememberSaveable { mutableStateOf(false) }
    var capture by remember { mutableIntStateOf(0) }
    var textEditor by rememberSaveable { mutableStateOf(false) }
    var stickers by rememberSaveable { mutableStateOf(false) }
    var publishing by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recordProgress by remember { mutableFloatStateOf(0f) }
    var closeFriends by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    val story = draft.mode == 1
    val live = draft.mode == 2
    val reel = draft.mode == 3
    val selectedKind = if (reel) MediaKind.REEL else MediaKind.IMAGE
    fun update(next: CreationDraft) {
        draft = next; onAction(Action.SaveDraft(next))
    }

    fun select(media: Media) {
        update(draft.copy(media = media, stage = "editor"))
    }

    fun back() {
        if (draft.stage == "editor") update(draft.copy(stage = "camera")) else onAction(Action.Navigate())
    }
    BackHandler {
        if (publishing) publishing = false else back()
    }
    LaunchedEffect(publishing) {
        if (!publishing) return@LaunchedEffect
        if (!live && !story) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            flight.pending = state.posts.firstOrNull()?.id.orEmpty()
        }
        if (live) onAction(
            Action.StartLive(
                LiveConfig(
                    title = draft.liveConfig.title.ifBlank { "Live" },
                    thumbnail = draft.media.copy(kind = MediaKind.IMAGE),
                    startingViewers = 0,
                    minViewers = 0,
                    durationMinutes = 120
                )
            )
        )
        else if (story) onAction(
            Action.CreateStory(
                draft.media,
                draft.caption,
                9_000_000_000_000L,
                "",
                draft.overlay.copy(closeFriends = closeFriends)
            )
        )
        else onAction(
            Action.CreatePost(
                draft.media.copy(kind = if (reel) MediaKind.REEL else draft.media.kind),
                draft.caption,
                draft.location,
                0,
                0,
                0,
                35, returnToGrid = true
            )
        )
    }
    val composing = draft.stage == "editor" && !story && !live
    InstaTheme(!composing || state.settings.darkMode) {
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.fillMaxSize().testTag("creator"), color = if (composing) colors.background else Color.Black) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                if (composing) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                        Text(if (reel) "New reel" else "New post", Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = { onAction(Action.Navigate()) }) { Icon(Icons.Default.Close, "Close creation") }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().then(if (composing) Modifier.padding(16.dp) else Modifier)
                    .clip(RoundedCornerShape(12.dp))) {
                    AnimatedContent(
                        draft.stage,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "capture-preview"
                    ) { stage ->
                        if (stage == "editor") {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                val preview = if (composing) Modifier.aspectRatio(if (reel) .7f else .8f)
                                    .clip(RoundedCornerShape(12.dp)) else Modifier.fillMaxSize()
                                MediaContent(
                                    draft.media,
                                    preview.onGloballyPositioned { flight.editor = it.frame() },
                                    playVideo = true,
                                    paused = publishing || textEditor || stickers,
                                    controls = false
                                )
                                if (story) StoryDecoration(
                                    draft.overlay,
                                    Modifier.fillMaxSize(),
                                    onChange = { update(draft.copy(overlay = it)) })
                            }
                        } else CameraCapture(
                            front,
                            flash,
                            capture,
                            ::select,
                            Modifier.fillMaxSize(),
                            recording = recording,
                            onRecordingFinished = { media -> recording = false; select(media) },
                            onRecordingProgress = { recordProgress = it }
                        )
                    }
                    if (!composing) Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CreatorIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", ::back)
                        Spacer(Modifier.weight(1f))
                        if (draft.stage == "editor" && story) {
                            TextButton(onClick = { textEditor = true }) {
                                Text(
                                    "Aa",
                                    fontSize = 25.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                            CreatorIcon(Icons.Default.EmojiEmotions, "Add sticker", { stickers = true })
                            CreatorIcon(Icons.Default.Palette, "Change text color", {
                                val colors = listOf(0xFFFFFFFF, 0xFFFFD166, 0xFFEF476F, 0xFF06D6A0, 0xFF101010)
                                update(
                                    draft.copy(
                                        overlay = draft.overlay.copy(
                                            textColor = colors[(colors.indexOf(draft.overlay.textColor) + 1).mod(
                                                colors.size
                                            )]
                                        )
                                    )
                                )
                            })
                        } else if (!live && draft.stage == "camera") CreatorIcon(
                            if (flash) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            "Toggle flash",
                            { flash = !flash })
                        CreatorIcon(Icons.Default.Close, "Close creation", { onAction(Action.Navigate()) })
                    }
                    if (live) Column(
                        Modifier.align(Alignment.CenterStart).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TextButton(onClick = { textEditor = true }) {
                            Icon(
                                Icons.Default.FormatAlignLeft,
                                null,
                                tint = Color.White
                            ); Text("  Title", color = Color.White)
                        }
                        Text(
                            "Your audience joins naturally\nafter you go live.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = .7f)
                        )
                    }
                    if (draft.stage == "camera" && !live) Text(
                        if (story) "Tap for a photo, hold to record"
                        else if (reel) "Choose a video from your gallery"
                        else "Capture or choose your own photo",
                        color = Color.White.copy(alpha = .65f),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                    )
                }
                if (composing) {
                    BasicTextField(draft.caption, { update(draft.copy(caption = it.take(2200))) },
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("captionInput"),
                        cursorBrush = SolidColor(colors.primary), textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                        maxLines = 4, decorationBox = { field ->
                            Box(Modifier.heightIn(min = 56.dp).padding(vertical = 12.dp)) {
                                if (draft.caption.isEmpty()) Text("Write a caption…", color = colors.onSurfaceVariant)
                                field()
                            }
                        })
                    HorizontalDivider(thickness = .5.dp)
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AvatarFromProfile(state.profile, Modifier.size(32.dp))
                        Text(state.profile.username, Modifier.padding(start = 10.dp).weight(1f), fontWeight = FontWeight.SemiBold)
                        Text("Offline audience", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                if (draft.stage == "editor" && !live) {
                    Row(
                        Modifier.fillMaxWidth().imePadding().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (story) {
                            FilledTonalButton(
                                enabled = !publishing,
                                onClick = {
                                    closeFriends = false; publishing = true; haptic.performHapticFeedback(
                                    HapticFeedbackType.LongPress
                                )
                                },
                                modifier = Modifier.weight(1f).testTag("publishButton"),
                                shape = RoundedCornerShape(50)
                            ) {
                                AvatarFromProfile(state.profile, Modifier.size(24.dp)); Text("  Your story")
                            }
                            FilledTonalButton(
                                enabled = !publishing,
                                onClick = { closeFriends = true; publishing = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(Icons.Default.Stars, null, tint = Color(0xFF68C871)); Text("  Close friends")
                            }
                        } else Button(
                            enabled = !publishing && (!reel || draft.media.kind != MediaKind.IMAGE),
                            onClick = { publishing = true },
                            colors = actionColors(), shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("publishButton")
                        ) { Text("Share") }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        GalleryButton(selectedKind, ::select, mixed = !live && !reel)
                        if (reel) Box(Modifier.size(84.dp).border(3.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center) {
                            PrivateMediaPicker(MediaKind.REEL, ::select, compact = true, shutter = true)
                        } else Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                            if (story && recording) CircularProgressIndicator(
                                progress = { recordProgress },
                                modifier = Modifier.fillMaxSize(),
                                color = Color(0xFFFF3040),
                                strokeWidth = 4.dp,
                                trackColor = Color.Transparent
                            )
                            Box(
                                Modifier.fillMaxSize().border(
                                    3.dp,
                                    if (live) HeartColor else Color.White,
                                    CircleShape
                                )
                                    .padding(7.dp).clip(CircleShape)
                                    .background(if (live) Color.White else Color.White.copy(alpha = .96f))
                                    .testTag(if (live) "startLiveButton" else "shutter")
                                    .then(
                                        if (story && !publishing) Modifier.pointerInput(story) {
                                            detectTapGestures(onPress = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                val released = kotlinx.coroutines.withTimeoutOrNull(350L) {
                                                    tryAwaitRelease()
                                                }
                                                if (released == true) capture++
                                                if (released == null) {
                                                    recording = true
                                                    try { tryAwaitRelease() } finally { recording = false }
                                                }
                                            })
                                        } else Modifier.clickable(enabled = !publishing) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            if (live) publishing = true else if (!reel) capture++
                                        }
                                    ), contentAlignment = Alignment.Center
                            ) {
                                if (live) Icon(
                                    Icons.Default.WifiTethering,
                                    "Start simulated live",
                                    tint = Color.Black,
                                    modifier = Modifier.size(38.dp)
                                )

                            }
                        }
                        CreatorIcon(Icons.Default.Cameraswitch, "Switch camera", { front = !front })
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalArrangement = Arrangement.Center) {
                        listOf(0 to "POST", 1 to "STORY", 3 to "REEL", 2 to "LIVE").forEach { (mode, title) ->
                            TextButton(onClick = {
                                update(
                                    draft.copy(
                                        mode = mode,
                                        stage = "camera",
                                        media = Media(kind = if (mode == 3) MediaKind.REEL else MediaKind.IMAGE)
                                    )
                                )
                            }) {
                                Text(
                                    title,
                                    color = if (draft.mode == mode) Color.White else Color.LightGray,
                                    fontWeight = if (draft.mode == mode) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (textEditor) {
        var text by remember { mutableStateOf(if (live) draft.liveConfig.title else draft.overlay.text) }
        AlertDialog(
            onDismissRequest = { textEditor = false },
            title = { Text(if (live) "Add a title" else "Story text") },
            text = {
                OutlinedTextField(
                    text,
                    { text = it.take(300) },
                    Modifier.testTag("storyTextInput"),
                    placeholder = { Text("Say something…") })
            },
            confirmButton = {
                TextButton(onClick = {
                    if (live) update(
                        draft.copy(
                            liveConfig = draft.liveConfig.copy(
                                title = text
                            )
                        )
                    ) else update(draft.copy(overlay = draft.overlay.copy(text = text))); textEditor = false
                }) { Text("Done") }
            })
    }
    if (stickers) AlertDialog(
        onDismissRequest = { stickers = false },
        title = { Text("Add a little something") },
        text = {
            Column {
                listOf(listOf("🤍", "✨", "🔥", "🫶"), listOf("GOOD DAY", "WEEKEND", "MOOD", "📍 HERE")).forEach { row ->
                    Row {
                        row.forEach { sticker ->
                            TextButton(onClick = {
                                update(
                                    draft.copy(
                                        overlay = draft.overlay.copy(
                                            sticker = sticker
                                        )
                                    )
                                ); stickers = false
                            }) { Text(sticker) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                update(draft.copy(overlay = draft.overlay.copy(sticker = ""))); stickers = false
            }) { Text("Remove sticker") }
        })
}

@Composable
private fun CreatorIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp).background(Scrim, CircleShape)
    ) { Icon(icon, description, tint = Color.White, modifier = Modifier.size(25.dp)) }
}

@Composable
fun StoryDecoration(overlay: StoryOverlay, modifier: Modifier = Modifier, onChange: ((StoryOverlay) -> Unit)? = null) {
    val latest by rememberUpdatedState(overlay)
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val height = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        Column(Modifier.offset {
            IntOffset(
                (width * latest.x - width * .35f).roundToInt(),
                (height * latest.y).roundToInt()
            )
        }
            .width(maxWidth * .7f).then(if (onChange != null) Modifier.pointerInput(width, height) {
                detectDragGestures { change, drag ->
                    change.consume(); onChange(
                    latest.copy(
                        x = (latest.x + drag.x / width).coerceIn(
                            .25f,
                            .75f
                        ), y = (latest.y + drag.y / height).coerceIn(.12f, .78f)
                    )
                )
                }
            } else Modifier), horizontalAlignment = Alignment.CenterHorizontally) {
            if (overlay.text.isNotBlank()) Text(
                overlay.text,
                color = Color(overlay.textColor),
                fontWeight = FontWeight.Bold,
                fontSize = 27.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (overlay.sticker.isNotBlank()) Text(
                overlay.sticker,
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 14.dp)
                    .background(Color.Black.copy(alpha = .2f), RoundedCornerShape(12.dp)).padding(10.dp)
            )
        }
    }
}

@Composable
private fun BroadcastSummary(live: LiveSession) {
    val reveal = remember(live.id) { Animatable(0f) }
    LaunchedEffect(live.id) { reveal.animateTo(1f, Motion.screen()) }
    Column(Modifier.fillMaxWidth().graphicsLayer {
        alpha = reveal.value
        translationY = (1f - reveal.value) * 16.dp.toPx()
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        if (live.config.thumbnail.path.isNotBlank()) {
            MediaContent(live.config.thumbnail, Modifier.width(120.dp).aspectRatio(.75f).clip(RoundedCornerShape(10.dp)))
        }
        Text("Last broadcast", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(live.config.title, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleLarge)
        Text(formatDate(live.startedAt) + " · " + formatTime(live.startedAt) + " · " + formatDuration(live.elapsedSeconds),
            style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().padding(top = 20.dp)) {
            Stat("Peak viewers", live.peakViewers.toLong(), Modifier.weight(1f))
            Stat("New followers", live.newFollowers, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            Stat("Likes", live.likes, Modifier.weight(1f))
            Stat("Comments", live.totalComments, Modifier.weight(1f))
        }
        HorizontalDivider()
    }
}

@Composable
fun LiveHistory(state: AppState, onAction: (Action) -> Unit) {
    Scaffold(topBar = { ScreenHeader("Live history", { onAction(Action.Navigate()) }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (state.liveHistory.isEmpty()) item { EmptyGrid("Your completed livestreams will appear here") }
            if (state.liveHistory.isNotEmpty()) item {
                val latest = state.liveHistory.first()
                BroadcastSummary(latest)
            }
            items(state.liveHistory.drop(1), key = { it.id }) { live ->
                Column(
                    Modifier.fillMaxWidth()
                        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(live.config.title, fontWeight = FontWeight.Bold)
                    Text(
                        "${formatTime(live.startedAt)} · ${formatDuration(live.elapsedSeconds)}",
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text("${formatCount(live.peakViewers.toLong())} peak viewers · ${formatCount(live.likes)} likes")
                    Text(
                        "${formatCount(live.totalComments)} comments · ${formatCount(live.newFollowers)} new followers",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileDialog(profile: Profile, onAction: (Action) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(profile.displayName) }
    var username by rememberSaveable { mutableStateOf(profile.username) }
    var bio by rememberSaveable { mutableStateOf(profile.bio) }
    var avatar by rememberSaveable { mutableStateOf(profile.avatar) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(.85f).imePadding().verticalScroll(rememberScrollState())
                .padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Edit profile", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            AvatarFromProfile(profile.copy(avatar = avatar), Modifier.size(80.dp).align(Alignment.CenterHorizontally))
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                PrivateMediaPicker(MediaKind.IMAGE, { avatar = it.path }, "Change profile photo")
            }
            OutlinedTextField(
                username,
                { username = it.take(30) },
                Modifier.fillMaxWidth().testTag("usernameInput"),
                label = { Text("Username") },
                singleLine = true
            )
            OutlinedTextField(
                name,
                { name = it.take(80) },
                Modifier.fillMaxWidth(),
                label = { Text("Name") },
                singleLine = true
            )
            OutlinedTextField(
                bio,
                { bio = it.take(300) },
                Modifier.fillMaxWidth(),
                label = { Text("Bio") },
                minLines = 2
            )
            Button(
                colors = actionColors(), shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = username.isNotBlank(),
                onClick = {
                    onAction(
                        Action.EditProfile(
                            profile.copy(
                                username = username,
                                displayName = name,
                                bio = bio,
                                avatar = avatar
                            )
                        )
                    ); onDismiss()
                }) { Text("Save profile") }
        }
    }
}
