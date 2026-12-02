package com.smarttranslator.pro.data.live

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.TranslationRepository
import com.smarttranslator.pro.data.TranslationResult
import com.smarttranslator.pro.data.net.NetworkMonitor
import com.smarttranslator.pro.data.offline.OfflineTranslator
import com.smarttranslator.pro.data.speech.SpeechEvent
import com.smarttranslator.pro.data.speech.SpeechInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.OutputStream
import kotlin.math.log10
import kotlin.math.sqrt

/** Από πού ακούμε: μικρόφωνο ή τον ήχο που παίζει το ίδιο το κινητό (βίντεο, διαδικτυακή διάλεξη). */
enum class LiveSource { MIC, DEVICE_AUDIO }

data class LiveSegment(
    val id: Long,
    val original: String,
    val translated: String? = null,
    val failed: Boolean = false,
    val mode: String? = null,
    val time: Long = System.currentTimeMillis(),
)

data class LiveState(
    val speakerLang: String = "en",
    val myLang: String = "el",
    val source: LiveSource = LiveSource.MIC,
    /** Γρήγορη μετάφραση στη συσκευή όταν υπάρχουν τα πακέτα (αλλιώς πολιτική ρυθμίσεων). */
    val quick: Boolean = true,
    val running: Boolean = false,
    val segments: List<LiveSegment> = emptyList(),
    val partial: String = "",
    val partialTranslation: String = "",
    val micLevel: Float = 0f,
    val fontScale: Float = 1f,
    val showOriginal: Boolean = true,
    /** «συνεχής» (Android 13+, χωρίς κενά) ή «επανεκκινήσεις» (παλιότερη μέθοδος) */
    val continuous: Boolean = false,
    /** Μηχανή αναγνώρισης που τρέχει: «vosk», «google-stream», «google-restart» ή "" */
    val engine: String = "",
    /** Λήψη μοντέλου ομιλίας Vosk σε εξέλιξη (0..1, −1 άγνωστο) – null αν όχι. */
    val modelProgress: Float? = null,
    val warning: Int? = null,
    val fatalSpeechError: Int? = null,
    /** Η συσκευή δεν μπορεί να αναγνωρίσει ομιλία από τον ήχο του κινητού. */
    val deviceAudioUnsupported: Boolean = false,
    val error: Throwable? = null,
    val unavailable: Boolean = false,
    /** Παράθυρο υποτίτλων πάνω από άλλες εφαρμογές. */
    val overlay: Boolean = false,
)

/** Συνεχής ανάγνωση PCM 16 kHz mono από AudioRecord προς τον τρέχοντα «αποδέκτη» (pipe). */
private class PcmCapture(private val record: AudioRecord) {
    @Volatile var sink: OutputStream? = null
    /** Προαιρετικός καταναλωτής PCM (π.χ. Vosk) – καλείται στο νήμα λήψης. */
    @Volatile var onPcm: ((ByteArray, Int) -> Unit)? = null
    @Volatile var level: Float = 0f
    @Volatile private var stopped = false
    @Volatile var loudMillis: Long = 0
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        running = true
        record.startRecording()
        thread = Thread({
            val buf = ShortArray(SpeechInput.PCM_RATE / 10) // 100 ms
            val bytes = ByteArray(buf.size * 2)
            while (running) {
                val n = record.read(buf, 0, buf.size)
                if (n <= 0) { if (n < 0) SystemClock.sleep(20); continue }
                var sum = 0.0
                for (i in 0 until n) {
                    val v = buf[i].toInt()
                    sum += (v * v).toDouble()
                    bytes[2 * i] = (v and 0xFF).toByte()
                    bytes[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
                }
                val rms = sqrt(sum / n)
                val dbfs = if (rms < 1) -90.0 else 20 * log10(rms / 32768.0)
                level = ((dbfs + 60) / 6).toFloat().coerceIn(0f, 10f)
                if (rms > 500) loudMillis += n * 1000L / SpeechInput.PCM_RATE
                onPcm?.let { cb -> runCatching { cb(bytes, n * 2) } }
                val out = sink
                if (out != null) {
                    try {
                        out.write(bytes, 0, n * 2)
                    } catch (e: IOException) {
                        if (sink === out) sink = null
                    }
                }
            }
        }, "pcm-capture").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        running = false
        runCatching { record.stop() }
        thread?.join(800)
        runCatching { record.release() }
        sink = null
    }
}

