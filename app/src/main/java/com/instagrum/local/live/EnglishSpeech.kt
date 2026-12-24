package com.instagrum.local.live

import android.content.Context
import android.content.Intent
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
    if (!SpeechRecognizer.isRecognitionAvailable(context))
        throw SpeechFailure("No Android speech recognition service is available. Install or enable one (Google, Samsung, etc.).")
    val recognizer = try {
        SpeechRecognizer.createSpeechRecognizer(context)
    } catch (e: RuntimeException) {
        throw SpeechFailure("Speech service couldn't start: " + (e.message ?: e.javaClass.simpleName))
    }
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
    var restart: Job? = null
    var partialJob: Job? = null
    var failures = 0
    var partial = ""
    fun listen(wait: Long) {
        restart?.cancel()
        restart = launch {
            delay(wait)
            partial = ""
            try {
                recognizer.startListening(intent)
            } catch (e: RuntimeException) {
                close(SpeechFailure("Speech service couldn't listen: " + (e.message ?: e.javaClass.simpleName)))
            }
        }
    }
    fun Bundle?.best() = this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    recognizer.setRecognitionListener(object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            failures = 0
            partialJob?.cancel()
            trySend(results.best().ifBlank { partial })
            listen(220)
        }
        override fun onPartialResults(results: Bundle?) {
            results.best().takeIf(String::isNotBlank)?.let { value ->
                partial = value
                // Emit a settled partial if the system is slow to deliver the final result.
                partialJob?.cancel()
                partialJob = launch {
                    delay(850)
                    if (partial.isNotBlank()) trySend(partial)
                }
            }
        }
        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_NO_MATCH -> {
                    partialJob?.cancel()
                    if (partial.isNotBlank()) trySend(partial)
                    listen(300)
                }
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    close(SpeechFailure("English (US) recognition is not available in your speech service."))
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> close(SpeechFailure("Allow microphone access to listen."))
                SpeechRecognizer.ERROR_AUDIO -> close(SpeechFailure("Microphone audio error. Check that another app isn't using the mic."))
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
                SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> {
                    if (++failures <= 3) listen(1200L * failures)
                    else close(SpeechFailure("Speech service error ($error). Check microphone, network and English recognition."))
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> listen(900)
                else -> if (++failures <= 2) listen(1000L * failures)
                    else close(SpeechFailure("Speech recognition stopped (error $error)."))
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
        partialJob?.cancel()
        recognizer.cancel()
        recognizer.destroy()
    }
}.flowOn(Dispatchers.Main.immediate)
