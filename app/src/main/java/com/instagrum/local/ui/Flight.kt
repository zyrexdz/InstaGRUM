package com.instagrum.local.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.*
import com.instagrum.local.model.*
import kotlinx.coroutines.delay

internal fun LayoutCoordinates.frame() = Rect(positionInRoot(), size.toSize())
internal class Tile { var bounds: Rect? = null }

// Only composed tiles register. No layout reads or list searches during the flight.
class Flight {
    internal val tiles = mutableMapOf<String, Tile>()
    var editor: Rect? = null
    var pending: String? = null
    var detail: Rect? = null
    var active: Post? = null
    var pull by mutableFloatStateOf(0f)
}

@Composable
internal fun audienceMilestone(followers: Long, visible: Boolean): Long? {
    var high by rememberSaveable { mutableLongStateOf(followers) }
    var mark by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(followers) {
        if (followers > high) {
            val crossed = listOf(10L, 100L, 1000L, 10000L, 100000L, 1000000L, 10000000L)
                .lastOrNull { it > high && it <= followers }
            high = followers
            if (visible && crossed != null) mark = crossed
        }
    }
    LaunchedEffect(mark, visible) {
        if (visible && mark != null) delay(2600)
        mark = null
    }
    return mark
}

@Composable
internal fun PhotoOverlay(state: AppState, dispatch: (Action) -> Unit, flight: Flight) {
    val id = state.session.openPostId
    val first = state.posts.firstOrNull()
    val progress = remember { Animatable(1f) }
    var photo by remember { mutableStateOf<Media?>(null) }
    var from by remember { mutableStateOf(Rect.Zero) }
    var to by remember { mutableStateOf(Rect.Zero) }
    var opening by remember { mutableStateOf(false) }
    val home = state.session.screen == "main" && state.session.tab in listOf("home", "profile")
    val inGrid = home || state.session.tab == "search"
    LaunchedEffect(id, inGrid, first?.id) {
        val previous = flight.active
        val previousBounds = flight.detail?.translate(0f, flight.pull)
        flight.pull = 0f
        if (id == null) flight.active = null
        val interrupted = if (photo != null) lerp(from, to, progress.value) else null
        photo = null
        opening = false
        val publish = home && first != null && flight.pending != null && first.id != flight.pending
        if (home) flight.pending = null
        if (!inGrid) return@LaunchedEffect
        val post = when {
            id != null -> state.posts.find { it.id == id }
            publish -> first
            else -> previous
        } ?: return@LaunchedEffect
        val tile = flight.tiles[post.id]?.bounds
        if (id != null && tile == null) return@LaunchedEffect
        opening = id != null
        if (publish || opening) withFrameNanos { }
        val origin = when {
            publish -> flight.editor
            opening -> tile
            else -> previousBounds
        }
        val destination = if (opening) flight.detail else flight.tiles[post.id]?.bounds
        if (origin != null && destination != null && !origin.isEmpty && !destination.isEmpty) {
            from = interrupted ?: origin
            to = destination
            progress.snapTo(0f)
            photo = post.media
            progress.animateTo(1f, Motion.screen())
        }
        opening = false
        photo = null
    }
    if (id != null) key(id) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val latest by rememberUpdatedState(dispatch)
        val connection = remember(density) {
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                    if (flight.pull == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                    val dy = available.y.coerceAtLeast(-flight.pull)
                    flight.pull += dy
                    return Offset(0f, dy)
                }
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                    if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                    flight.pull += available.y
                    return Offset(0f, available.y)
                }
                override suspend fun onPreFling(available: Velocity): Velocity {
                    if (flight.pull <= 0f) return Velocity.Zero
                    if (flight.pull > with(density) { 96.dp.toPx() }) latest(Action.OpenPost(null))
                    else Animatable(flight.pull).animateTo(0f, Motion.settle()) { flight.pull = value }
                    return available
                }
            }
        }
        Box(Modifier.fillMaxSize().nestedScroll(connection).graphicsLayer {
            translationY = flight.pull
            alpha = if (opening) progress.value else (1f - flight.pull / size.height).coerceAtLeast(.35f)
        }) { PostDetail(state, id, dispatch, flight) }
    }
    photo?.let { media ->
        // Fixed decode size. All per-frame work is a layer transform, not a new Coil request.
        MediaContent(media, Modifier.fillMaxSize().graphicsLayer {
            val frame = lerp(from, to, progress.value)
            translationX = frame.center.x - size.width / 2
            translationY = frame.center.y - size.height / 2
            scaleX = frame.width / size.width
            scaleY = frame.height / size.height
        })
    }
}
