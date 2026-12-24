package com.instagrum.local.live

import com.instagrum.local.data.StateReducer
import com.instagrum.local.model.*
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import okio.Buffer
import com.instagrum.local.simulation.GrowthPresets
import com.instagrum.local.simulation.LivestreamEngine
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveAiTest {
    private val live = LiveSession("now", LiveConfig(), 0, viewers = 2,
        audience = listOf("one", "two").map { LiveViewer(FakePerson(it, it, it), 0.0, 90.0, true) })

    @Test fun providersAndBounds() {
        val claude = LiveAi(Provider.Claude, "test", "model", "https://invalid.example", true)
        val request = claude.request("x".repeat(500), "", listOf("chill"))
        assertEquals("api.anthropic.com", request.url.host)
        assertEquals("test", request.header("x-api-key"))
        val payload = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
        assertTrue(payload.contains("\"max_tokens\":4096"))
        assertTrue(payload.contains("\"stream\":false"))
        assertFalse(payload.contains("x".repeat(241)))
        assertEquals(listOf("red", "blue"), claude.parse("""{"content":[{"text":"red\nRED\nblue"}]}""", 2))
        val custom = LiveAi(Provider.Custom, "test", "model", "https://local.example/chat", false, "vision-model")
        val hub = LiveAi(Provider.Custom, "test", "model", "https://api.inferhub.dev/v1/chat/completions", false)
        val hubPayload = Buffer().also { hub.request("hi", "", listOf("chill")).body!!.writeTo(it) }.readUtf8()
        assertTrue(hubPayload.contains("\"reasoning_effort\":\"none\""))
        assertFalse(payload.contains("\"reasoning_effort\""))
        val vision = custom.visionRequest(byteArrayOf(1, 2, 3))
        val visionPayload = Buffer().also { vision.body!!.writeTo(it) }.readUtf8()
        assertTrue(visionPayload.contains("\"model\":\"vision-model\""))
        assertTrue(visionPayload.contains("data:image/jpeg;base64,AQID"))
        assertTrue(visionPayload.contains("\"stream\":false"))
        val claudeVision = LiveAi(Provider.Claude, "test", "model", "", true, "claude-vision")
        val claudePayload = Buffer().also { claudeVision.visionRequest(byteArrayOf(1)).body!!.writeTo(it) }.readUtf8()
        assertTrue(claudePayload.contains("\"type\":\"base64\""))
        assertTrue(claudePayload.contains("\"media_type\":\"image/jpeg\""))
        assertEquals("A dog is sitting on a blue sofa.",
            custom.parseVision("""{"choices":[{"message":{"content":"  A dog is sitting on a blue sofa. "}}]}"""))
        val badVision = assertThrows(ProviderFormat::class.java) {
            custom.parseVision("""{"choices":[{"message":{"content":""}}]}""")
        }
        assertTrue(badVision.reason.contains("empty"))
        assertEquals("Bearer test", custom.request("hi", "", listOf("chill")).header("Authorization"))
        assertEquals(listOf("red"), custom.parse("""{"choices":[{"message":{"content":"1. red\n2. blue"}}]}""", 1))
        assertEquals(listOf("hi", "there"), custom.parse(
            """{"choices":[{"message":{"content":[{"type":"text","text":"hi\nthere"}]}}]}""", 2))
        val reasoning = assertThrows(ProviderFormat::class.java) {
            custom.parse("""{"choices":[{"finish_reason":"length","message":{"content":null,"reasoning_content":"thinking"}}]}""", 2)
        }
        assertTrue(reasoning.reason.contains("finish: length"))
        val rejected = ProviderError(401, "invalid api key").userMessage("api.example")
        assertTrue(rejected.contains("API key") && rejected.contains("invalid api key"))
        assertTrue(SocketTimeoutException("timeout").userMessage("api.example").contains("timed out"))
        assertTrue(ProviderFormat("Provider returned a non-JSON response.").userMessage("api.example").contains("non-JSON"))
        assertFalse(LiveAi(Provider.Custom, "test", "model", "http://local.example/chat", false).valid)
        assertFalse(LiveAi(Provider.OpenAI, "", "model", "", false).valid)
    }

    @Test fun mergeAndThrottle() = runTest {
        val times = mutableListOf<Long>()
        val replies = mutableListOf<Action.AudienceReply>()
        val words = flow {
            emit("hello"); emit("hello"); emit("world")
            delay(2000); emit("again")
        }
        audienceLoop(words, { live }, { setOf("two") }, { currentTime }, 15000, { text, _, _, styles ->
            assertEquals(1, styles.size)
            times.add(currentTime)
            listOf(text)
        }, { replies.addAll(it) })
        assertEquals(listOf("hello world", "again"), replies.map { it.text })
        assertTrue(replies.all { it.viewerId == "one" })
        assertTrue(times.isNotEmpty())
    }

    @Test fun quietAndEmptyRoomsCostNothing() = runTest {
        for (count in 0..1) audienceLoop(flowOf(if (count == 0) "hello" else " "),
            { live.copy(viewers = count) }, { emptySet() }, { currentTime }, 6000,
            { _, _, _, _ -> error("unexpected request") }, { error("unexpected output") })
    }

    @Test fun disableCancelsInFlightBatch() = runTest {
        var started = false
        val job = launch {
            audienceLoop(flowOf("hello"), { live }, { emptySet() }, { currentTime }, 6000,
                { _, _, _, _ -> started = true; delay(2000); listOf("hi") }, { error("unexpected reply") })
        }
        advanceTimeBy(1000)
        assertTrue(started)
        job.cancelAndJoin()
    }

    @Test fun busyRoomGeneratesOneLargeParallelBatch() = runTest {
        val audience = List(30) { i -> LiveViewer(FakePerson("$i", "viewer$i", "Viewer $i"), 0.0, 90.0, true) }
        val crowd = live.copy(viewers = 40_000, audience = audience)
        val speech = MutableSharedFlow<String>()
        var calls = 0
        var lineNumber = 0
        val bursts = mutableListOf<List<Action.AudienceReply>>()
        val job = launch {
            audienceLoop(
                speech = speech,
                room = { crowd },
                muted = { emptySet() },
                now = { currentTime },
                interval = 6000,
                generate = { _, _, _, styles ->
                    calls++
                    List(styles.size) { "unique chat line ${lineNumber++}" }
                },
                post = { bursts.add(it) },
            )
        }
        advanceTimeBy(100)
        speech.emit("look at this")
        advanceTimeBy(25_000)
        runCurrent()
        val target = targetCommentCount(40_000)
        assertTrue(target in 100..300)
        assertTrue("multiple parallel chunks", calls >= 5)
        assertTrue("messages arrive in continuous batches", bursts.size >= 10)
        val all = bursts.flatten()
        assertEquals(target, all.size)
        assertTrue(all.map { it.text }.toSet().size == target)
        job.cancelAndJoin()
    }

    @Test fun batchReducerKeepsLargeBurstAndRejectsStrangers() {
        val state = AppState(activeLive = live)
        val replies = (0 until 300).map { Action.AudienceReply("now", if (it % 2 == 0) "one" else "two", "msg $it") }
        val updated = StateReducer.reduce(state, Action.AudienceReplies(replies + Action.AudienceReply("now", "stranger", "no")), 5, "batch")
        assertEquals(300, updated.activeLive!!.chat.size)
        assertEquals(300L, updated.activeLive!!.totalComments)
        assertTrue(updated.activeLive!!.chat.map { it.id }.toSet().size == 300)
    }

    @Test fun visionCommentsOnlyWhileQuiet() = runTest {
        val calls = mutableListOf<Pair<String, String>>()
        val replies = mutableListOf<Action.AudienceReply>()
        val speech = MutableSharedFlow<String>()
        val job = launch {
            audienceLoop(
                speech = speech,
                room = { live },
                muted = { emptySet() },
                now = { currentTime },
                interval = 15000,
                generate = { words, scene, _, styles ->
                    calls.add(words to scene)
                    List(styles.size) { "comment ${calls.size}-$it" }
                },
                post = { replies.addAll(it) },
                visionModel = "vision",
                capture = { byteArrayOf(1) },
                observe = { "A dog walks behind the host" },
                canCapture = { true },
            )
        }
        advanceTimeBy(10_000)
        runCurrent()
        assertTrue(calls.isEmpty())
        advanceTimeBy(10_000)
        runCurrent()
        assertEquals(1, calls.size)
        assertEquals("", calls.first().first)
        assertEquals("A dog walks behind the host", calls.first().second)
        assertTrue(replies.isNotEmpty())
        job.cancelAndJoin()
    }

    @Test fun speechTakesPriorityAndPassesSceneContext() = runTest {
        val speech = MutableSharedFlow<String>()
        val calls = mutableListOf<Pair<String, String>>()
        val job = launch {
            audienceLoop(
                speech = speech,
                room = { live },
                muted = { emptySet() },
                now = { currentTime },
                interval = 6000,
                generate = { words, scene, _, styles ->
                    calls.add(words to scene)
                    List(styles.size) { "line ${calls.size}-$it" }
                },
                post = {},
                visionModel = "vision",
                capture = { byteArrayOf(1) },
                observe = { "A person waves at the camera" },
                canCapture = { true },
            )
        }
        advanceTimeBy(15_000)
        runCurrent()
        assertTrue(calls.any { it.first == "" && it.second.isNotBlank() })
        speech.emit("look at this jacket")
        advanceTimeBy(20_000)
        runCurrent()
        assertTrue(calls.any { it.first == "look at this jacket" })
        assertTrue("scene context is attached to speech comments", calls.first { it.first == "look at this jacket" }.second.isNotBlank())
        job.cancelAndJoin()
    }

    @Test fun visionFailureReportsAndLeavesVoiceRunning() = runTest {
        var reported: Throwable? = null
        val speech = MutableSharedFlow<String>()
        val calls = mutableListOf<String>()
        val job = launch {
            audienceLoop(
                speech = speech,
                room = { live },
                muted = { emptySet() },
                now = { currentTime },
                interval = 15000,
                generate = { words, _, _, styles -> calls.add(words); List(styles.size) { "line $it" } },
                post = {},
                visionModel = "vision",
                capture = { byteArrayOf(1) },
                observe = { throw ProviderError(400, "bad vision model") },
                canCapture = { true },
                onVisionError = { reported = it },
            )
        }
        advanceTimeBy(13_000)
        runCurrent()
        assertTrue(reported is ProviderError)
        speech.emit("still works")
        advanceTimeBy(16_000)
        runCurrent()
        assertTrue(calls.contains("still works"))
        job.cancelAndJoin()
    }

    @Test fun engineSuppressesLocalChatWhenAiOwnsComments() {
        val config = LiveConfig(durationMinutes = 5, startingViewers = 150, minViewers = 0, maxViewers = 200,
            commentsPerMinute = 180.0)
        val settings = GrowthPresets.settings(GrowthPreset.MEDIUM)
        var local = LiveSession("live", config, 0)
        var ai = local.copy(aiAudience = true)
        repeat(60) {
            local = LivestreamEngine.step(local, 1.0, settings, it * 1000L, accountFollowers = 10_000)
            ai = LivestreamEngine.step(ai, 1.0, settings, it * 1000L, accountFollowers = 10_000)
        }
        assertTrue(local.chat.isNotEmpty())
        assertTrue(ai.chat.isEmpty())
        assertEquals(0L, ai.totalComments)
        val viewer = FakePerson("x", "viewer", "Viewer")
        val withChat = live.copy(chat = listOf(
            Comment("old", viewer, "random local line", 1),
            Comment("mine", viewer, "host message", 2, own = true),
        ))
        val state = StateReducer.reduce(AppState(activeLive = withChat), Action.LiveAiMode(true), 1, "a")
        assertTrue(state.activeLive!!.aiAudience)
        assertEquals(listOf("host message"), state.activeLive!!.chat.map { it.text })
        assertFalse(StateReducer.reduce(state, Action.LiveAiMode(false), 2, "b").activeLive!!.aiAudience)
    }

    @Test fun repliesBelongToCurrentViewersOnly() {
        val state = AppState(activeLive = live)
        val reply = Action.AudienceReply("now", "two", "hey")
        assertEquals(state, StateReducer.reduce(state, reply.copy(liveId = "old"), 1, "a"))
        assertEquals(state, StateReducer.reduce(state, reply.copy(viewerId = "gone"), 1, "a"))
        val updated = StateReducer.reduce(state, reply, 1, "a").activeLive!!
        assertEquals(1L, updated.totalComments)
        assertEquals("two", updated.chat.single().person.id)
        assertFalse(updated.chat.single().own)
    }

    @Test fun growthCuesAndFollowerScaledBoost() {
        assertEquals("Giveaway", com.instagrum.local.simulation.LiveGrowth.detect("should I giveaway a PS5?")?.label)
        assertEquals("Live shared", com.instagrum.local.simulation.LiveGrowth.detect("I posted the live link on YouTube")?.label)
        assertEquals("Raid", com.instagrum.local.simulation.LiveGrowth.detect("another creator shared my live, raid time")?.label)
        val settings = GrowthPresets.settings(GrowthPreset.MEDIUM)
        val base = LiveSession("same", LiveConfig(durationMinutes = 5, maxViewers = 200_000), 0, seed = 42)
        var normal = base
        var boosted = base.copy(boostUntil = 210.0, boostDuration = 210.0, boostStrength = 2.4, boostLabel = "Giveaway")
        repeat(150) {
            normal = LivestreamEngine.step(normal, 1.0, settings, it * 1000L, accountFollowers = 50_000)
            boosted = LivestreamEngine.step(boosted, 1.0, settings, it * 1000L, accountFollowers = 50_000)
        }
        assertTrue(boosted.peakViewers > normal.peakViewers)
        val started = StateReducer.reduce(AppState(profile = AppState().profile.copy(followers = 50_000)),
            Action.StartLive(LiveConfig(title = "PS5 giveaway tonight")), 0, "live")
        assertEquals("Giveaway", started.activeLive!!.boostLabel)
        val neutral = StateReducer.reduce(AppState(), Action.StartLive(LiveConfig(title = "Morning chat")), 0, "live")
        assertEquals("", neutral.activeLive!!.boostLabel)
        val cued = StateReducer.reduce(neutral, Action.LiveCue("I shared the link on YouTube"), 1000, "cue")
        assertEquals("Live shared", cued.activeLive!!.boostLabel)
    }

    @Test fun aiPostScoringAndViralSeed() {
        val ai = LiveAi(Provider.Custom, "test", "model", "https://local.example/chat", true)
        val result = ai.parsePostResult("""{"choices":[{"message":{"content":"{\"appeal\":91,\"likes\":5000,\"comments\":40,\"views\":90000,\"commentLines\":[\"this is huge\",\"when is it out?\"]}"}}]}""", 1000)
        assertEquals(91, result.viralPotential)
        assertTrue(result.likes <= 630)
        assertEquals(listOf("this is huge", "when is it out?"), result.sampleComments)
        val state = StateReducer.reduce(AppState(profile = AppState().profile.copy(followers = 1000)),
            Action.CreatePost(Media(artwork = 1), "Big announcement", "", result.likes, result.comments.toLong(), result.views,
                result.viralPotential, aiComments = result.sampleComments, aiManaged = true), 10, "post")
        val post = state.posts.single()
        assertEquals(2, post.comments.size)
        assertEquals("this is huge", post.comments.first().text)
        assertTrue(state.engine.events.any { it.postId == post.id })
        val second = StateReducer.reduce(state, Action.CreatePost(Media(artwork = 2), "Another huge post", "", 100, 5, 500, 95, aiManaged = true), 20, "post2")
        assertFalse(second.engine.events.any { it.postId == second.posts.first().id })
    }
}
