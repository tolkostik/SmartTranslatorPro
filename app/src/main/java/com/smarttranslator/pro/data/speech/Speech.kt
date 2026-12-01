package com.smarttranslator.pro.data.speech

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.smarttranslator.pro.data.Languages
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import java.util.UUID

sealed interface SpeechEvent {
    data object Ready : SpeechEvent
    data class Level(val rmsDb: Float) : SpeechEvent
    data class Partial(val text: String) : SpeechEvent
    data class Final(val text: String) : SpeechEvent
    data class Error(val code: Int) : SpeechEvent
    /** Ολοκληρωμένο τμήμα σε συνεχή (segmented) συνεδρία, Android 13+. */
    data class Segment(val text: String) : SpeechEvent
    /** Τέλος συνεχούς συνεδρίας. */
    data object SessionEnd : SpeechEvent
}

/** Αναγνώριση ομιλίας μέσω του SpeechRecognizer της συσκευής (απαιτεί άδεια RECORD_AUDIO). */
class SpeechInput(private val context: Context) {
    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /**
     * Συνεχής αναγνώριση από δική μας πηγή ήχου (PCM 16 bit, mono, 16 kHz) – Android 13+.
     * Μία συνεδρία χωρίς επανεκκινήσεις: τα τμήματα έρχονται ως [SpeechEvent.Segment].
     * Η συνεδρία τελειώνει όταν κλείσει ο ήχος (ή αν το διακόψει η υπηρεσία αναγνώρισης).
     * [onDevice]: χρήση της on-device υπηρεσίας (Android 13+) αντί της προεπιλεγμένης.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun listenStream(lang: String, audio: ParcelFileDescriptor, preferOffline: Boolean, onDevice: Boolean): Flow<SpeechEvent> = callbackFlow {
        val recognizer = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { trySend(SpeechEvent.Ready) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                trySend(SpeechEvent.Error(error))
                close()
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) trySend(SpeechEvent.Final(text))
                trySend(SpeechEvent.SessionEnd)
                close()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { trySend(SpeechEvent.Partial(it)) }
            }
            override fun onSegmentResults(segmentResults: Bundle) {
                val text = segmentResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isNotBlank()) trySend(SpeechEvent.Segment(text))
            }
            override fun onEndOfSegmentedSession() {
                trySend(SpeechEvent.SessionEnd)
                close()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val tag = Languages.speechTag(lang)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, PCM_RATE)
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        }
        recognizer.startListening(intent)
        awaitClose {
            recognizer.cancel()
            recognizer.destroy()
        }
    }

    fun isOnDeviceAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    companion object {
        const val PCM_RATE = 16000
    }

    /**
     * Ξεκινά ακρόαση στη γλώσσα [lang]. Πρέπει να συλλέγεται στο main thread.
     * Η ροή κλείνει μετά από Final ή Error. Η ακύρωση της ροής σταματά την ακρόαση.
     */
    fun listen(lang: String, preferOffline: Boolean, longForm: Boolean = false): Flow<SpeechEvent> = callbackFlow {
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { trySend(SpeechEvent.Ready) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { trySend(SpeechEvent.Level(rmsdB)) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                trySend(SpeechEvent.Error(error))
                close()
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (text.isBlank()) trySend(SpeechEvent.Error(SpeechRecognizer.ERROR_NO_MATCH))
                else trySend(SpeechEvent.Final(text))
                close()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { trySend(SpeechEvent.Partial(it)) }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val tag = Languages.speechTag(lang)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, tag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            if (longForm) {
                // Υπόδειξη για μακροσκελή ομιλία (διάλεξη): κλείσιμο φράσης μετά από παύση ~1,5 s
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 10_000L)
            }
        }
        recognizer.startListening(intent)
        awaitClose {
            recognizer.cancel()
            recognizer.destroy()
        }
    }
}

enum class SpeakResult { OK, NOT_READY, MISSING_DATA, NOT_SUPPORTED, ERROR }

/** Εκφώνηση κειμένου με τη μηχανή TTS της συσκευής. */
class TtsManager(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val _speaking = MutableStateFlow<String?>(null)
    /** Το id της εκφώνησης που παίζει (ή null). */
    val speaking: StateFlow<String?> = _speaking.asStateFlow()

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready.complete(status == TextToSpeech.SUCCESS)
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { _speaking.value = utteranceId }
            override fun onDone(utteranceId: String?) { if (_speaking.value == utteranceId) _speaking.value = null }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { if (_speaking.value == utteranceId) _speaking.value = null }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (_speaking.value == utteranceId) _speaking.value = null
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (_speaking.value == utteranceId) _speaking.value = null
            }
        })
    }

    suspend fun isLanguageAvailable(lang: String): Boolean {
        if (!ready.await()) return false
        return tts.isLanguageAvailable(Languages.locale(lang)) >= TextToSpeech.LANG_AVAILABLE
    }

    suspend fun speak(text: String, lang: String, rate: Float, id: String = UUID.randomUUID().toString()): SpeakResult {
        if (text.isBlank()) return SpeakResult.ERROR
        if (!ready.await()) return SpeakResult.NOT_READY
        when (tts.setLanguage(Languages.locale(lang))) {
            TextToSpeech.LANG_MISSING_DATA -> return SpeakResult.MISSING_DATA
            TextToSpeech.LANG_NOT_SUPPORTED -> return SpeakResult.NOT_SUPPORTED
        }
        tts.setSpeechRate(rate)
        val chunks = text.chunked(TextToSpeech.getMaxSpeechInputLength() - 1)
        chunks.forEachIndexed { i, chunk ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (tts.speak(chunk, mode, null, id) != TextToSpeech.SUCCESS) return SpeakResult.ERROR
        }
        return SpeakResult.OK
    }

    fun stop() {
        tts.stop()
        _speaking.value = null
    }

    fun shutdown() = tts.shutdown()

    companion object {
        /** Ανοίγει την εγκατάσταση φωνών της μηχανής TTS. */
        fun installVoicesIntent(): Intent =
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
