package com.instagrum.local.data

import com.instagrum.local.model.AppState
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class UnsupportedSnapshotVersion(version: Int) :
    IllegalStateException("Snapshot version $version requires a newer InstaGRUM. Your data has not been overwritten.")

@OptIn(ExperimentalSerializationApi::class)
class SnapshotStore(private val directory: File) {
    private companion object {
        const val CURRENT = 2
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    }

    private val file = File(directory, "instagrum-local-state.json")
    private val backup = File(directory, "instagrum-local-state.backup.json")
    private var validated: Pair<Long, Long>? = null
    private fun stamp() = file.length() to file.lastModified()

    private fun decode(candidate: File): AppState {
        val state = candidate.inputStream().buffered().use { json.decodeFromStream<AppState>(it) }
        if (state.schemaVersion > CURRENT) throw UnsupportedSnapshotVersion(state.schemaVersion)
        if (candidate == file) validated = stamp()
        return state
    }

    @Synchronized
    internal fun forEachGeneration(visit: (AppState) -> Unit) {
        check(file.isFile || backup.isFile)
        for (candidate in listOf(file, backup)) if (candidate.exists()) visit(decode(candidate))
    }

    @Synchronized
    fun load(): AppState? {
        if (!file.exists() && !backup.exists()) {
            // A power loss during the first save can leave only a fully written staging file.
            val staged = File(directory, "instagrum-local-state.tmp")
            if (!staged.isFile) return null
            val recovered = decode(staged)
            replace(staged, file)
            validated = stamp()
            return recovered
        }
        validated = null
        var failure: Exception? = null
        for (candidate in listOf(file, backup)) {
            if (!candidate.exists()) continue
            try {
                return decode(candidate)
            } catch (error: UnsupportedSnapshotVersion) {
                throw error
            } catch (error: Exception) {
                failure = error
            }
        }
        throw IllegalStateException("Your saved data could not be read. It has not been overwritten.", failure)
    }

    private fun replace(source: File, destination: File) {
        try {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Synchronized
    fun save(state: AppState) {
        check(state.schemaVersion <= CURRENT)
        check(directory.isDirectory || directory.mkdirs()) { "Account storage unavailable." }
        val temporary = File(directory, "instagrum-local-state.tmp")
        val rotate = File(directory, "instagrum-backup.tmp")
        try {
            if (file.exists() && validated != stamp()) load()
            val reserve = if (file.isFile) file.length() * 2 else 0L
            val available = directory.usableSpace
            check(available == 0L || available > reserve + 512 * 1024) {
                "Not enough space to save safely. Free some storage and retry."
            }
            FileOutputStream(temporary).use { stream ->
                val buffered = stream.buffered(65536)
                json.encodeToStream(state, buffered)
                buffered.flush()
                stream.fd.sync()
            }
            // Do not rotate a damaged primary over the last good fallback.
            if (file.exists() && validated == stamp()) {
                FileOutputStream(rotate).use { output ->
                    file.inputStream().use { it.copyTo(output, 65536) }
                    output.fd.sync()
                }
                replace(rotate, backup)
            }
            replace(temporary, file)
            validated = stamp()
        } finally {
            temporary.delete()
            rotate.delete()
        }
    }
}
