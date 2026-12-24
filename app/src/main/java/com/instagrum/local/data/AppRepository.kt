package com.instagrum.local.data

import android.content.Context
import com.instagrum.local.model.ACCOUNT_LIMIT
import com.instagrum.local.model.AccountSummary
import com.instagrum.local.model.AppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
internal data class BackupAccount(val id: String, val state: AppState)

@Serializable
internal data class BackupPayload(
    val format: Int = 1,
    val activeAccountId: String,
    val accounts: List<BackupAccount>,
)

@OptIn(ExperimentalSerializationApi::class)
class AppRepository(private val context: Context) {
    private val root = File(context.filesDir, "accounts")
    private val preferences = context.getSharedPreferences("local_accounts", Context.MODE_PRIVATE)
    private val legacy = SnapshotStore(context.filesDir)
    private val backupJson = Json { encodeDefaults = true; ignoreUnknownKeys = true; prettyPrint = false }

    private fun safe(id: String) =
        id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(80).ifBlank { "default" }

    private val stores = java.util.concurrent.ConcurrentHashMap<String, SnapshotStore>()
    private fun store(id: String) = stores.computeIfAbsent(safe(id)) { SnapshotStore(File(root, it)) }
    private fun directories() = root.listFiles()?.filter { it.isDirectory && it.name == safe(it.name) }
        ?: error("Could not list local accounts.")

    internal suspend fun ids() = withContext(Dispatchers.IO) { directories().map { it.name } }
    internal suspend fun read(id: String) = withContext(Dispatchers.IO) {
        store(id).load()?.copy(activeAccountId = id)
    }
    fun activeId(): String = preferences.getString("active", "default") ?: "default"

    suspend fun load(): AppState? = withContext(Dispatchers.IO) {
        root.mkdirs()
        val active = activeId()
        var state = store(active).load()
        if (state == null && active == "default") {
            state = legacy.load()
            if (state != null) store(active).save(state.copy(activeAccountId = active))
        }
        if (state == null && directories().isNotEmpty()) {
            val existing = ids().firstOrNull { it != active && runCatching { read(it) }.getOrNull() != null }
                ?: error("Your account is unavailable. No profiles were overwritten.")
            return@withContext switch(existing)
        }
        state?.let { decorate(it, active) }
    }

    suspend fun save(state: AppState) = withContext(Dispatchers.IO + NonCancellable) {
        val id = safe(state.activeAccountId)
        root.mkdirs()
        store(id).save(state.copy(activeAccountId = id, accounts = emptyList()))
    }

    suspend fun allStates(): List<AppState> = withContext(Dispatchers.IO) {
        root.mkdirs()
        directories().mapNotNull { directory ->
            runCatching { store(directory.name).load()?.copy(activeAccountId = directory.name) }.getOrNull()
        }
    }

    suspend fun switch(id: String): AppState? = withContext(Dispatchers.IO) {
        val clean = safe(id)
        val value = store(clean).load() ?: return@withContext null
        preferences.edit().putString("active", clean).apply()
        decorate(value, clean)
    }

    suspend fun create(id: String, state: AppState): AppState = withContext(Dispatchers.IO + NonCancellable) {
        val clean = safe(id)
        root.mkdirs()
        require(state.profileCreated && clean == id && !File(root, clean).exists()) { "Invalid or existing account." }
        // Ignore unfinished setup snapshots left by older versions, but never overwrite them.
        val existing = directories().mapNotNull { directory ->
            store(directory.name).load()?.takeIf { it.profileCreated }?.profile?.username
        }
        require(existing.size < ACCOUNT_LIMIT) { "You can have up to $ACCOUNT_LIMIT accounts." }
        require(existing.none { it.equals(state.profile.username, true) }) { "Username already in use." }
        val value = state.copy(activeAccountId = clean, accounts = emptyList())
        store(clean).save(value)
        preferences.edit().putString("active", clean).apply()
        decorate(value, clean)
    }

    suspend fun exportBackup(output: OutputStream) = withContext(Dispatchers.IO) {
        root.mkdirs()
        val accountIds = ids()
        require(accountIds.size in 1..MAX_ACCOUNTS_PER_BACKUP) { "Cannot back up this many accounts." }
        // Preserve the v1 envelope without retaining every decoded account at once.
        output.write("""{"format":1,"activeAccountId":""".toByteArray())
        backupJson.encodeToStream(activeId(), output)
        output.write(""","accounts":[""".toByteArray())
        accountIds.forEachIndexed { index, id ->
            if (index != 0) output.write(','.code)
            val state = read(id) ?: error("An account could not be backed up.")
            backupJson.encodeToStream(BackupAccount(id, state), output)
        }
        output.write("]}".toByteArray())
    }

