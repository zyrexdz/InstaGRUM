package com.instagrum.local.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
        frame(name)
    }

    private fun frame(name: String) {
        ui.runOnIdle {
            val root = ui.activity.window.decorView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val dir = File("build/studio").apply { mkdirs() }
            if (name == "live-small" || name == "live") {
                // A destination mask used to punch a transparent stripe through the preview.
                for (y in 0 until bitmap.height) {
                    assertEquals("Live background alpha at y=$y", 255, bitmap.getPixel(bitmap.width / 2, y) ushr 24)
                }
            }
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun dashboardFeedAndMessages() {
        launch()
        ui.onNodeWithText("Professional dashboard").performClick()
        ui.onNodeWithText("Performance").performClick()
        capture("dashboard")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Home").performClick()
        capture("feed")
        ui.onAllNodesWithContentDescription("Like photo").onFirst().performClick()
        ui.onNodeWithContentDescription("Unlike photo").assertIsDisplayed()
        ui.onNodeWithContentDescription("Messages").performClick()
        capture("messages")
        val peer = com.instagrum.local.simulation.creators.first()
        ui.onAllNodesWithText(peer.username).onFirst().performClick()
        ui.onNodeWithTag("dmText").performTextInput("Hello")
        ui.onNodeWithContentDescription("Send message").performClick()
        ui.runOnIdle {
            assertEquals("Hello", state.value.community.mail.single().text)
            state.value = com.instagrum.local.simulation.SimulationEngine.step(state.value, 10.0, now + 10000L)
            assertFalse(state.value.community.mail.last().own)
        }
        capture("thread")
    }

    @Test fun galleryPermissionsMatchAndroidVersion() {
        val prefix = "android.permission."
        assertEquals(listOf(prefix + "READ_EXTERNAL_STORAGE"), galleryPermissions(32).toList())
        val photos = listOf(prefix + "READ_MEDIA_IMAGES", prefix + "READ_MEDIA_VIDEO")
        assertEquals(photos, galleryPermissions(33).toList())
        assertEquals(photos + (prefix + "READ_MEDIA_VISUAL_USER_SELECTED"), galleryPermissions(34).toList())
    }

    @Test fun recentsAndPublishOptions() {
        state.value = state.value.copy(draft = CreationDraft())
        launch()
        ui.onNodeWithContentDescription("create").performClick()
        ui.onNodeWithText("Allow gallery access").assertIsDisplayed().assertHasClickAction()
        ui.onNodeWithText("Select").assertIsDisplayed().assertHasClickAction()
        capture("recents")
        ui.onNodeWithContentDescription("Recent media 2").performClick()
        ui.onNodeWithText("Next").performClick()
        ui.onNodeWithText("Downtown").performClick()
        ui.onNodeWithText("Add AI label").performScrollTo()
        ui.onNodeWithText("Post only to profile").performScrollTo().performClick()
        ui.onNodeWithText("More options").performScrollTo()
        capture("options")
        ui.onNodeWithTag("publishButton").performClick()
        ui.runOnIdle {
            val post = state.value.posts.first()
            assertEquals(posts[1].media, post.media)
            assertEquals("Downtown", post.location)
            assertTrue(post.publishing!!.profileOnly)
        }
    }

    @Test fun addAccountBackNeverLeavesCurrentProfile() {
        val existing = state.value.copy(accounts = listOf(AccountSummary("default", profile.username, profile.displayName)))
        state.value = existing
        launch()
        ui.onNodeWithContentDescription("Switch account").performClick()
        ui.onNodeWithText("Add account", substring = true).performClick()
        capture("add-account")
        ui.onNodeWithTag("setupUsername").assertIsDisplayed().performTextInput("second.profile")
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText(profile.username).assertIsDisplayed()
        ui.runOnIdle {
            assertEquals(existing.posts, state.value.posts)
            assertEquals(existing.profile, state.value.profile)
            assertEquals(existing.draft, state.value.draft)
            assertEquals(existing.accounts, state.value.accounts)
        }
    }

    private fun openPopularPhoto(scale: Float = 1f) {
        val photo = posts.first().copy(likes = 49_700, commentCount = 18, views = 180_000,
            liked = true, sampledLikers = com.instagrum.local.simulation.creators.take(3))
        state.value = state.value.copy(posts = listOf(photo))
        launch(scale)
        ui.onNodeWithTag("grid-frame0").performClick()
    }

    @Test fun postMetricsStayAligned() {
        openPopularPhoto()
        capture("post-metrics")
        val buttons = listOf("Like post", "Open comments", "Send post", "Save post").map {
            ui.onNodeWithContentDescription(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        val insights = ui.onNodeWithText("View insights").assertIsDisplayed()
        assertTrue("Insights above actions", insights.fetchSemanticsNode().boundsInRoot.bottom <= buttons.first().top)
        buttons.forEach {
            assertEquals(buttons.first().center.y, it.center.y, 1f)
            assertTrue(it.width >= 48 && it.height >= 48)
        }
        buttons.zipWithNext().forEach { (left, right) -> assertTrue(left.right <= right.left) }
        listOf("49.7K", "18").forEachIndexed { i, value ->
            val count = ui.onNodeWithText(value, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            assertEquals(buttons[i].center.y, count.center.y, 1f)
        }
        insights.performClick()
        ui.onNodeWithText("Post insights").assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w360dp-h780dp-mdpi")
    fun postMetricsAtLargeType() {
        state.value = state.value.copy(settings = state.value.settings.copy(darkMode = false))
        openPopularPhoto(1.3f)
        capture("post-large-type")
        ui.onNodeWithContentDescription("Save post").assertIsDisplayed().performClick()
        ui.runOnIdle { assertTrue(state.value.posts.single().saved) }
        ui.onNodeWithContentDescription("Open comments").performClick()
        ui.onNodeWithTag("commentInput").assertIsDisplayed()
    }

    @Test fun batteryModesAreExclusive() {
        val app = ui.activity.applicationContext
        if (runCatching { androidx.work.WorkManager.getInstance(app) }.isFailure) {
            androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        }
        launch()
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithTag("settingsList").performScrollToNode(hasText("Balanced"))
        ui.onNodeWithText("Balanced").assertIsSelected()
        ui.onNodeWithText("Battery saver").performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithText("Balanced").assertIsNotSelected()
        ui.onNodeWithText("Real-time").performScrollTo().assertIsDisplayed()
        capture("battery")
        ui.onNodeWithText("Balanced").performClick().assertIsSelected()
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

    private fun startBroadcast(scale: Float = 1f) {
        val names = listOf("june.moves", "cloud.lee", "jessb", "rafaelsoto", "kali_w")
        val lines = listOf("Just made it!", "Where is this?", "That light 😍", "Hello from Madrid", "Can we see the other side?")
        val people = names.mapIndexed { i, name -> FakePerson(name, name, name, "file:///android_asset/avatars/$i.jpg") }
        val config = LiveConfig(title = "Blue hour walk", thumbnail = Media(path = "file:///android_asset/photos/4.jpg"))
        val live = LiveSession("demo", config, now, elapsedSeconds = 72.0, viewers = 247, peakViewers = 284,
            likes = 89, totalComments = 17, newFollowers = 6,
            chat = people.mapIndexed { i, p -> Comment("row$i", p, lines[i], now) },
            audience = people.map { LiveViewer(it, 1.0, 400.0, true) })
        state.value = state.value.copy(activeLive = live, session = UiSession(screen = "live"))
        launch(scale)
    }

    @Test fun storyActionsAndReactions() {
        val viewer = FakePerson("1", "tony", "Tony", "file:///android_asset/avatars/1.jpg")
        val story = Story("story", Media(artwork = 4), createdAt = now, expiresAt = now + 86400000,
            views = 1, viewers = listOf(StoryVisit(viewer, now, "❤️")))
        state.value = state.value.copy(stories = listOf(story), session = UiSession(openStoryId = story.id))
        ui.mainClock.autoAdvance = false
        try {
            launch()
            ui.mainClock.advanceTimeBy(200)
            capture("story")
            ui.onNodeWithText("More").assertIsDisplayed()
            ui.onNodeWithText("Mention").performClick()
            ui.mainClock.advanceTimeBy(300)
            ui.mainClock.autoAdvance = true
            ui.onNode(hasSetTextAction()).performTextInput("tony")
            ui.mainClock.autoAdvance = false
            ui.mainClock.advanceTimeBy(300)
            ui.onNodeWithText("Add mention").performClick()
            ui.mainClock.advanceTimeBy(300)
            ui.onNodeWithText("@tony").assertIsDisplayed()
            ui.onNodeWithContentDescription("Story insights").assertIsDisplayed()
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun storyNextNavigationDoesNotCrash() {
        val first = Story("s1", Media(artwork = 2), "first", createdAt = now - 1000, expiresAt = now + 86400000)
        val second = Story("s2", Media(artwork = 3), "second", createdAt = now - 500, expiresAt = now + 86400000)
        state.value = state.value.copy(stories = listOf(first, second), session = UiSession(openStoryId = "s1"))
        ui.mainClock.autoAdvance = false
        try {
            launch()
            ui.mainClock.advanceTimeBy(300)
            ui.onNodeWithTag("storyGestures").performTouchInput { click(center) }
            ui.mainClock.advanceTimeBy(300)
            ui.waitForIdle()
            assertEquals("s2", state.value.session.openStoryId)
            ui.onNodeWithText("second").assertExists()
        } finally { ui.mainClock.autoAdvance = true }
    }

    @Test fun reactionBadge() {
        val viewer = FakePerson("1", "tony", "Tony", "file:///android_asset/avatars/1.jpg")
        val story = Story("story", Media(artwork = 4), createdAt = now, expiresAt = now + 86400000,
            views = 1, viewers = listOf(StoryVisit(viewer, now, "❤️")))
        ui.setContent { InstaTheme(true) { MediaProvider {
            StoryInsightsPanel(state.value.copy(stories = listOf(story)), story.id, {}, {})
        } } }
        ui.onNodeWithText("Who viewed your story").assertIsDisplayed()
        ui.onNodeWithContentDescription("Liked story").assertIsDisplayed()
    }

    @Test fun aiSettings() {
        startBroadcast()
        val tool = ui.onNodeWithContentDescription("AI audience")
        tool.performClick()
        ui.onNodeWithText("Turn on AI").assertIsNotEnabled()
        ui.onNodeWithText("Claude").assertIsDisplayed()
        ui.onNodeWithText("OpenAI").performClick()
        ui.onNodeWithText("gpt-4o-mini").assertIsDisplayed()
        ui.onNodeWithText("Custom").performClick()
        ui.onNodeWithText("OpenAI-compatible HTTPS URL").assertIsDisplayed()
        ui.onNodeWithText("Vision model (optional)").assertExists()
    }

    @Test fun visionFrameIsCompressedJpegUnder768() {
        val file = File(ui.activity.cacheDir, "vision-frame-test.jpg")
        val source = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(40, 120, 200))
        }
        file.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        source.recycle()
        val bytes = compressVisionFrame(file)
        assertNotNull(bytes)
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes!!, 0, bytes.size, opts)
        assertTrue(opts.outWidth in 1..768 && opts.outHeight in 1..768)
        assertEquals(768, maxOf(opts.outWidth, opts.outHeight))
        assertTrue(bytes.size < 200_000)
        file.delete()
    }

    @Test fun discoverLocalPostsAndActivity() {
        val people = listOf("cam.j", "mo.santos", "rita_l", "andrew.sun", "kaye99", "liz.dong").mapIndexed { i, name ->
            FakePerson(name, name, name, "file:///android_asset/avatars/$i.jpg")
        }
        val events = people.mapIndexed { i, actor ->
            val kind = listOf(InteractionKind.LIKE, InteractionKind.COMMENT, InteractionKind.FOLLOW)[i % 3]
            SocialActivity("event$i", kind, actor, now - i * 40000000L,
                if (kind == InteractionKind.FOLLOW) null else posts[i].id, text = "What a view!", read = i > 1)
        }
        state.value = state.value.copy(posts = posts.mapIndexed { index, post ->
            if (index == 3) post.copy(caption = "Quiet roads") else post
        }, people = people, activity = events)
        launch()
        ui.onNodeWithContentDescription("Search").performClick()
        capture("explore")
        ui.onNodeWithTag("localSearch").performTextInput("roads")
        ui.onNodeWithTag("grid-frame0").assertDoesNotExist()
        ui.onNodeWithTag("grid-frame3").assertIsDisplayed().performClick()
        ui.runOnIdle {
            assertEquals("frame3", state.value.session.openPostId)
            ui.activity.onBackPressedDispatcher.onBackPressed()
        }
        ui.onNodeWithTag("localSearch").assertTextContains("roads")
        ui.onNodeWithContentDescription("Clear search").performClick()
        ui.onNodeWithText("Accounts").performClick()
        ui.onNodeWithTag("localSearch").performTextInput("santos")
        ui.onAllNodesWithText("mo.santos").onFirst().assertIsDisplayed()
        ui.onNodeWithContentDescription("Activity").performClick()
        capture("activity")
        ui.onNodeWithText("Comments").performClick()
        ui.onAllNodesWithText("commented:", substring = true).assertCountEquals(2)
        ui.onNodeWithText("Follow back").assertDoesNotExist()
        ui.onNodeWithText("Mark read").performClick()
        ui.runOnIdle { assertTrue(state.value.activity.all { it.read }) }
    }

    @Test fun liveCountdownIsCancelableAndDoesNotStartEarly() {
        state.value = state.value.copy(draft = CreationDraft(mode = 2, stage = "editor", media = Media(artwork = 4)))
        launch()
        ui.onNodeWithContentDescription("create").performClick()
        ui.onNodeWithTag("startLiveButton").performClick()
        ui.onNodeWithText("Going live in").assertIsDisplayed()
        capture("countdown")
        ui.onNodeWithText("Cancel").performClick()
        ui.mainClock.advanceTimeBy(3200)
        ui.runOnIdle { assertNull(state.value.activeLive) }
        ui.onNodeWithTag("startLiveButton").performClick()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.mainClock.advanceTimeBy(3200)
        ui.runOnIdle { assertNull(state.value.activeLive) }
        ui.onNodeWithTag("startLiveButton").performClick()
        ui.mainClock.advanceTimeBy(2600)
        ui.runOnIdle { assertNull(state.value.activeLive) }
        ui.mainClock.advanceTimeBy(500)
        ui.runOnIdle { assertNotNull(state.value.activeLive) }
    }

    @Test fun liveHost() {
        startBroadcast()
        capture("live")
        ui.mainClock.autoAdvance = false
        try {
            ui.runOnIdle {
                val session = state.value.activeLive!!
                state.value = state.value.copy(activeLive = session.copy(likes = 93, viewers = 249))
            }
            ui.waitForIdle()
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            ui.mainClock.advanceTimeBy(576)
            ui.onNodeWithContentDescription("249", useUnmergedTree = true).assertExists()
            frame("live-reactions")
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithText("Where is this?").assertIsDisplayed().performClick()
        ui.onNodeWithText("Pin comment").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("Unpin comment").assertIsDisplayed()
        ui.onNodeWithTag("liveComment").performTextInput("Right by the river")
        ui.onNodeWithContentDescription("Send live comment").performClick()
        ui.onNodeWithText("Right by the river").assertIsDisplayed()
        ui.onNodeWithContentDescription("Hype the room").performClick()
        ui.onNodeWithContentDescription("Stop hype").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("Like livestream").performClick()
        ui.runOnIdle {
            val live = state.value.activeLive!!
            assertEquals(18L, live.totalComments)
            assertEquals(94L, live.likes)
            assertEquals(0.0, live.hypeUntil, 0.0)
        }
        ui.onNodeWithContentDescription("End livestream").performClick()
        frame("live-end")
        ui.onNodeWithText("Cancel").assertIsDisplayed().performClick()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("End now").assertIsDisplayed().performClick()
        ui.runOnIdle {
            assertNull(state.value.activeLive)
            assertEquals(94L, state.value.liveHistory.single().likes)
        }
        ui.onNodeWithText("Live video ended").assertIsDisplayed()
        capture("ended")
        ui.onNodeWithText("View live history").performClick()
        ui.onNodeWithText("Live history").assertIsDisplayed()
        ui.onNodeWithText("Blue hour walk").assertIsDisplayed()
        ui.onNodeWithText("New followers").assertIsDisplayed()
        capture("live-recap")
    }

    @Test @Config(qualifiers = "w360dp-h680dp-mdpi")
    fun liveCompact() {
        startBroadcast(1.3f)
        ui.onNodeWithContentDescription("Toggle simulated microphone").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("Toggle camera").performClick()
        ui.onNodeWithContentDescription("Toggle camera").performClick()
        capture("live-small")
        ui.onNodeWithContentDescription("Viewers").assertIsDisplayed().performClick()
        ui.onNodeWithText("247 watching").assertIsDisplayed()
        ui.onNodeWithText("Showing a sample of current viewers").assertIsDisplayed()
    }
}