/**
 * Η «μηχανή» της ζωντανής μετάφρασης. Ζει σε όλη την εφαρμογή (όχι σε μια οθόνη), ώστε να συνεχίζει
 * όταν ο χρήστης πάει σε άλλη εφαρμογή με το παράθυρο υποτίτλων (μέσα από foreground service).
 *
 * Ταχύτητα: σε Android 13+ ο ήχος περνά σε ΜΙΑ συνεχή συνεδρία αναγνώρισης (χωρίς επανεκκινήσεις),
 * οι μακριές φράσεις «κόβονται» σε τμήματα όσο μιλά ο ομιλητής, και με κατεβασμένα πακέτα η μετάφραση
 * γίνεται στη συσκευή (δεκάδες ms).
 */
class LiveSession(
    private val context: Context,
    private val speech: SpeechInput,
    val vosk: VoskModels,
    private val offline: OfflineTranslator,
    private val repository: TranslationRepository,
    private val network: NetworkMonitor,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private var loopJob: Job? = null
    private var partialJob: Job? = null
    private var capture: PcmCapture? = null
    private var projection: MediaProjection? = null
    private var nextId = 1L
    private val translateLock = Mutex()
    private var committedUnits = 0

    /** null = άγνωστο, true/false μετά την πρώτη δοκιμή σε αυτή τη συσκευή. */
    private var streamWorks: Boolean? = null

    fun initLanguages(speaker: String, me: String) {
        if (!_state.value.running && _state.value.segments.isEmpty()) _state.update { it.copy(speakerLang = speaker, myLang = me) }
    }

    fun setSpeakerLang(code: String) {
        val wasRunning = _state.value.running
        if (wasRunning) restartWith { it.copy(speakerLang = code) } else _state.update { it.copy(speakerLang = code) }
    }

    fun setMyLang(code: String) = _state.update { it.copy(myLang = code) }

    fun swap() {
        if (_state.value.running) restartWith { it.copy(speakerLang = it.myLang, myLang = it.speakerLang) }
        else _state.update { it.copy(speakerLang = it.myLang, myLang = it.speakerLang) }
    }

    /** Αλλαγή πηγής· αν τρέχει, σταματά (η νέα πηγή ξεκινά με «Έναρξη»). */
    fun setSource(s: LiveSource) {
        if (_state.value.running) stop()
        _state.update { it.copy(source = s, deviceAudioUnsupported = false) }
    }
    fun setOverlay(on: Boolean) = _state.update { it.copy(overlay = on) }
    fun setQuick(q: Boolean) = _state.update { it.copy(quick = q) }
    fun changeFont(delta: Float) = _state.update { it.copy(fontScale = (it.fontScale + delta).coerceIn(0.8f, 2.2f)) }
    fun toggleOriginal() = _state.update { it.copy(showOriginal = !it.showOriginal) }
    fun clear() = _state.update { it.copy(segments = emptyList(), partial = "", partialTranslation = "", error = null) }
    fun consume() = _state.update { it.copy(unavailable = false, fatalSpeechError = null) }

    private fun restartWith(change: (LiveState) -> LiveState) {
        val src = _state.value.source
        val proj = projection
        stopInternal(keepProjection = true)
        _state.update(change)
        start(src, proj)
    }

    /** Έναρξη. Για [LiveSource.DEVICE_AUDIO] χρειάζεται [mediaProjection] (άδεια καταγραφής οθόνης/ήχου). */
    fun start(source: LiveSource, mediaProjection: MediaProjection? = null) {
        if (_state.value.running) return
        val lang0 = _state.value.speakerLang
        if (!vosk.supports(lang0) && !speech.isAvailable()) { _state.update { it.copy(unavailable = true) }; return }
        projection = mediaProjection
        _state.update {
            it.copy(running = true, source = source, warning = null, fatalSpeechError = null, error = null,
                deviceAudioUnsupported = false, engine = "", modelProgress = null)
        }
        committedUnits = 0
        loopJob = scope.launch {
            // 1) Vosk: συνεχής αναγνώριση στη συσκευή, για μικρόφωνο ΚΑΙ ήχο κινητού, και στο παρασκήνιο
            if (vosk.supports(lang0)) {
                if (!vosk.isInstalled(lang0)) {
                    val pj = launch { vosk.progress.collect { m -> _state.update { it.copy(modelProgress = m[lang0] ?: it.modelProgress) } } }
                    try {
                        _state.update { it.copy(modelProgress = -1f) }
                        vosk.download(lang0)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        _state.update { it.copy(running = false, error = e, modelProgress = null) }
                        return@launch
                    } finally {
                        pj.cancel()
                        _state.update { it.copy(modelProgress = null) }
                    }
                }
                val rec = if (source == LiveSource.DEVICE_AUDIO) mediaProjection?.let { createPlaybackRecord(it) } else createMicRecord()
                if (rec == null) {
                    if (source == LiveSource.DEVICE_AUDIO) failDeviceAudio() else _state.update { it.copy(running = false, fatalSpeechError = SpeechRecognizer.ERROR_AUDIO) }
                    return@launch
                }
                runVosk(rec, lang0)
                return@launch
            }
            // 2) Υπηρεσία ομιλίας της συσκευής (Google κ.λπ.)
            val canStream = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            if (source == LiveSource.DEVICE_AUDIO) {
                if (!canStream || mediaProjection == null) { failDeviceAudio(); return@launch }
                val rec = createPlaybackRecord(mediaProjection)
                if (rec == null) { failDeviceAudio(); return@launch }
                runStreaming(rec, allowFallback = false)
            } else {
                if (canStream && streamWorks != false) {
                    val rec = createMicRecord()
                    if (rec != null && runStreaming(rec, allowFallback = true)) return@launch
                }
                if (_state.value.running) runRestartLoop()
            }
        }
    }

    fun stop() = stopInternal(keepProjection = false)

    private fun stopInternal(keepProjection: Boolean) {
        loopJob?.cancel()
        partialJob?.cancel()
        capture?.stop(); capture = null
        if (!keepProjection) { runCatching { projection?.stop() }; projection = null }
        commitPartialIfAny()
        _state.update { it.copy(running = false, micLevel = 0f) }
    }

    private fun failDeviceAudio() {
        capture?.stop(); capture = null
        runCatching { projection?.stop() }; projection = null
        _state.update { it.copy(running = false, deviceAudioUnsupported = true) }
    }

    // ------------------------------------------------------------------ πηγές ήχου

    private fun hasMic() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun createMicRecord(): AudioRecord? {
        if (!hasMic()) return null
        return runCatching {
            val min = AudioRecord.getMinBufferSize(SpeechInput.PCM_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SpeechInput.PCM_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, SpeechInput.PCM_RATE),
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    private fun createPlaybackRecord(p: MediaProjection): AudioRecord? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !hasMic()) return null
        return runCatching {
            val config = AudioPlaybackCaptureConfiguration.Builder(p)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SpeechInput.PCM_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(SpeechInput.PCM_RATE * 2)
                .setAudioPlaybackCaptureConfig(config)
                .build()
                .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
        }.getOrNull()
    }

    // ------------------------------------------------------------------ Vosk

    private var voskModel: Pair<String, org.vosk.Model>? = null

    private suspend fun loadVosk(lang: String): org.vosk.Model = withContext(Dispatchers.IO) {
        voskModel?.takeIf { it.first == lang }?.second ?: run {
            voskModel?.second?.let { runCatching { it.close() } }
            val path = vosk.pathFor(lang) ?: throw IOException("Speech model missing")
            org.vosk.Model(path.absolutePath).also { voskModel = lang to it }
        }
    }

    private suspend fun runVosk(record: AudioRecord, lang: String) {
        val model = try {
            loadVosk(lang)
        } catch (e: Exception) {
            runCatching { record.release() }
            _state.update { it.copy(running = false, error = e) }
            return
        }
        val recognizer = org.vosk.Recognizer(model, SpeechInput.PCM_RATE.toFloat())
        val cap = PcmCapture(record)
        var lastPartial = ""
        var chunks = 0
        cap.onPcm = { bytes, len ->
            if (recognizer.acceptWaveForm(bytes, len)) {
                val text = runCatching { org.json.JSONObject(recognizer.result).optString("text") }.getOrDefault("")
                lastPartial = ""
                if (text.isNotBlank()) scope.launch { onFinal(text) }
            } else if (++chunks % 2 == 0) { // ανανέωση τρέχουσας φράσης κάθε ~200 ms
                val p = runCatching { org.json.JSONObject(recognizer.partialResult).optString("partial") }.getOrDefault("")
                if (p.isNotBlank() && p != lastPartial) {
                    lastPartial = p
                    scope.launch { onPartial(p) }
                }
            }
        }
        capture = cap
        cap.start()
        _state.update { it.copy(continuous = true, engine = "vosk", warning = null) }
        val levelJob = scope.launch { while (isActive) { _state.update { it.copy(micLevel = cap.level) }; delay(120) } }
        try {
            awaitCancellation()
        } finally {
            levelJob.cancel()
            cap.stop()
            if (capture === cap) capture = null
            runCatching { recognizer.close() }
        }
    }

    // ------------------------------------------------------------------ συνεχής συνεδρία (Android 13+)

    /**
     * Τρέχει συνεχείς συνεδρίες με δική μας πηγή ήχου. Επιστρέφει false αν η υπηρεσία αναγνώρισης
     * της συσκευής δεν υποστηρίζει εξωτερική πηγή ήχου (τότε χρησιμοποιείται η παλιά μέθοδος).
     */
    @SuppressLint("NewApi")
    private suspend fun runStreaming(record: AudioRecord, allowFallback: Boolean): Boolean {
        val cap = PcmCapture(record)
        capture = cap
        cap.start()
        val levelJob = scope.launch { while (isActive) { _state.update { it.copy(micLevel = cap.level) }; delay(120) } }
        val recognizers = buildList { add(false); if (speech.isOnDeviceAvailable()) add(true) }
        var which = 0
        var quickFailures = 0
        try {
            while (_state.value.running) {
                val onDevice = recognizers[which]
                val pipe = ParcelFileDescriptor.createPipe()
                val writer = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
                cap.sink = writer
                val loudAtStart = cap.loudMillis
                val started = SystemClock.elapsedRealtime()
                var gotAny = false
                var unsupported = false
                val lang = _state.value.speakerLang
                // Ασφάλεια: αν ακούγεται ομιλία αλλά δεν έρχεται κανένα αποτέλεσμα, η πηγή ήχου δεν υποστηρίζεται.
                coroutineScope {
                    val watchdog = launch {
                        while (isActive) {
                            delay(1000)
                            val elapsed = SystemClock.elapsedRealtime() - started
                            if (!gotAny && elapsed > 14_000 && cap.loudMillis - loudAtStart > 4_000) {
                                unsupported = true
                                runCatching { writer.close() }
                                break
                            }
                        }
                    }
                    try {
                        speech.listenStream(lang, pipe[0], preferOffline = !network.isOnline(), onDevice = onDevice).collect { ev ->
                            when (ev) {
                                is SpeechEvent.Partial -> { gotAny = true; onPartial(ev.text) }
                                is SpeechEvent.Segment -> { gotAny = true; onFinal(ev.text) }
                                is SpeechEvent.Final -> { gotAny = true; onFinal(ev.text) }
                                is SpeechEvent.Ready -> _state.update { it.copy(warning = null, continuous = true, engine = "google-stream") }
                                is SpeechEvent.Error -> {
                                    if (ev.code == SpeechRecognizer.ERROR_NETWORK || ev.code == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) {
                                        _state.update { it.copy(warning = ev.code) }
                                    }
                                }
                                else -> Unit
                            }
                        }
                    } finally {
                        watchdog.cancel()
                    }
                }
                cap.sink = null
                runCatching { writer.close() }
                runCatching { pipe[0].close() }
                commitPartialIfAny()
                if (!_state.value.running) break

                val elapsed = SystemClock.elapsedRealtime() - started
                if (!gotAny && elapsed < 5_000) quickFailures++ else if (gotAny) quickFailures = 0
                if (unsupported || quickFailures >= 2) {
                    quickFailures = 0
                    if (which + 1 < recognizers.size) { which++; continue }
                    streamWorks = false
                    _state.update { it.copy(continuous = false) }
                    if (!allowFallback) {
                        _state.update { it.copy(running = false, deviceAudioUnsupported = true) }
                    }
                    return false
                }
                if (gotAny) streamWorks = true
                delay(if (gotAny) 50 else 600)
            }
            return true
        } finally {
            levelJob.cancel()
            if (capture === cap) { cap.stop(); capture = null }
        }
    }

    // ------------------------------------------------------------------ παλιά μέθοδος (επανεκκινήσεις)

    private suspend fun runRestartLoop() {
        _state.update { it.copy(continuous = false, engine = "google-restart") }
        var failures = 0
        while (scope.isActive && _state.value.running) {
            val lang = _state.value.speakerLang
            var restartDelay = 0L
            try {
                speech.listen(lang, preferOffline = !network.isOnline(), longForm = true).collect { ev ->
                    when (ev) {
                        is SpeechEvent.Ready -> _state.update { it.copy(warning = null) }
                        is SpeechEvent.Level -> _state.update { it.copy(micLevel = ev.rmsDb) }
                        is SpeechEvent.Partial -> onPartial(ev.text)
                        is SpeechEvent.Final -> { failures = 0; onFinal(ev.text) }
                        is SpeechEvent.Segment -> onFinal(ev.text)
                        is SpeechEvent.Error -> when (ev.code) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> { commitPartialIfAny() }
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> { restartDelay = 400 }
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, 11 -> {
                                failures++
                                restartDelay = 1500
                                _state.update { it.copy(warning = ev.code) }
                            }
                            else -> {
                                failures++
                                restartDelay = 800
                                if (ev.code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS || ev.code == 12 || ev.code == 13) failures = 99
                            }
                        }
                        else -> Unit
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

    // ------------------------------------------------------------------ τμήματα & μετάφραση

    private fun noSpaces() = _state.value.speakerLang in setOf("zh", "ja", "th")

    private fun units(text: String): List<String> =
        if (noSpaces()) text.filter { !it.isWhitespace() }.map { it.toString() }
        else text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun join(u: List<String>) = if (noSpaces()) u.joinToString("") else u.joinToString(" ")

    /**
     * Τρέχουσα (μη ολοκληρωμένη) φράση. Αν μακραίνει πολύ, «κλειδώνουμε» το σταθερό της αρχικό κομμάτι
     * ως τμήμα, ώστε η μετάφραση να εμφανίζεται χωρίς να περιμένουμε παύση του ομιλητή.
     */
    private fun onPartial(text: String) {
        val u = units(text)
        val commitAt = if (noSpaces()) 40 else 16
        val keep = if (noSpaces()) 10 else 5
        if (committedUnits > u.size) committedUnits = u.size
        if (u.size - committedUnits >= commitAt) {
            val upto = u.size - keep
            addSegment(join(u.subList(committedUnits, upto)))
            committedUnits = upto
        }
        val shown = join(u.drop(committedUnits))
        _state.update { it.copy(partial = shown) }
        translatePartial(shown)
    }

    private fun onFinal(text: String) {
        partialJob?.cancel()
        val u = units(text)
        val rest = join(u.drop(minOf(committedUnits, u.size)))
        committedUnits = 0
        _state.update { it.copy(partial = "", partialTranslation = "") }
        addSegment(rest)
    }

    private fun commitPartialIfAny() {
        val p = _state.value.partial
        committedUnits = 0
        partialJob?.cancel()
        _state.update { it.copy(partial = "", partialTranslation = "") }
        if (p.isNotBlank()) addSegment(p)
    }

    private fun offlineReady(s: LiveState) =
        s.speakerLang in offline.downloaded.value && s.myLang in offline.downloaded.value

    /** Πρόχειρη μετάφραση της φράσης που ακούγεται (μόνο στη συσκευή: γρήγορη και χωρίς κόστος). */
    private fun translatePartial(text: String) {
        partialJob?.cancel()
        val st = _state.value
        if (!offlineReady(st) || text.length < 3) return
        partialJob = scope.launch {
            delay(200)
            try {
                val t = offline.translate(text, st.speakerLang, st.myLang)
                if (_state.value.partial == text) _state.update { it.copy(partialTranslation = t) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private fun addSegment(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val seg = LiveSegment(nextId++, clean)
        _state.update { it.copy(segments = (it.segments + seg).takeLast(MAX_SEGMENTS)) }
        translateSegment(seg.id)
    }

    private fun translateSegment(id: Long) {
        val st = _state.value
        val seg = st.segments.firstOrNull { it.id == id } ?: return
        scope.launch {
            translateLock.withLock {
                try {
                    val (text, mode) = if (st.quick && offlineReady(st)) {
                        offline.translate(seg.original, st.speakerLang, st.myLang) to "offline"
                    } else {
                        val r = repository.translate(seg.original, st.speakerLang, st.myLang, origin = "live", save = false)
                        r.text to r.mode
                    }
                    updateSeg(id) { it.copy(translated = text, failed = false, mode = mode) }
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

    fun retryFailed() = _state.value.segments.filter { it.failed }.forEach { translateSegment(it.id) }

    private fun updateSeg(id: Long, f: (LiveSegment) -> LiveSegment) =
        _state.update { s -> s.copy(segments = s.segments.map { if (it.id == id) f(it) else it }) }

    fun transcript(): String {
        val st = _state.value
        val header = "${Languages.displayName(st.speakerLang)} → ${Languages.displayName(st.myLang)}"
        return header + "\n\n" + st.segments.joinToString("\n\n") { s ->
            if (s.translated != null) "${s.original}\n→ ${s.translated}" else s.original
        }
    }

    suspend fun saveToHistory(): Boolean {
        val st = _state.value
        val done = st.segments.filter { it.translated != null }
        if (done.isEmpty()) return false
        val r = TranslationResult(
            sourceText = done.joinToString("\n") { it.original },
            text = done.joinToString("\n") { it.translated.orEmpty() },
            source = st.speakerLang, target = st.myLang, detected = false,
            mode = if (done.any { it.mode == "online" }) "online" else "offline", provider = null, historyId = null,
        )
        repository.saveAsFavorite(r, "live")
        return true
    }

    fun setError(e: Throwable?) = _state.update { it.copy(error = e) }

    companion object {
        const val MAX_SEGMENTS = 400
    }
}
