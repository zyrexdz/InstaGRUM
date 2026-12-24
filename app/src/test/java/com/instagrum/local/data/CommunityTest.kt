package com.instagrum.local.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.instagrum.local.model.*
import com.instagrum.local.simulation.SimulationEngine
import com.instagrum.local.simulation.creators
import java.io.File
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CommunityTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val now = 123456789L
    private val base = InitialState.create(now).copy(profileCreated = true)

    @Test fun archiveRestoresOnlyReferencedMediaAndRewritesRepeatedPaths() = runBlocking {
        val root = File(context.filesDir, "media").apply { mkdirs() }
        val image = File.createTempFile("photo", ".jpg", root).apply { writeText("image fixture") }
        File.createTempFile("orphan", ".jpg", root).writeText("not part of this backup")
        val path = Uri.fromFile(image).toString()
        val repository = AppRepository(context)
        repository.save(base.copy(profile = Profile(avatar = path), draft = CreationDraft(media = Media(path)),
            posts = listOf(Post("first", Media(path), "A post", createdAt = now, publishing = Publishing(ai = true)))))
        val metadata = File.createTempFile("data", ".json", context.cacheDir)
        val archive = File.createTempFile("portable", ".zip", context.cacheDir)
        metadata.outputStream().use { repository.exportBackup(it) }
        PortableBackup.pack(context, metadata, archive)
        ZipFile(archive).use { assertEquals(2, it.size()) }
        PortableBackup.unpack(context, archive, metadata)
        metadata.inputStream().use { repository.importBackup(it) }
        val loaded = checkNotNull(repository.load())
        assertNotEquals(path, loaded.profile.avatar)
        assertEquals(loaded.profile.avatar, loaded.posts.single().media.path)
        assertEquals(loaded.profile.avatar, loaded.draft.media.path)
        assertTrue(loaded.posts.single().publishing!!.ai)
        assertEquals("image fixture", File(Uri.parse(loaded.profile.avatar).path!!).readText())
    }

    @Test fun directReplySurvivesSnapshotAndDoesNotDuplicate() {
        val fan = creators.first()
        val sent = StateReducer.reduce(base, Action.Message(fan, "Hello"), now, "msg")
        val store = SnapshotStore(File(context.cacheDir, "conversation"))
        store.save(sent)
        val replied = SimulationEngine.step(checkNotNull(store.load()), 10.0, now + 10000)
        assertEquals(2, replied.community.mail.size)
        assertFalse(replied.community.mail.last().own)
        assertEquals(2, SimulationEngine.step(replied, 5.0, now + 15000).community.mail.size)
        assertTrue(base.community.mail.isEmpty())
    }

    @Test fun profileOnlyDoesNotDistributeOrGainFollowers() {
        val post = Post("only", Media(), "personal", createdAt = now, publishing = Publishing(profileOnly = true))
        val state = SimulationEngine.step(base.copy(posts = listOf(post)), 600.0, now + 600000)
        assertEquals(post, state.posts.single())
        assertEquals(0L, state.profile.followers)
    }
}
