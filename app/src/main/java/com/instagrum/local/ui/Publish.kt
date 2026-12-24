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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.vector.ImageVector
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

internal val tracks = listOf("None", "After hours · Drift", "Morning · Glass coast")

@Composable
private fun SettingLine(icon: ImageVector, title: String, note: String = "", click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = click).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(title, fontSize = 16.sp)
            if (note.isNotBlank()) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Suggestion(label: String, round: Boolean = false, click: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clickable(onClick = click), contentAlignment = Alignment.Center) {
        Text(label, Modifier.background(MaterialTheme.colorScheme.surfaceVariant,
            if (round) CircleShape else RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 13.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Publish(state: AppState, draft: CreationDraft, flight: Flight, busy: Boolean,
                     update: (CreationDraft) -> Unit, close: () -> Unit, publish: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val opt = draft.publishing
    val video = draft.media.kind != MediaKind.IMAGE
    var sheet by rememberSaveable { mutableStateOf("") }
    val locations = remember(state.posts) { (state.posts.map { it.location }.filter { it.isNotBlank() } +
        listOf("Downtown", "City Park", "Waterfront", "Old Town", "Central Station")).distinct().take(10) }
    fun edit(next: Publishing) = update(draft.copy(publishing = next))
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Default.ArrowBack, "Close creation") }
            Text(if (draft.mode == 3) "New reel" else "New post", Modifier.padding(start = 18.dp), style = MaterialTheme.typography.titleLarge)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("publishOptions")) {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                MediaContent(draft.media, Modifier.fillMaxWidth(if (video) .43f else .605f)
                    .aspectRatio(if (video) .8f else 1.63f).onGloballyPositioned { flight.editor = it.frame() },
                    playVideo = video, paused = busy || sheet.isNotEmpty(), controls = false, edits = opt,
                    fit = true)
            }
            BasicTextField(draft.caption, { update(draft.copy(caption = it.take(2200))) },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("captionInput"),
                cursorBrush = SolidColor(colors.primary), textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                decorationBox = { field ->
                    Box(Modifier.heightIn(min = 72.dp).padding(vertical = 14.dp)) {
                        if (draft.caption.isEmpty()) Text("Add a caption…", color = colors.onSurfaceVariant)
                        field()
                    }
                })
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Suggestion(if (opt.poll.isBlank()) "☰  Poll" else "Edit poll") { sheet = "Poll" }
                Suggestion(if (opt.prompt.isBlank()) "◯  Prompt" else "Edit prompt") { sheet = "Prompt" }
            }
            Soundtrack(opt.soundtrack)
            if (video) SettingLine(Icons.Outlined.Movie, "Edit video", opt.title) { sheet = "Edit video" }
            SettingLine(Icons.Outlined.MusicNote, "Add audio", tracks.getOrNull(opt.soundtrack)?.takeIf { opt.soundtrack > 0 }.orEmpty()) { sheet = "Audio" }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(2) { i -> Row(Modifier.height(48.dp).clickable { edit(opt.copy(soundtrack = i + 1)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    MediaContent(Media(artwork = 5 + i), Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)))
                    Text("  " + tracks[i + 1], Modifier.background(colors.surfaceVariant, RoundedCornerShape(6.dp))
                        .padding(7.dp), fontSize = 13.sp)
                } }
            }
            SettingLine(Icons.Outlined.PersonPin, "Tag people", opt.tag) { sheet = "Tag people" }
            SettingLine(Icons.Outlined.LocationOn, "Add location", draft.location) { sheet = "Add location" }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(locations) { place -> Suggestion(place, true) { update(draft.copy(location = place)) } }
            }
            Text("People you share this content with can see the location you tag. Locations stay in this offline simulation.",
                Modifier.padding(16.dp, 6.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            SettingLine(Icons.Outlined.Link, "Add link", opt.link.ifBlank { "Text only" }) { sheet = "Add link" }
            Row(Modifier.padding(16.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text("Add AI label", fontSize = 16.sp)
                    Text("Label realistic photos and videos made with AI. People will see it on your content.", color = colors.onSurfaceVariant)
                }
                Switch(opt.ai, { edit(opt.copy(ai = it)) })
            }
            HorizontalDivider(thickness = 6.dp)
            SettingLine(Icons.Outlined.GridOn, "Post only to profile", if (opt.profileOnly) "On" else "Off") { edit(opt.copy(profileOnly = !opt.profileOnly)) }
            SettingLine(Icons.Outlined.Visibility, "Audience", if (opt.profileOnly) "Profile only" else "Everyone") { sheet = "Audience" }
            SettingLine(Icons.Outlined.Group, "Collaborator", opt.collaborator?.username.orEmpty()) { sheet = "Collaborator" }
            HorizontalDivider(thickness = 6.dp)
            SettingLine(Icons.Default.MoreHoriz, "More options") { sheet = "More options" }
        }
        HorizontalDivider(thickness = .5.dp)
        Button(onClick = publish, enabled = !busy && (draft.mode != 3 || video), colors = actionColors(),
            shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp)
                .heightIn(min = 48.dp).testTag("publishButton")) { Text("Share", fontWeight = FontWeight.Bold) }
    }
    if (sheet.isNotEmpty()) ModalBottomSheet(onDismissRequest = { sheet = "" }) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
            Text(sheet, style = MaterialTheme.typography.titleLarge)
            when (sheet) {
                "Audio" -> tracks.forEachIndexed { i, track -> TextButton(onClick = { edit(opt.copy(soundtrack = i)); sheet = "" }) { Text(track) } }
                "Audience" -> listOf("Everyone", "Profile only").forEachIndexed { i, label -> TextButton(onClick = {
                    edit(opt.copy(profileOnly = i == 1)); sheet = ""
                }) { Text(label) } }
                "More options" -> ToggleSetting("Hide like count", opt.hideLikes) { edit(opt.copy(hideLikes = it)) }
                "Collaborator" -> {
                    val invites = state.community.mail.filter { it.invitation }.distinctBy { it.peer.id }
                    if (invites.isEmpty()) Text("Collaboration requests will appear here.")
                    invites.forEach { invite -> TextButton(onClick = { edit(opt.copy(collaborator = invite.peer)); sheet = "" }) { Text(invite.peer.username) } }
                    TextButton(onClick = { edit(opt.copy(collaborator = null)); sheet = "" }) { Text("None") }
                }
                "Edit video" -> {
                    ToggleSetting("Black and white", opt.mono) { edit(opt.copy(mono = it)) }
                    OutlinedTextField(opt.title, { edit(opt.copy(title = it.take(70))) }, label = { Text("Overlay text") })
                    fun seconds(value: Long) = (value / 1000).toString() + "s"
                    Text("Start · " + seconds(opt.startMs))
                    Slider(opt.startMs.toFloat(), { edit(opt.copy(startMs = it.toLong())) }, valueRange = 0f..60000f)
                    Text("Length · " + if (opt.lengthMs == 0L) "to end" else seconds(opt.lengthMs))
                    Slider(opt.lengthMs.toFloat(), { edit(opt.copy(lengthMs = it.toLong())) }, valueRange = 0f..60000f, steps = 59)
                    Text("Cover · " + seconds(opt.coverMs))
                    Slider(opt.coverMs.toFloat(), { edit(opt.copy(coverMs = it.toLong())) }, valueRange = 0f..60000f)
                    Text("Text appears at · " + seconds(opt.titleMs))
                    Slider(opt.titleMs.toFloat(), { edit(opt.copy(titleMs = it.toLong())) }, valueRange = 0f..60000f)
                    TextButton(onClick = { sheet = "" }) { Text("Done") }
                }
                else -> {
                    var value by rememberSaveable(sheet) { mutableStateOf(when (sheet) {
                        "Poll" -> opt.poll
                        "Prompt" -> opt.prompt
                        "Add location" -> draft.location
                        "Add link" -> opt.link
                        else -> opt.tag
                    }) }
                    OutlinedTextField(value, { value = it.take(100) }, Modifier.fillMaxWidth(),
                        label = { Text(if (sheet == "Poll") "Yes or no question" else sheet) })
                    if (sheet == "Tag people") state.people.filter { it.username.contains(value, true) }.take(5).forEach { person ->
                        TextButton(onClick = { value = person.username }) { Text(person.username) }
                    }
                    TextButton(onClick = {
                        when (sheet) {
                            "Poll" -> edit(opt.copy(poll = value))
                            "Prompt" -> edit(opt.copy(prompt = value))
                            "Add location" -> update(draft.copy(location = value))
                            "Add link" -> edit(opt.copy(link = value))
                            else -> edit(opt.copy(tag = value))
                        }
                        sheet = ""
                    }) { Text("Done") }
                }
            }
        }
    }
}
