package com.instagrum.local.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.instagrum.local.model.*

@Composable
fun ReelsScreen(state: AppState, onAction: (Action) -> Unit) {
    val reels = state.posts.filter { it.media.kind != MediaKind.IMAGE }
    var comments by rememberSaveable { mutableStateOf<String?>(null) }
    var paused by remember { mutableStateOf(false) }
    val pager = rememberPagerState { reels.size }
    AppScaffold(state, onAction) { padding ->
        reels.firstOrNull { it.id == comments }?.let { post ->
            CommentsSheet(state, post, onAction) { comments = null }
        }
        if (reels.isEmpty()) Column(
            Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            EmptyGrid("Your videos belong here")
            TextButton(onClick = {
                onAction(Action.SaveDraft(state.draft.copy(mode = 3, stage = "camera"))); onAction(
                Action.Navigate("create")
            )
            }) { Text("Create a reel") }
        } else VerticalPager(pager, Modifier.fillMaxSize().padding(padding), key = { reels[it].id }) { page ->
            val post = reels[page]
            Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(post.id) {
                    detectTapGestures(onPress = {
                        paused = true
                        try { tryAwaitRelease() } finally { paused = false }
                    }, onDoubleTap = { onAction(Action.LikePost(post.id, onlyLike = true)) })
                }) {
                MediaContent(
                    post.media,
                    Modifier.fillMaxSize(),
                    playVideo = page == pager.settledPage && state.session.openPostId == null,
                    paused = comments != null || paused,
                    controls = false, edits = post.publishing
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = .8f)
                            )
                        )
                    )
                )
                Text(
                    "Reels",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(18.dp)
                )
                Column(
                    Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 70.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarFromProfile(
                            state.profile,
                            Modifier.size(32.dp)
                        ); Text("  ${state.profile.username}", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Text(post.caption, color = Color.White, maxLines = 3)
                    if (page == pager.settledPage && comments == null) Soundtrack(post.publishing?.soundtrack ?: 0)
                    Text(
                        "${formatCount(post.views)} views",
                        color = Color.White.copy(alpha = .7f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Column(
                    Modifier.align(Alignment.BottomEnd).padding(12.dp, 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    IconButton(onClick = { onAction(Action.LikePost(post.id)) }) {
                        Icon(
                            if (post.liked) Icons.Default.Favorite else HeartOutline,
                            "Like reel",
                            tint = if (post.liked) HeartColor else Color.White
                        )
                    }
                    Text(formatCount(post.likes), color = Color.White)
                    IconButton(onClick = { comments = post.id }) {
                        Icon(
                            CommentOutline,
                            "Open reel comments",
                            tint = Color.White
                        )
                    }
                    Text(formatCount(post.commentCount), color = Color.White)
                    IconButton(onClick = { onAction(Action.SavePost(post.id)) }) {
                        Icon(
                            if (post.saved) Icons.Default.Bookmark else SaveOutline,
                            "Save reel",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NotificationsScreen(state: AppState, onAction: (Action) -> Unit) {
    var selected by remember { mutableStateOf<FakePerson?>(null) }
    var filter by rememberSaveable { mutableStateOf("All") }
    val now = System.currentTimeMillis()
    val groups = remember(state.activity, now / 60000, filter) {
        state.activity.filter { event ->
            when (filter) {
                "Follows" -> event.kind == InteractionKind.FOLLOW
                "Comments" -> event.kind == InteractionKind.COMMENT
                "Likes" -> event.kind == InteractionKind.LIKE
                "Stories" -> event.storyId != null
                else -> true
            }
        }.groupBy {
            when {
                now - it.createdAt < 86400000 -> "Today"
                now - it.createdAt < 7 * 86400000L -> "This week"
                else -> "Earlier"
            }
        }
    }
    AppScaffold(state, onAction) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).testTag("activityList"),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            item {
                Row(Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Activity", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (state.activity.any { !it.read }) TextButton(onClick = { onAction(Action.ReadEvents) }) { Text("Mark read") }
                }
            }
            if (state.activity.isNotEmpty()) item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("All", "Follows", "Comments", "Likes", "Stories")) { name ->
                        FilterTab(name, filter == name) { filter = name }
                    }
                }
                if (groups.isEmpty()) EmptyGrid("No " + filter.lowercase() + " yet")
            }
            if (state.activity.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(HeartOutline, null, Modifier.size(46.dp))
                    Text(
                        "Your activity starts here",
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 16.dp)
                    )
                    Text(
                        "Share a moment. Likes, comments and new followers will arrive at your chosen pace.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
            groups.forEach { (label, entries) ->
                item { Text(label, fontWeight = FontWeight.Bold, modifier = Modifier.padding(18.dp, 14.dp)) }
                items(entries, key = { it.id }) { event ->
                    val person = state.people.find { it.id == event.person.id } ?: event.person
                    val media = state.posts.find { it.id == event.postId }?.media
                        ?: state.stories.find { it.id == event.storyId }?.media
                    Row(
                        Modifier.animateItem().fillMaxWidth()
                            .background(if (event.read) Color.Transparent else MaterialTheme.colorScheme.primary.copy(alpha = .07f))
                            .clickable {
                                onAction(Action.OpenActivity(event.id))
                                if (event.kind == InteractionKind.FOLLOW) selected = person
                            }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(person, Modifier.size(48.dp).clickable { selected = person })
                        Spacer(Modifier.width(12.dp))
                        Text(buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(person.username) }
                            append(" ${event.message()} ")
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                append(
                                    formatTime(
                                        event.createdAt
                                    )
                                )
                            }
                        }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.width(10.dp))
                        if (event.kind == InteractionKind.FOLLOW) Button(
                            colors = if (person.followed) ButtonDefaults.filledTonalButtonColors() else actionColors(),
                            onClick = { onAction(Action.Follow(person.id)) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(12.dp, 5.dp)
                        ) { Text(if (person.followed) "Following" else "Follow back") }
                        else if (media != null) MediaContent(media, Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)))
                    }
                }
            }
        }
    }
    selected?.let { PersonSheet(state, it, onAction) { selected = null } }
}

