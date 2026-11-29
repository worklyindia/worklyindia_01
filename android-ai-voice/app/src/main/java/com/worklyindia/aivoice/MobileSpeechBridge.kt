package com.worklyindia.aivoice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Adapter for Android's installed speech-recognition and text-to-speech services.
 * Calls are blocking only for the background worker that invokes them; Android
 * service objects and callbacks are always created/handled on the main looper.
 */
internal object MobileSpeechBridge {
    private val main = Handler(Looper.getMainLooper())

    fun recognize(context: Context, language: String, timeoutMs: Long = 25_000L): String {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Mobile speech recognition must run off the main thread." }
        check(SpeechRecognizer.isRecognitionAvailable(context)) {
            "No Android speech-recognition service is installed. Install or enable Google Speech Services."
        }
        val finished = CountDownLatch(1)
        val result = AtomicReference("")
        val failure = AtomicReference<Throwable?>(null)
        val recognizerRef = AtomicReference<SpeechRecognizer?>(null)
        main.post {
            try {
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                recognizerRef.set(recognizer)
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        failure.set(IllegalStateException("Android speech recognition failed (code $error). Try again or check Google Speech Services and internet availability."))
                        finished.countDown()
                    }
                    override fun onResults(results: Bundle?) {
                        result.set(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                        finished.countDown()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.forLanguageTag(language).toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.forLanguageTag(language).toLanguageTag())
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                }
                recognizer.startListening(intent)
            } catch (error: Throwable) {
                failure.set(error)
                finished.countDown()
            }
        }
        if (!finished.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            failure.set(IllegalStateException("Mobile speech recognition timed out."))
        }
        main.post { runCatching { recognizerRef.getAndSet(null)?.destroy() } }
        failure.get()?.let { throw it }
        return result.get().trim()
    }

    fun speak(context: Context, text: String, language: String, timeoutMs: Long = 90_000L) {
        check(Looper.myLooper() != Looper.getMainLooper()) { "Mobile TTS must run off the main thread." }
        val initialized = CountDownLatch(1)
        val spoken = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)
        val engineRef = AtomicReference<TextToSpeech?>(null)
        val utteranceId = "jarvis-mobile-${System.nanoTime()}"
        main.post {
            try {
                val engine = TextToSpeech(context.applicationContext) { status ->
                    if (status != TextToSpeech.SUCCESS) {
                        failure.set(IllegalStateException("Phone Text-to-Speech engine could not initialize. Check Android Text-to-Speech settings."))
                        initialized.countDown()
                        spoken.countDown()
                    } else {
                        val locale = Locale.forLanguageTag(language)
                        val languageStatus = engineRef.get()?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                        if (languageStatus == TextToSpeech.LANG_MISSING_DATA || languageStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
                            failure.set(IllegalStateException("Phone TTS does not support the selected language: $language. Install its voice data in Android Text-to-Speech settings."))
                            initialized.countDown()
                            spoken.countDown()
                        } else {
                            initialized.countDown()
                            val current = engineRef.get()
                            current?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                        }
                    }
                }
                engineRef.set(engine)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { if (id == utteranceId) spoken.countDown() }
                    @Deprecated("Deprecated in Android")
                    override fun onError(id: String?) { if (id == utteranceId) { failure.set(IllegalStateException("Phone TTS playback failed.")); spoken.countDown() } }
                    override fun onError(id: String?, errorCode: Int) { if (id == utteranceId) { failure.set(IllegalStateException("Phone TTS playback failed (code $errorCode).")); spoken.countDown() } }
                })
            } catch (error: Throwable) {
                failure.set(error)
                initialized.countDown()
                spoken.countDown()
            }
        }
        if (!initialized.await(15, TimeUnit.SECONDS)) failure.set(IllegalStateException("Phone TTS initialization timed out."))
        if (failure.get() == null && !spoken.await(timeoutMs, TimeUnit.MILLISECONDS)) {
            failure.set(IllegalStateException("Phone TTS playback timed out."))
        }
        main.post { runCatching { engineRef.getAndSet(null)?.shutdown() } }
        failure.get()?.let { throw it }
    }
}
