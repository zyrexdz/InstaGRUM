package com.instagrum.local.data

import android.content.Context
import android.net.Uri
import com.instagrum.local.model.*
import java.io.*
import java.util.UUID
import java.util.zip.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

/** A separate archive around v1. Never extract to an archive-supplied path. */
internal object PortableBackup {
    const val LIMIT = 1024L * 1024 * 1024
    private const val METADATA = 32L * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    private fun BackupPayload.mapFiles(transform: (String) -> String) = copy(accounts = accounts.map { account ->
        fun media(value: Media) = value.copy(path = transform(value.path))
        fun config(value: LiveConfig) = value.copy(thumbnail = media(value.thumbnail))
        fun session(value: LiveSession) = value.copy(config = config(value.config))
        val s = account.state
        account.copy(state = s.copy(
            profile = s.profile.copy(avatar = transform(s.profile.avatar)),
            posts = s.posts.map { it.copy(media = media(it.media)) },
            stories = s.stories.map { it.copy(media = media(it.media)) },
            liveHistory = s.liveHistory.map(::session), activeLive = s.activeLive?.let(::session),
            draft = s.draft.copy(media = media(s.draft.media), liveConfig = config(s.draft.liveConfig)),
            accounts = emptyList()
        ))
    })

    fun pack(context: Context, metadata: File, target: File) {
        require(metadata.length() <= METADATA)
        val root = File(context.filesDir, "media").canonicalFile
        val files = linkedMapOf<File, String>()
        val payload = json.decodeFromString<BackupPayload>(metadata.readText()).mapFiles { path ->
            if (path.isBlank() || path.startsWith("file:///android_asset/")) path else {
                val uri = Uri.parse(path)
                require(uri.scheme == "file") { "Some media is not stored locally." }
                val file = File(requireNotNull(uri.path)).canonicalFile
                require(file.parentFile == root && file.isFile) { "A local media file is missing. Use JSON for metadata only." }
                files.getOrPut(file) { "media/" + files.size }
            }
        }
        val bytes = json.encodeToString(payload).toByteArray()
        require(bytes.size <= METADATA && files.size <= 10000 && files.keys.sumOf { it.length() } + bytes.size <= LIMIT) { "Archive exceeds limits." }
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            zip.setLevel(1)
            zip.putNextEntry(ZipEntry("accounts.json")); zip.write(bytes); zip.closeEntry()
            files.forEach { (file, name) ->
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().use { it.copyTo(zip, 65536) }
                zip.closeEntry()
            }
        }
        require(target.length() <= LIMIT) { "Archive exceeds 1 GB." }
    }

    fun unpack(context: Context, source: File, metadata: File) {
        val root = File(context.filesDir, "media").apply { mkdirs() }
        val restored = mutableMapOf<String, File>()
        var total = 0L
        try {
            ZipFile(source).use { zip ->
                require(zip.size() in 1..10001)
                val manifest = requireNotNull(zip.getEntry("accounts.json")) { "No account data found." }
                require(manifest.size in 1..METADATA)
                val bytes = ByteArray(manifest.size.toInt())
                zip.getInputStream(manifest).use { DataInputStream(it).readFully(bytes) }
                val payload = json.decodeFromString<BackupPayload>(bytes.decodeToString()).mapFiles { path ->
                    if (path.isBlank() || path.startsWith("file:///android_asset/")) path else {
                        require(path.matches(Regex("media/[0-9]{1,5}"))) { "Invalid local media reference." }
                        val file = restored.getOrPut(path) {
                            val entry = requireNotNull(zip.getEntry(path)) { "Incomplete media archive." }
                            require(entry.size in 1..(LIMIT - total)) { "Media archive exceeds 1 GB." }
                            val target = File(root, UUID.randomUUID().toString() + ".media")
                            try {
                                val crc = CRC32()
                                zip.getInputStream(entry).use { input -> target.outputStream().use { output ->
                                    val buffer = ByteArray(65536)
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count == -1) break
                                        total += count
                                        require(total <= LIMIT)
                                        crc.update(buffer, 0, count)
                                        output.write(buffer, 0, count)
                                    }
                                } }
                                require(target.length() == entry.size && crc.value == entry.crc) { "Damaged media archive." }
                                target
                            } catch (e: Exception) { target.delete(); throw e }
                        }
                        Uri.fromFile(file).toString()
                    }
                }
                metadata.writeText(json.encodeToString(payload))
                require(metadata.length() <= METADATA)
            }
        } catch (e: Exception) {
            restored.values.forEach { it.delete() }
            throw e
        }
    }
}
