package com.jarvis.assistant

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
import android.speech.tts.Voice
import java.util.Locale
import java.util.UUID

/** Text-to-speech wrapper. Android does not expose voice gender, so a female voice is chosen heuristically; the user can pick another in Settings. */
class Speaker(
    ctx: Context,
    private val preferredVoice: () -> String,
    private val onSpeaking: (Boolean) -> Unit,
    private val onReady: (Boolean) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var current: String? = null
    var ready = false
        private set

    init {
        tts = TextToSpeech(ctx.applicationContext) { status ->
            main.post {
                val t = tts
                if (status != TextToSpeech.SUCCESS || t == null) { ready = false; onReady(false); return@post }
                var r = t.setLanguage(Locale.getDefault())
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) r = t.setLanguage(Locale.US)
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) { ready = false; onReady(false); return@post }
                t.setPitch(1.05f)
                t.setSpeechRate(1.0f)
                t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { main.post { if (utteranceId == current) onSpeaking(true) } }
                    override fun onDone(utteranceId: String?) { finish(utteranceId) }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { finish(utteranceId) }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { finish(utteranceId) }
                    override fun onError(utteranceId: String?, errorCode: Int) { finish(utteranceId) }
                })
                val pref = preferredVoice()
                if (pref.isNotBlank()) applyVoice(pref) else pickFemale()
                ready = true
                onReady(true)
            }
        }
    }

    private fun finish(id: String?) = main.post { if (id == current) { current = null; onSpeaking(false) } }

    private fun pickFemale() {
        val t = tts ?: return
        val lang = (t.voice?.locale ?: Locale.US).language
        val female = Regex("female|-(sfg|tpf|iob|iog|tpc|gba|gbc)-", RegexOption.IGNORE_CASE)
        val v = try { t.voices?.filter { it.locale.language == lang && female.containsMatchIn(it.name) && !it.features.contains("notInstalled") } } catch (e: Exception) { null }
        v?.firstOrNull { !it.isNetworkConnectionRequired }?.let { t.setVoice(it) } ?: v?.firstOrNull()?.let { t.setVoice(it) }
    }

    fun voices(): List<Voice> = try {
        val lang = (tts?.voice?.locale ?: Locale.getDefault()).language
        tts?.voices?.filter { it.locale.language == lang && !it.features.contains("notInstalled") }?.sortedBy { it.name } ?: emptyList()
    } catch (e: Exception) { emptyList() }

    fun applyVoice(name: String) {
        val t = tts ?: return
        try { t.voices?.firstOrNull { it.name == name }?.let { t.setVoice(it) } } catch (e: Exception) { }
    }

    fun speak(text: String) {
        val t = tts ?: return
        if (!ready) return
        val clean = text.replace(Regex("[*_#`]"), "").take(maxOf(200, minOf(3900, TextToSpeech.getMaxSpeechInputLength())))
        val id = UUID.randomUUID().toString()
        current = id
        if (t.speak(clean, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) { current = null; onSpeaking(false) }
    }

    fun stop() { current = null; tts?.stop() }
    fun shutdown() { current = null; tts?.stop(); tts?.shutdown(); tts = null }
}

/** Speech-to-text wrapper. Must be used from the main thread. */
class VoiceInput(private val ctx: Context) {
    private var rec: SpeechRecognizer? = null
    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(onPartial: (String) -> Unit, onRms: (Float) -> Unit, onResult: (String) -> Unit, fail: (Int) -> Unit) {
        if (rec == null) rec = SpeechRecognizer.createSpeechRecognizer(ctx)
        val r = rec ?: return fail(SpeechRecognizer.ERROR_CLIENT)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { onRms(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { fail(error) }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isBlank()) fail(SpeechRecognizer.ERROR_NO_MATCH) else onResult(t)
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onPartial)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        }
        try { r.startListening(i) } catch (e: Exception) { fail(SpeechRecognizer.ERROR_CLIENT) }
    }

    fun stop() { try { rec?.stopListening() } catch (e: Exception) { } }
    fun cancel() { try { rec?.cancel() } catch (e: Exception) { } }
    fun destroy() { try { rec?.destroy() } catch (e: Exception) { }; rec = null }
}
