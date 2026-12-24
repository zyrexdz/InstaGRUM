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

private val Pink = Color(0xFFE653CA)

@Composable
internal fun Trend(values: List<Long>, label: String) {
    if (values.size < 2) {
        Text("Not enough samples yet", Modifier.padding(vertical = 16.dp))
        return
    }
    val line = remember(values) {
        val low = values.min()
        val span = (values.max() - low).coerceAtLeast(1)
        values.map { (it - low).toFloat() / span }
    }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Canvas(Modifier.fillMaxWidth().height(132.dp).padding(vertical = 10.dp)) {
            repeat(4) { i ->
                val y = size.height * i / 3
                drawLine(Color.Gray.copy(.24f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y))
            }
            fun point(i: Int) = androidx.compose.ui.geometry.Offset(size.width * i / line.lastIndex, size.height * (1 - line[i]))
            for (i in 1..line.lastIndex) drawLine(Pink, point(i - 1), point(i), 2.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatCount(values.first())); Text(formatCount(values.last()))
        }
    }
}

@Composable
internal fun Dashboard(state: AppState, dispatch: (Action) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var metric by rememberSaveable { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val history = state.community.history
    val posts = remember(state.posts) { state.posts.sortedByDescending { it.views } }
    val values = listOf(posts.sumOf { it.views }, posts.sumOf { it.likes + it.commentCount }, state.profile.followers)
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            ScreenHeader("Your dashboard", { dispatch(Action.Navigate()) }) {
                IconButton(onClick = { dispatch(Action.Navigate("settings")) }) { Icon(Icons.Outlined.Settings, "Growth settings") }
            }
            LazyRow {
                itemsIndexed(listOf("Home", "Performance", "Content", "Audience")) { i, title ->
                    Column(Modifier.clickable { tab = i; metric = if (i == 3) 2 else 0 }) {
                        Text(title, Modifier.padding(14.dp), color = if (tab == i) colors.onSurface else colors.onSurfaceVariant,
                            fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (tab == i) HorizontalDivider(thickness = 2.dp, color = colors.onSurface)
                    }
                }
            }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (tab != 2) item {
                    SectionTitle(if (tab == 3) "Audience" else "Summary")
                    LazyRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(listOf("Post views", "Interactions", "Followers")) { i, name ->
                            val shape = RoundedCornerShape(12.dp)
                            Column(Modifier.width(142.dp).background(colors.surfaceVariant, shape)
                                .then(if (metric == i) Modifier.border(1.dp, colors.onSurface, shape) else Modifier)
                                .clickable { metric = i }.padding(14.dp)) {
                                Text(name, fontSize = 13.sp); AnimatedNumber(values[i], size = 20.sp)
                            }
                        }
                    }
                    Trend(history.map { when (metric) { 0 -> it.views; 1 -> it.interactions; else -> it.followers } }, "Recorded totals · hourly samples")
                }
                if (tab == 3) {
                    item { SectionTitle("Interests · recent accounts") }
                    val interests = state.people.groupingBy { it.voice() }.eachCount()
                    items(interests.toList()) { (name, count) ->
                        Text("$name · $count")
                        LinearProgressIndicator(progress = { count.toFloat() / state.people.size.coerceAtLeast(1) }, color = Pink, modifier = Modifier.fillMaxWidth())
                    }
                    if (interests.isEmpty()) item { EmptyGrid("No audience details yet") }
                } else {
                    item { SectionTitle("Top content") }
                    if (posts.isEmpty()) item { EmptyGrid("No content available") }
                    items(if (tab == 2) posts else posts.take(6), key = { it.id }) { post ->
                        Row(Modifier.fillMaxWidth().clickable { dispatch(Action.OpenPost(post.id)) }, verticalAlignment = Alignment.CenterVertically) {
                            MediaContent(post.media, Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(post.caption.ifBlank { formatDate(post.createdAt) }, maxLines = 1)
                                Text(formatCount(post.views) + " views · " + formatCount(post.likes) + " likes", color = colors.onSurfaceVariant)
                            }
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        }
    }
}
