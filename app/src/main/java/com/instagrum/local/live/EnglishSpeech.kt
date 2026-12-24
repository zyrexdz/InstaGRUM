package com.instagrum.local.live

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

internal class SpeechFailure(val reason: String) : Exception()

// Android requires all recognizer operations (including cleanup) on the main thread.
internal fun englishSpeech(context: Context) = callbackFlow {
    val onDevice = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    val recognizer = when {
        Build.VERSION.SDK_INT >= 31 && onDevice -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        SpeechRecognizer.isRecognitionAvailable(context) -> SpeechRecognizer.createSpeechRecognizer(context)
        else -> throw SpeechFailure("Install an English speech recognition service first.")
    }
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    var restart: Job? = null
    var failures = 0
    var partial = ""
    fun listen(wait: Long) {
        restart?.cancel()
        restart = launch {
            delay(wait)
            partial = ""
            recognizer.startListening(intent)
        }
    }
    fun Bundle?.best() = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            failures = 0
            trySend(results.best().ifBlank { partial })
            listen(200)
        }
        override fun onPartialResults(results: Bundle?) {
            results.best().takeIf(String::isNotBlank)?.let { partial = it }
        }
        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_NO_MATCH -> {
                    if (partial.isNotBlank()) trySend(partial)
                    listen(450)
                }
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    close(SpeechFailure("Download the English (US) speech pack on your device."))
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> close(SpeechFailure("Allow microphone access to listen."))
                else -> if (++failures <= 2) listen(1000L * failures)
                    else close(SpeechFailure("Speech recognition stopped. Check your mic and English service."))
            }
        }
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    })
    listen(0)
    awaitClose {
        restart?.cancel()
        recognizer.cancel()
        recognizer.destroy()
    }
}.flowOn(Dispatchers.Main.immediate)
