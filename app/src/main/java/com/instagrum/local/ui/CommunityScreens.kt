package com.instagrum.local.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.instagrum.local.model.*

import com.instagrum.local.simulation.creators

@Composable
internal fun ActivityIcon(state: AppState, dispatch: (Action) -> Unit) {
    IconButton(onClick = { dispatch(Action.Navigate(tab = "notifications")) }) {
        Icon(HeartOutline, "Activity", Modifier.size(26.dp))
        if (state.activity.any { !it.read }) Box(Modifier.offset(10.dp, (-10).dp).size(8.dp).background(HeartColor, CircleShape))
    }
}

@Composable
internal fun ForYou(state: AppState, dispatch: (Action) -> Unit) {
    var story by rememberSaveable { mutableIntStateOf(-1) }
    var person by remember { mutableStateOf<FakePerson?>(null) }
    val colors = MaterialTheme.colorScheme
    AppScaffold(state, dispatch) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { dispatch(Action.Navigate("create")) }) { Icon(Icons.Default.Add, "create", Modifier.size(30.dp)) }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("For you", style = MaterialTheme.typography.titleLarge) }
                    ActivityIcon(state, dispatch)
                }
                LazyRow(contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Column(Modifier.clickable { dispatch(Action.Navigate("create")) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            AvatarFromProfile(state.profile, Modifier.size(82.dp))
                            Text("Your story", fontSize = 12.sp)
                        }
                    }
                    itemsIndexed(creators, key = { _, p -> p.id }) { i, p ->
                        Column(Modifier.width(84.dp).clickable { story = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Avatar(p, Modifier.size(82.dp), true)
                            Text(p.username, maxLines = 1, fontSize = 12.sp)
                        }
                    }
                }
            }
            itemsIndexed(creators, key = { _, p -> p.id }) { i, p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p, Modifier.size(38.dp).clickable { story = i }, true)
                    Column(Modifier.weight(1f).clickable { person = p }.padding(horizontal = 10.dp)) {
                        Text(p.username, fontWeight = FontWeight.Bold)
                        Text(p.voice(), color = colors.onSurfaceVariant, fontSize = 12.sp)
                    }
                    val following = state.people.any { it.id == p.id && it.followed }
                    TextButton(onClick = { dispatch(Action.Follow(p.id)) }) { Text(if (following) "Following" else "Follow") }
                }
                MediaContent(Media(artwork = i), Modifier.fillMaxWidth().aspectRatio(.85f).clickable { story = i }, description = "Open story by " + p.username)
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val liked = p.id in state.community.likedCreators
                    IconButton(onClick = { dispatch(Action.LikeCreator(p.id)) }) {
                        if (liked) Icon(Icons.Default.Favorite, "Unlike photo", tint = HeartColor) else Icon(HeartOutline, "Like photo")
                    }
                    TextButton(onClick = { dispatch(Action.Accept(p)); dispatch(Action.Navigate("messages", p.id)) }) {
                        Icon(PlaneOutline, null); Text("  Message")
                    }
                }
            }
        }
    }
    person?.let { PersonSheet(state, it, dispatch) { person = null } }
    if (story in creators.indices) {
        BackHandler { story = -1 }
        val next = { story = if (story == creators.lastIndex) -1 else story + 1 }
        val progress = remember(story) { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(story) {
            val start = withFrameNanos { it }
            while (progress.value < 1f) {
                val elapsed = withFrameNanos { it } - start
                progress.snapTo((elapsed / 6_000_000_000f).coerceIn(0f, 1f))
            }
            story = -1
        }
        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().clickable { next() }) {
            MediaContent(Media(artwork = story), Modifier.fillMaxSize())
            Column(Modifier.background(Scrim).padding(10.dp)) {
                LinearProgressIndicator(progress = { progress.value }, modifier = Modifier.fillMaxWidth(), color = Color.White)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(creators[story].username, Modifier.weight(1f), color = Color.White)
                    IconButton(onClick = { story = -1 }) { Icon(Icons.Default.Close, "Close story", tint = Color.White) }
                }
            }
        }
    }
}

