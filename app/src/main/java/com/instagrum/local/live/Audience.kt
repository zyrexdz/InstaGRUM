package com.instagrum.local.live

import com.instagrum.local.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlin.random.Random

private val voices = listOf(
    "casual and funny", "curious", "light skeptic", "supportive friend", "distracted and random",
    "hype but specific", "deadpan", "chill regular", "asks quick questions", "makes short jokes",
)

internal suspend fun audienceLoop(
    speech: Flow<String>,
    room: () -> LiveSession,
    muted: () -> Set<String>,
    now: () -> Long,
    interval: Long,
    generate: suspend (speech: String, scene: String, previous: String, styles: List<String>) -> List<String>,
    post: (Action.AudienceReply) -> Unit,
    visionModel: String = "",
    capture: suspend () -> ByteArray? = { null },
    observe: suspend (ByteArray) -> String = { "" },
    canCapture: () -> Boolean = { false },
    onVisionError: (Throwable) -> Unit = {},
): Unit = coroutineScope {
    // Collect while a request runs, but keep only one bounded batch, never a backlog.
    val batch = SpeechBatch()
    val ready = Channel<Unit>(Channel.CONFLATED)
    val startedAt = now()
    var speechDirty = false
    var lastSpeechAt = startedAt
    var scene = ""
    var sceneDirty = false
    fun hasEligibleViewer(): Boolean {
        val current = room()
        return current.viewers > 0 && current.audience.take(current.viewers).any { it.person.id !in muted() }
    }
    val speechJob = launch {
        speech.collect { words ->
            lastSpeechAt = now()
            if (room().viewers > 0) {
                batch.add(words, now())
                speechDirty = true
                ready.trySend(Unit)
            }
        }
        ready.close()
    }
    val visionJob = if (visionModel.isNotBlank()) launch {
        val silence = 12_000L
        val refresh = if (interval >= 15_000L) 30_000L else 18_000L
        var lastObservationAt = Long.MIN_VALUE / 2
        while (isActive) {
            delay(500)
            val time = now()
            if (!canCapture() || !hasEligibleViewer() || speechDirty) continue
            if (time - maxOf(lastSpeechAt, startedAt) < silence) continue
            if (time - lastObservationAt < refresh) continue
            lastObservationAt = time
            val frame = capture() ?: continue
            val description = try {
                observe(frame).trim()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onVisionError(e)
                return@launch
            }
            if (description.isBlank() || now() - lastSpeechAt < silence || !canCapture()) continue
            if (!description.equals(scene, ignoreCase = true)) {
                scene = description
                sceneDirty = true
                ready.trySend(Unit)
            }
        }
    } else null
    try {
        var previous = ""
        var nextAt = 0L
        var recentViewers = emptyList<String>()
        val recentLines = ArrayDeque<String>()
        for (signal in ready) {
            delay(maxOf(550L, nextAt - now()))
            val words = if (speechDirty) {
                speechDirty = false
                batch.drain()
            } else ""
            if (words.isNotBlank()) sceneDirty = false
            val sceneCue = if (words.isBlank() && sceneDirty) {
                sceneDirty = false
                scene
            } else ""
            if (words.isBlank() && sceneCue.isBlank()) continue
            val live = room()
            val viewers = live.audience.take(live.viewers.coerceAtLeast(0)).filterNot { it.person.id in muted() }
                .shuffled().sortedBy { (if (it.person.id in recentViewers) 2 else 0) + (if (it.talkative) 0 else 1) }
                .take(Random.nextInt(2, 5))
            if (viewers.isEmpty()) continue
            val styles = viewers.map { voices[it.person.id.hashCode().mod(voices.size)] }
            nextAt = now() + interval
            val lines = generate(words, if (words.isBlank()) sceneCue else scene, previous, styles)
            require(lines.isNotEmpty())
            val cue = if (words.isNotBlank()) words else sceneCue
            previous = buildString {
                append("Last cue: ").append(cue.take(120))
                if (recentLines.isNotEmpty()) {
                    append(" | Earlier comments not to repeat: ")
                    append(recentLines.takeLast(6).joinToString(" / ").take(300))
                }
            }
            for ((viewer, line) in viewers.zip(lines)) {
                delay(Random.nextLong(380, 1350))
                val id = viewer.person.id
                if (id in muted() || room().chat.takeLast(25).any { it.text.equals(line, true) } ||
                    recentLines.any { it.equals(line, true) }) continue
                post(Action.AudienceReply(live.id, id, line))
                recentViewers = (recentViewers + id).takeLast(8)
                recentLines.addLast(line)
                while (recentLines.size > 12) recentLines.removeFirst()
            }
        }
    } finally {
        speechJob.cancel()
        visionJob?.cancel()
    }
}
