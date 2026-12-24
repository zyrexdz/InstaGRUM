package com.instagrum.local.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import com.instagrum.local.notifications.GrowthMode
import com.instagrum.local.notifications.GrowthPower
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.instagrum.local.model.*
import com.instagrum.local.notifications.LocalNotifications
import com.instagrum.local.simulation.GrowthPresets

@Composable
fun SettingsScreen(state: AppState, onAction: (Action) -> Unit, backup: BackupActions? = null) {
    val context = LocalContext.current
    Scaffold(topBar = { ScreenHeader("Settings and activity", { onAction(Action.Navigate()) }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).testTag("settingsList"),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            item {
                Text(
                    "Growth pace",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "Choose how quickly your simulated audience responds to posts, stories and live video.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(GrowthPresets.choices, key = { it.name }) { preset ->
                val selected = state.settings.preset == preset
                val color by animateColorAsState(
                    if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                    label = "growth-choice"
                )
                Surface(
                    onClick = { onAction(Action.ChooseGrowth(preset)) },
                    color = color,

                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("pace-${preset.name}")
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(GrowthPresets.label(preset), fontWeight = FontWeight.SemiBold)
                            Text(
                                GrowthPresets.description(preset),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        if (selected) Icon(
                            Icons.Default.CheckCircle,
                            "Selected",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 10.dp)
                        )
                    }
                }
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                ToggleSetting(
                    "Pause activity",
                    state.settings.paused
                ) { onAction(Action.SaveSettings(state.settings.copy(paused = it))) }
                ToggleSetting(
                    "Dark appearance",
                    state.settings.darkMode
                ) { onAction(Action.SaveSettings(state.settings.copy(darkMode = it))) }
                ToggleSetting(
                    "Occasional surprises",
                    state.settings.randomEvents
                ) { onAction(Action.SaveSettings(state.settings.copy(randomEvents = it))) }
                NotificationControls(state, onAction)
                ToggleSetting(
                    "Activity while I'm away",
                    state.settings.backgroundActivity
                ) { onAction(Action.SaveSettings(state.settings.copy(backgroundActivity = it))) }
                GrowthControls(state)
                TextButton(onClick = { onAction(Action.Navigate("history")) }) { Text("Past livestreams") }
                if (backup != null) BackupControls(state, backup)
                Text(
                    "This is a private simulation, not Instagram. Growth is research-informed but cannot predict a real account.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp)
                )
                Spacer(Modifier.height(20.dp))
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "InstaGRUM",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Built by zyrexdz",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/zyrexdz"))
                            )
                        }
                    }) { Text("github.com/zyrexdz") }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun GrowthControls(state: AppState) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(GrowthPower.PREFS, android.content.Context.MODE_PRIVATE) }
    var selected by remember { mutableStateOf(GrowthPower.mode(context)) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(prefs) {
        val observer = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            selected = GrowthPower.mode(context)
        }
        prefs.registerOnSharedPreferenceChangeListener(observer)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
    }
    HorizontalDivider(Modifier.padding(vertical = 12.dp))
    Text("Battery and background activity", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Text("Applies to all profiles. Each profile can turn off activity while away.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Column(Modifier.selectableGroup().padding(vertical = 8.dp)) {
        GrowthMode.entries.forEach { mode ->
            val (title, detail) = when (mode) {
                GrowthMode.SAVER -> "Battery saver" to "Catch up when you reopen a profile. No background jobs."
                GrowthMode.BALANCED -> "Balanced" to "Android checks periodically when battery and storage allow."
                GrowthMode.REALTIME -> "Real-time" to "More frequent checks with a persistent notification. Uses more battery."
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected == mode, role = Role.RadioButton) {
                failed = !GrowthPower.select(context, mode, state.settings.backgroundActivity || state.accounts.size > 1)
                selected = GrowthPower.mode(context)
            }.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RadioButton(selected == mode, onClick = null, modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
    }
    if (failed) Text("Android restricted background activity. Check your selection and try again.", color = MaterialTheme.colorScheme.error)
    if (!state.settings.backgroundActivity) Text("Away activity is off for this profile.", style = MaterialTheme.typography.bodySmall)
}

class BackupActions(
    val export: (android.net.Uri) -> Unit,
    val import: (android.net.Uri) -> Unit,
    val deleteAccount: () -> Unit,
    val archive: (android.net.Uri, Boolean) -> Unit,
)

@Composable
private fun BackupControls(state: AppState, backup: BackupActions) {
    var restore by remember { mutableStateOf<android.net.Uri?>(null) }
    var zipRestore by remember { mutableStateOf<android.net.Uri?>(null) }
    val archive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { backup.archive(it, false) }
    }
    val chooseArchive = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { zipRestore = it }
    zipRestore?.let { uri ->
        ConfirmAction("Restore accounts and private media?", "This replaces account data from the selected archive. Only restore a backup you trust.",
            { backup.archive(uri, true) }, { zipRestore = null })
    }
    var confirmDelete by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(backup.export)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        restore = uri
    }
    restore?.let { uri ->
        ConfirmAction("Restore account data?", "This replaces current account data with the selected JSON backup. Photos and videos are not included.",
            { backup.import(uri) }, { restore = null })
    }
    HorizontalDivider(Modifier.padding(vertical = 10.dp))
    Text("Backup and recovery", fontWeight = FontWeight.SemiBold)
    Text(
        "JSON backups include account data, not photos or videos. Keep your original media separately.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = { save.launch("instagrum-backup.json") },
            modifier = Modifier.weight(1f)
        ) { Text("Save backup") }
        FilledTonalButton(
            onClick = { open.launch(arrayOf("application/json", "text/plain", "*/*")) },
            modifier = Modifier.weight(1f)
        ) { Text("Restore") }
    }
    Text("ZIP includes private photos, videos and messages across all accounts. Unencrypted · maximum 1 GB.",
        style = MaterialTheme.typography.bodySmall)
    Row {
        TextButton(onClick = { archive.launch("instagrum-private.zip") }) { Text("Save with media") }
        TextButton(onClick = { chooseArchive.launch(arrayOf("application/zip", "application/x-zip-compressed")) }) { Text("Restore ZIP") }
    }
    if (state.accounts.size > 1) TextButton(onClick = { confirmDelete = true }) {
        Text("Delete this account", color = MaterialTheme.colorScheme.error)
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this account?") },
        text = { Text("${state.profile.username} and its posts, stories and followers are removed from this device. Your other accounts are untouched. This cannot be undone.") },
        confirmButton = {
            TextButton(onClick = { backup.deleteAccount(); confirmDelete = false }) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } }
    )
}

@Composable
fun NotificationControls(state: AppState, onAction: (Action) -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(LocalNotifications(context).allowed()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        onAction(Action.SaveSettings(state.settings.copy(notificationsEnabled = granted)))
    }
    ToggleSetting("Likes & follower notifications", state.settings.notificationsEnabled) { enabled ->
        if (enabled && Build.VERSION.SDK_INT >= 33 && !LocalNotifications(context).allowed()) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else onAction(Action.SaveSettings(state.settings.copy(notificationsEnabled = enabled)))
    }
    if (!allowed) TextButton(onClick = {
        if (Build.VERSION.SDK_INT >= 33 && !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(
                context as android.app.Activity,
                Manifest.permission.POST_NOTIFICATIONS
            )
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(
                Settings.EXTRA_APP_PACKAGE,
                context.packageName
            )
        )
    }) { Text("Allow notifications in Android") }
}

@Composable
fun ToggleSetting(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).toggleable(value, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, onCheckedChange = null, colors = SwitchDefaults.colors(
            checkedTrackColor = MaterialTheme.colorScheme.onSurface,
            checkedThumbColor = MaterialTheme.colorScheme.surface))
    }
}
