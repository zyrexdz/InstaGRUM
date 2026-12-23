package com.instagrum.local.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.instagrum.local.model.*
import com.instagrum.local.simulation.GrowthPresets
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StabilityTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val repo by lazy { AppRepository(context) }
    private val now = System.currentTimeMillis()
    private val profile = InitialState.create(now - 3000).copy(
        profile = Profile("first", "First"), profileCreated = true,
        settings = SimulationSettings(notificationsEnabled = false)
    )

    @Before fun setup() {
        if (runCatching { WorkManager.getInstance(context) }.isFailure) {
            WorkManager.initialize(context, Configuration.Builder().build())
        }
    }

    @After fun close() = SimulatorRuntime.releaseForTests()

    @Test fun inactiveGrowthDoesNotSelectAnotherProfile() = runBlocking {
        repo.create("first", profile)
        repo.create("second", profile.copy(profile = Profile("second", "Second")))
        val runtime = SimulatorRuntime.get(context)
        runtime.advanceWhileClosed()
        assertNull(runtime.error.value)
        assertTrue(repo.allStates().first { it.activeAccountId == "first" }.engine.elapsedSeconds > 0)
        SimulatorRuntime.releaseForTests()
        val reopened = SimulatorRuntime.get(context)
        reopened.load()
        assertEquals("second", reopened.state.value?.activeAccountId)
    }

    @Test fun restartAvoidsReopeningMediaAndKeepsDraft() = runBlocking {
        repo.save(profile.copy(posts = listOf(Post("p", Media(), "photo", createdAt = now)),
            draft = CreationDraft(caption = "keep"), session = UiSession(openPostId = "p")))
        val runtime = SimulatorRuntime.get(context)
        runtime.load()
        assertNull(runtime.state.value!!.session.openPostId)
        assertEquals("keep", runtime.state.value!!.draft.caption)
    }

    @Test fun navigationSurvivesFourHourCatchUp() = runBlocking {
        repo.save(profile.copy(lastSimulationAt = now - 14_400_000,
            posts = listOf(Post("p1", Media(), "test", createdAt = now)),
            settings = GrowthPresets.settings(GrowthPreset.CELEBRITY).copy(notificationsEnabled = false)))
        val runtime = SimulatorRuntime.get(context)
        runtime.dispatch(Action.OpenPost("p1"))
        assertNull(runtime.error.value)
        assertEquals("p1", runtime.state.value!!.session.openPostId)
        val worker = launch(Dispatchers.Default) { runtime.advanceBackground() }
        delay(100)
        val start = System.nanoTime()
        runtime.dispatch(Action.OpenPost(null))
        val wait = (System.nanoTime() - start) / 1e6
        println("BACK_MS=$wait")
        worker.join()
        val final = runtime.state.value!!
        assertNull(final.session.openPostId)
        assertTrue(final.engine.elapsedSeconds >= 14_400)
        assertTrue(final.posts.single().views > 0)
        assertTrue("Back waited $wait ms", wait < 500)
    }

    @Test fun cleanupKeepsRecoveryMedia() = runBlocking {
        val photo = File(context.filesDir, "media/test.jpg")
        photo.parentFile!!.mkdirs()
        photo.writeText("demo")
        photo.setLastModified(1)
        repo.save(profile.copy(posts = listOf(Post("p", Media(photo.toURI().toString()), "", createdAt = now))))
        repo.save(profile)
        repo.collectUnusedMedia(context)
        assertTrue(photo.exists())
    }
    @Test fun homeImmediatelyAfterEditingKeepsLastDraft() = runBlocking {
        repo.save(profile)
        val runtime = SimulatorRuntime.get(context)
        runtime.load()
        repeat(80) { runtime.enqueue(Action.SaveDraft(CreationDraft(caption = "edit-$it"))) }
        runtime.setForeground(false)
        withTimeout(5000) {
            while (repo.load()?.draft?.caption != "edit-79") delay(20)
        }
        SimulatorRuntime.releaseForTests()
        val cold = SimulatorRuntime.get(context)
        cold.load()
        assertEquals("edit-79", cold.state.value!!.draft.caption)
    }

    @Test fun streamedBackupRoundTripAndInvalidRestoreAreSafe() = runBlocking {
        repo.save(profile)
        val output = java.io.ByteArrayOutputStream()
        repo.exportBackup(output)
        repo.save(profile.copy(profile = Profile("changed", "Changed")))
        assertTrue(runCatching { repo.importBackup("{".byteInputStream()) }.isFailure)
        assertEquals("changed", repo.load()!!.profile.username)
        assertEquals(1, repo.importBackup(output.toByteArray().inputStream()))
        assertEquals("first", repo.load()!!.profile.username)
    }

    @Test fun legacyLargeIdentityArraysKeepTotalsAndRecentSample() {
        val dir = File(context.cacheDir, "legacy").apply { mkdirs() }
        val ids = (1..100000).joinToString(",") { "\"p$it\"" }
        val file = File(dir, "instagrum-local-state.json")
        file.writeText("""{"schemaVersion":2,"profile":{"followers":100000},"engine":{"followerIds":[$ids]}}""")
        val store = SnapshotStore(dir)
        val loaded = store.load()!!
        assertEquals(100000L, loaded.profile.followers)
        assertEquals(ID_WINDOW, loaded.engine.followerIds.size)
        assertTrue("p100000" in loaded.engine.followerIds)
        store.save(loaded)
        assertEquals(loaded, store.load())
        assertTrue(file.length() < 50000)
    }

    @Test fun oversizedPhotosAreSampledBeforeConversion() {
        assertEquals(1, MediaStore.sampleSize(1920, 1080))
        assertEquals(8, MediaStore.sampleSize(15000, 10000))
        assertTrue(runCatching { MediaStore.sampleSize(Int.MAX_VALUE, Int.MAX_VALUE) }.isFailure)
        assertTrue(runCatching { MediaStore.sampleSize(0, 100) }.isFailure)
    }

    @Test fun failedPrimaryDoesNotReplaceValidFallback() {
        val dir = File(context.cacheDir, "recovery")
        val store = SnapshotStore(dir)
        store.save(profile)
        store.save(profile.copy(profile = Profile("second", "Second")))
        val primary = File(dir, "instagrum-local-state.json")
        primary.writeText("damaged")
        assertEquals(profile, store.load())
        store.save(profile.copy(profile = Profile("third", "Third")))
        primary.writeText("broken again")
        assertEquals(profile, store.load())
    }
}
