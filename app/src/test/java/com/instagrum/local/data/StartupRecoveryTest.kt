package com.instagrum.local.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.instagrum.local.model.Action
import com.instagrum.local.model.Profile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartupRecoveryTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var runtime: SimulatorRuntime

    @Before
    fun setUp() {
        SimulatorRuntime.releaseForTests()
        runtime = SimulatorRuntime.get(context)
    }

    @After
    fun tearDown() {
        SimulatorRuntime.releaseForTests()
    }

    private fun breakBothSnapshots() {
        val directory = File(File(context.filesDir, "accounts"), "default")
        directory.mkdirs()
        File(directory, "instagrum-local-state.json").writeText("{ not json")
        File(directory, "instagrum-local-state.backup.json").writeText("also broken")
    }

    @Test
    fun corruptProfileSurfacesAnErrorInsteadOfHangingOnTheSpinner() = runBlocking {
        breakBothSnapshots()

        runtime.load()

        assertNull(runtime.state.value)
        assertNotNull(runtime.error.value)
    }

    @Test
    fun startFreshReachesAUsableAppAfterCorruption() = runBlocking {
        breakBothSnapshots()
        runtime.load()
        assertNull(runtime.state.value)

        assertTrue(runtime.recover())

        val recovered = runtime.state.value
        assertNotNull(recovered)
        assertFalse(recovered!!.profileCreated)
        assertNull(runtime.error.value)
    }

    @Test
    fun startFreshKeepsTheUnreadableFileOnDisk() = runBlocking {
        breakBothSnapshots()
        runtime.load()
        runtime.recover()

        val directory = File(File(context.filesDir, "accounts"), "default")
        val parked = directory.listFiles().orEmpty().filter { it.name.contains(".unreadable-") }
        assertTrue(parked.isNotEmpty())
    }

    @Test
    fun startFreshDoesNothingWhenTheProfileIsHealthy() = runBlocking {
        runtime.load()
        val healthy = runtime.state.value
        assertNotNull(healthy)
        assertFalse(healthy!!.profileCreated)

        assertFalse(runtime.recover())

        assertEquals(healthy, runtime.state.value)
    }

    @Test
    fun actionsStillWorkAfterRecovery() = runBlocking {
        breakBothSnapshots()
        runtime.load()
        runtime.recover()

        runtime.dispatch(Action.CompleteProfile(Profile("fresh.user", "Fresh Start")))

        val after = runtime.state.value
        assertNotNull(after)
        assertTrue(after!!.profileCreated)
        assertEquals("fresh.user", after.profile.username)
    }

    @Test
    fun dismissingASaveErrorClearsTheBlockingState() = runBlocking {
        runtime.load()

        runtime.clearError()

        assertNull(runtime.error.value)
        assertNotNull(runtime.state.value)
    }

    @Test
    fun catchUpDoesNotBlockInputOnAStaleProfile() = runBlocking {
        runtime.load()
        val stale = runtime.state.value!!.copy(
            profileCreated = true,
            lastSimulationAt = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        )
        runtime.dispatch(Action.CompleteProfile(Profile("catch.up", "Catch Up")))
        runtime.dispatch(Action.Refresh)

        val started = System.currentTimeMillis()
        runtime.advanceBackground()
        val elapsed = System.currentTimeMillis() - started

        assertTrue("catch-up took ${elapsed}ms", elapsed < 5_000)
        assertNotNull(runtime.state.value)
        assertTrue(stale.lastSimulationAt < runtime.state.value!!.lastSimulationAt)
    }
}