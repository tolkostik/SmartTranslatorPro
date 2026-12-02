package com.smarttranslator.pro.ui.conversation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.data.speech.SpeakResult
import com.smarttranslator.pro.data.speech.SpeechEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Side { A, B }

data class ConvMessage(
    val id: Long,
    val side: Side,
    val original: String,
    val translated: String,
    val sourceLang: String,
    val targetLang: String,
    val mode: String,
    val time: Long = System.currentTimeMillis(),
)

data class ConversationUiState(
    val langA: String = "el",
    val langB: String = "en",
    val messages: List<ConvMessage> = emptyList(),
    val listening: Side? = null,
    val partial: String = "",
    val micLevel: Float = 0f,
    val translating: Side? = null,
    val error: Throwable? = null,
    val downloading: Boolean = false,
    val speechError: Int? = null,
    val speakIssue: SpeakResult? = null,
    val faceToFace: Boolean = false,
    val unavailable: Boolean = false,
)

/** Ζωντανή συνομιλία δύο ατόμων: ο καθένας μιλά στη γλώσσα του, η μετάφραση εκφωνείται στον άλλον. */
class ConversationViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(ConversationUiState())
    val state: StateFlow<ConversationUiState> = _state.asStateFlow()
    val speaking = c.tts.speaking
    val downloaded = c.offline.downloaded

    private var listenJob: Job? = null
    private var nextId = 1L
    private var lastFailed: Pair<Side, String>? = null

    init {
        viewModelScope.launch {
            val s = c.settings.current()
            _state.update { it.copy(langA = s.convA, langB = s.convB) }
        }
    }

    fun lang(side: Side) = if (side == Side.A) _state.value.langA else _state.value.langB
    private fun other(side: Side) = if (side == Side.A) Side.B else Side.A

    fun setLang(side: Side, code: String) {
        _state.update { if (side == Side.A) it.copy(langA = code) else it.copy(langB = code) }
        viewModelScope.launch { c.settings.setConversation(_state.value.langA, _state.value.langB) }
    }

    fun swapLanguages() {
        _state.update { it.copy(langA = it.langB, langB = it.langA) }
        viewModelScope.launch { c.settings.setConversation(_state.value.langA, _state.value.langB) }
    }

    fun toggleFaceToFace() = _state.update { it.copy(faceToFace = !it.faceToFace) }

    fun listen(side: Side) {
        val cur = _state.value.listening
        listenJob?.cancel()
        if (cur == side) {
            _state.update { it.copy(listening = null, partial = "") }
            return
        }
        if (!c.speech.isAvailable()) {
            _state.update { it.copy(unavailable = true) }
            return
        }
        c.tts.stop()
        val lang = lang(side)
        listenJob = viewModelScope.launch {
            _state.update { it.copy(listening = side, partial = "", error = null) }
            try {
                c.speech.listen(lang, preferOffline = !c.network.isOnline()).collect { ev ->
                    when (ev) {
                        is SpeechEvent.Partial -> _state.update { it.copy(partial = ev.text) }
                        is SpeechEvent.Level -> _state.update { it.copy(micLevel = ev.rmsDb) }
                        is SpeechEvent.Final -> {
                            _state.update { it.copy(listening = null, partial = "") }
                            send(side, ev.text)
                        }
                        is SpeechEvent.Error -> _state.update { it.copy(listening = null, partial = "", speechError = ev.code) }
                        else -> Unit
                    }
                }
            } finally {
                _state.update { if (it.listening == side) it.copy(listening = null, partial = "") else it }
            }
        }
    }

    /** Μετάφραση φράσης του [side] προς τη γλώσσα του άλλου (από ομιλία ή πληκτρολόγηση). */
    fun send(side: Side, text: String) {
        if (text.isBlank()) return
        val src = lang(side)
        val tgt = lang(other(side))
        viewModelScope.launch {
            _state.update { it.copy(translating = side, error = null) }
            try {
                val r = c.repository.translate(text, src, tgt, origin = "conversation")
                val msg = ConvMessage(nextId++, side, text.trim(), r.text, src, tgt, r.mode)
                lastFailed = null
                _state.update { it.copy(messages = it.messages + msg, translating = null) }
                if (c.settings.current().autoSpeakConversation) speak(msg)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastFailed = side to text
                _state.update { it.copy(translating = null, error = e) }
            }
        }
    }

    fun retry() {
        val (side, text) = lastFailed ?: return
        send(side, text)
    }

    fun downloadAndRetry(langs: List<String>) {
        viewModelScope.launch {
            _state.update { it.copy(downloading = true, error = null) }
            try {
                c.downloadTranslationPacks(langs)
                _state.update { it.copy(downloading = false) }
                retry()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(downloading = false, error = e) }
            }
        }
    }

    fun speak(msg: ConvMessage) {
        val id = "conv_${msg.id}"
        if (speaking.value == id) { c.tts.stop(); return }
        viewModelScope.launch {
            val res = c.tts.speak(msg.translated, msg.targetLang, c.settings.current().speechRate, id)
            if (res != SpeakResult.OK) _state.update { it.copy(speakIssue = res) }
        }
    }

    /** Όλη η συνομιλία σε κείμενο, για αποθήκευση σε έγγραφο ή κοινοποίηση. */
    fun transcript(): String {
        val st = _state.value
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
        val head = "Συνομιλία ${com.smarttranslator.pro.data.Languages.displayName(st.langA)} ↔ " +
            com.smarttranslator.pro.data.Languages.displayName(st.langB) + " – " +
            java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.ROOT).format(java.util.Date())
        return head + "\n\n" + st.messages.joinToString("\n\n") { m ->
            val who = if (m.side == Side.A) "A" else "B"
            "[${fmt.format(java.util.Date(m.time))}] $who: ${m.original}\n→ ${m.translated}"
        }
    }

    fun clear() {
        c.tts.stop()
        _state.update { it.copy(messages = emptyList(), error = null) }
    }

    fun consume() = _state.update { it.copy(speechError = null, speakIssue = null, unavailable = false) }

    override fun onCleared() {
        listenJob?.cancel()
    }
}
