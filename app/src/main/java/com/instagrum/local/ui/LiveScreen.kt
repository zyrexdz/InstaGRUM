package com.instagrum.local.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instagrum.local.model.*

import kotlin.math.sin

private enum class Panel { Ai, Viewers, Options, End, Share, Comment }
private val LivePink = Color(0xFFFF0069)
private val shade = Brush.verticalGradient(
    0f to Color.Black.copy(.58f), .22f to Color.Transparent, .48f to Color.Transparent,
    .79f to Color.Black.copy(.52f), 1f to Color.Black.copy(.91f)
)

@Composable
fun LiveScreen(state: AppState, onAction: (Action) -> Unit, frontLens: MutableState<Boolean>) {
    val live = state.activeLive
    if (live == null) {
        LaunchedEffect(Unit) { onAction(Action.Navigate("recap")) }
        return
    }
    key(live.id) {
        InstaTheme(true) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Broadcast(state.profile, live, state.settings.paused || state.settings.frozen, frontLens, onAction)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Broadcast(profile: Profile, live: LiveSession, paused: Boolean, frontLens: MutableState<Boolean>, dispatch: (Action) -> Unit) {
    var panel by remember { mutableStateOf<Panel?>(null) }
    var front by frontLens
    var camera by rememberSaveable { mutableStateOf(true) }
    var muted by rememberSaveable { mutableStateOf(false) }
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var maxZoom by remember(camera, front) { mutableFloatStateOf(1f) }
    var hideChat by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Comment?>(null) }
    var guest by remember { mutableStateOf<FakePerson?>(null) }
    var silenced by remember { mutableStateOf(setOf<String>()) }
    var moderator by remember { mutableStateOf<FakePerson?>(null) }
    var poll by rememberSaveable { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    val appContext = LocalContext.current.applicationContext
    val ai = remember(appContext) { AiControls(appContext) }
    val cover = live.config.thumbnail.takeIf { it.path.isNotBlank() }
    val visionAvailable = !muted && !paused && camera && cover == null && live.endedAt == null
    if (!muted && !paused && panel != Panel.End && live.endedAt == null) {
        Listen(ai, live, silenced, dispatch) { visionAvailable }
    }
    val aiOn = ai.active != null
    LaunchedEffect(aiOn, live.id) { dispatch(Action.LiveAiMode(aiOn)) }
    val arrival = live.audience.lastOrNull()
    LaunchedEffect(arrival?.person?.id) {
        notice = ""
        if (arrival != null && live.elapsedSeconds - arrival.joinedAt < 2 && live.viewers > 0) {
            notice = arrival.person.username + " joined"
            kotlinx.coroutines.delay(2000)
            notice = ""
        }
    }
    var pinned by remember { mutableStateOf<Comment?>(null) }
    val haptic = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val hype = live.hypeUntil > live.elapsedSeconds
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, Motion.screen()) }
    val open: (Panel?) -> Unit = { focus.clearFocus(); panel = it }
    BackHandler { open(if (panel == null) Panel.End else null) }
    val currentDispatch by rememberUpdatedState(dispatch)
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(live.id) {
        detectTapGestures(onTap = { focus.clearFocus() }, onDoubleTap = { currentDispatch(Action.LiveLike) })
    }) {
        when {
            !camera -> Box(Modifier.fillMaxSize().background(Color(0xFF18191C)), contentAlignment = Alignment.Center) {
                AvatarFromProfile(profile, Modifier.size(108.dp))
            }
            cover != null -> MediaContent(cover, Modifier.fillMaxSize())
            else -> CameraCapture(front, modifier = Modifier.fillMaxSize(), externalZoom = zoom,
                onZoomChanged = { zoom = it }, onZoomLimit = { maxZoom = it },
                visionRequest = ai.visionRequest, onVisionFrame = ai::deliverFrame)
        }
        Box(Modifier.fillMaxSize().background(shade))
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().graphicsLayer {
            alpha = entrance.value
            translationY = (1f - entrance.value) * 10.dp.toPx()
        }) {
            HostBar(profile, live.viewers, open)
            if (ai.active != null || ai.error.isNotBlank()) {
                val status = when {
                    ai.error.isNotBlank() -> "AI off · " + ai.error.lines().first().take(95)
                    muted || paused || !ai.listening -> "AI paused"
                    live.viewers == 0 -> "AI listening · Waiting for viewers"
                    ai.visionError.isNotBlank() -> "AI listening · Voice only (vision failed)"
                    ai.active?.visionModel?.isNotBlank() == true -> "AI listening · Voice + vision"
                    else -> "AI listening · English"
                }
                Text(status, Modifier.padding(start = 12.dp).background(Scrim, RoundedCornerShape(12.dp))
                    .clickable { open(Panel.Ai) }.padding(horizontal = 10.dp, vertical = 5.dp), fontSize = 12.sp)
            }
            guest?.takeIf { fan -> live.audience.any { it.person.id == fan.id } }?.let { fan ->
                Row(Modifier.fillMaxWidth().background(Scrim).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(fan, Modifier.size(54.dp))
                    Text("  Guest · " + fan.username, Modifier.weight(1f))
                    IconButton(onClick = { guest = null }) { Icon(Icons.Default.Close, "Remove guest") }
                }
            }
            if (live.room.question.isNotEmpty()) {
                Text(live.room.question + " · Yes " + live.room.voters.values.count { it } + " / No " + live.room.voters.values.count { !it },
                    Modifier.padding(12.dp).background(Scrim, RoundedCornerShape(10.dp)).padding(10.dp))
            }
            if (paused) Text("Activity paused", Modifier.padding(start = 14.dp), style = MaterialTheme.typography.labelMedium)
            if (live.boostUntil > live.elapsedSeconds && live.boostLabel.isNotBlank()) {
                Text(live.boostLabel + " boost active · " + live.viewers + " watching",
                    Modifier.padding(start = 12.dp, top = 4.dp).background(Scrim, RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 12.sp)
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val short = maxHeight < (if (camera && cover == null) 466.dp else 370.dp)

                Column(Modifier.align(Alignment.TopEnd).verticalScroll(rememberScrollState()).padding(end = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Tool(if (muted) Icons.Outlined.MicOff else MicOutline,
                        "Toggle simulated microphone", muted) { muted = !muted }
                    Tool(if (camera) CameraOutline else Icons.Outlined.VideocamOff,
                        "Toggle camera", !camera) { camera = !camera }
                    if (camera && cover == null) {
                        Tool(FlipOutline, "Switch camera") { front = !front; zoom = 1f }
                        if (maxZoom > 1.05f) IconButton(onClick = { zoom = if (zoom < minOf(maxZoom, 1.85f)) minOf(maxZoom, 2f) else 1f },
                            modifier = Modifier.semantics { contentDescription = "Camera zoom" }) {
                            Box(Modifier.size(30.dp).border(1.dp, Color.White.copy(.72f), CircleShape), contentAlignment = Alignment.Center) {
                                Text(formatZoom(zoom), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Tool(Icons.Outlined.AutoAwesome, "AI audience", ai.active != null) { open(Panel.Ai) }
                    Tool(Icons.Outlined.BarChart, "Live insights") { open(Panel.Options) }
                }
                if (!short) ReactionTrail(live.likes, Modifier.align(Alignment.BottomEnd).padding(end = 8.dp))
                Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 64.dp)
                    .heightIn(max = minOf(maxHeight, 278.dp))) {
                    androidx.compose.animation.AnimatedVisibility(!hideChat, modifier = Modifier.weight(1f, false),
                        enter = fadeIn(Motion.tab()) + expandVertically(Motion.tab(), Alignment.Bottom),
                        exit = fadeOut(Motion.quick()) + shrinkVertically(Motion.tab(), Alignment.Bottom)) {
                        val visible = remember(live.chat, silenced, moderator) {
                            val seen = mutableSetOf<String>()
                            live.chat.filter { it.person.id !in silenced && (moderator == null || it.own || seen.add(it.text.lowercase())) }
                        }
                        Chat(visible, pinned?.id) { selected = it; open(Panel.Comment) }
                    }
                    androidx.compose.animation.AnimatedVisibility(!hideChat && notice.isNotBlank()) {
                        Text(notice, Modifier.padding(8.dp), fontSize = 13.sp)
                    }
                    pinned?.takeUnless { hideChat }?.let { pin ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { pinned = null }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PushPin, "Unpin comment", Modifier.size(30.dp).padding(4.dp))
                            Column(Modifier.padding(start = 10.dp)) {
                                Text(pin.person.username, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(pin.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            Composer(hype, open) { action ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (action is Action.LiveComment) hideChat = false
                dispatch(action)
            }
        }
    }
    when (panel) {
        Panel.Ai -> LiveAiPanel(ai, onActiveChange = { dispatch(Action.LiveAiMode(it)) }) { open(null) }
        Panel.End -> EndLive({ open(null) }) { dispatch(Action.StopLive) }
        Panel.Share -> ShareText("Share live title", "@" + profile.username + " · " + live.config.title) { open(null) }
        Panel.Comment, Panel.Viewers, Panel.Options -> ModalBottomSheet(onDismissRequest = { open(null) },
            containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = Color.White) {
            when (panel) {
                Panel.Viewers -> AudienceList(live)
                Panel.Comment -> selected?.let { comment ->
                    Text(comment.person.username, Modifier.padding(horizontal = 20.dp), fontWeight = FontWeight.Bold)
                    Text(comment.text, Modifier.padding(20.dp), maxLines = 5, overflow = TextOverflow.Ellipsis)
                    HorizontalDivider()
                    Option("Pin comment", Icons.Outlined.PushPin) { pinned = comment; open(null) }
                    if (!comment.own) {
                        Option("Mute in chat", Icons.Default.VolumeOff) {
                            silenced = silenced + comment.person.id
                            if (pinned?.person?.id == comment.person.id) pinned = null
                            open(null)
                        }
                        Option("Make moderator · filter repeated messages", PeopleOutline) { moderator = comment.person; open(null) }
                    }
                }
                else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(live.config.title, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
                    Text("Live insights · " + formatDuration(live.elapsedSeconds), Modifier.padding(20.dp))
                    Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Stat("Peak", live.peakViewers.toLong())
                        Stat("Likes", live.likes)
                        Stat("Comments", live.totalComments)
                        Stat("Follows", live.newFollowers)
                    }
                    HorizontalDivider()
                    Option("AI audience", Icons.Outlined.AutoAwesome) { open(Panel.Ai) }
                    Option(if (hideChat) "Show comments" else "Hide comments", Icons.Outlined.ChatBubbleOutline) {
                        hideChat = !hideChat; open(null)
                    }
                    Option("Viewers", PeopleOutline) { open(Panel.Viewers) }
                    moderator?.let { Option("Remove moderator · " + it.username, PeopleOutline) { moderator = null } }
                    if (silenced.isNotEmpty()) Option("Unmute everyone", PeopleOutline) { silenced = emptySet() }
                    if (live.room.question.isEmpty()) {
                        OutlinedTextField(poll, { poll = it.take(100) }, Modifier.padding(horizontal = 20.dp), label = { Text("Yes or no question") })
                        TextButton(enabled = poll.isNotBlank(), onClick = { dispatch(Action.LivePoll(poll)); poll = ""; open(null) }) { Text("Start poll") }
                    } else Option("End poll", Icons.Outlined.BarChart) { dispatch(Action.LivePoll("")); open(null) }
                    Text("Questions", Modifier.padding(16.dp), fontWeight = FontWeight.Bold)
                    val questions = live.chat.filter { !it.own && '?' in it.text && it.person.id !in silenced }.takeLast(8)
                    if (questions.isEmpty()) Text("No questions yet", Modifier.padding(horizontal = 16.dp))
                    questions.forEach { q -> Option(q.text, Icons.Outlined.PushPin) { pinned = q; open(null) } }
                    Text("Guest requests", Modifier.padding(16.dp), fontWeight = FontWeight.Bold)
                    val requests = live.audience.take(live.viewers.coerceAtLeast(0)).filter {
                        it.talkative && live.elapsedSeconds - it.joinedAt > 12 && it.person.id.hashCode().mod(4) == 0
                    }.take(5)
                    if (requests.isEmpty()) Text("No requests yet", Modifier.padding(horizontal = 16.dp))
                    requests.forEach { fan -> Option("Accept · " + fan.person.username, PeopleOutline) { guest = fan.person; open(null) } }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        null -> Unit
    }
}

private fun formatZoom(value: Float) = String.format(java.util.Locale.US, "%.1f", value).removeSuffix(".0") + "×"

@Composable
private fun HostBar(profile: Profile, viewers: Int, open: (Panel) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 3.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable { open(Panel.Options) }, verticalAlignment = Alignment.CenterVertically) {
            AvatarFromProfile(profile, Modifier.size(32.dp))
            Text(profile.username, Modifier.padding(start = 8.dp).weight(1f, false), fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.KeyboardArrowDown, "Live options", Modifier.size(17.dp))
        }
        Text("LIVE", Modifier.background(LivePink, RoundedCornerShape(5.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
            fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 16.sp)
        Box(Modifier.sizeIn(minHeight = 48.dp, minWidth = 48.dp).clickable { open(Panel.Viewers) }.padding(start = 6.dp)
            .semantics { contentDescription = "Viewers" }, contentAlignment = Alignment.Center) {
            Row(Modifier.background(Color.Black.copy(.48f), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Visibility, null, Modifier.size(16.dp))
                AnimatedNumber(viewers.toLong(), Modifier.padding(start = 5.dp), 13.sp, true)
            }
        }
        Tool(Icons.Default.Close, "End livestream") { open(Panel.End) }
    }
}

@Composable
private fun Tool(icon: ImageVector, label: String, active: Boolean = false, tap: () -> Unit) {
    val scale = remember { Animatable(1f) }
    var presses by remember { mutableIntStateOf(0) }
    LaunchedEffect(presses) {
        if (presses > 0) {
            scale.snapTo(.8f)
            scale.animateTo(1f, Motion.pop())
        }
    }
    IconButton(onClick = { presses++; tap() }) {
        Icon(icon, label, Modifier.size(26.dp).graphicsLayer { scaleX = scale.value; scaleY = scaleX },
            tint = if (active) LivePink else Color.White)
    }
}

@Composable
private fun Composer(hype: Boolean, open: (Panel) -> Unit, dispatch: (Action) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    fun send() {
        if (input.isNotBlank()) {
            dispatch(Action.LiveComment(input.trim()))
            input = ""
        }
    }
    val compact = LocalConfiguration.current.screenWidthDp < 390 || LocalDensity.current.fontScale > 1.15f
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).drawBehind {
            // The visible outline is slimmer than the touch targets.
            val inset = 4.dp.toPx()
            drawRoundRect(Color.White.copy(.46f), Offset(0f, inset), Size(size.width, size.height - 2 * inset),
                CornerRadius(size.height), style = Stroke(1.dp.toPx()))
        },
            verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(input, { input = it.take(2000) }, Modifier.weight(1f).padding(start = 16.dp)
                .semantics { contentDescription = "Live comment" }.testTag("liveComment"),
                singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }), cursorBrush = SolidColor(Color.White),
                decorationBox = { field ->
                    Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        if (input.isEmpty()) Text("Comment", maxLines = 1, fontSize = 14.sp,
                            overflow = TextOverflow.Ellipsis, color = Color.White.copy(.8f))
                        field()
                    }
                })
            if (input.isBlank()) Tool(Icons.Default.MoreHoriz, "Comment options") { open(Panel.Options) }
            else Tool(Icons.Default.ArrowCircleUp, "Send live comment", tap = ::send)
        }
        if (!compact) Tool(PeopleOutline, "Live audience") { open(Panel.Viewers) }
        Tool(if (hype) Icons.Default.Bolt else Icons.Outlined.Bolt, if (hype) "Stop hype" else "Hype the room", hype) {
            dispatch(if (hype) Action.LiveDehype else Action.LiveHype)
        }
        Tool(HeartOutline, "Like livestream") { dispatch(Action.LiveLike) }
        Tool(PlaneOutline, "Share live title") { open(Panel.Share) }
    }
}

@Composable
private fun Chat(messages: List<Comment>, pinned: String?, select: (Comment) -> Unit) {
    val list = rememberLazyListState()
    val rows = remember(messages, pinned) { messages.asReversed().filterNot { it.id == pinned } }
    // Stay at the live edge, but don't yank a reader out of older messages.
    val atBottom by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 } }
    val newest = rows.firstOrNull()?.id
    val follow = remember(newest) { atBottom }
    LaunchedEffect(newest) {
        if (follow && !list.isScrollInProgress && rows.isNotEmpty()) list.scrollToItem(0)
    }
    LazyColumn(Modifier.fillMaxWidth(), state = list, reverseLayout = true,
        contentPadding = PaddingValues(top = 12.dp)) {
        if (messages.isEmpty()) item {
            Text("You're live. Give people a moment to join.", style = MaterialTheme.typography.bodyMedium)
        }
        items(rows, key = { it.id }) { row ->
            Row(Modifier.animateItem(fadeInSpec = Motion.tab(), placementSpec = Motion.settle())
                .fillMaxWidth().heightIn(min = 48.dp).clickable { select(row) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Avatar(row.person, Modifier.size(34.dp))
                Column(Modifier.padding(start = 10.dp)) {
                    Text(row.person.username, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.copy(shadow = Shadow(Color.Black, blurRadius = 5f)))
                    Text(row.text, style = MaterialTheme.typography.bodyMedium.copy(shadow = Shadow(Color.Black, blurRadius = 6f)),
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ReactionTrail(likes: Long, modifier: Modifier) {
    // One bounded wave at a time. Counts arriving during a wave merge into the next one.
    val latest by rememberUpdatedState(likes)
    val phase = remember { Animatable(1f) }
    var count by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        var seen = latest
        snapshotFlow { latest }.collect { total ->
            val delta = total - seen
            seen = total
            if (delta > 0) {
                count = delta.coerceAtMost(4).toInt()
                phase.snapTo(0f)
                phase.animateTo(1f, tween(1250, easing = LinearEasing))
                count = 0
            }
        }
    }
    Box(modifier.width(48.dp).height(235.dp), contentAlignment = Alignment.BottomCenter) {
        repeat(count) { i ->
            Icon(Icons.Default.Favorite, null, tint = if (i % 2 == 0) LivePink else HeartColor,
                modifier = Modifier.size(27.dp).graphicsLayer {
                    val t = ((phase.value - i * .085f) / .745f).coerceIn(0f, 1f)
                    val drift = sin(t * 7f + i * 2f)
                    translationY = -t * 195.dp.toPx()
                    translationX = drift * 10.dp.toPx()
                    rotationZ = drift * 13f
                    scaleX = (.52f + (t * 5).coerceAtMost(.53f)) * (1 - t * .32f)
                    scaleY = scaleX
                    alpha = minOf(t * 9f, 1f, (1f - t) * 2.3f)
                })
        }
    }
}

@Composable
private fun Option(label: String, icon: ImageVector, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Text(label, Modifier.padding(start = 14.dp))
    }
}

@Composable
private fun AudienceList(live: LiveSession) {
    Text(formatCount(live.viewers.toLong()) + " watching", Modifier.padding(horizontal = 20.dp),
        style = MaterialTheme.typography.titleLarge)
    val audience = remember(live.audience, live.viewers) { live.audience.take(live.viewers.coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), contentPadding = PaddingValues(20.dp)) {
        if (audience.isEmpty()) item { Text("No viewer details yet") }
        else if (live.viewers > live.audience.size) item { Text("Showing a sample of current viewers") }
        items(audience, key = { it.person.id }) { visitor ->
            Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(visitor.person, Modifier.size(40.dp))
                Text(visitor.person.username, Modifier.padding(start = 12.dp), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun EndLive(cancel: () -> Unit, confirm: () -> Unit) {
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, Motion.tab()) }
    BackHandler(onBack = cancel)
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = enter.value }.background(Color.Black.copy(.84f))
        .clickable(interactionSource = null, indication = null, onClick = cancel).safeDrawingPadding().padding(22.dp)) {
        Text("Are you sure you want to end your live video?", Modifier.align(Alignment.Center),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.titleLarge)
        Row(Modifier.align(Alignment.BottomCenter).graphicsLayer { translationY = (1f - enter.value) * 24.dp.toPx() },
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = confirm, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD62042), contentColor = Color.White),
                shape = RoundedCornerShape(9.dp)) { Text("End now") }
            FilledTonalButton(onClick = cancel, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(9.dp)) { Text("Cancel") }
        }
    }
}
