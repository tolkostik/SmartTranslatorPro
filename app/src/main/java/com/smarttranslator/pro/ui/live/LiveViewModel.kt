package com.smarttranslator.pro.ui.live

import android.speech.SpeechRecognizer
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.offline.MissingModelsException
import com.smarttranslator.pro.data.speech.SpeechEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Μία φράση της ομιλίας: πρωτότυπο + μετάφραση (null όσο μεταφράζεται). */
data class LiveSegment(
    val id: Long,
    val original: String,
    val translated: String? = null,
    val failed: Boolean = false,
    val mode: String? = null,
    val time: Long = System.currentTimeMillis(),
)

data class LiveUiState(
    val speakerLang: String = "en",
    val myLang: String = "el",
    val running: Boolean = false,
    val segments: List<LiveSegment> = emptyList(),
    val partial: String = "",
    val partialTranslation: String = "",
    val micLevel: Float = 0f,
    val fontScale: Float = 1f,
    val showOriginal: Boolean = true,
    val warning: Int? = null,
    val fatalSpeechError: Int? = null,
    val error: Throwable? = null,
    val downloading: Boolean = false,
    val unavailable: Boolean = false,
)

/**
 * Ζωντανή μετάφραση ομιλίας (διάλεξη, ομιλία, βίντεο): η αναγνώριση ομιλίας ξαναξεκινά συνεχώς,
 * κάθε ολοκληρωμένη φράση μεταφράζεται αμέσως και, όσο μιλά ο ομιλητής, η τρέχουσα φράση
 * μεταφράζεται «πρόχειρα» στη συσκευή (αν υπάρχουν τα offline πακέτα).
 */
class LiveViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(LiveUiState())
    val state: StateFlow<LiveUiState> = _state.asStateFlow()
    val downloaded = c.offline.downloaded

    private var loopJob: Job? = null
    private var partialJob: Job? = null
    private var nextId = 1L
    private val translateLock = Mutex()

    init {
        viewModelScope.launch {
            val s = c.settings.current()
            // Προεπιλογή: ο ομιλητής μιλά τη 2η γλώσσα της συνομιλίας, εγώ διαβάζω την 1η.
            _state.update { it.copy(speakerLang = s.convB, myLang = s.convA) }
            runCatching { c.offline.refresh() }
        }
    }

    fun setSpeakerLang(code: String) {
        val wasRunning = _state.value.running
        if (wasRunning) stop()
        _state.update { it.copy(speakerLang = code) }
        if (wasRunning) start()
    }

    fun setMyLang(code: String) = _state.update { it.copy(myLang = code) }

    fun swap() {
        val wasRunning = _state.value.running
        if (wasRunning) stop()
        _state.update { it.copy(speakerLang = it.myLang, myLang = it.speakerLang) }
        if (wasRunning) start()
    }

    fun toggle() = if (_state.value.running) stop() else start()

    fun start() {
        if (_state.value.running) return
        if (!c.speech.isAvailable()) {
            _state.update { it.copy(unavailable = true) }
            return
        }
        c.tts.stop()
        _state.update { it.copy(running = true, warning = null, fatalSpeechError = null, error = null) }
        loopJob = viewModelScope.launch {
            var failures = 0
            while (isActive && _state.value.running) {
                val lang = _state.value.speakerLang
                var restartDelay = 0L
                try {
                    c.speech.listen(lang, preferOffline = !c.network.isOnline(), longForm = true).collect { ev ->
                        when (ev) {
                            is SpeechEvent.Ready -> _state.update { it.copy(warning = null) }
                            is SpeechEvent.Level -> _state.update { it.copy(micLevel = ev.rmsDb) }
                            is SpeechEvent.Partial -> onPartial(ev.text)
                            is SpeechEvent.Final -> {
                                failures = 0
                                onFinal(ev.text)
                            }
                            is SpeechEvent.Error -> when (ev.code) {
                                // Σιωπή ή ακατανόητο: απλώς συνεχίζουμε να ακούμε
                                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                    commitPartialIfAny()
                                }
                                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> { restartDelay = 400 }
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, 11 /* SERVER_DISCONNECTED */ -> {
                                    failures++
                                    restartDelay = 1500
                                    _state.update { it.copy(warning = ev.code) }
                                }
                                else -> {
                                    failures++
                                    restartDelay = 800
                                    // Άδεια/γλώσσα μη υποστηριζόμενη: δεν έχει νόημα να επιμείνουμε
                                    if (ev.code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || ev.code == 12 || ev.code == 13) failures = 99
                                }
                            }
                        }
                        Unit
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures++
                    restartDelay = 1000
                }
                if (failures >= 6) {
                    val last = _state.value.warning
                    _state.update { it.copy(running = false, fatalSpeechError = last ?: SpeechRecognizer.ERROR_CLIENT) }
                    break
                }
                if (restartDelay > 0) delay(restartDelay)
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        partialJob?.cancel()
        commitPartialIfAny()
        _state.update { it.copy(running = false, micLevel = 0f) }
    }

    /** Πρόχειρη μετάφραση της φράσης που ακούγεται τώρα (μόνο offline, για να μην καταναλώνει όριο online). */
    private fun onPartial(text: String) {
        _state.update { it.copy(partial = text) }
        partialJob?.cancel()
        val st = _state.value
        val offlineReady = st.speakerLang in c.offline.downloaded.value && st.myLang in c.offline.downloaded.value
        if (!offlineReady || text.length < 3) return
        partialJob = viewModelScope.launch {
            delay(350)
            try {
                val t = c.offline.translate(text, st.speakerLang, st.myLang)
                if (_state.value.partial == text) _state.update { it.copy(partialTranslation = t) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun commitPartialIfAny() {
        val p = _state.value.partial
        if (p.isNotBlank()) onFinal(p)
    }

    private fun onFinal(text: String) {
        partialJob?.cancel()
        val clean = text.trim()
        _state.update { it.copy(partial = "", partialTranslation = "") }
        if (clean.isEmpty()) return
        val seg = LiveSegment(nextId++, clean)
        _state.update { it.copy(segments = it.segments + seg) }
        translateSegment(seg.id)
    }

    private fun translateSegment(id: Long) {
        val st = _state.value
        val seg = st.segments.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            // Μία-μία με τη σειρά, ώστε οι μεταφράσεις να εμφανίζονται με τη σωστή σειρά
            translateLock.withLock {
                try {
                    val r = c.repository.translate(seg.original, st.speakerLang, st.myLang, origin = "live", save = false)
                    updateSeg(id) { it.copy(translated = r.text, failed = false, mode = r.mode) }
                    _state.update { it.copy(error = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    updateSeg(id) { it.copy(failed = true) }
                    _state.update { it.copy(error = e) }
                }
            }
        }
    }

    fun retryFailed() {
        _state.value.segments.filter { it.failed }.forEach { translateSegment(it.id) }
    }

    fun downloadAndRetry(langs: List<String>) {
        viewModelScope.launch {
            _state.update { it.copy(downloading = true, error = null) }
            try {
                c.downloadTranslationPacks(langs)
                _state.update { it.copy(downloading = false) }
                retryFailed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(downloading = false, error = e) }
            }
        }
    }

    private fun updateSeg(id: Long, f: (LiveSegment) -> LiveSegment) =
        _state.update { s -> s.copy(segments = s.segments.map { if (it.id == id) f(it) else it }) }

    fun changeFont(delta: Float) = _state.update { it.copy(fontScale = (it.fontScale + delta).coerceIn(0.8f, 2.2f)) }
    fun toggleOriginal() = _state.update { it.copy(showOriginal = !it.showOriginal) }

    fun clear() = _state.update { it.copy(segments = emptyList(), partial = "", partialTranslation = "", error = null) }

    /** Όλη η απομαγνητοφώνηση με μεταφράσεις, για αντιγραφή/κοινοποίηση. */
    fun transcript(): String {
        val st = _state.value
        val header = "${Languages.displayName(st.speakerLang)} → ${Languages.displayName(st.myLang)}"
        return header + "\n\n" + st.segments.joinToString("\n\n") { s ->
            if (s.translated != null) "${s.original}\n→ ${s.translated}" else s.original
        }
    }

    /** Αποθήκευση όλης της ομιλίας ως μία εγγραφή στο ιστορικό. */
    fun saveToHistory(onDone: (Boolean) -> Unit) {
        val st = _state.value
        val done = st.segments.filter { it.translated != null }
        if (done.isEmpty()) { onDone(false); return }
        viewModelScope.launch {
            val r = com.smarttranslator.pro.data.TranslationResult(
                sourceText = done.joinToString("\n") { it.original },
                text = done.joinToString("\n") { it.translated!! },
                source = st.speakerLang, target = st.myLang, detected = false,
                mode = if (done.any { it.mode == "online" }) "online" else "offline", provider = null, historyId = null,
            )
            c.repository.saveAsFavorite(r, "live")
            onDone(true)
        }
    }

    fun missingLanguages(): List<String>? = (_state.value.error as? MissingModelsException)?.languages

    fun consume() = _state.update { it.copy(unavailable = false, fatalSpeechError = null) }

    override fun onCleared() {
        loopJob?.cancel()
    }
}
