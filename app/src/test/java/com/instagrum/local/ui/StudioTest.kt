package com.instagrum.local.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.instagrum.local.data.InitialState
import com.instagrum.local.data.StateReducer
import com.instagrum.local.model.*
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val now = System.currentTimeMillis()
    private val profile = Profile("mira.frames", "Mira Chen", "Light, landscapes and long walks.",
        avatar = "file:///android_asset/photos/1.jpg", followers = 17290)
    private val posts = List(18) { Post("frame$it", Media(artwork = it), "After the rain", createdAt = now,
        likes = 880, views = 6000) }
    private val state = mutableStateOf(InitialState.create(now).copy(profileCreated = true,
        profile = profile, posts = posts, draft = CreationDraft(stage = "editor", media = Media(artwork = 4))))


    private fun launch(scale: Float = 1f) {
        ui.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(1f, scale)
            ) {
                InstaTheme(state.value.settings.darkMode) {
                MediaProvider {
                    InstaApp(state.value, { state.value = StateReducer.reduce(state.value, it, now, "new") })
                }
                }
            }
        }
    }

    private fun capture(name: String) {
        ui.waitForIdle()
        repeat(10) {
            ui.runOnIdle {
                val root = ui.activity.window.decorView
                val preview = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(preview))
                preview.recycle()
            }
            Thread.sleep(60) // Coil starts a request on the first draw, then decodes off-thread.
            ui.mainClock.advanceTimeBy(100)
        }
        ui.runOnIdle {
            val root = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val dir = File("build/studio").apply { mkdirs() }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun contactSheet() {
        launch()
        ui.onNodeWithText(profile.username).assertIsDisplayed()
        capture("profile")
        ui.onNodeWithContentDescription("create").performClick()
        ui.onNodeWithTag("captionInput").performTextInput("Blue hour")
        capture("editor")
        ui.onNodeWithTag("publishButton").performClick()
        ui.runOnIdle { assertEquals("Blue hour", state.value.posts.first().caption) }
        capture("published")
        ui.onNodeWithTag("grid-new").assertIsDisplayed().performClick()
        capture("detail")
        ui.onAllNodesWithContentDescription("Like post").onFirst().performClick()
        ui.onAllNodesWithContentDescription("Open comments").onFirst().performClick()
        ui.onNodeWithTag("commentInput").performTextInput("What a night")
        ui.onNodeWithContentDescription("Post comment").performClick()
        ui.runOnIdle {
            val post = state.value.posts.first()
            assertTrue(post.liked)
            assertEquals("What a night", post.comments.single().text)
        }
    }

    @Test @Config(qualifiers = "w360dp-h740dp-mdpi")
    fun compactLightAndBackDuringOpen() {
        state.value = state.value.copy(settings = state.value.settings.copy(darkMode = false))
        launch()
        capture("light")
        ui.mainClock.autoAdvance = false
        ui.onNodeWithTag("grid-frame1").performClick()
        ui.mainClock.advanceTimeBy(64)
        ui.runOnIdle {
            assertEquals("frame1", state.value.session.openPostId)
            ui.activity.onBackPressedDispatcher.onBackPressed()
        }
        ui.mainClock.autoAdvance = true
        ui.onNodeWithTag("grid-frame1").assertIsDisplayed()
        ui.runOnIdle { assertNull(state.value.session.openPostId) }
        ui.onNodeWithContentDescription("Saved").performClick()
        ui.onNodeWithText("Nothing saved yet").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w360dp-h780dp-mdpi")
    fun emptyLargeTextAndSharePreview() {
        state.value = state.value.copy(posts = emptyList(), profile = Profile("kaye", "Kaye"))
        launch(1.4f)
        capture("empty")
        ui.onNodeWithText("Share profile").performClick()
        ui.onNodeWithText("Copy text").assertIsDisplayed()
        ui.onNodeWithText("Cancel").performClick()
        ui.onNodeWithContentDescription("Activity").performClick()
        ui.onNodeWithText("Your activity starts here").assertIsDisplayed()
    }

    @Test fun rapidTogglesAndDraftRecovery() {
        launch()
        ui.onNodeWithContentDescription("create").performClick()
        ui.onNodeWithTag("captionInput").performTextInput("Still editing")
        ui.runOnIdle { state.value = InitialState.migrate(state.value) }
        ui.onNodeWithContentDescription("create").performClick()
        ui.onNodeWithTag("captionInput").assertTextContains("Still editing")
        ui.onNodeWithContentDescription("Close creation").performClick()
        ui.onNodeWithTag("grid-frame0").performClick()
        repeat(3) {
            ui.onAllNodesWithContentDescription("Like post").onFirst().performClick()
            ui.onAllNodesWithContentDescription("Save post").onFirst().performClick()
        }
        ui.runOnIdle {
            assertEquals(881L, state.value.posts.first().likes)
            assertTrue(state.value.posts.first().saved)
            ui.activity.onBackPressedDispatcher.onBackPressed()
        }
        ui.onNodeWithContentDescription("Saved").performClick()
        ui.onNodeWithTag("grid-frame0").assertIsDisplayed()
        ui.onNodeWithTag("grid-frame1").assertDoesNotExist()
    }
}
