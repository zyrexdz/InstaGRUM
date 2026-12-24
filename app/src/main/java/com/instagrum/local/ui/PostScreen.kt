package com.instagrum.local.ui

import androidx.activity.compose.BackHandler
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.unit.sp
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.instagrum.local.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

@Composable
fun PostDetail(state: AppState, postId: String, onAction: (Action) -> Unit, flight: Flight) {
    val start = state.posts.indexOfFirst { it.id == postId }.coerceAtLeast(0)
    if (state.posts.isEmpty()) {
        LaunchedEffect(postId) { onAction(Action.OpenPost(null)) }; return
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = start)

    val activeIndex by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex } }
    Scaffold(topBar = {
        ScreenHeader(
            "Posts",
            { onAction(Action.OpenPost(null)) }
        )
    }) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 36.dp)
        ) {
            itemsIndexed(state.posts, key = { _, post -> post.id }) { index, post ->
                val isActive = index == activeIndex && state.session.openPostId == postId
                PostItem(state, post, isActive, onAction, flight)
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.8.dp)
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun PostItem(state: AppState, post: Post, active: Boolean, onAction: (Action) -> Unit, flight: Flight) {
    var comments by rememberSaveable(post.id) { mutableStateOf(false) }
    var controls by rememberSaveable(post.id) { mutableStateOf(false) }
    var fullScreen by rememberSaveable(post.id) { mutableStateOf(false) }
    var insights by rememberSaveable(post.id) { mutableStateOf(false) }
    var heart by remember(post.id) { mutableIntStateOf(0) }
    var sharing by remember { mutableStateOf(false) }
    var touch by remember { mutableStateOf(Offset.Zero) }
    val travel = remember { Animatable(1f) }
    val pop = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(heart) {
        if (heart > 0) {
            travel.snapTo(0f)
            pop.snapTo(.35f)
            pop.animateTo(1f, Motion.pop())
            travel.animateTo(1f, Motion.screen())
        }
    }
    if (sharing) ShareText("Send post", "@" + state.profile.username + " · " + post.caption.ifBlank { formatDate(post.createdAt) }) { sharing = false }
    val like: () -> Unit =
        { onAction(Action.LikePost(post.id)); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarFromProfile(state.profile, Modifier.size(36.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(state.profile.username, fontWeight = FontWeight.SemiBold)
                if (post.location.isNotBlank()) Text(post.location, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = { controls = true }) { Icon(Icons.Default.MoreHoriz, "Post controls") }
        }
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (post.media.kind == MediaKind.REEL) .7f else 1f)
                .then(if (active) Modifier.testTag("postMedia").onGloballyPositioned {
                    flight.detail = it.frame()
                    flight.active = post
                } else Modifier)
                .pointerInput(post.id) {
                    detectTapGestures(onDoubleTap = {
                        touch = it; onAction(Action.LikePost(post.id, onlyLike = true)); heart++
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    })
                }, contentAlignment = Alignment.Center
        ) {
            MediaContent(
                post.media,
                Modifier.fillMaxSize(),
                playVideo = active && !fullScreen,
                paused = comments || controls || insights, edits = post.publishing
            )
            if (heart > 0) Icon(Icons.Default.Favorite, null, tint = HeartColor,
                modifier = Modifier.align(Alignment.TopStart).size(78.dp).graphicsLayer {
                    val t = travel.value
                    val end = Offset(25.dp.toPx(), (flight.detail?.height ?: 0f) + 72.dp.toPx())
                    val p = androidx.compose.ui.geometry.lerp(touch, end, t)
                    translationX = p.x - size.width / 2
                    translationY = p.y - size.height / 2
                    scaleX = pop.value * (1f - .7f * t)
                    scaleY = scaleX
                    alpha = ((1 - t) * 5).coerceIn(0f, 1f)
                })
            IconButton(onClick = { fullScreen = true }, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Scrim, CircleShape)) {
                Icon(
                    Icons.Default.Fullscreen,
                    "Open full-screen media",
                    tint = Color.White
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable { insights = true }.heightIn(min = 48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (post.views > 0) {
                Icon(ViewsOutline, "Views", Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                AnimatedNumber(post.views, size = 15.sp, uppercase = true)
                Text(" · ", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("View insights", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        HorizontalDivider(Modifier.padding(horizontal = 14.dp), thickness = .5.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CountAction(
                if (post.liked) Icons.Default.Favorite else HeartOutline,
                "Like post",
                if (post.publishing?.hideLikes == true) 0 else post.likes,
                if (post.liked) HeartColor else LocalContentColor.current,
                like
            )
            CountAction(
                CommentOutline,
                "Open comments",
                post.commentCount,
                LocalContentColor.current
            ) { comments = true }
            Box(Modifier.size(48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) { sharing = true },
                contentAlignment = Alignment.Center) {
                Icon(PlaneOutline, "Send post", Modifier.size(27.dp))
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onAction(Action.SavePost(post.id))
            }, contentAlignment = Alignment.Center) {
                AnimatedContent(post.saved, transitionSpec = {
                    slideInVertically(Motion.pop()) { -it } togetherWith fadeOut(Motion.quick())
                }, label = "bookmark") { saved ->
                    Icon(if (saved) Icons.Default.Bookmark else SaveOutline, "Save post",
                        modifier = Modifier.size(27.dp), tint = LocalContentColor.current)
                }
            }
        }
        Column(Modifier.padding(horizontal = 13.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (post.likes > 0 && post.publishing?.hideLikes != true) LikedByRow(post)
            post.publishing?.let { opt ->
                val labels = listOfNotNull(opt.collaborator?.let { "With @" + it.username }, opt.tag.takeIf { it.isNotBlank() }?.let { "@$it" },
                    if (opt.ai) "AI info" else null, opt.link, opt.prompt).filter { it.isNotBlank() }
                if (labels.isNotEmpty()) Text(labels.joinToString(" · "), color = MaterialTheme.colorScheme.primary)
                if (opt.poll.isNotEmpty()) Text(opt.poll + " · Yes " + post.votes.values.count { it } + " / No " + post.votes.values.count { !it })
                if (active && !fullScreen && !comments) Soundtrack(opt.soundtrack)
            }
            if (post.caption.isNotBlank()) Text(buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(state.profile.username) }
                append("  "); append(post.caption)
            }, style = MaterialTheme.typography.bodyMedium)
            Text(
                formatDate(post.createdAt),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (post.frozen) SmallPill("Statistics frozen")
        }
    }
    if (comments) CommentsSheet(state, post, onAction) { comments = false }
    if (controls) PostControls(post, onAction) { controls = false }
    if (fullScreen) FullScreenMedia(post.media) { fullScreen = false }
    if (insights) PostInsightsSheet(post) { insights = false }
}

@Composable
private fun CountAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    count: Long,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(start = 12.dp, end = if (count > 0) 2.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, description, Modifier.size(27.dp), tint = tint)
        if (count > 0) {
            Spacer(Modifier.width(4.dp))
            Text(remember(count) { formatCount(count, uppercase = true) },
                fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 1)
        }
    }
}

@Composable
private fun LikedByRow(post: Post) {
    val faces = post.sampledLikers.take(3)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (faces.isNotEmpty()) {
            Box(Modifier.width((14 * (faces.size - 1) + 22).dp).height(22.dp)) {
                faces.forEachIndexed { index, person ->
                    Avatar(
                        person,
                        Modifier.offset(x = (index * 14).dp).size(22.dp)
                            .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
        }
        val name = faces.firstOrNull()?.username
        Text(buildAnnotatedString {
            if (name == null) {
                append(formatCount(post.likes, uppercase = true))
                append(if (post.likes == 1L) " like" else " likes")
            } else {
                append("Liked by ")
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(name) }
                if (post.likes > 1) append(" and others")
            }
        }, fontSize = 15.sp, lineHeight = 19.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostInsightsSheet(post: Post, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Post insights", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("views", post.views)
                Stat("likes", post.likes)
                Stat("comments", post.commentCount)
            }
            HorizontalDivider()
            val rate = if (post.views > 0) post.likes.toDouble() / post.views * 100 else 0.0
            if (post.views > 0) Text("Like rate: ${String.format(java.util.Locale.US, "%.1f", rate)}%")
            Text(
                "Likes as a percentage of recorded views.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(state: AppState, post: Post, onAction: (Action) -> Unit, onDismiss: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var replyId by rememberSaveable { mutableStateOf<String?>(null) }
    var person by remember { mutableStateOf<FakePerson?>(null) }
    val haptic = LocalHapticFeedback.current
    val ordered = remember(post.comments) {
        val ids = post.comments.mapTo(hashSetOf()) { it.id }
        val children = post.comments.groupBy { it.parentId }
        val roots = post.comments.filter { it.parentId !in ids }
        buildList<Pair<Comment, Int>> {
            val visited = mutableSetOf<String>()
            fun append(comment: Comment, depth: Int) {
                if (!visited.add(comment.id)) return
                add(comment to depth)
                children[comment.id].orEmpty().forEach { append(it, depth + 1) }
            }
            roots.forEach { append(it, 0) }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.76f).imePadding()) {
            Text(
                "Comments", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 14.dp)
            )
            HorizontalDivider(thickness = .5.dp)
            if (post.commentCount > ordered.size) Text(formatCount(post.commentCount) + " total · recent sample",
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(12.dp))
            LazyColumn(Modifier.weight(1f).testTag("commentsList"), contentPadding = PaddingValues(vertical = 6.dp)) {
                items(ordered, key = { it.first.id }) { (comment, depth) ->
                    Row(
                        Modifier.animateItem().padding(
                            start = (16 + depth.coerceAtMost(2) * 20).dp,
                            end = 8.dp,
                            top = 10.dp,
                            bottom = 10.dp
                        )
                    ) {
                        Avatar(
                            comment.person,
                            Modifier.size(34.dp).clickable { if (!comment.own) person = comment.person })
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    comment.person.username,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.clickable { if (!comment.own) person = comment.person })
                                if (comment.person.verified) Icon(
                                    Icons.Default.Verified,
                                    "Simulated verified badge",
                                    Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    " · ${formatTime(comment.createdAt)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(comment.text, style = MaterialTheme.typography.bodyMedium)
                            TextButton(
                                onClick = { replyId = comment.id },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.heightIn(min = 32.dp)
                            ) { Text("Reply", style = MaterialTheme.typography.labelSmall) }
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IconButton(
                                onClick = { onAction(Action.LikeComment(post.id, comment.id)) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    if (comment.liked) Icons.Default.Favorite else HeartOutline,
                                    "Like comment",
                                    Modifier.size(17.dp),
                                    tint = if (comment.liked) HeartColor else LocalContentColor.current
                                )
                            }
                            Text(formatCount(comment.likes), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (ordered.isEmpty()) item { EmptyGrid("Start the conversation") }
            }
            if (replyId != null) Row(
                Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Replying to ${post.comments.find { it.id == replyId }?.person?.username.orEmpty()}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall
                )
                IconButton(onClick = { replyId = null }) {
                    Icon(
                        Icons.Default.Close,
                        "Cancel reply",
                        Modifier.size(16.dp)
                    )
                }
            }
            HorizontalDivider(thickness = .5.dp)
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                items(listOf("❤️", "🙌", "🔥", "👏", "😢", "😍", "😮", "😂")) { emoji ->
                    Box(Modifier.size(48.dp).clickable { if (input.length + emoji.length <= 2000) input += emoji },
                        contentAlignment = Alignment.Center) { Text(emoji, fontSize = 21.sp) }
                }
            }
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AvatarFromProfile(state.profile, Modifier.size(32.dp)); Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    input,
                    { input = it.take(2000) },
                    Modifier.weight(1f).testTag("commentInput"),
                    shape = CircleShape,
                    placeholder = { Text("Add a comment…") },
                    maxLines = 3
                )
                IconButton(
                    enabled = input.isNotBlank(),
                    onClick = {
                        if (input.isNotBlank()) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onAction(Action.AddComment(post.id, input, replyId))
                        input = ""
                        replyId = null
                    }
                    }) { Icon(PlaneOutline, "Post comment") }
            }
        }
    }
    person?.let { PersonSheet(state, it, onAction) { person = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostControls(post: Post, onAction: (Action) -> Unit, onDismiss: () -> Unit) {
    var delete by remember { mutableStateOf(false) }
    var frozen by rememberSaveable(post.id) { mutableStateOf(post.frozen) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(20.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Post options",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            ListItem(
                headlineContent = { Text(if (post.saved) "Remove from saved" else "Save post") },
                leadingContent = {
                    Icon(
                        if (post.saved) Icons.Default.Bookmark else SaveOutline,
                        null
                    )
                },
                modifier = Modifier.clickable { onAction(Action.SavePost(post.id)); onDismiss() }
            )
            ListItem(
                headlineContent = { Text(if (frozen) "Resume activity on this post" else "Pause activity on this post") },
                leadingContent = { Icon(if (frozen) Icons.Default.PlayArrow else Icons.Default.Pause, null) },
                trailingContent = {
                    Switch(
                        frozen,
                        {
                            frozen = it; onAction(
                            Action.PostStats(
                                post.id,
                                if (post.publishing?.hideLikes == true) 0 else post.likes,
                                post.commentCount,
                                post.views,
                                it,
                                post.viralPotential
                            )
                        )
                        })
                }
            )
            ListItem(
                headlineContent = { Text("Delete post", color = MaterialTheme.colorScheme.error) },
                leadingContent = { Icon(Icons.Default.DeleteOutline, null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickable { delete = true }
            )
            Spacer(Modifier.height(12.dp))
        }
    }
    if (delete) ConfirmAction(
        "Delete post?",
        "It will be removed from your profile along with its comments and activity.",
        { onAction(Action.DeletePost(post.id)); onDismiss() },
        { delete = false })
}

@Composable
fun FullScreenMedia(media: Media, onDismiss: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var x by remember { mutableFloatStateOf(0f) }
    var y by remember { mutableFloatStateOf(0f) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        BackHandler(onBack = onDismiss)
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Box(
                Modifier.fillMaxSize().pointerInput(media) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 4f); x =
                        (x + pan.x).coerceIn(-size.width.toFloat(), size.width.toFloat()); y =
                        (y + pan.y).coerceIn(-size.height.toFloat(), size.height.toFloat())
                    }
                }
                    .graphicsLayer {
                        scaleX = scale; scaleY = scale; translationX = if (scale > 1f) x else 0f; translationY =
                        if (scale > 1f) y else 0f
                    }) {
                MediaContent(media, Modifier.fillMaxSize(), playVideo = true)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Scrim, CircleShape)) {
                Icon(
                    Icons.Default.Close,
                    "Close media",
                    tint = Color.White
                )
            }
        }
    }
}