@Composable
fun PersonRow(person: FakePerson, onAction: (Action) -> Unit, onOpen: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(person, Modifier.size(44.dp).clickable(onClick = onOpen))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
            Text(person.username, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(
                person.displayName,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Button(
            onClick = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onAction(Action.Follow(person.id)) },
            shape = RoundedCornerShape(8.dp),
            colors = if (person.followed) ButtonDefaults.filledTonalButtonColors() else actionColors(),
            contentPadding = PaddingValues(14.dp, 5.dp)
        ) {
            AnimatedContent(person.followed, label = "follow-state") { Text(if (it) "Following" else "Follow") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleSheet(
    state: AppState,
    title: String,
    people: List<FakePerson>,
    onAction: (Action) -> Unit,
    onDismiss: () -> Unit
) {
    var selected by remember { mutableStateOf<FakePerson?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(20.dp, 8.dp)
        )
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), contentPadding = PaddingValues(20.dp)) {
            items(people, key = { it.id }) { person ->
                PersonRow(state.people.find { it.id == person.id } ?: person,
                    onAction) { selected = person }
            }
            if (people.isEmpty()) item { Text("No profiles yet", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    selected?.let { PersonSheet(state, it, onAction) { selected = null } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonSheet(state: AppState, original: FakePerson, onAction: (Action) -> Unit, onDismiss: () -> Unit) {
    val person = state.people.find { it.id == original.id } ?: original
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(person, Modifier.size(80.dp)); Spacer(Modifier.width(18.dp))
                Text(if (person.followsYou) "Follows you" else "Audience member")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(person.username, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (person.verified) Icon(
                    Icons.Default.Verified,
                    "Simulated verified badge",
                    Modifier.padding(start = 6.dp).size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Text(person.displayName + " · " + person.voice())
            Text(
                "Fictional profile",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
            TextButton(onClick = { onAction(Action.Accept(person)); onAction(Action.Navigate("messages", person.id)); onDismiss() }) { Text("Message") }
            Button(
                onClick = { onAction(Action.Follow(person.id)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp)
            ) { Text(if (person.followed) "Unfollow" else "Follow") }
        }
    }
}

@Composable
private fun FilterTab(label: String, active: Boolean, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background by androidx.compose.animation.animateColorAsState(
        if (active) colors.onSurface else colors.surfaceVariant, Motion.quick(), label = "filter")
    Box(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { selected = active }.clickable(onClick = click),
        contentAlignment = Alignment.Center) {
        Text(label, Modifier.background(background, RoundedCornerShape(9.dp)).padding(horizontal = 11.dp, vertical = 7.dp),
            color = if (active) colors.surface else colors.onSurface, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun LocalSearch(state: AppState, onAction: (Action) -> Unit, flight: Flight) {
    var query by rememberSaveable { mutableStateOf("") }
    var accounts by rememberSaveable { mutableStateOf(state.posts.isEmpty()) }
    var selected by remember { mutableStateOf<FakePerson?>(null) }
    val term = query.trim()
    val posts = remember(state.posts, term) {
        if (term.isEmpty()) state.posts else state.posts.filter {
            it.caption.contains(term, true) || it.location.contains(term, true)
        }
    }
    val people = remember(state.people, term) {
        (state.people + com.instagrum.local.simulation.creators).distinctBy { it.id }.filter {
            it.username.contains(term, true) || it.displayName.contains(term, true)
        }
    }
    val colors = MaterialTheme.colorScheme
    AppScaffold(state, onAction) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            BasicTextField(query, { query = it.take(80) }, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                .testTag("localSearch"), singleLine = true, cursorBrush = SolidColor(colors.primary),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface), decorationBox = { field ->
                    Row(Modifier.heightIn(min = 48.dp).background(colors.surfaceVariant, RoundedCornerShape(14.dp)),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(SearchOutline, null, Modifier.padding(horizontal = 12.dp).size(21.dp), tint = colors.onSurfaceVariant)
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("Search", color = colors.onSurfaceVariant)
                            field()
                        }
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Cancel, "Clear search", tint = colors.onSurfaceVariant)
                        }
                    }
                })
            Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterTab("Posts", !accounts) { accounts = false }
                FilterTab("Accounts", accounts) { accounts = true }
                Spacer(Modifier.weight(1f))
                ActivityIcon(state, onAction)
            }
            if (accounts) LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp)) {
                items(people, key = { it.id }) { person -> PersonRow(person, onAction) { selected = person } }
                if (people.isEmpty()) item { EmptyGrid(if (term.isEmpty()) "Your audience will appear here" else "No matching accounts") }
            } else if (posts.isEmpty()) EmptyGrid(if (term.isEmpty()) "Your posts will appear here" else "No matching posts")
            else LazyVerticalGrid(GridCells.Fixed(3), horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                gridItems(posts, key = { it.id }) { post -> PostTile(post, flight, Modifier.animateItem(), onAction) }
            }
        }
    }
    selected?.let { PersonSheet(state, it, onAction) { selected = null } }
}
