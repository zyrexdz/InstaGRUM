package com.instagrum.local.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.instagrum.local.live.*
import com.instagrum.local.model.*
import kotlinx.coroutines.CancellationException

internal class AiControls(private val store: AiSettingsStore?) {
    constructor(context: Context) : this(AiSettingsStore(context.noBackupFilesDir))
    private val saved = store?.load()
    var provider by mutableStateOf(saved?.provider ?: Provider.Claude)
    var model by mutableStateOf(saved?.model ?: provider.model)
    var endpoint by mutableStateOf(saved?.endpoint.orEmpty())
    var secret by mutableStateOf(saved?.key.orEmpty())
    var economy by mutableStateOf(saved?.economy ?: true)
    var hasSaved by mutableStateOf(saved != null)
    var active by mutableStateOf<LiveAi?>(null)
    var error by mutableStateOf("")
    var listening by mutableStateOf(false)

    fun persist() {
        store?.save(SavedAiSettings(provider, model, endpoint, secret, economy))
        hasSaved = store != null
    }

    fun chooseProvider(option: Provider) {
        if (option == provider) return
        provider = option
        model = option.model
        secret = ""
        error = ""
        persist()
    }

    fun updateEndpoint(value: String) {
        val trimmed = value.trim()
        if (trimmed != endpoint) {
            endpoint = trimmed
            secret = ""
            error = ""
            persist()
        }
    }

    fun updateModel(value: String) {
        model = value.trim()
        persist()
    }

    fun updateSecret(value: String) {
        secret = value.trim()
        persist()
    }

    fun updateEconomy(value: Boolean) {
        economy = value
        persist()
    }

    fun clearSaved() {
        store?.clear()
        provider = Provider.Claude
        model = Provider.Claude.model
        endpoint = ""
        secret = ""
        economy = true
        error = ""
        active = null
        hasSaved = false
    }
}

@Composable
internal fun Listen(ai: AiControls, live: LiveSession, silenced: Set<String>, dispatch: (Action) -> Unit) {
    val config = ai.active ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current.applicationContext
    val room by rememberUpdatedState(live)
    val muted by rememberUpdatedState(silenced)
    val send by rememberUpdatedState(dispatch)
    LaunchedEffect(config, lifecycle) {
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                ai.listening = true
                try {
                    audienceLoop(englishSpeech(context), { room }, { muted }, SystemClock::elapsedRealtime,
                        config.interval, config::react) { if (ai.active === config) send(it) }
                } finally { ai.listening = false }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ai.active = null
            ai.error = e.userMessage(config.host)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveAiPanel(ai: AiControls, dismiss: () -> Unit) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<LiveAi?>(null) }
    fun enable(config: LiveAi) {
        ai.persist()
        ai.active = config
        ai.error = ""
        dismiss()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pending?.let(::enable) else ai.error = "Allow microphone access in Android settings to listen."
        pending = null
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("AI audience", style = MaterialTheme.typography.titleLarge)
            if (ai.active != null) {
                Text(ai.provider.label + " · English (US) · " + if (ai.listening) "Listening" else "Paused")
                Button(onClick = { ai.active = null; ai.error = ""; dismiss() }, Modifier.fillMaxWidth()) { Text("Turn off AI") }
                return@Column
            }
            Text("Simulated viewers react to your voice. Android recognizes English (US) on device when available, otherwise its speech service may send audio online.", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Provider.entries.forEach { option ->
                    FilterChip(ai.provider == option, onClick = { ai.chooseProvider(option) },
                        label = { Text(option.label) })
                }
            }
            val custom = ai.provider == Provider.Custom
            if (custom) OutlinedTextField(ai.endpoint, ai::updateEndpoint,
                Modifier.fillMaxWidth(), singleLine = true, label = { Text("OpenAI-compatible HTTPS URL") },
                placeholder = { Text("https://…/v1/chat/completions") })
            OutlinedTextField(ai.model, ai::updateModel, Modifier.fillMaxWidth(),
                label = { Text("Model") }, singleLine = true)
            OutlinedTextField(ai.secret, ai::updateSecret, Modifier.fillMaxWidth(), singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                label = { Text(if (custom) "API key (optional)" else "API key") })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Save tokens", style = MaterialTheme.typography.titleMedium)
                    Text(if (ai.economy) "Up to 4 requests per minute" else "Faster · up to 10 requests per minute",
                        style = MaterialTheme.typography.bodyMedium)
                }
                Switch(ai.economy, ai::updateEconomy)
            }
            Text("Short transcripts go to the selected provider, which may charge you. Settings and API key are saved encrypted on this device, excluded from backups. Replies are saved with chat.", style = MaterialTheme.typography.bodyMedium)
            if (ai.error.isNotEmpty()) Text(ai.error, color = MaterialTheme.colorScheme.error)
            val config = LiveAi(ai.provider, ai.secret, ai.model, ai.endpoint, ai.economy)
            Button(onClick = {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) enable(config)
                else { pending = config; permission.launch(Manifest.permission.RECORD_AUDIO) }
            }, modifier = Modifier.fillMaxWidth(), enabled = config.valid && pending == null, colors = actionColors()) {
                Text("Turn on AI")
            }
            if (ai.hasSaved) TextButton(onClick = { ai.clearSaved() }, modifier = Modifier.fillMaxWidth()) {
                Text("Forget saved settings")
            }
        }
    }
}
