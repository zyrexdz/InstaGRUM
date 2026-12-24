package com.instagrum.local

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.instagrum.local.data.SimulatorRuntime
import com.instagrum.local.data.PortableBackup
import com.instagrum.local.model.Action
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val MAX_BACKUP_BYTES = 32L * 1024 * 1024

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val runtime = SimulatorRuntime.get(application)
    val state = runtime.state
    val error = runtime.error

    init {
        viewModelScope.launch { runtime.load() }
        viewModelScope.launch {
            while (isActive) {
                delay(500)
                if (runtime.foreground) runtime.tick()
            }
        }
    }

    fun dispatch(action: Action, owner: String? = runtime.state.value?.activeAccountId) = runtime.enqueue(action, owner)

    private fun transfer(onResult: (String) -> Unit, operation: suspend () -> String) {
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { operation() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                "Backup operation failed: " + (e.message ?: "Unable to access file.")
            }
            onResult(message)
        }
    }

    fun archive(uri: android.net.Uri, context: android.content.Context, restore: Boolean, onResult: (String) -> Unit) =
        transfer(onResult) {
            val metadata = java.io.File.createTempFile("metadata", ".json", context.cacheDir)
            val archive = java.io.File.createTempFile("media", ".zip", context.cacheDir)
            try {
                if (restore) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                        archive.outputStream().use { output ->
                            val buffer = ByteArray(65536)
                            var size = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count == -1) break
                                size += count
                                require(size <= PortableBackup.LIMIT) { "Archive exceeds 1 GB." }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    PortableBackup.unpack(context, archive, metadata)
                    val count = metadata.inputStream().buffered().use { runtime.importBackup(it) }
                    "Restored $count account(s) with media."
                } else {
                    metadata.outputStream().buffered().use { runtime.exportBackup(it) }
                    PortableBackup.pack(context, metadata, archive)
                    requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { out ->
                        archive.inputStream().use { it.copyTo(out, 65536) }
                    }
                    "Archive saved with media."
                }
            } finally { metadata.delete(); archive.delete() }
        }

    fun exportBackup(target: android.net.Uri, context: android.content.Context, onResult: (String) -> Unit) =
        transfer(onResult) {
            // Stage locally before opening/truncating the destination. Document providers
            // can be slow or offline, and must not hold the action or snapshot lock.
            val temp = java.io.File.createTempFile("export", ".json", context.cacheDir)
            try {
                temp.outputStream().buffered().use { runtime.exportBackup(it) }
                require(temp.length() <= MAX_BACKUP_BYTES) { "Backup exceeds the 32 MB restore limit." }
                context.contentResolver.openOutputStream(target, "wt")?.use { output ->
                    temp.inputStream().use { it.copyTo(output, 65536) }
                } ?: error("Could not open that location.")
                "Account data saved. Photos and videos are not included."
            } finally {
                temp.delete()
            }
        }

    fun importBackup(source: android.net.Uri, context: android.content.Context, onResult: (String) -> Unit) =
        transfer(onResult) {
            // Never wait for an external document provider while holding the runtime lock.
            val temp = java.io.File.createTempFile("restore", ".json", context.cacheDir)
            try {
                context.contentResolver.openInputStream(source)?.use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var size = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            size += n
                            require(size <= MAX_BACKUP_BYTES) { "Backup exceeds the 32 MB restore limit." }
                            output.write(buffer, 0, n)
                        }
                    }
                } ?: error("Could not read that file.")
                val restored = temp.inputStream().buffered().use { runtime.importBackup(it) }
                "Restored $restored account(s)."
            } finally {
                temp.delete()
            }
        }

    fun deleteAccount() {
        viewModelScope.launch { runtime.deleteActiveAccount() }
    }

    fun retry() {
        viewModelScope.launch { runtime.retry() }
    }

    fun setForeground(active: Boolean) = runtime.setForeground(active)
    fun openNotification(id: String) = runtime.enqueue(Action.OpenActivity(id))
}
