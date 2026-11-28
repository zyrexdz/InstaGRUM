package com.instagrum.local.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.instagrum.local.model.Profile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SnapshotRecoveryTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun corruptActiveSnapshot(): AppRepository {
        val directory = File(File(context.filesDir, "accounts"), "default")
        directory.mkdirs()
        File(directory, "instagrum-local-state.json").writeText("{ truncated")
        File(directory, "instagrum-local-state.backup.json").writeText("also not json")
        context.getSharedPreferences("local_accounts", Context.MODE_PRIVATE).edit()
            .putString("active", "default").apply()
        return AppRepository(context)
    }

    @Test
    fun unreadableSnapshotFailsLoadButCanBeQuarantined() = runBlocking {
        val repository = corruptActiveSnapshot()
        assertTrue(runCatching { repository.load() }.isFailure)

        val parked = repository.recover()

        assertEquals(1, parked.size)
        assertNull(repository.load())

        val fresh = InitialState.create(1_730_000_000_000L)
        repository.save(fresh)
        assertEquals(false, repository.load()?.profileCreated)
        assertEquals(0, repository.load()?.posts?.size)
    }

    @Test
    fun quarantineKeepsTheBrokenBytesInsteadOfDeletingThem() = runBlocking {
        val repository = corruptActiveSnapshot()
        repository.recover()

        val directory = File(File(context.filesDir, "accounts"), "default")
        val kept = directory.listFiles().orEmpty().filter { it.name.contains(".unreadable-") }
        assertEquals(2, kept.size)
        assertTrue(kept.any { it.readText().contains("truncated") })
    }

    @Test
    fun recoveryOnHealthyStoreIsANoOp() = runBlocking {
        val repository = AppRepository(context)
        repository.save(
            InitialState.create(1_730_000_000_000L).copy(
                profile = Profile("kept.user", "Kept"),
                profileCreated = true
            )
        )

        assertTrue(repository.recover().isEmpty())
        assertEquals("kept.user", repository.load()?.profile?.username)
    }

    @Test
    fun damagedBackupStillLoadsTheHealthyPrimary() = runBlocking {
        val repository = AppRepository(context)
        repository.save(
            InitialState.create(1_730_000_000_000L).copy(
                profile = Profile("primary.user", "Primary"),
                profileCreated = true
            )
        )
        val directory = File(File(context.filesDir, "accounts"), "default")
        File(directory, "instagrum-local-state.backup.json").writeText("broken")

        assertEquals("primary.user", repository.load()?.profile?.username)
    }

    @Test
    fun failedImportLeavesNoMediaFileBehind() {
        val directory = File(context.filesDir, "media")
        val before = directory.listFiles().orEmpty().map { it.name }.toSet()
        val source = File.createTempFile("ghost", ".jpg", context.cacheDir).apply { writeText("nope") }

        val failed = runCatching {
            runBlocking { MediaStore.import(context, android.net.Uri.fromFile(source), com.instagrum.local.model.MediaKind.IMAGE) }
        }.isFailure

        assertTrue(failed)
        assertEquals(before, directory.listFiles().orEmpty().map { it.name }.toSet())
        source.delete()
    }

    @Test
    fun storeReturnsNullWhenNothingWasEverSaved() {
        val directory = File(context.filesDir, "empty-account")
        assertNull(SnapshotStore(directory).load())
        assertFalse(directory.exists() && directory.listFiles().orEmpty().isNotEmpty())
    }
}