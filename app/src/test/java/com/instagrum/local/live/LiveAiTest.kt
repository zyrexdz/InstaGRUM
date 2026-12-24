package com.instagrum.local.live

import com.instagrum.local.data.StateReducer
import com.instagrum.local.model.*
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import okio.Buffer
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
        assertTrue(payload.contains("\"max_tokens\":2048"))
        assertTrue(payload.contains("\"stream\":false"))
        assertFalse(payload.contains("x".repeat(241)))
        assertEquals(listOf("red", "blue"), claude.parse("""{"content":[{"text":"red\nRED\nblue"}]}""", 2))
        val custom = LiveAi(Provider.Custom, "test", "model", "https://local.example/chat", false)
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
        audienceLoop(words, { live }, { setOf("two") }, { currentTime }, 15000, { text, _, styles ->
            assertEquals(1, styles.size)
            times.add(currentTime)
            listOf(text)
        }, replies::add)
        assertEquals(listOf("hello world", "again"), replies.map { it.text })
        assertTrue(replies.all { it.viewerId == "one" })
        assertTrue(times.last() - times.first() >= 15000)
    }

    @Test fun quietAndEmptyRoomsCostNothing() = runTest {
        for (count in 0..1) audienceLoop(flowOf(if (count == 0) "hello" else " "),
            { live.copy(viewers = count) }, { emptySet() }, { currentTime }, 6000,
            { _, _, _ -> error("unexpected request") }, { error("unexpected output") })
    }

    @Test fun disableCancelsInFlightBatch() = runTest {
        var started = false
        val job = launch {
            audienceLoop(flowOf("hello"), { live }, { emptySet() }, { currentTime }, 6000,
                { _, _, _ -> started = true; delay(2000); listOf("hi") }, { error("unexpected reply") })
        }
        advanceTimeBy(1000)
        assertTrue(started)
        job.cancelAndJoin()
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
}
