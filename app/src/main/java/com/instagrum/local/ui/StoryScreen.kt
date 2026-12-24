package com.instagrum.local.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.instagrum.local.model.*

@Composable
private fun StoryTheme(content: @Composable () -> Unit) {
    InstaTheme(true) { CompositionLocalProvider(LocalContentColor provides Color.White, content = content) }
}

private fun formatStoryTime(timestamp: Long): String {
    val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0) / 1000
    return when {
        diff < 60 -> "${diff}s"
        diff < 3600 -> "${diff / 60}m"
        diff < 86400 -> "${diff / 3600}h"
        else -> "${diff / 86400}d"
    }
}

private fun addStory(state: AppState, dispatch: (Action) -> Unit) {
    dispatch(Action.SaveDraft(state.draft.copy(mode = 1, stage = "camera")))
    dispatch(Action.Navigate("create"))
}

@Composable
private fun BoxScope.StoryHeart(id: String, likes: Long) {
    val rise = remember(id) { androidx.compose.animation.core.Animatable(1f) }
    var count by remember(id) { mutableLongStateOf(likes) }
    LaunchedEffect(likes) {
        if (likes > count) {
            count = likes
            rise.snapTo(0f)
            rise.animateTo(1f, androidx.compose.animation.core.tween(1500))
        }
    }
    Icon(Icons.Default.Favorite, null, Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 48.dp)
        .size(44.dp).graphicsLayer {
            translationY = -rise.value * 110.dp.toPx()
            alpha = ((1f - rise.value) * 3).coerceAtMost(1f)
            rotationZ = -10f + rise.value * 18f
        }, tint = Color(0xFFFF2882))
}

