package com.instagrum.local.live

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.json.*

internal data class SavedAiSettings(
    val provider: Provider,
    val model: String,
    val endpoint: String,
    val key: String,
    val economy: Boolean,
    val visionModel: String = "",
)

// Ciphertext lives in noBackupFilesDir so API keys are never uploaded by Android backup.
// The AES key is generated and kept by Android Keystore and never leaves the device.
internal class AiSettingsStore(
    private val directory: File,
    private val keyProvider: () -> SecretKey = ::androidKeystoreKey,
) {
    private val file = File(directory, FILE)
    private var cachedKey: SecretKey? = null

    @Synchronized
    fun load(): SavedAiSettings? = runCatching {
        if (!file.isFile) return null
        val bytes = file.readBytes()
        if (bytes.size < IV_SIZE + 16) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, IV_SIZE)))
        val text = cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).toString(Charsets.UTF_8)
        val json = Json.parseToJsonElement(text).jsonObject
        SavedAiSettings(
            provider = Provider.entries.firstOrNull { it.name == json["provider"]?.jsonPrimitive?.contentOrNull }
                ?: Provider.Claude,
            model = json["model"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            endpoint = json["endpoint"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            key = json["key"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            economy = json["economy"]?.jsonPrimitive?.booleanOrNull ?: true,
            visionModel = json["visionModel"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }.getOrNull()

    @Synchronized
    fun save(settings: SavedAiSettings) {
        runCatching {
            directory.mkdirs()
            val plain = buildJsonObject {
                put("provider", settings.provider.name)
                put("model", settings.model)
                put("endpoint", settings.endpoint)
                put("key", settings.key)
                put("economy", settings.economy)
                put("visionModel", settings.visionModel)
            }.toString().toByteArray(Charsets.UTF_8)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val encrypted = cipher.doFinal(plain)
            val temp = File(directory, "$FILE.tmp")
            temp.outputStream().use { out ->
                out.write(cipher.iv)
                out.write(encrypted)
            }
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) {
                    temp.delete()
                    error("Could not save AI settings")
                }
            }
        }
    }

    @Synchronized
    fun clear() {
        file.delete()
        cachedKey = null
    }

    private fun key(): SecretKey = cachedKey ?: keyProvider().also { cachedKey = it }

    companion object {
        private const val FILE = "live-ai-settings.bin"
        private const val IV_SIZE = 12
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

private const val KEY_ALIAS = "instagrum.live.ai.v1"

private fun androidKeystoreKey(): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(
        KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
    )
    return generator.generateKey()
}
