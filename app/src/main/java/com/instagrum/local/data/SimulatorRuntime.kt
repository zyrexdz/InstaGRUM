package com.instagrum.local.data

import android.content.Context
import com.instagrum.local.model.*
import com.instagrum.local.notifications.LocalNotifications
import com.instagrum.local.notifications.GrowthPower
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import com.instagrum.local.simulation.SimulationEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class SimulatorRuntime private constructor(context: Context) {
    companion object {
        @Volatile
        private var instance: SimulatorRuntime? = null
        fun get(context: Context): SimulatorRuntime = instance ?: synchronized(this) {
            instance ?: SimulatorRuntime(context.applicationContext).also { instance = it }
        }

        internal fun releaseForTests() {
            instance?.scope?.cancel(); instance = null
        }
    }

    private val appContext = context.applicationContext
    private val repository = AppRepository(context)
    private val notifications = LocalNotifications(context)
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val writer = Mutex()
    private val background = Mutex()
    // A stop marker shares the FIFO with edits so a fast Home press cannot
    // checkpoint the previous draft before pending actions have run.
    private data class Pending(val owner: String?, val action: Action)
    private val actions = Channel<Pending?>(128)
    private val mutableState = MutableStateFlow<AppState?>(null)
    val state = mutableState.asStateFlow()
    private val mutableError = MutableStateFlow<String?>(null)
    val error = mutableError.asStateFlow()

    private val visible = MutableStateFlow(false)
    val foreground: Boolean get() = visible.value
    private var lastInactivePass: Long? = null
    private var lastServicePass: Long? = null
    private var notificationJob: Job? = null
    @Volatile private var wantsForeground = false
    private var lastForegroundTick = 0L
    private var generation = 0L
    private data class Checkpoint(val job: Job, val delay: Long)
    private var checkpoint: Checkpoint? = null
    private var cleanup = false
    private var dirty = false

    init {
        // A single ticker for the process. A null interval parks it until lifecycle or settings change.
        scope.launch {
            combine(visible, state, error) { active, current, failure ->
                if (active && failure == null) GrowthPower.tickMs(current, false) else null
            }.distinctUntilChanged().collectLatest { interval ->
                if (interval != null) while (isActive) {
                    val wait = if (GrowthPower.constrained(appContext)) GrowthPower.tickMs(state.value, true) else interval
                    delay(wait ?: break)
                    tick()
                }
            }
        }
        scope.launch {
            for (pending in actions) {
                if (pending == null) flush() else dispatch(pending.action, pending.owner)
            }
        }
    }

    fun enqueue(action: Action, owner: String? = state.value?.activeAccountId) {
        if (!actions.trySend(Pending(owner, action)).isSuccess) {
            mutableError.value = "Too many pending actions. Please retry your last action."
        }
    }

    private fun schedule(state: AppState) {
        try {
            notifications.scheduleBackground((state.profileCreated && state.settings.backgroundActivity) || state.accounts.size > 1)
        } catch (failure: Exception) {
            android.util.Log.w("InstaGRUM", "Background scheduling unavailable", failure)
        }
    }

    suspend fun load() = withContext(Dispatchers.Default) {
        mutex.withLock {
            if (mutableState.value != null) return@withLock
            try {
                val saved = repository.load()
                val value = InitialState.migrate(saved ?: InitialState.create(System.currentTimeMillis()))
                if (saved == null) repository.save(value)
                mutableState.value = value
                mutableError.value = null
                schedule(value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableError.value = failure.message ?: "Could not open your local profile."
            }
        }
    }

    // Accessed under mutex. Account changes take writer too, so an older checkpoint
    // can never overwrite a restored profile, or recreate a deleted account.
    private fun select(state: AppState) {
        generation++
        notificationJob?.cancel()
        notificationJob = null
        checkpoint?.job?.cancel()
        checkpoint = null
        cleanup = false
        dirty = false
        val selected = InitialState.migrate(state)
        mutableState.value = selected
        mutableError.value = null
        lastForegroundTick = System.currentTimeMillis()
        schedule(selected)
    }

    private fun changed(after: AppState, wait: Long) {
        mutableState.value = after
        dirty = true
        val pending = checkpoint
        if (pending != null && pending.delay <= wait) return
        pending?.job?.cancel()
        val job = scope.launch { delay(wait); flush() }
        checkpoint = Checkpoint(job, wait)
    }

    suspend fun dispatch(action: Action, owner: String? = null) = withContext(Dispatchers.Default) {
        load()
        mutex.withLock {
            val before = mutableState.value ?: return@withLock
            try {
                val now = System.currentTimeMillis()
                // Late UI callbacks and queued edits belong only to the profile that emitted them.
                if (owner != null && owner != before.activeAccountId) return@withLock
                if (action is Action.CompleteProfile && before.profileCreated) return@withLock
                if (action is Action.CreateAccount && (action.owner != before.activeAccountId ||
                        before.accounts.size >= ACCOUNT_LIMIT || !before.profileCreated ||
                        before.accounts.any { it.username.equals(action.profile.username, true) })) return@withLock
                if (action is Action.SwitchAccount && action.id == before.activeAccountId) return@withLock
                if (action is Action.SwitchAccount || action is Action.CreateAccount) {
                    writer.withLock {
                        repository.save(before)
                        val next = if (action is Action.SwitchAccount) repository.switch(action.id)
                            ?: error("Account unavailable")
                        else {
                            val setup = action as Action.CreateAccount
                            val fresh = StateReducer.reduce(InitialState.create(now), Action.CompleteProfile(setup.profile), now, "")
                            repository.create("account-${UUID.randomUUID()}", fresh)
                        }
                        select(next)
                    }
                    if (wantsForeground) resume()
                    return@withLock
                }
                val transient = action is Action.GridPosition || action is Action.StoryProgress ||
                    action is Action.SaveDraft || action is Action.Navigate || action is Action.OpenPost
                var after = if (action == Action.Refresh) {
                    SimulationEngine.step(before, 1.0, now)
                } else StateReducer.reduce(before, action, now, if (transient) "" else UUID.randomUUID().toString())
                if (action is Action.SaveSettings || action is Action.ChooseGrowth || action is Action.CompleteProfile) {
                    lastForegroundTick = now
                    after = after.copy(lastSimulationAt = now)
                }
                if (action is Action.CompleteProfile || action is Action.EditProfile) after = after.copy(
                    accounts = after.accounts.filterNot { it.id == after.activeAccountId } + AccountSummary(
                        after.activeAccountId, after.profile.username, after.profile.displayName,
                        after.profile.avatar, after.profile.avatarArtwork
                    )
                )
                if (after == before) return@withLock
                if (action is Action.DeletePost || action is Action.DeleteStory || action is Action.EditProfile) cleanup = true
                // Scroll and playback progress are session-only. Do not serialize
                // the entire account just to remember a photo or a scroll offset.
                if (action is Action.GridPosition || action is Action.StoryProgress || action is Action.OpenPost) {
                    mutableState.value = after
                } else changed(after, if (transient) 600L else 100L)
                if (!after.settings.notificationsEnabled) {
                    notificationJob?.cancel()
                    notificationJob = null
                }
                if (before.settings.backgroundActivity != after.settings.backgroundActivity || action is Action.CompleteProfile) {
                    schedule(after)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableError.value = failure.message ?: "Could not apply changes."
            }
        }
    }

    suspend fun tick() = withContext(Dispatchers.Default) {
        try {
            mutex.withLock {
                val before = state.value ?: return@withLock
                if (!foreground || error.value != null) return@withLock
                val now = System.currentTimeMillis()
                val seconds = ((now - lastForegroundTick) / 1000.0).coerceIn(0.0, 5.0)
                lastForegroundTick = now
                if (!before.profileCreated || before.settings.paused || before.settings.frozen) return@withLock
                val next = SimulationEngine.step(before, seconds, now).copy(lastSimulationAt = now)
                changed(next, if (next.activeLive != null) 10_000 else 60_000)
                if (next.activity !== before.activity) queueNotifications(before)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutableError.value = failure.message ?: "Simulation paused."
        }
    }

    private fun queueNotifications(before: AppState) {
        if (!before.settings.notificationsEnabled || notificationJob?.isActive == true) return
        notificationJob = scope.launch {
            delay(15_000)
            mutex.withLock {
                val current = state.value ?: return@withLock
                if (current.activeAccountId == before.activeAccountId) notifyActivity(before, current)
            }
        }
    }

    private fun notifyActivity(before: AppState, after: AppState) {
        if (!after.settings.notificationsEnabled) return
        scope.launch(Dispatchers.IO) {
            try {
                notifications.deliver(before, after)
            } catch (failure: Exception) {
                android.util.Log.w("InstaGRUM", "Notification unavailable", failure)
            }
        }
    }

    suspend fun advanceWhileClosed() = advance(includeInactive = true, service = true)

    suspend fun advanceBackground() = advance(includeInactive = true)

    private suspend fun advance(includeInactive: Boolean, service: Boolean = false) = withContext(Dispatchers.Default) {
        background.withLock {
            load()
            val target = System.currentTimeMillis()
            if (service) {
                val interval = GrowthPower.serviceMs(state.value, GrowthPower.constrained(appContext))
                if (lastServicePass?.let { target - it in 0 until interval } == true) return@withLock
            }
            val epoch = mutex.withLock { generation }
            val initial = state.value ?: return@withLock
            if (error.value != null) return@withLock
            // Expensive work never owns the action lock. Only commit a slice if
            // no user or lifecycle action has superseded its input.
            while (isActive && !foreground) {
                val before = state.value ?: break
                if (before.lastSimulationAt >= target || !before.profileCreated ||
                    !before.settings.backgroundActivity || before.settings.paused || before.settings.frozen) break
                val after = SimulationEngine.catchUpSlice(before, target)
                mutex.withLock {
                    if (generation != epoch || foreground || error.value != null) return@withContext
                    if (state.value === before) changed(after, 10_000)
                }
                yield()
            }
            val current = state.value ?: return@withLock
            if (current.engine !== initial.engine && current.activeAccountId == initial.activeAccountId) {
                flush()
                if (current.activity !== initial.activity) notifyActivity(initial, current)
            }
            if (!includeInactive) return@withLock
            if (service) lastServicePass = target
            // Switched profiles catch up on selection. Don't open every dormant JSON file each minute.
            if (lastInactivePass?.let { target - it in 0 until 900_000L } == true) return@withLock
            for (id in repository.ids()) {
                if (id == initial.activeAccountId) continue
                val snapshot = writer.withLock { repository.read(id) } ?: continue
                if (!snapshot.profileCreated || !snapshot.settings.backgroundActivity ||
                    snapshot.settings.paused || snapshot.settings.frozen) continue
                var next = snapshot
                while (next.lastSimulationAt < target) {
                    next = SimulationEngine.catchUpSlice(next, target)
                    yield()
                }
                if (next !== snapshot) mutex.withLock {
                    if (generation != epoch || state.value?.activeAccountId == id) return@withContext
                    writer.withLock { repository.save(next) }
                }
            }
            lastInactivePass = target
        }
    }

    private suspend fun advanceSafely() {
        try {
            advance(includeInactive = false)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            android.util.Log.w("InstaGRUM", "Could not finish background activity", failure)
        }
    }

    fun setForeground(active: Boolean) {
        wantsForeground = active
        if (!active) {
            visible.value = false
            scope.launch(start = CoroutineStart.UNDISPATCHED) { actions.send(null) }
        } else resume()
    }

    private fun resume() {
        visible.value = false
        scope.launch {
            advanceSafely()
            mutex.withLock {
                lastForegroundTick = System.currentTimeMillis()
                visible.value = wantsForeground
            }
        }
    }

    suspend fun exportBackup(output: java.io.OutputStream) {
        load()
        flush()
        check(error.value == null) { "Cannot export until local storage is available." }
        writer.withLock { repository.exportBackup(output) }
    }

    suspend fun importBackup(input: java.io.InputStream): Int {
        load()
        return mutex.withLock {
            writer.withLock {
                val restored = repository.importBackup(input)
                select(checkNotNull(repository.load()).copy(lastSimulationAt = System.currentTimeMillis()))
                restored
            }
        }
    }

    suspend fun deleteActiveAccount() {
        load()
        try {
            mutex.withLock {
                val current = state.value ?: return@withLock
                writer.withLock { repository.deleteAccount(current.activeAccountId)?.let(::select) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutableError.value = failure.message ?: "Could not remove account."
        }
    }

    suspend fun retry() {
        if (state.value == null) load() else flush(force = true)
    }

    suspend fun flush(force: Boolean = false) = withContext(Dispatchers.Default + NonCancellable) {
        // Reserve the writer in state order; release the state lock before disk I/O.
        val snapshot = mutex.withLock {
            checkpoint?.job?.cancel()
            checkpoint = null
            val value = state.value ?: return@withContext
            if (!dirty && !force) return@withContext
            writer.lock()
            dirty = false
            val collect = cleanup
            cleanup = false
            Triple(value.copy(lastSavedAt = System.currentTimeMillis()), generation, collect)
        }
        val (value, epoch, collect) = snapshot
        val failure = try {
            repository.save(value)
            if (collect) {
                try {
                    repository.collectUnusedMedia(appContext)
                } catch (e: Exception) {
                    android.util.Log.w("InstaGRUM", "Media cleanup skipped", e)
                }
            }
            null
        } catch (e: Exception) {
            e
        } finally {
            writer.unlock()
        }
        mutex.withLock {
            if (generation == epoch) {
                if (failure != null) {
                    dirty = true
                    mutableError.value = failure.message ?: "Could not save changes."
                } else if (force) mutableError.value = null
            }
        }
    }
}