@Composable
private fun StoryActionItem(
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            icon()
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryViewer(state: AppState, storyId: String, onAction: (Action) -> Unit) {
    val story = state.stories.find { it.id == storyId }
    if (story == null) {
        LaunchedEffect(storyId) { onAction(Action.OpenStory(null)) }; return
    }
    val highlight = state.session.storyHighlight
    val sequence = if (highlight.isNotBlank()) state.stories.filter { it.highlight == highlight }
    else state.stories.filter { it.expiresAt > System.currentTimeMillis() || it.id == storyId }
    val latestSequence by rememberUpdatedState(sequence)
    val dispatch by rememberUpdatedState(onAction)
    val index = sequence.indexOfFirst { it.id == storyId }
    var held by remember(storyId) { mutableStateOf(false) }
    var drag by remember { mutableFloatStateOf(0f) }
    var reply by rememberSaveable(storyId) { mutableStateOf("") }
    var editingReply by remember { mutableStateOf(false) }
    var insights by rememberSaveable(storyId) { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val storyText = "@" + state.profile.username + " · " + story.caption.ifBlank { story.overlay.text.ifBlank { formatDate(story.createdAt) } }
    var mentioning by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var moreOptions by remember { mutableStateOf(false) }
    var progress by rememberSaveable(storyId) { mutableFloatStateOf(state.session.storyProgress) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val current = state.session.openStoryId == storyId
    val paused = held || mentioning || sending || sharing || drag != 0f || insights || moreOptions || editingReply || !foreground || !current
    val threshold = with(LocalDensity.current) { 85.dp.toPx() }
    val scale by animateFloatAsState(
        if (drag > 0) (1f - drag / (threshold * 8)).coerceIn(.86f, 1f) else 1f,
        label = "story-dismiss-scale"
    )

    fun next(offset: Int) {
        val list = latestSequence
        val position = list.indexOfFirst { it.id == storyId }
        val target = list.getOrNull(position + offset)?.id
        if (offset < 0 && target == null) {
            progress = 0f; dispatch(Action.StoryProgress(0f))
        } else dispatch(Action.OpenStory(target, highlight = highlight))
    }
    DisposableEffect(lifecycle) {
        val observer =
            LifecycleEventObserver { _, _ -> foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = current) {
        when {
            mentioning -> mentioning = false
            editingReply -> editingReply = false
            else -> onAction(Action.OpenStory(null))
        }
    }
    LaunchedEffect(storyId, paused) {
        if (paused) {
            if (current) dispatch(Action.StoryProgress(progress)); return@LaunchedEffect
        }
        var previous = withFrameNanos { it }

        while (progress < 1f) {
            val frame = withFrameNanos { it }
            val duration = if (story.media.kind == MediaKind.IMAGE) 7.0 else 15.0
            progress = (progress + ((frame - previous) / 1e9 / duration).toFloat()).coerceAtMost(1f)
            previous = frame
        }
        next(1)
    }
    StoryTheme {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding().imePadding().padding(top = 12.dp).testTag("storyViewer")
        ) {
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationY = drag.coerceAtLeast(0f) * .25f }
                    .clip(RoundedCornerShape(7.dp))
            ) {
                key(story.id) {
                    val enter = remember { androidx.compose.animation.core.Animatable(.96f) }
                    LaunchedEffect(Unit) { enter.animateTo(1f, Motion.tab()) }
                    MediaContent(story.media, Modifier.fillMaxSize().graphicsLayer {
                        scaleX = enter.value; scaleY = enter.value
                    }, playVideo = current, paused = paused, controls = false)
                }
                StoryDecoration(story.overlay, Modifier.fillMaxSize())
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = .35f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = .35f)
                            )
                        )
                    )
                )
                Box(Modifier.fillMaxSize().testTag("storyGestures").pointerInput(storyId) {
                    detectTapGestures(onPress = {
                        held = true; try {
                        tryAwaitRelease()
                    } finally {
                        held = false
                    }
                    }, onLongPress = {}, onTap = { next(if (it.x < size.width * .3f) -1 else 1) })
                }.pointerInput(storyId) {
                    detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragCancel = { drag = 0f }, onDragEnd = {
                        if (drag > threshold) dispatch(Action.OpenStory(null)) else if (drag < -threshold) insights =
                            true
                        drag = 0f
                    }, onVerticalDrag = { change, amount -> change.consume(); drag += amount })
                })
                Column(Modifier.fillMaxSize().padding(start = 6.dp, end = 6.dp, top = 8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.fillMaxWidth()) {
                        sequence.forEachIndexed { i, _ ->
                            Canvas(Modifier.weight(1f).height(1.6.dp).clip(CircleShape)) {
                                drawRect(Color.White.copy(.55f))
                                val amount = when { i < index -> 1f; i == index -> progress; else -> 0f }
                                drawRect(Color.White, size = size.copy(width = size.width * amount))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(44.dp).clickable(onClickLabel = "Add story") { addStory(state, dispatch) }.padding(6.dp)) {
                            AvatarFromProfile(state.profile, Modifier.size(34.dp))
                            Box(
                                modifier = Modifier
                                    .size(17.dp)
                                    .align(Alignment.BottomEnd)
                                    .background(Color.Black, CircleShape)
                                    .border(1.dp, Color.Black, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Add,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(9.dp))
                        Text(
                            state.profile.username,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            formatStoryTime(story.createdAt),
                            color = Color.White.copy(alpha = .65f),
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.weight(1f))
                        if (story.overlay.closeFriends) Icon(
                            Icons.Default.Stars,
                            "Close friends story",
                            tint = Color(0xFF64C866),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (held) Text("Paused", color = Color.White,
                        modifier = Modifier.align(Alignment.CenterHorizontally).background(Scrim).padding(8.dp))
                    if (story.caption.isNotBlank()) Text(
                        story.caption,
                        color = Color.White,
                        modifier = Modifier.padding(12.dp),
                        fontWeight = FontWeight.SemiBold
                    )
                    if (story.mentions.isNotEmpty()) Text(story.mentions.joinToString("  ") { "@$it" },
                        Modifier.padding(horizontal = 10.dp).background(Scrim, RoundedCornerShape(6.dp)).padding(6.dp),
                        color = Color.White, fontWeight = FontWeight.Bold)
                    if (!editingReply && !mentioning) Text("Say something...", Modifier.fillMaxWidth().clickable { editingReply = true }
                        .padding(horizontal = 10.dp, vertical = 15.dp), color = Color.White.copy(.75f),
                        fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                if (!paused) StoryHeart(story.id, story.insights.likes)
            }

            if (mentioning) {
                var username by remember { mutableStateOf("") }
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { mentioning = false }) { Icon(Icons.Default.Close, "Cancel mention") }
                    OutlinedTextField(username, { username = it.removePrefix("@").take(30) }, Modifier.weight(1f),
                        label = { Text("Username") }, prefix = { Text("@") }, singleLine = true)
                    TextButton(enabled = username.matches(Regex("[A-Za-z0-9_.]{1,30}")), onClick = {
                        dispatch(Action.Mention(story.id, username)); mentioning = false
                    }) { Text("Add mention") }
                }
            } else if (editingReply) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(focus) { focus.requestFocus() }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = reply,
                        onValueChange = { reply = it.take(500) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("storyReply")
                            .focusRequester(focus),
                        placeholder = { Text("Say something...", color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp) },
                        maxLines = 2,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedTextColor = Color.White,
                            focusedTextColor = Color.White,
                            unfocusedBorderColor = Color(0xFF555555),
                            focusedBorderColor = Color.White
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (reply.isNotBlank()) {
                                dispatch(Action.StoryReply(story.id, reply))
                                reply = ""
                            }
                            editingReply = false
                        }
                    ) {
                        Icon(PlaneOutline, "Send story reply", tint = Color.White)
                    }
                }
            } else BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width = maxWidth
                Row(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = width)
                    .padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StoryActionItem("Activity", {
                        val latest = story.viewers.firstOrNull()?.person
                        if (latest == null) Icon(PeopleOutline, null) else Avatar(latest, Modifier.size(26.dp))
                    }, { insights = true }, Modifier.semantics { contentDescription = "Story insights" })
                    Spacer(Modifier.weight(1f))
                    StoryActionItem("Share on...", { Icon(Icons.Outlined.Share, null) }, {
                        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, storyText)
                        }
                        context.startActivity(android.content.Intent.createChooser(intent, "Share story text"))
                    })
                    StoryActionItem("Send", { Icon(PlaneOutline, null) }, { sending = true })
                    StoryActionItem("Mention", { Icon(Icons.Outlined.AlternateEmail, null) }, { mentioning = true })
                    StoryActionItem("More", { Icon(Icons.Default.MoreVert, null) }, { moreOptions = true })
                }
            }
        }
        if (sharing) ShareText("Share story", storyText) { sharing = false }
        if (sending) ModalBottomSheet(onDismissRequest = { sending = false }) {
            Text("Send story text", Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
            val people = (state.community.friends + story.viewers.map { it.person } +
                com.instagrum.local.simulation.creators).distinctBy { it.id }
            LazyColumn {
                items(people, key = { it.id }) { peer ->
                    Row(Modifier.fillMaxWidth().clickable {
                        dispatch(Action.Message(peer, storyText))
                        sending = false
                    }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(peer, Modifier.size(36.dp))
                        Text(peer.username, Modifier.weight(1f).padding(start = 12.dp))
                        Icon(PlaneOutline, "Send to " + peer.username)
                    }
                }
            }
        }
        if (insights) StoryInsightsPanel(state, story.id, onAction) { insights = false }
        if (moreOptions) {
            ModalBottomSheet(
                onDismissRequest = { moreOptions = false },
                containerColor = Color(0xFF202020),
                contentColor = Color.White
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    Text(
                        "Delete story",
                        color = Color(0xFFED4956),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                moreOptions = false
                                dispatch(Action.DeleteStory(story.id))
                                dispatch(Action.OpenStory(null))
                            }
                            .padding(vertical = 14.dp)
                    )
                    HorizontalDivider(color = Color(0xFF333333))
                    Text(
                        "Save to highlight",
                        color = Color.White,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                moreOptions = false
                                insights = true
                            }
                            .padding(vertical = 14.dp)
                    )
                    HorizontalDivider(color = Color(0xFF333333))
                    Text(
                        "Copy story text",
                        color = Color.White,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { moreOptions = false; sharing = true }
                            .padding(vertical = 14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryStrip(stories: List<Story>, selectedId: String, select: (String) -> Unit,
    close: () -> Unit, add: () -> Unit, analytics: () -> Unit) {
    val index = stories.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val scroll = rememberLazyListState(index)
    LaunchedEffect(index) { scroll.animateScrollToItem(index) }
    Column(Modifier.background(Color(0xFF1B1B1B))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = analytics) { Icon(Icons.Outlined.BarChart, "Insights tab") }
            IconButton(onClick = close) { Icon(Icons.Default.Close, "Close insights", Modifier.size(28.dp)) }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = if (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 540) 50.dp else 80.dp
            LazyRow(state = scroll, contentPadding = PaddingValues(horizontal = (maxWidth - width) / 2),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                items(stories, key = { it.id }) { item ->
                    val w = if (item.id == selectedId) width else width * .7f
                    Box(Modifier.width(w).aspectRatio(9f / 16f).clip(RoundedCornerShape(8.dp))
                        .clickable { select(item.id) }) {
                        MediaContent(item.media, Modifier.fillMaxSize())
                        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(
                            Brush.verticalGradient(listOf(Color.Transparent, Scrim))).padding(vertical = 5.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Icon(PeopleOutline, null, Modifier.size(13.dp))
                            Text(" " + formatCount(item.views), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
                item {
                    Box(Modifier.width(width * .7f).aspectRatio(9f / 16f).clip(RoundedCornerShape(6.dp))
                        .background(Color.Black).clickable(onClick = add), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PhotoCamera, "Add story")
                    }
                }
            }
        }
        val surface = MaterialTheme.colorScheme.surface
        val border = MaterialTheme.colorScheme.outlineVariant
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val path = Path().apply {
                moveTo(0f, size.height); lineTo(center.x - 12.dp.toPx(), size.height)
                lineTo(center.x, center.y); lineTo(center.x + 12.dp.toPx(), size.height); lineTo(size.width, size.height)
            }
            drawPath(path, surface)
            drawPath(path, border, style = Stroke(1.dp.toPx()))
        }
    }
}

@Composable
fun StoryInsightsPanel(state: AppState, initialId: String, onAction: (Action) -> Unit, onDismiss: () -> Unit) {
    var selectedId by rememberSaveable { mutableStateOf(initialId) }
    var highlightEditor by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var person by remember { mutableStateOf<FakePerson?>(null) }
    val story = state.stories.find { it.id == selectedId } ?: return

    var analytics by rememberSaveable { mutableStateOf(false) }
    val displayedViewers = remember(story.viewers) { story.viewers.distinctBy { it.person.id } }
    val allStories = remember(state.stories, selectedId) {
        state.stories.filter { it.expiresAt > System.currentTimeMillis() || it.id == selectedId }.ifEmpty { listOf(story) }
    }

    fun close() {
        if (initialId != selectedId && state.session.openStoryId == initialId)
            onAction(Action.OpenStory(selectedId, highlight = state.session.storyHighlight))
        onDismiss()
    }
    Dialog(onDismissRequest = ::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        StoryTheme {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
                .safeDrawingPadding().testTag("storyInsights")) {
                StoryStrip(allStories, selectedId, { selectedId = it }, ::close,
                    { onDismiss(); addStory(state, onAction) }, { analytics = !analytics })
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { analytics = false }) {
                        Icon(PeopleOutline, null, Modifier.size(18.dp), tint = Color.White)
                        Text("  " + formatCount(story.views), color = Color.White)
                        Text("Viewers", Modifier.padding(start = 6.dp), color = Color.White)
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { highlightEditor = true }) {
                        Icon(Icons.Outlined.Stars, "Add to highlight", tint = Color.White)
                    }
                    IconButton(onClick = { deleting = true }) {
                        Icon(Icons.Outlined.DeleteOutline, "Delete story", tint = Color.White)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = .5.dp)
                if (analytics) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp)) {
                    InsightSection("Story insights", story.views, "Views")
                    HorizontalDivider()
                    if (story.overlay.sticker.isNotBlank()) {
                        InsightLine("Sticker taps", story.insights.stickerTaps)
                        Text("Sampled answers · " + story.answers.size)
                        story.answers.values.groupingBy { it }.eachCount().forEach { (answer, count) -> InsightLine(answer, count.toLong()) }
                    }
                    InsightLine("Likes", story.insights.likes)
                    InsightLine("Replies", story.insights.replies)
                    InsightLine("Shares", story.insights.shares)
                    InsightLine("Profile visits", story.insights.profileVisits)
                    InsightLine("Follows", story.insights.follows)
                } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item {
                        Text("Who viewed your story", style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 8.dp))
                        if (displayedViewers.isEmpty()) Text("No viewer details yet", Modifier.padding(16.dp))
                    }
                    items(displayedViewers, key = { it.person.id }) { visit ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { person = visit.person }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(46.dp)) {
                                Avatar(visit.person, Modifier.size(44.dp))
                                if (visit.reaction.isNotBlank()) Icon(Icons.Default.Favorite, "Liked story",
                                    Modifier.align(Alignment.BottomEnd).size(20.dp)
                                        .background(Color(0xFFFF0069), CircleShape)
                                        .border(1.5.dp, MaterialTheme.colorScheme.surface, CircleShape).padding(4.dp),
                                    tint = Color.White)
                            }
                            Text(visit.person.username, Modifier.weight(1f).padding(horizontal = 14.dp),
                                fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            IconButton(onClick = { person = visit.person }) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    "Viewer profile",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (highlightEditor) {
                var name by remember(story.id) { mutableStateOf(story.highlight) }
                AlertDialog(
                    onDismissRequest = { highlightEditor = false },
                    title = { Text("Save to highlight") },
                    text = { OutlinedTextField(name, { name = it.take(30) }, label = { Text("Highlight name") }) },
                    confirmButton = {
                        TextButton(onClick = {
                            onAction(Action.Highlight(story.id, name))
                            highlightEditor = false
                        }) { Text("Save") }
                    },
                    dismissButton = { TextButton(onClick = { highlightEditor = false }) { Text("Cancel") } }
                )
            }

            if (deleting) {
                ConfirmAction(
                    "Delete story?",
                    "It will also be removed from highlights.",
                    { onAction(Action.DeleteStory(story.id)); onDismiss() },
                    { deleting = false }
                )
            }

            person?.let { PersonSheet(state, it, onAction) { person = null } }
        }
    }
}

