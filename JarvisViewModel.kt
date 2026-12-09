package com.jarvis.assistant

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.speech.SpeechRecognizer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

enum class Status { IDLE, LISTENING, THINKING, SPEAKING }

data class Pending(val prompt: String, val action: suspend () -> String)

class JarvisViewModel(app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.get(app)
    private val prefs = Prefs(app)

    val messages = db.messages().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val memories = db.memories().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val reminders = db.reminders().pending().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _status = MutableStateFlow(Status.IDLE); val status: StateFlow<Status> = _status
    private val _partial = MutableStateFlow(""); val partial: StateFlow<String> = _partial
    private val _level = MutableStateFlow(0f); val level: StateFlow<Float> = _level
    private val _pending = MutableStateFlow<Pending?>(null); val pending: StateFlow<Pending?> = _pending
    private val _notice = MutableStateFlow<String?>(null); val notice: StateFlow<String?> = _notice
    private val _ttsReady = MutableStateFlow(true); val ttsReady: StateFlow<Boolean> = _ttsReady
    private val _settings = MutableStateFlow(prefs.load()); val settings: StateFlow<SettingsState> = _settings
    private val _aiState = MutableStateFlow(initialAiLabel()); val aiState: StateFlow<String> = _aiState

    private var job: Job? = null

    private val speaker = Speaker(
        app,
        preferredVoice = { prefs.voiceName },
        onSpeaking = { sp ->
            if (sp) _status.value = Status.SPEAKING
            else if (_status.value == Status.SPEAKING) _status.value = Status.IDLE
        },
        onReady = { _ttsReady.value = it }
    )
    private val voice = VoiceInput(app)

    private fun initialAiLabel(): String {
        val s = prefs.load()
        return if (s.useClaude && s.apiKey.isNotBlank()) "Claude: enabled (not yet tested)" else "Offline mode"
    }

    // ---------- settings ----------
    fun updateSettings(block: (SettingsState) -> SettingsState) {
        val n = block(_settings.value)
        _settings.value = n
        prefs.save(n)
        if (!(n.useClaude && n.apiKey.isNotBlank())) _aiState.value = "Offline mode"
        else if (_aiState.value == "Offline mode") _aiState.value = "Claude: enabled (not yet tested)"
    }
    fun voices() = speaker.voices()
    fun chooseVoice(name: String) { speaker.applyVoice(name); updateSettings { it.copy(voiceName = name) } }
    fun testVoice() = speaker.speak("Hello. This is how I sound.")
    fun postNotice(m: String) { _notice.value = m }
    fun clearNotice() { _notice.value = null }

    // ---------- voice ----------
    fun onMicClick() {
        when (_status.value) {
            Status.SPEAKING -> { speaker.stop(); _status.value = Status.IDLE; startListening() }
            Status.LISTENING -> voice.stop()
            Status.THINKING -> { job?.cancel(); _status.value = Status.IDLE }
            Status.IDLE -> startListening()
        }
    }

    private fun startListening() {
        if (!voice.available) {
            _notice.value = "Speech recognition isn't available on this phone. Install or enable the Google app, or type instead."
            return
        }
        _partial.value = ""
        _status.value = Status.LISTENING
        voice.start(
            onPartial = { _partial.value = it },
            onRms = { _level.value = _level.value * 0.5f + it * 0.5f },
            onResult = { _partial.value = ""; _level.value = 0f; submit(it) },
            fail = { code ->
                _partial.value = ""; _level.value = 0f
                if (_status.value == Status.LISTENING) _status.value = Status.IDLE
                if (code != SpeechRecognizer.ERROR_CLIENT) _notice.value = sttError(code)
            }
        )
    }

    private fun sttError(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn't catch that. Tap the microphone and try again."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "I need microphone permission to listen."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
            "Speech recognition needs an internet connection on this phone. You can still type to me."
        SpeechRecognizer.ERROR_AUDIO -> "There was a problem with the microphone."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "The speech recognizer is busy. Try again in a moment."
        else -> "Speech recognition failed (code $code). You can type instead."
    }

    // ---------- conversation ----------
    fun submit(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        speaker.stop()
        voice.cancel()
        job?.cancel()
        job = viewModelScope.launch {
            _status.value = Status.THINKING
            db.messages().insert(ChatMessage(fromUser = true, text = text))
            val reply = try { handle(text) } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { "Sorry, something went wrong: ${e.message ?: "unknown error"}." }
            db.messages().insert(ChatMessage(fromUser = false, text = reply))
            if (_settings.value.speak && speaker.ready) {
                _status.value = Status.SPEAKING
                speaker.speak(reply)
            } else _status.value = Status.IDLE
        }
    }

    fun confirm(yes: Boolean) = submit(if (yes) "Yes" else "No")

    private fun isYes(t: String) = t.lowercase().trim(' ', '.', '!').let {
        it in setOf("yes", "yeah", "yep", "sure", "ok", "okay", "confirm", "go ahead", "do it", "please do", "yes please") || it.startsWith("yes ")
    }
    private fun isNo(t: String) = t.lowercase().trim(' ', '.', '!').let {
        it in setOf("no", "nope", "cancel", "stop", "don't", "never mind", "nevermind", "no thanks") || it.startsWith("no ")
    }

    private suspend fun handle(text: String): String {
        _pending.value?.let { p ->
            if (isYes(text)) {
                _pending.value = null
                return runCatching { p.action() }.getOrElse { "Something went wrong: ${it.message}" }
            }
            if (isNo(text)) { _pending.value = null; return "Understood. I've cancelled that." }
            _pending.value = null
        }
        val cmd = CommandParser.parse(text, ZonedDateTime.now())
        return if (cmd != null) execute(cmd) else askAi()
    }

    private fun ask(prompt: String, action: suspend () -> String): String {
        _pending.value = Pending(prompt, action)
        return prompt
    }

    private suspend fun execute(cmd: Command): String {
        val app = getApplication<Application>()
        return when (cmd) {
            is Command.Invalid -> cmd.message
            is Command.OpenApp -> {
                val t = AppLauncher.resolve(app, cmd.query)
                if (t == null) "I can't open “${cmd.query}”. It doesn't seem to be installed, or Android doesn't let me see it."
                else ask("Shall I open ${t.label}?") {
                    try { app.startActivity(t.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Opening ${t.label}." }
                    catch (e: Exception) { "I wasn't able to open ${t.label}." }
                }
            }
            is Command.Remember -> ask("Shall I save this to memory: “${cmd.text}”?") {
                db.memories().insert(Memory(text = cmd.text)); "Saved. I'll remember that."
            }
            Command.ListMemories -> {
                val m = db.memories().allOnce()
                if (m.isEmpty()) "I haven't saved anything yet. Say “remember that…” and I will."
                else "I remember ${m.size} thing${if (m.size == 1) "" else "s"}: " + m.take(5).joinToString("; ") { it.text } +
                    (if (m.size > 5) ". See the Memory tab for the rest." else ".")
            }
            is Command.Forget -> {
                val hits = db.memories().allOnce().filter { it.text.contains(cmd.query, true) }
                if (hits.isEmpty()) "I don't have anything saved about “${cmd.query}”."
                else ask("Delete ${hits.size} saved memor${if (hits.size == 1) "y" else "ies"} mentioning “${cmd.query}”?") {
                    hits.forEach { db.memories().delete(it.id) }; "Done. I've forgotten that."
                }
            }
            is Command.SetName -> ask("Shall I call you ${cmd.name}?") {
                updateSettings { it.copy(userName = cmd.name) }; "Pleasure to meet you, ${cmd.name}."
            }
            is Command.AddReminder -> ask("Set a reminder “${cmd.text}” for ${fmtWhen(cmd.at)}?") {
                val r = Reminder(text = cmd.text, triggerAt = cmd.at)
                val id = db.reminders().insert(r)
                ReminderScheduler.schedule(app, r.copy(id = id))
                "Reminder set for ${fmtWhen(cmd.at)}." +
                    (if (ReminderScheduler.canExact(app)) "" else " Android may deliver it a few minutes late; allow exact alarms in Settings for precision.")
            }
            Command.ListReminders -> {
                val l = db.reminders().pendingOnce()
                if (l.isEmpty()) "You have no upcoming reminders."
                else "You have ${l.size} upcoming: " + l.take(5).joinToString("; ") { "${it.text}, ${fmtWhen(it.triggerAt)}" } + "."
            }
            is Command.CancelReminder -> {
                val all = db.reminders().pendingOnce()
                val hits = if (cmd.query.isBlank()) all else all.filter { it.text.contains(cmd.query, true) }
                when {
                    all.isEmpty() -> "You have no upcoming reminders to cancel."
                    hits.isEmpty() -> "I couldn't find a reminder matching “${cmd.query}”."
                    hits.size == 1 -> ask("Cancel the reminder “${hits[0].text}” (${fmtWhen(hits[0].triggerAt)})?") {
                        ReminderScheduler.cancel(app, hits[0]); db.reminders().delete(hits[0].id); "Cancelled."
                    }
                    else -> "Which one? You have: " + hits.take(5).joinToString("; ") { it.text } + ". Say “cancel reminder” followed by a few of its words."
                }
            }
        }
    }

    private fun isOnline(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        val n = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private suspend fun askAi(): String {
        val s = _settings.value
        val history = db.messages().recent(14).reversed().map { Turn(it.fromUser, it.text) }
        val offlineCtx = AiContext(s.userName, memories.value.map { it.text }, ZonedDateTime.now())
        val offline = suspend { OfflineProvider.reply(history, offlineCtx).getOrElse { "Sorry, I couldn't process that." } }

        if (s.useClaude && s.apiKey.isNotBlank()) {
            if (!isOnline()) {
                _aiState.value = "Claude: no internet – using offline"
                return "I have no internet connection, so I'm answering offline. " + offline()
            }
            val ctx = AiContext(s.userName, if (s.shareMemories) offlineCtx.memories else emptyList(), ZonedDateTime.now())
            val r = ClaudeProvider(s.apiKey, s.model).reply(history, ctx)
            r.getOrNull()?.let { _aiState.value = "Claude: connected"; return it }
            _aiState.value = "Claude: unreachable – using offline"
            return "I couldn't reach Claude (${r.exceptionOrNull()?.message}). Answering offline: " + offline()
        }
        _aiState.value = "Offline mode"
        return offline()
    }

    fun testClaude() {
        viewModelScope.launch {
            val s = _settings.value
            if (s.apiKey.isBlank()) { _notice.value = "Enter an API key first."; return@launch }
            if (!isOnline()) { _notice.value = "No internet connection."; return@launch }
            val r = ClaudeProvider(s.apiKey, s.model)
                .reply(listOf(Turn(true, "Reply with the single word: connected")), AiContext("", emptyList(), ZonedDateTime.now()))
            r.onSuccess { _aiState.value = "Claude: connected"; _notice.value = "Claude responded: ${it.take(60)}" }
                .onFailure { _aiState.value = "Claude: unreachable – using offline"; _notice.value = "Claude test failed: ${it.message}" }
        }
    }

    // ---------- memory / reminders / data ----------
    fun addMemory(t: String) = viewModelScope.launch { db.memories().insert(Memory(text = t)) }
    fun updateMemory(m: Memory, t: String) = viewModelScope.launch { db.memories().update(m.copy(text = t)) }
    fun deleteMemory(m: Memory) = viewModelScope.launch { db.memories().delete(m.id) }

    fun addReminder(text: String, at: Long) = viewModelScope.launch {
        val r = Reminder(text = text, triggerAt = at)
        val id = db.reminders().insert(r)
        ReminderScheduler.schedule(getApplication(), r.copy(id = id))
    }
    fun cancelReminder(r: Reminder) = viewModelScope.launch {
        ReminderScheduler.cancel(getApplication(), r); db.reminders().delete(r.id)
    }

    fun clearChat() = viewModelScope.launch { db.messages().clear(); _pending.value = null }
    fun wipeAll() = viewModelScope.launch {
        db.reminders().pendingOnce().forEach { ReminderScheduler.cancel(getApplication(), it) }
        db.messages().clear(); db.memories().clear(); db.reminders().clear(); _pending.value = null
    }

    override fun onCleared() {
        voice.destroy(); speaker.shutdown()
        super.onCleared()
    }
}
