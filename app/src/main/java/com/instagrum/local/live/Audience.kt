package com.instagrum.local.live

import com.instagrum.local.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlin.random.Random

private val voices = listOf("dry wit", "curious", "supportive", "skeptical", "excited", "deadpan", "chill")

internal suspend fun audienceLoop(
    speech: Flow<String>,
    room: () -> LiveSession,
    muted: () -> Set<String>,
    now: () -> Long,
    interval: Long,
    generate: suspend (String, String, List<String>) -> List<String>,
    post: (Action.AudienceReply) -> Unit
): Unit = coroutineScope {
    // Collect while a request runs, but keep only one bounded batch, never a backlog.
    val batch = SpeechBatch()
    val ready = Channel<Unit>(Channel.CONFLATED)
    launch {
        speech.collect { words ->
            if (room().viewers > 0) {
                batch.add(words, now())
                ready.trySend(Unit)
            }
        }
        ready.close()
    }
    var previous = ""
    var nextAt = 0L
    var recent = emptyList<String>()
    for (signal in ready) {
        delay(maxOf(550L, nextAt - now()))
        val words = batch.drain()
        if (words.isBlank()) continue
        val live = room()
        val viewers = live.audience.take(live.viewers.coerceAtLeast(0)).filterNot { it.person.id in muted() }
            .shuffled().sortedBy { (if (it.person.id in recent) 2 else 0) + (if (it.talkative) 0 else 1) }
            .take(Random.nextInt(2, 5))
        if (viewers.isEmpty()) continue
        val styles = viewers.map { voices[it.person.id.hashCode().mod(voices.size)] }
        nextAt = now() + interval
        val lines = generate(words, previous, styles)
        require(lines.isNotEmpty())
        previous = words
        for ((viewer, line) in viewers.zip(lines)) {
            delay(Random.nextLong(380, 1350))
            val id = viewer.person.id
            if (id in muted() || room().chat.takeLast(25).any { it.text.equals(line, true) }) continue
            post(Action.AudienceReply(live.id, id, line))
            recent = (recent + id).takeLast(8)
        }
    }
}
