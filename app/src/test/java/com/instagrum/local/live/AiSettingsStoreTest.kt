package com.instagrum.local.live

import com.instagrum.local.ui.AiControls
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class AiSettingsStoreTest {
    private val dir = Files.createTempDirectory("ai-settings").toFile()
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val settings = SavedAiSettings(
        provider = Provider.Custom,
        model = "alicn/deepseek-v4.1-flash-1017",
        endpoint = "https://api.inferhub.dev/v1/chat/completions",
        key = "secret-not-a-real-key",
        economy = false,
        visionModel = "vision/model",
    )

    @After fun cleanup() {
        dir.deleteRecursively()
    }

    @Test fun settingsSurviveANewInstance() {
        AiSettingsStore(dir) { key }.save(settings)
        assertEquals(settings, AiSettingsStore(dir) { key }.load())
    }

    @Test fun fileDoesNotContainTheKeyAndTamperingFails() {
        val store = AiSettingsStore(dir) { key }
        store.save(settings)
        val file = File(dir, "live-ai-settings.bin")
        assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains("secret-not-a-real-key"))
        val bytes = file.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertNull(store.load())
    }

    @Test fun formChangesPersistAndRestore() {
        val first = AiControls(AiSettingsStore(dir) { key })
        first.chooseProvider(Provider.Custom)
        first.updateEndpoint(settings.endpoint)
        first.updateModel(settings.model)
        first.updateSecret(settings.key)
        first.updateEconomy(false)
        first.updateVisionModel(settings.visionModel)
        val restored = AiControls(AiSettingsStore(dir) { key })
        assertEquals(Provider.Custom, restored.provider)
        assertEquals(settings.endpoint, restored.endpoint)
        assertEquals(settings.model, restored.model)
        assertEquals(settings.key, restored.secret)
        assertEquals(settings.visionModel, restored.visionModel)
        assertFalse(restored.economy)
        assertEquals(settings.visionModel, restored.buildConfig().visionModel)
        assertTrue(restored.hasSaved)
        restored.clearSaved()
        assertNull(AiSettingsStore(dir) { key }.load())
    }

    @Test fun frameRequestDeliversImage() = runTest {
        val ai = AiControls(null)
        val frame = async { ai.captureFrame() }
        runCurrent()
        assertEquals(1, ai.visionRequest)
        ai.deliverFrame(byteArrayOf(4, 5, 6))
        assertArrayEquals(byteArrayOf(4, 5, 6), frame.await())
    }

    @Test fun clearRemovesSavedCredentials() {
        val store = AiSettingsStore(dir) { key }
        store.save(settings)
        store.clear()
        assertFalse(File(dir, "live-ai-settings.bin").exists())
        assertNull(store.load())
        assertNull(AiSettingsStore(dir) { key }.load())
    }
}
