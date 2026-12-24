package com.instagrum.local.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.instagrum.local.model.*
import com.instagrum.local.notifications.GrowthPower
import com.instagrum.local.notifications.GrowthMode
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PowerBenchmarkTest {
    @After fun close() = SimulatorRuntime.releaseForTests()

    @Test fun recoverFirstSaveOnlyWhenComplete() {
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "first-save")
        val initial = InitialState.create(1234L)
        val store = SnapshotStore(dir)
        store.save(initial)
        val primary = File(dir, "instagrum-local-state.json")
        val temp = File(dir, "instagrum-local-state.tmp")
        assertTrue(primary.renameTo(temp))
        assertEquals(initial, SnapshotStore(dir).load())
        assertTrue(primary.exists())
        assertFalse(temp.exists())
        temp.writeText("incomplete")
        assertEquals(initial, SnapshotStore(dir).load())
    }

    @Test fun adaptiveCadenceHonorsProfileAndSystemState() {
        val state = InitialState.create(1234L).copy(profileCreated = true)
        assertNull(GrowthPower.tickMs(state.copy(settings = state.settings.copy(paused = true)), false))
        assertNull(GrowthPower.tickMs(state.copy(settings = state.settings.copy(frozen = true)), false))
        assertEquals(1000L, GrowthPower.tickMs(state, false))
        assertEquals(2000L, GrowthPower.tickMs(state, true))
        assertEquals(2000L, GrowthPower.tickMs(state.copy(session = UiSession(screen = "settings")), false))
        assertEquals(60_000L, GrowthPower.serviceMs(state, false))
        assertEquals(300_000L, GrowthPower.serviceMs(state, true))
    }

    @Test fun saverCatchesUpOnResumeAndRespectsOptOut() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (runCatching { WorkManager.getInstance(context) }.isFailure) {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
        val repo = AppRepository(context)
        val profile = InitialState.create(System.currentTimeMillis() - 60_000L).copy(profileCreated = true)
        repo.save(profile)
        assertTrue(GrowthPower.select(context, GrowthMode.SAVER, eligible = true))
        assertEquals(GrowthMode.SAVER, GrowthPower.mode(context))
        val runtime = SimulatorRuntime.get(context)
        runtime.setForeground(true)
        kotlinx.coroutines.withTimeout(5000) { while (!runtime.foreground) kotlinx.coroutines.delay(10) }
        assertTrue(runtime.state.value!!.engine.elapsedSeconds >= 60)
        runtime.setForeground(false)
        runtime.dispatch(Action.SaveSettings(profile.settings.copy(backgroundActivity = false)))
        val previous = runtime.state.value!!.engine.elapsedSeconds
        runtime.advanceBackground()
        assertEquals(previous, runtime.state.value!!.engine.elapsedSeconds, 0.0)
        runtime.flush()
    }

    @Test fun repeatedServiceCallsWithFiveProfiles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (runCatching { WorkManager.getInstance(context) }.isFailure) {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
        val repo = AppRepository(context)
        val now = System.currentTimeMillis()
        val base = InitialState.create(now - 5000).copy(profileCreated = true,
            settings = SimulationSettings(notificationsEnabled = false),
            posts = List(400) { Post("p$it", Media(), "City", createdAt = now - 5000) })
        repeat(5) { repo.create("a$it", base.copy(profile = Profile("user$it", "Test", followers = 2_000_000))) }
        val runtime = SimulatorRuntime.get(context)
        runtime.advanceWhileClosed()
        val firstPass = runtime.state.value
        val start = System.nanoTime()
        repeat(4) { runtime.advanceWhileClosed() }
        println("BURST_MS=" + (System.nanoTime() - start) / 1e6)
        assertSame(firstPass, runtime.state.value)
        assertNull(runtime.error.value)
        assertEquals("a4", runtime.state.value!!.activeAccountId)
        assertEquals(2000, repo.allStates().sumOf { it.posts.size })
        assertTrue(repo.allStates().all { it.engine.elapsedSeconds >= 5 })
    }
}
