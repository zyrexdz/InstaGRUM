package com.instagrum.local.ui

import androidx.compose.foundation.lazy.grid.*
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import com.instagrum.local.data.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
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

@Composable
internal fun Recents(state: AppState, close: () -> Unit, select: (Media) -> Unit, camera: () -> Unit, mode: (Int) -> Unit) {
    val gallery = rememberGallery()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copying by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val media = remember(gallery.items, state.posts, state.stories) {
        (gallery.items + state.posts.take(120).map { it.media } + state.stories.takeLast(120).map { it.media }).distinct().take(240)
    }
    var chosen by remember { mutableStateOf<Media?>(null) }
    val current = chosen?.takeIf { it in media } ?: media.firstOrNull()
    fun confirm(item: Media) {
        if (copying) return
        if (item !in gallery.items) return select(item)
        copying = true
        scope.launch {
            try {
                select(MediaStore.import(context, Uri.parse(item.path), item.kind))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                problem = failure.message ?: "Unable to copy media. Please choose another file."
            } finally {
                copying = false
            }
        }
    }
    var fit by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Default.Close, "Close creation") }
            Text("New post", Modifier.weight(1f).padding(start = 20.dp), style = MaterialTheme.typography.titleLarge)
            TextButton(enabled = current != null && !copying, onClick = { current?.let(::confirm) }) {
                Text(if (copying) "Copying…" else "Next", fontSize = 16.sp)
            }
        }
        Box(Modifier.fillMaxWidth().weight(1.2f).background(Color.Black), contentAlignment = Alignment.Center) {
            val preview = current
            if (preview == null) Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(42.dp), tint = Color.White)
                Text("Choose a photo or video", Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.Bold, color = Color.White)
                Text("Tap Select for one item, or allow access to browse here. Only the media you choose is copied to the app.",
                    color = Color.LightGray, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            else {
                MediaContent(preview, Modifier.fillMaxSize(), fit = fit)
                IconButton(onClick = { fit = !fit }, Modifier.align(Alignment.BottomStart).padding(10.dp).background(Scrim, CircleShape)) {
                    Icon(Icons.Default.CropFree, "Fit preview", tint = Color.White)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Recents", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (!copying) PrivateMediaPicker(MediaKind.IMAGE, select, "Select", mixed = true)
        }
        gallery.prompt?.let { label ->
            TextButton(enabled = !copying, onClick = gallery.request, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(label)
            }
        }
        gallery.message?.let { Text(it, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall) }
        problem?.let { message -> AlertDialog(onDismissRequest = { problem = null }, title = { Text("Couldn't import media") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { problem = null }) { Text("OK") } }) }
        LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)) {
            item { Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant).clickable(enabled = !copying, onClick = camera),
                contentAlignment = Alignment.Center) { Icon(Icons.Default.PhotoCamera, "Camera", Modifier.size(30.dp)) } }
            items(media.size) { index ->
                val item = media[index]
                Box(Modifier.aspectRatio(1f).clickable(enabled = !copying) { chosen = item }) {
                    MediaContent(item, Modifier.fillMaxSize(), description = "Recent media " + (index + 1))
                    if (current == item) Box(Modifier.fillMaxSize().background(Color.White.copy(.35f)))
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), horizontalArrangement = Arrangement.Center) {
            listOf(0 to "POST", 1 to "STORY", 3 to "REEL", 2 to "LIVE").forEach { (id, title) ->
                TextButton(enabled = !copying, onClick = { mode(id) }) { Text(title, letterSpacing = 1.sp,
                    color = if (id == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
