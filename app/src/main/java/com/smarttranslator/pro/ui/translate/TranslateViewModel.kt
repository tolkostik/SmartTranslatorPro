package com.smarttranslator.pro.ui.translate

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.TranslationResult
import com.smarttranslator.pro.data.speech.SpeakResult
import com.smarttranslator.pro.data.speech.SpeechEvent
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TranslateUiState(
    val source: String = Languages.AUTO,
    val target: String = "en",
    val input: String = "",
    val result: TranslationResult? = null,
    val loading: Boolean = false,
    val error: Throwable? = null,
    val listening: Boolean = false,
    val micLevel: Float = 0f,
    val downloading: Boolean = false,
    val message: String? = null,
    val speechError: Int? = null,
    val speakIssue: SpeakResult? = null,
)

class TranslateViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(TranslateUiState())
    val state: StateFlow<TranslateUiState> = _state.asStateFlow()
    val speaking = c.tts.speaking
    val downloaded = c.offline.downloaded
    val online = c.network.online
    val settings = c.settings.flow

    private var translateJob: Job? = null
    private var listenJob: Job? = null

    init {
        viewModelScope.launch {
            val s = c.settings.current()
            _state.update { it.copy(source = s.lastSource, target = s.lastTarget) }
            runCatching { c.offline.refresh() }
        }
        viewModelScope.launch {
            c.pendingInput.filterNotNull().collect { p ->
                c.pendingInput.value = null
                _state.update {
                    it.copy(
                        input = p.text,
                        source = p.source ?: it.source,
                        target = p.target ?: it.target,
                        result = null,
                        error = null,
                    )
                }
                translate()
            }
        }
    }

    fun onInput(text: String) = _state.update {
        it.copy(input = text.take(com.smarttranslator.pro.data.TranslationRepository.MAX_CHARS), error = null)
    }

    fun clear() {
        translateJob?.cancel()
        _state.update { it.copy(input = "", result = null, error = null, loading = false) }
    }

    fun setSource(code: String) {
        _state.update { it.copy(source = code, result = null) }
        if (_state.value.input.isNotBlank()) translate()
    }

    fun setTarget(code: String) {
        _state.update { it.copy(target = code, result = null) }
        if (_state.value.input.isNotBlank()) translate()
    }

    /** Αντιστροφή γλωσσών· με αυτόματη αναγνώριση χρησιμοποιεί τη γλώσσα που αναγνωρίστηκε. */
    fun swap() {
        val st = _state.value
        val realSource = if (st.source == Languages.AUTO) st.result?.source?.takeIf { it != Languages.AUTO } else st.source
        if (realSource == null) {
            _state.update { it.copy(message = "swap_needs_source") }
            return
        }
        val newInput = st.result?.text ?: st.input
        _state.update { it.copy(source = st.target, target = realSource, input = newInput, result = null, error = null) }
        if (newInput.isNotBlank()) translate()
    }

    fun translate() {
        val st = _state.value
        if (st.input.isBlank()) return
        if (st.source == st.target) {
            _state.update { it.copy(error = null, message = "same_language") }
            return
        }
        translateJob?.cancel()
        translateJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val r = c.repository.translate(st.input, st.source, st.target, origin = "text")
                _state.update { it.copy(result = r, loading = false) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e, loading = false, result = null) }
            }
        }
    }

    fun downloadAndRetry(langs: List<String>) {
        viewModelScope.launch {
            _state.update { it.copy(downloading = true, error = null) }
            try {
                c.downloadTranslationPacks(langs)
                _state.update { it.copy(downloading = false) }
                translate()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(downloading = false, error = e) }
            }
        }
    }

    fun toggleFavorite() {
        val r = _state.value.result ?: return
        viewModelScope.launch {
            val newFav = !r.favorite
            val id = r.historyId
            val updated = if (id != null) {
                c.repository.setFavorite(id, newFav)
                r.copy(favorite = newFav)
            } else {
                val newId = c.repository.saveAsFavorite(r, "text")
                r.copy(favorite = true, historyId = newId)
            }
            _state.update { it.copy(result = updated) }
        }
    }

    fun speakResult() {
        val r = _state.value.result ?: return
        if (speaking.value == SPEAK_ID) {
            c.tts.stop(); return
        }
        viewModelScope.launch {
            val rate = c.settings.current().speechRate
            val res = c.tts.speak(r.text, r.target, rate, SPEAK_ID)
            if (res != SpeakResult.OK) _state.update { it.copy(speakIssue = res) }
        }
    }

    fun speakInput() {
        val st = _state.value
        val lang = if (st.source == Languages.AUTO) st.result?.source ?: return else st.source
        viewModelScope.launch {
            val res = c.tts.speak(st.input, lang, c.settings.current().speechRate, SPEAK_INPUT_ID)
            if (res != SpeakResult.OK) _state.update { it.copy(speakIssue = res) }
        }
    }

    /** Γλώσσα για αναγνώριση ομιλίας: η γλώσσα πηγής, ή η γλώσσα της συσκευής με αυτόματη αναγνώριση. */
    fun speechLanguage(): String {
        val st = _state.value
        if (st.source != Languages.AUTO) return st.source
        return Languages.normalize(java.util.Locale.getDefault().language) ?: "el"
    }

    fun startListening() {
        if (_state.value.listening) { stopListening(); return }
        if (!c.speech.isAvailable()) {
            _state.update { it.copy(message = "speech_unavailable") }
            return
        }
        c.tts.stop()
        val lang = speechLanguage()
        listenJob = viewModelScope.launch {
            _state.update { it.copy(listening = true, micLevel = 0f) }
            try {
                c.speech.listen(lang, preferOffline = !c.network.isOnline()).collect { ev ->
                    when (ev) {
                        is SpeechEvent.Partial -> _state.update { it.copy(input = ev.text) }
                        is SpeechEvent.Final -> {
                            _state.update { it.copy(input = ev.text, listening = false) }
                            translate()
                        }
                        is SpeechEvent.Level -> _state.update { it.copy(micLevel = ev.rmsDb) }
                        is SpeechEvent.Error -> _state.update { it.copy(speechError = ev.code, listening = false) }
                        SpeechEvent.Ready -> Unit
                    }
                }
            } finally {
                _state.update { it.copy(listening = false) }
            }
        }
    }

    fun stopListening() {
        listenJob?.cancel()
        _state.update { it.copy(listening = false) }
    }

    fun consumeMessage() = _state.update { it.copy(message = null, speechError = null, speakIssue = null) }

    override fun onCleared() {
        listenJob?.cancel()
    }

    companion object {
        const val SPEAK_ID = "translate_result"
        const val SPEAK_INPUT_ID = "translate_input"
    }
}
