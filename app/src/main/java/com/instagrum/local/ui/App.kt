package com.instagrum.local.ui

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.instagrum.local.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

@Composable
fun InstaApp(state: AppState, onAction: (Action) -> Unit, backup: BackupActions? = null) {
    if (!state.profileCreated) {
        val previous = state.accounts.firstOrNull { it.id != state.activeAccountId && it.username.isNotBlank() }
        val exit: (() -> Unit)? = previous?.let { account -> { onAction(Action.SwitchAccount(account.id)) } }
        key(state.activeAccountId) { OnboardingScreen(state, onAction, cancel = exit) }
        return
    }
    val session = state.session
    BackHandler(
        session.openPostId != null || session.openStoryId != null || session.screen != "main" || session.tab !in listOf(
            "home",
            "profile"
        )
    ) {
        when {
            session.openStoryId != null -> onAction(Action.OpenStory(null))
            session.openPostId != null -> onAction(Action.OpenPost(null))
            else -> onAction(Action.Navigate())
        }
    }
    key(state.activeAccountId) {
        val route = when {
            session.openStoryId != null -> "story"
            session.screen != "main" -> session.screen
            session.tab == "home" -> "profile"
            else -> session.tab
        }
        val flight = remember { Flight() }
        val frontLens = rememberSaveable { mutableStateOf(false) }
        val milestone = audienceMilestone(state.profile.followers, route == "profile" && session.openPostId == null)
        Box(Modifier.fillMaxSize()) {
            when (route) {
                "story" -> StoryViewer(state, session.openStoryId!!, onAction)
                "feed" -> ForYou(state, onAction)
                "messages" -> Inbox(state, onAction)
                "dashboard" -> Dashboard(state, onAction)
                "settings" -> SettingsScreen(state, onAction, backup)
                "create" -> CreateScreen(state, onAction, flight, frontLens)
                "live" -> LiveScreen(state, onAction, frontLens)
                "recap" -> LiveRecap(state, onAction)
                "history" -> LiveHistory(state, onAction)
                "archive" -> StoryArchive(state, onAction)
                "reels", "explore" -> ReelsScreen(state, onAction)
                "search" -> LocalSearch(state, onAction, flight)
                "notifications" -> NotificationsScreen(state, onAction)
                else -> ProfileScreen(state, onAction, flight, milestone)
            }
            if (route != "story") PhotoOverlay(state, onAction, flight)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSwitcher(state: AppState, onAction: (Action) -> Unit, add: () -> Unit, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Text("Accounts", style = MaterialTheme.typography.titleMedium, modifier = Modifier.align(Alignment.CenterHorizontally))
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            state.accounts.forEach { account ->
                Surface(
                    onClick = {
                        if (account.id != state.activeAccountId) onAction(Action.SwitchAccount(account.id))
                        dismiss()
                    },
                    color = Color.Transparent
                ) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AvatarFromProfile(
                            Profile(
                                username = account.username,
                                displayName = account.displayName,
                                avatar = account.avatar,
                                avatarArtwork = account.avatarArtwork
                            ),
                            Modifier.size(40.dp)
                        )
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(account.username.ifBlank { "New account" }, fontWeight = FontWeight.SemiBold)
                            Text(account.displayName, style = MaterialTheme.typography.bodySmall)
                        }
                        if (account.id == state.activeAccountId) Icon(Icons.Default.CheckCircle, "Current account")
                    }
                }
            }
            if (state.accounts.size >= ACCOUNT_LIMIT) {
                Text("All $ACCOUNT_LIMIT account slots are in use", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else TextButton(onClick = add, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AddCircleOutline, null)
                Text("  Add account")
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun ProfileStat(value: Long, label: String, modifier: Modifier = Modifier) {
    Column(modifier.heightIn(min = 48.dp), horizontalAlignment = Alignment.Start) {
        AnimatedNumber(value, size = 16.sp, uppercase = true)
        Text(label, fontSize = 13.sp)
    }
}

@Composable
private fun ProfileButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.padding(vertical = 6.dp).heightIn(min = 36.dp),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun AppScaffold(state: AppState, onAction: (Action) -> Unit, content: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = { BottomNav(state, onAction) },
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileScreen(state: AppState, onAction: (Action) -> Unit, flight: Flight, milestone: Long?) {
    var sharing by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val totals = remember(state.posts) { state.posts.sumOf { it.likes } to state.posts.sumOf { it.views } }
    var editOpen by rememberSaveable { mutableStateOf(false) }
    var peopleSheet by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var accountsOpen by rememberSaveable { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            delay(450)
            refreshing = false
        }
    }
    val profile = state.profile
    val activeStories = state.stories.filter { it.expiresAt > System.currentTimeMillis() }
    val unseenStories = activeStories.any { !it.seen }
    val highlights = state.stories.filter { it.highlight.isNotBlank() }.distinctBy { it.highlight }
    val grid = rememberLazyGridState(state.session.gridIndex, state.session.gridOffset)
    val currentTab by rememberUpdatedState(state.session.gridTab)
    LaunchedEffect(grid) {
        snapshotFlow {
            if (grid.isScrollInProgress) null else grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
        }.filterNotNull().distinctUntilChanged()
            .collect { (index, offset) ->
                onAction(Action.GridPosition(index, offset, currentTab))
            }
    }
    val posts = when (state.session.gridTab) {
        1 -> state.posts.filter { it.media.kind != MediaKind.IMAGE }
        2 -> state.posts.filter { it.saved }
        else -> state.posts
    }
    AppScaffold(state, onAction) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { refreshing = true; onAction(Action.Refresh) },
            modifier = Modifier.fillMaxSize().padding(padding)
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = grid,
                modifier = Modifier.fillMaxSize().testTag("profileGrid"),
                horizontalArrangement = Arrangement.spacedBy(1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onAction(Action.Navigate("create")) }) {
                                Icon(Icons.Default.Add, "create", Modifier.size(30.dp))
                            }
                            Row(Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 24.dp).clickable { accountsOpen = true },
                                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                                Text(profile.username, Modifier.weight(1f, false), style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Icon(Icons.Default.KeyboardArrowDown, "Switch account", Modifier.size(19.dp))
                            }
                            ActivityIcon(state, onAction)
                            IconButton(onClick = { onAction(Action.Navigate("settings")) }) {
                                Icon(Icons.Default.Menu, "Settings", Modifier.size(26.dp))
                            }
                        }
                        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(91.dp)) {
                                Box(Modifier.fillMaxSize().then(if (activeStories.isEmpty()) Modifier else
                                    Modifier.storyRing(unseenStories, 3.dp).padding(6.dp))
                                    .semantics { contentDescription = if (activeStories.isEmpty()) "Edit portrait" else "View stories" }
                                    .clickable {
                                        val story = activeStories.firstOrNull { !it.seen } ?: activeStories.firstOrNull()
                                        if (story != null) onAction(Action.OpenStory(story.id)) else editOpen = true
                                    }) { AvatarFromProfile(profile, Modifier.fillMaxSize()) }
                                if (activeStories.isEmpty()) IconButton(onClick = { onAction(Action.Navigate("create")) },
                                    modifier = Modifier.align(Alignment.BottomEnd).offset(9.dp, 9.dp)) {
                                    Icon(Icons.Default.Add, "Add content", Modifier.size(26.dp)
                                        .background(colors.background, CircleShape).padding(2.dp)
                                        .background(colors.onBackground, CircleShape).padding(3.dp), tint = colors.background)
                                }
                            }
                            Column(Modifier.weight(1f).padding(start = 18.dp)) {
                                Text(profile.displayName.ifBlank { profile.username }, fontWeight = FontWeight.SemiBold)
                                Row(Modifier.fillMaxWidth().padding(top = 5.dp)) {
                                    ProfileStat(state.posts.size.toLong(), "posts", Modifier.weight(.79f))
                                    ProfileStat(profile.followers, "followers", Modifier.weight(1.1f).clickable { peopleSheet = "Followers" })
                                    ProfileStat(profile.following, "following", Modifier.weight(1f).clickable { peopleSheet = "Following" })
                                }
                            }
                        }
                        if (profile.bio.isNotBlank()) Text(profile.bio, style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 2.dp))
                        Surface(onClick = { onAction(Action.Navigate("dashboard")) }, shape = RoundedCornerShape(9.dp),
                            color = colors.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text("Professional dashboard", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                AnimatedContent(milestone, label = "milestone") { mark ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (mark != null) Icon(Icons.Default.TrendingUp, null, Modifier.size(18.dp))
                                        Text(if (mark == null) formatCount(totals.second, true) + " lifetime post views · " +
                                            formatCount(totals.first, true) + " likes" else formatCount(mark) + " followers reached",
                                            color = if (mark == null) colors.onSurfaceVariant else colors.primary,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            ProfileButton("Edit profile", Modifier.weight(1f)) { editOpen = true }
                            ProfileButton("Share profile", Modifier.weight(1f)) { sharing = true }
                            IconButton(onClick = { onAction(Action.Navigate("archive")) }) {
                                Icon(Icons.Default.History, "Story archive", Modifier.size(36.dp).background(colors.surfaceVariant,
                                    RoundedCornerShape(8.dp)).padding(8.dp))
                            }
                        }
                        if (state.activeLive != null) TextButton(onClick = { onAction(Action.Navigate("live")) }) {
                            Text("● Return to live · ${formatCount(state.activeLive.viewers.toLong())} watching")
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        if (highlights.isNotEmpty()) {
                            Row(Modifier.padding(horizontal = 18.dp)) {
                                SectionTitle(
                                    "Highlights",
                                    "Archive"
                                ) { onAction(Action.Navigate("archive")) }
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                items(highlights, key = { it.id }) { story ->
                                    Column(
                                        Modifier.width(66.dp)
                                            .clickable {
                                                onAction(
                                                    Action.OpenStory(
                                                        story.id,
                                                        highlight = story.highlight
                                                    )
                                                )
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            Modifier.size(62.dp)
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                                .padding(4.dp).clip(CircleShape)
                                        ) { MediaContent(story.media, Modifier.fillMaxSize()) }
                                        Text(
                                            story.highlight,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            modifier = Modifier.padding(top = 5.dp)
                                        )
                                    }
                                }
                                item {
                                    Column(
                                        Modifier.width(66.dp).clickable { onAction(Action.Navigate("archive")) },
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Box(
                                            Modifier.size(62.dp)
                                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) { Icon(Icons.Default.Add, "Add highlight") }
                                        Text(
                                            "New",
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(top = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth()) {
                            listOf(
                                Icons.Default.GridOn to "Posts",
                                Icons.Default.PlayCircleOutline to "Reels",
                                SaveOutline to "Saved"
                            ).forEachIndexed { index, (icon, label) ->
                                val active = currentTab == index
                                Column(
                                    Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = active }.clickable {
                                        onAction(
                                            Action.GridPosition(
                                                grid.firstVisibleItemIndex,
                                                grid.firstVisibleItemScrollOffset,
                                                index
                                            )
                                        )
                                    },
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        icon,
                                        label,
                                        Modifier.padding(vertical = 12.dp).size(23.dp),
                                        tint = if (active) colors.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Box(
                                        Modifier.fillMaxWidth().height(1.5.dp).background(
                                            if (active) colors.onSurface else Color.Transparent
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
                if (posts.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(if (currentTab == 2) SaveOutline else Icons.Default.CropFree,
                            null, Modifier.size(40.dp), tint = colors.primary)
                        Text(when (currentTab) {
                            2 -> "Nothing saved yet"
                            1 -> "No reels yet"
                            else -> "Share photos"
                        }, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(10.dp))
                        if (currentTab == 2) Text("Tap the bookmark on a post to keep it here.", color = colors.onSurfaceVariant)
                        else TextButton(onClick = { onAction(Action.Navigate("create")) }) { Text("Share your first post") }
                    }
                }
                items(posts, key = { it.id }) { post ->
                    PostTile(post, flight, Modifier.animateItem(), onAction)
                }
            }
        }
    }
    if (sharing) ShareText("Share profile", "@${profile.username} · ${profile.displayName}") { sharing = false }
    if (editOpen) EditProfileDialog(profile, onAction) { editOpen = false }
    if (accountsOpen) AccountSwitcher(state, onAction, add = {
        accountsOpen = false
        adding = true
    }) { accountsOpen = false }
    if (adding) OnboardingScreen(state, onAction, adding = true, cancel = { adding = false })
    peopleSheet?.let { label ->
        PeopleSheet(
            state,
            label,
            if (label == "Following") state.people.filter { it.followed } else state.people.filter { it.followsYou },
            onAction
        ) { peopleSheet = null }
    }
}

@Composable
internal fun PostTile(post: Post, flight: Flight, modifier: Modifier, onAction: (Action) -> Unit) {
    val frame = remember(post.id) { Tile() }
    DisposableEffect(flight, post.id) {
        flight.tiles[post.id] = frame
        onDispose { flight.tiles.remove(post.id) }
    }
    Box(modifier.aspectRatio(.75f).testTag("grid-${post.id}")
        .onGloballyPositioned { frame.bounds = it.frame() }
        .clickable { onAction(Action.OpenPost(post.id)) }) {
        MediaContent(post.media, Modifier.fillMaxSize(), description = post.caption.ifBlank { "Open post" }, edits = post.publishing)
    }
}
