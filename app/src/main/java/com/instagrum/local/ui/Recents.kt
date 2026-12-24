package com.instagrum.local.ui

import androidx.compose.foundation.lazy.grid.*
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

@Composable
internal fun Recents(state: AppState, close: () -> Unit, select: (Media) -> Unit, camera: () -> Unit, mode: (Int) -> Unit) {
    val media = remember(state.posts, state.stories) {
        (state.posts.map { it.media } + state.stories.map { it.media }).distinct().take(120)
    }
    var current by remember { mutableStateOf(media.firstOrNull()) }
    var fit by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = close) { Icon(Icons.Default.Close, "Close creation") }
            Text("New post", Modifier.weight(1f).padding(start = 20.dp), style = MaterialTheme.typography.titleLarge)
            TextButton(enabled = current != null, onClick = { current?.let(select) }) { Text("Next", fontSize = 16.sp) }
        }
        Box(Modifier.fillMaxWidth().weight(1.2f).background(Color.Black), contentAlignment = Alignment.Center) {
            val preview = current
            if (preview == null) PrivateMediaPicker(MediaKind.IMAGE, select, "Choose from device", mixed = true)
            else {
                MediaContent(preview, Modifier.fillMaxSize(), fit = fit)
                IconButton(onClick = { fit = !fit }, Modifier.align(Alignment.BottomStart).padding(10.dp).background(Scrim, CircleShape)) {
                    Icon(Icons.Default.CropFree, "Fit preview", tint = Color.White)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Recents", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            PrivateMediaPicker(MediaKind.IMAGE, select, "Select", mixed = true)
        }
        LazyVerticalGrid(GridCells.Fixed(4), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)) {
            item { Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = camera),
                contentAlignment = Alignment.Center) { Icon(Icons.Default.PhotoCamera, "Camera", Modifier.size(30.dp)) } }
            items(media.size) { index ->
                val item = media[index]
                Box(Modifier.aspectRatio(1f).clickable { current = item }) {
                    MediaContent(item, Modifier.fillMaxSize(), description = "Recent media " + (index + 1))
                    if (current == item) Box(Modifier.fillMaxSize().background(Color.White.copy(.35f)))
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), horizontalArrangement = Arrangement.Center) {
            listOf(0 to "POST", 1 to "STORY", 3 to "REEL", 2 to "LIVE").forEach { (id, title) ->
                TextButton(onClick = { mode(id) }) { Text(title, letterSpacing = 1.sp,
                    color = if (id == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
