package com.instagrum.local.ui

import android.Manifest.permission.*
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.instagrum.local.model.Media
import com.instagrum.local.model.MediaKind
import kotlinx.coroutines.*

internal fun galleryPermissions(api: Int): Array<String> = when {
    api >= 34 -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_MEDIA_VISUAL_USER_SELECTED)
    api >= 33 -> arrayOf(READ_MEDIA_IMAGES, READ_MEDIA_VIDEO)
    else -> arrayOf(READ_EXTERNAL_STORAGE)
}

private fun Context.grantedMedia() = galleryPermissions(Build.VERSION.SDK_INT).filter { checkSelfPermission(it) == PERMISSION_GRANTED }

private suspend fun Context.recentMedia(grants: List<String>): List<Media> = withContext(Dispatchers.IO) {
    val partial = Build.VERSION.SDK_INT >= 34 && READ_MEDIA_VISUAL_USER_SELECTED in grants
    val recent = mutableListOf<Pair<Long, Media>>()
    for (kind in listOf(MediaKind.IMAGE, MediaKind.VIDEO)) {
        val photo = kind == MediaKind.IMAGE
        if (Build.VERSION.SDK_INT >= 33 && !partial && (if (photo) READ_MEDIA_IMAGES else READ_MEDIA_VIDEO) !in grants) continue
        val collection = if (photo) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED)
        contentResolver.query(collection, columns, null, null, "date_added DESC, _id DESC")?.use { cursor ->
            var remaining = 120
            while (remaining-- > 0 && cursor.moveToNext()) {
                ensureActive()
                val uri = ContentUris.withAppendedId(collection, cursor.getLong(0))
                recent += cursor.getLong(1) to Media(uri.toString(), kind)
            }
        }
    }
    recent.sortedByDescending { it.first }.take(120).map { it.second }
}

internal data class Gallery(val items: List<Media>, val prompt: String?, val message: String?, val request: () -> Unit)

@Composable
internal fun rememberGallery(): Gallery {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var refresh by remember { mutableIntStateOf(0) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var grants by remember { mutableStateOf(context.grantedMedia()) }
    var items by remember { mutableStateOf(emptyList<Media>()) }
    var error by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        requested = true
        refresh++
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh) {
        grants = context.grantedMedia()
        items = emptyList()
        error = null
        if (grants.isNotEmpty()) {
            try {
                items = context.recentMedia(grants)
                if (items.isEmpty()) error = "No accessible photos or videos. Tap Select to choose a file."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "Gallery unavailable. Tap Select to choose a file."
            }
        }
    }
    val prompt = when {
        grants.isEmpty() -> "Allow gallery access"
        Build.VERSION.SDK_INT >= 33 && (READ_MEDIA_IMAGES !in grants || READ_MEDIA_VIDEO !in grants) -> "Manage access"
        else -> null
    }
    val message = if (requested && grants.isEmpty()) "Access off. Use Select or change Photos and videos in Android settings." else error
    return Gallery(items, prompt, message) { launcher.launch(galleryPermissions(Build.VERSION.SDK_INT)) }
}