@Composable
private fun InsightSection(title: String, count: Long, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Text(
            formatCount(count),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 22.dp)
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 5.dp, bottom = 14.dp)
        )
    }
}

@Composable
private fun InsightLine(label: String, count: Long) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, Modifier.weight(1f)); Text(
        formatCount(count),
        fontWeight = FontWeight.SemiBold
    )
    }
}

@Composable
fun StoryArchive(state: AppState, onAction: (Action) -> Unit) {
    var selected by remember { mutableStateOf<String?>(null) }
    Scaffold(topBar = { ScreenHeader("Stories & highlights", { onAction(Action.Navigate()) }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    "Your stories stay here after they expire. Save your favorites to highlights.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.stories.isEmpty()) item { EmptyGrid("Create your first story") }
            items(state.stories.sortedByDescending { it.createdAt }, key = { it.id }) { story ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(66.dp, 86.dp).clickable {
                            onAction(
                                Action.OpenStory(
                                    story.id,
                                    highlight = story.highlight
                                )
                            )
                        }) { MediaContent(story.media, Modifier.fillMaxSize()) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            story.highlight.ifBlank { story.overlay.text.ifBlank { story.caption.ifBlank { "Your story" } } },
                            maxLines = 2,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "${formatCount(story.views)} views · ${if (story.expiresAt > System.currentTimeMillis()) "Active" else "Archived"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { selected = story.id }) { Icon(Icons.Default.BarChart, "Story insights") }
                }
            }
        }
    }
    selected?.let { id -> StoryInsightsPanel(state, id, onAction) { selected = null } }
}
