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
private const val CHUNK_SIZE = 40

internal fun targetCommentCount(viewers: Int): Int = when {
    viewers <= 0 -> 0
    viewers < 300 -> (2 + viewers / 100).coerceIn(2, 4)
    else -> (viewers / 180).coerceIn(6, 300)
}

internal suspend fun audienceLoop(
    speech: Flow<String>,
    room: () -> LiveSession,
    muted: () -> Set<String>,
    now: () -> Long,
    interval: Long,
    generate: suspend (speech: String, scene: String, previous: String, styles: List<String>) -> List<String>,
    post: (List<Action.AudienceReply>) -> Unit,
    visionModel: String = "",
    capture: suspend () -> ByteArray? = { null },
    observe: suspend (ByteArray) -> String = { "" },
    canCapture: () -> Boolean = { false },
    onVisionError: (Throwable) -> Unit = {},
    onSpeechCue: (String) -> Unit = {},
): Unit = coroutineScope {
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
            onSpeechCue(words)
            if (room().viewers > 0) {
                batch.add(words, now())
                speechDirty = true
                ready.trySend(Unit)
            }
        }
        ready.close()
    }
    val visionJob = if (visionModel.isNotBlank()) launch {
        val silence = 10_000L
        val refresh = if (interval >= 15_000L) 30_000L else 18_000L
        var lastObservationAt = Long.MIN_VALUE / 2
        while (isActive) {
            delay(400)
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
        var recentViewers = emptyList<String>()
        val recentLines = ArrayDeque<String>()
        for (signal in ready) {
            // Only a tiny debounce so short phrase fragments merge; never wait for the token interval.
            delay(120L)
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
            val eligible = live.audience.take(live.viewers.coerceAtLeast(0)).filterNot { it.person.id in muted() }
                .shuffled().sortedBy { (if (it.person.id in recentViewers) 2 else 0) + (if (it.talkative) 0 else 1) }
            if (eligible.isEmpty()) continue
            val requested = targetCommentCount(live.viewers)
            val target = if (words.isBlank()) requested.coerceAtMost(80) else requested
            val selected = if (target <= eligible.size || live.viewers < 300) eligible.take(target)
            else List(target) { index -> eligible[index % eligible.size] }
            val currentScene = if (words.isBlank()) sceneCue else scene
            val chunks = selected.chunked(CHUNK_SIZE)
            val lineChannel = Channel<Pair<String, String>>(Channel.UNLIMITED)
            val producers = chunks.map { chunk ->
                launch {
                    val styles = chunk.map { voices[it.person.id.hashCode().mod(voices.size)] }
                    val output = generate(words, currentScene, previous, styles)
                    for ((viewer, line) in chunk.zip(output)) lineChannel.send(viewer.person.id to line)
                }
            }
            val closer = launch {
                producers.joinAll()
                lineChannel.close()
            }
            val posted = ArrayList<Action.AudienceReply>()
            val pending = ArrayList<Action.AudienceReply>()
            val seenBatch = HashSet<String>()
            val busy = target > 50
            val batchSize = if (busy) 4 else 1
            var lastPostAt = now()
            val cue = if (words.isNotBlank()) words else sceneCue
            for ((viewerId, raw) in lineChannel) {
                val line = raw.trim()
                val key = line.lowercase()
                val recentChat = room().chat.takeLast(300).map { it.text.lowercase() }
                if (viewerId in muted() || line.isBlank() || !seenBatch.add(key) || key in recentChat ||
                    recentLines.any { it.equals(line, true) }) continue
                val reply = Action.AudienceReply(live.id, viewerId, line)
                pending.add(reply)
                posted.add(reply)
                recentLines.addLast(line)
                while (recentLines.size > 80) recentLines.removeFirst()
                if (pending.size >= batchSize || now() - lastPostAt >= if (busy) 180L else 850L) {
                    post(pending.toList()); pending.clear()
                    lastPostAt = now()
                    delay(if (busy) Random.nextLong(150, 230) else Random.nextLong(550, 1100))
                }
            }
            if (pending.isNotEmpty()) post(pending.toList())
            closer.join()
            if (posted.isNotEmpty()) recentViewers = posted.map { it.viewerId }.distinct().takeLast(24)
            previous = buildString {
                append("Last cue: ").append(cue.take(120))
                val avoid = posted.map { it.text }.takeLast(12)
                if (avoid.isNotEmpty()) {
                    append(" | Earlier comments not to repeat: ")
                    append(avoid.joinToString(" / ").take(360))
                }
            }
        }
    } finally {
        speechJob.cancel()
        visionJob?.cancel()
    }
}
