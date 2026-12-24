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

@Composable
internal fun LiveRecap(state: AppState, dispatch: (Action) -> Unit) {
    val live = state.liveHistory.firstOrNull() ?: return LiveHistory(state, dispatch)
    var share by remember { mutableStateOf(false) }
    val summary = live.config.title + " · " + formatDuration(live.elapsedSeconds) + " · " + live.peakViewers + " peak viewers · " + live.likes + " likes"
    val reveal = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, Motion.screen()) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).padding(vertical = 12.dp).aspectRatio(.56f).clip(RoundedCornerShape(10.dp)).background(Color(0xff080808))) {
            if (live.config.thumbnail.path.isNotBlank()) MediaContent(live.config.thumbnail, Modifier.fillMaxSize())
        }
        Surface(Modifier.fillMaxWidth().offset { IntOffset(0, ((1f - reveal.value) * 160.dp.toPx()).toInt()) },
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp), color = colors.surfaceContainer) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.padding(vertical = 12.dp).size(32.dp, 3.dp).background(colors.onSurfaceVariant, CircleShape))
                Text("Live video ended", Modifier.padding(vertical = 10.dp), style = MaterialTheme.typography.titleLarge)
                HorizontalDivider()
                Row(Modifier.padding(vertical = 14.dp).background(colors.surface, RoundedCornerShape(14.dp)).fillMaxWidth().padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("Peak", live.peakViewers.toLong()); Stat("Likes", live.likes); Stat("Comments", live.totalComments)
                }
                Row(Modifier.fillMaxWidth().clickable { share = true }.padding(vertical = 12.dp)) {
                    Icon(PlaneOutline, null); Text("   Share summary", fontSize = 17.sp)
                }
                Spacer(Modifier.height(54.dp))
                Button(onClick = { dispatch(Action.Navigate("history")) }, colors = actionColors(), shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("View live history") }
                TextButton(onClick = { dispatch(Action.Navigate()) }) { Text("Done") }
                Text("Your session stats are saved in Live history. No camera footage was recorded.", Modifier.padding(10.dp),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
    if (share) ShareText("Share live summary", summary) { share = false }
}