@Composable
internal fun Inbox(state: AppState, dispatch: (Action) -> Unit) {
    val data = state.community
    var peerId by rememberSaveable { mutableStateOf(if (state.session.screen == "messages") state.session.tab else "") }
    var requests by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val contacts = remember(data.mail, data.friends, state.people) {
        (data.mail.asReversed().map { it.peer } + data.friends + creators + state.people.takeLast(20)).distinctBy { it.id }
    }
    val peer = contacts.find { it.id == peerId }
    if (peer != null) {
        BackHandler { peerId = "" }
        val messages = data.mail.filter { it.peer.id == peerId }
        val accepted = data.friends.any { it.id == peerId }
        val last = messages.lastOrNull()
        LaunchedEffect(peerId, last) { if (accepted && last?.read == false) dispatch(Action.Accept(peer)) }
        var input by rememberSaveable(peerId) { mutableStateOf("") }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                ScreenHeader(peer.username, { peerId = "" }) { Avatar(peer, Modifier.size(36.dp)) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), reverseLayout = true, verticalArrangement = Arrangement.Top, contentPadding = PaddingValues(12.dp)) {
                    if (last?.own == true && !state.settings.paused && !state.settings.frozen) item { Text("Typing…", color = colors.onSurfaceVariant) }
                    items(messages.asReversed()) { letter ->
                        Box(Modifier.fillMaxWidth().padding(vertical = 3.dp), contentAlignment = if (letter.own) Alignment.CenterEnd else Alignment.CenterStart) {
                            Text(letter.text, Modifier.widthIn(max = 278.dp).background(if (letter.own) Color(0xff5851ee) else colors.surfaceVariant,
                                RoundedCornerShape(20.dp)).padding(14.dp, 10.dp), color = if (letter.own) Color.White else colors.onSurface)
                        }
                    }
                    item { Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(peer, Modifier.size(88.dp)); Text(peer.displayName, style = MaterialTheme.typography.titleLarge)
                        Text(peer.voice() + " · Simulated chat", color = colors.onSurfaceVariant)
                    } }
                }
                if (!accepted && messages.isNotEmpty()) TextButton(onClick = { dispatch(Action.Accept(peer)) }, modifier = Modifier.fillMaxWidth()) { Text("Accept request") }
                else Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(input, { input = it.take(1000) }, Modifier.weight(1f).testTag("dmText"), maxLines = 4,
                        placeholder = { Text("Message…") }, shape = RoundedCornerShape(28.dp))
                    IconButton(enabled = input.isNotBlank(), onClick = {
                        if (input.isNotBlank()) { dispatch(Action.Message(peer, input)); input = "" }
                    }) { Icon(PlaneOutline, "Send message") }
                }
            }
        }
        return
    }
    AppScaffold(state, dispatch) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(horizontal = 16.dp)) {
            item {
                ScreenHeader(state.profile.username, { dispatch(Action.Navigate()) })
                OutlinedTextField(query, { query = it.take(50) }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search") }, leadingIcon = { Icon(SearchOutline, null) }, shape = RoundedCornerShape(18.dp))
                LazyRow(contentPadding = PaddingValues(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(contacts.take(12), key = { it.id }) { p -> Column(Modifier.width(72.dp).clickable { peerId = p.id }) {
                        Avatar(p, Modifier.size(72.dp)); Text(p.username, maxLines = 1, fontSize = 12.sp)
                    } }
                }
                SectionTitle(if (requests) "Requests" else "Messages", if (requests) "Messages" else "Requests") { requests = !requests }
            }
            val shown = contacts.filter { p ->
                val pending = data.mail.any { it.peer.id == p.id } && data.friends.none { it.id == p.id }
                pending == requests && p.username.contains(query, true)
            }
            if (shown.isEmpty()) item { EmptyGrid(if (requests) "No requests" else "No matches") }
            items(shown, key = { it.id }) { p ->
                val latest = data.mail.lastOrNull { it.peer.id == p.id }
                Row(Modifier.fillMaxWidth().clickable { peerId = p.id }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p, Modifier.size(56.dp))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(p.username, fontWeight = FontWeight.SemiBold)
                        Text(latest?.text ?: "Start a chat", maxLines = 1, color = colors.onSurfaceVariant)
                    }
                    if (latest?.read == false) Box(Modifier.size(9.dp).background(colors.primary, CircleShape))
                }
            }
        }
    }
}
