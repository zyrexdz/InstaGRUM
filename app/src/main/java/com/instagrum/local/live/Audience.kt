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

private const val CHUNK_SIZE = 50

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
    // Collect while requests run, but keep only one bounded batch, never a backlog.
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
            val eligible = live.audience.take(live.viewers.coerceAtLeast(0)).filterNot { it.person.id in muted() }
                .shuffled().sortedBy { (if (it.person.id in recentViewers) 2 else 0) + (if (it.talkative) 0 else 1) }
            if (eligible.isEmpty()) continue
            val requested = targetCommentCount(live.viewers)
            val target = if (words.isBlank()) requested.coerceAtMost(80) else requested
            val selected = if (target <= eligible.size || live.viewers < 300) eligible.take(target)
            else List(target) { index -> eligible[index % eligible.size] }
            nextAt = now() + interval
            val currentScene = if (words.isBlank()) sceneCue else scene
            // Generate up to 50 lines per request in parallel so one phrase can fill a busy chat quickly.
            val chunks = selected.chunked(CHUNK_SIZE)
            val results = coroutineScope {
                chunks.map { chunk ->
                    async {
                        val styles = chunk.map { voices[it.person.id.hashCode().mod(voices.size)] }
                        generate(words, currentScene, previous, styles)
                    }
                }.awaitAll()
            }
            val lines = results.flatMapIndexed { index, chunkLines ->
                chunks[index].zip(chunkLines).map { (viewer, line) -> viewer.person.id to line }
            }
            require(lines.isNotEmpty())
            val cue = if (words.isNotBlank()) words else sceneCue
            val posted = ArrayList<Action.AudienceReply>()
            val seenBatch = HashSet<String>()
            val recentChat = room().chat.takeLast(300).map { it.text.lowercase() }
            for ((viewerId, raw) in lines) {
                val line = raw.trim()
                val key = line.lowercase()
                if (viewerId in muted() || line.isBlank() || !seenBatch.add(key) || key in recentChat ||
                    recentLines.any { it.equals(line, true) }) continue
                posted.add(Action.AudienceReply(live.id, viewerId, line))
                recentLines.addLast(line)
                while (recentLines.size > 40) recentLines.removeFirst()
            }
            if (posted.isNotEmpty()) {
                post(posted)
                recentViewers = posted.map { it.viewerId }.distinct().takeLast(24)
            }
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