    suspend fun importBackup(input: InputStream): Int = withContext(Dispatchers.IO + NonCancellable) {
        val payload = backupJson.decodeFromStream<BackupPayload>(input)
        require(payload.accounts.isNotEmpty()) { "That backup file contains no accounts." }
        require(payload.accounts.size <= MAX_ACCOUNTS_PER_BACKUP) {
            "That backup file has more than $MAX_ACCOUNTS_PER_BACKUP accounts."
        }

        val staged = payload.accounts.map { entry ->
            val id = safe(entry.id)
            require(id == entry.id) { "Invalid backup account ID." }
            require(entry.state.posts.distinctBy { it.id }.size == entry.state.posts.size &&
                entry.state.stories.distinctBy { it.id }.size == entry.state.stories.size) {
                "Duplicate content IDs in backup."
            }
            id to entry.state.copy(activeAccountId = id, accounts = emptyList())
        }

        require(payload.format == 1 && staged.map { it.first }.distinct().size == staged.size) {
            "Invalid account identifiers or unsupported backup format."
        }
        stores.clear()
        root.mkdirs()
        val incomingIds = staged.map { it.first }.toSet()
        val kept = directories().count { it.name !in incomingIds && store(it.name).load()?.profileCreated == true }
        require(kept + staged.count { it.second.profileCreated } <= ACCOUNT_LIMIT) {
            "This backup would exceed the $ACCOUNT_LIMIT-account limit. Nothing was replaced."
        }
        val stagingRoot = File(root, ".import_staging_${System.nanoTime()}")
        stagingRoot.mkdirs()
        val previousRoot = File(root, ".import_previous_${System.nanoTime()}")
        previousRoot.mkdirs()

        val movedToPrevious = mutableListOf<Pair<File, File>>()
        val installed = mutableListOf<File>()

        try {
            staged.forEach { (id, state) ->
                SnapshotStore(File(stagingRoot, id)).save(state)
            }

            staged.forEach { (id, _) ->
                val destination = File(root, id)
                if (destination.exists()) {
                    val saved = File(previousRoot, id)
                    if (!destination.renameTo(saved)) {
                        throw IllegalStateException("Could not stage existing account $id")
                    }
                    movedToPrevious.add(destination to saved)
                }
                val incoming = File(stagingRoot, id)
                if (!incoming.renameTo(destination)) {
                    throw IllegalStateException("Could not install restored account $id")
                }
                installed.add(destination)
            }

            val active = safe(payload.activeAccountId).takeIf { id -> staged.any { it.first == id } }
                ?: staged.first().first
            preferences.edit().putString("active", active).apply()
            stagingRoot.deleteRecursively()
            previousRoot.deleteRecursively()
            staged.size
        } catch (failure: Exception) {
            installed.forEach { it.deleteRecursively() }
            val restored = movedToPrevious.map { (original, saved) -> saved.renameTo(original) }
            stagingRoot.deleteRecursively()
            if (restored.all { it }) previousRoot.deleteRecursively()
            throw failure
        }
    }

    private companion object {
        const val MAX_ACCOUNTS_PER_BACKUP = 50
    }

    suspend fun deleteAccount(id: String): AppState? = withContext(Dispatchers.IO + NonCancellable) {
        val clean = safe(id)
        val remaining = allStates().filter { it.profileCreated }.map { it.activeAccountId }.filterNot { it == clean }
        if (remaining.isEmpty()) return@withContext null
        check(File(root, clean).deleteRecursively()) { "Could not remove this account." }
        stores.remove(clean)
        val next = remaining.first()
        preferences.edit().putString("active", next).apply()
        store(next).load()?.let { decorate(it, next) }
    }

    suspend fun collectUnusedMedia(context: Context): Int = withContext(Dispatchers.IO + NonCancellable) {
        val directory = File(context.filesDir, "media")
        if (!directory.isDirectory) return@withContext 0
        val referenced = buildSet {
            // Never collect from a partial index. Include the fallback generations.
            if (root.listFiles()?.any { it.name.startsWith(".import_") } != false) return@withContext 0
            for (id in ids()) store(id).forEachGeneration { state ->
                state.posts.forEach { add(it.media.path) }
                state.stories.forEach { add(it.media.path); add(it.overlay.sticker) }
                add(state.profile.avatar)
                state.liveHistory.forEach { add(it.config.thumbnail.path) }
                state.activeLive?.let { add(it.config.thumbnail.path) }
                add(state.draft.overlay.sticker)
                add(state.draft.media.path)
                add(state.draft.liveConfig.thumbnail.path)
            }
        }.mapNotNull { path -> path.takeIf { it.isNotBlank() }?.substringAfterLast('/') }.toSet()
        directory.listFiles().orEmpty().count { file ->
            file.isFile && file.lastModified() in 1 until System.currentTimeMillis() - 86_400_000 &&
                file.name !in referenced && file.delete()
        }
    }

    private fun decorate(state: AppState, active: String): AppState = state.copy(
        activeAccountId = active,
        accounts = summaries(active, state)
    )

    private fun summaries(active: String, activeState: AppState): List<AccountSummary> {
        root.mkdirs()
        val ids =
            directories().map { it.name }.toMutableSet().apply { add(active) }
        return ids.mapNotNull { id ->
            val state = if (id == active) activeState else runCatching { store(id).load() }.getOrNull()
                ?: return@mapNotNull null
            if (!state.profileCreated && id != active) return@mapNotNull null
            AccountSummary(
                id,
                state.profile.username,
                state.profile.displayName,
                state.profile.avatar,
                state.profile.avatarArtwork
            )
        }.sortedWith(compareByDescending<AccountSummary> { it.id == active }.thenBy { it.username })
    }
}
