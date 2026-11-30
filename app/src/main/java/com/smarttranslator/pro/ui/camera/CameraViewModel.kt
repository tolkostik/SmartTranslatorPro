package com.smarttranslator.pro.ui.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.data.TranslationResult
import com.smarttranslator.pro.data.ocr.OcrScript
import com.smarttranslator.pro.data.speech.SpeakResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

data class CameraUiState(
    val lang: String = "en",
    val target: String = "el",
    val image: Bitmap? = null,
    val recognizing: Boolean = false,
    val ocrText: String = "",
    val noText: Boolean = false,
    val translating: Boolean = false,
    val result: TranslationResult? = null,
    val error: Throwable? = null,
    val downloading: Boolean = false,
    val speakIssue: SpeakResult? = null,
)

class CameraViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(CameraUiState())
    val state: StateFlow<CameraUiState> = _state.asStateFlow()
    val speaking = c.tts.speaking
    val downloaded = c.offline.downloaded
    val ocrInstalled = c.tessData.installed

    private var job: Job? = null

    init {
        viewModelScope.launch {
            val s = c.settings.current()
            _state.update { it.copy(lang = s.cameraLang, target = s.cameraTarget) }
        }
    }

    fun setLang(code: String) {
        _state.update { it.copy(lang = code) }
        viewModelScope.launch { c.settings.setCamera(code, _state.value.target) }
        _state.value.image?.let { process(it) }
    }

    fun setTarget(code: String) {
        _state.update { it.copy(target = code) }
        viewModelScope.launch { c.settings.setCamera(_state.value.lang, code) }
        if (_state.value.ocrText.isNotBlank()) translate()
    }

    /** Χρειάζεται κατέβασμα πακέτου OCR για τη γλώσσα κειμένου; */
    fun needsOcrPack(lang: String): Boolean {
        val s = OcrScript.forLanguage(lang)
        return s is OcrScript.Tesseract && !c.tessData.isInstalled(s.tessCode)
    }

    fun onCaptured(bitmap: Bitmap, rotation: Int) {
        val rotated = if (rotation == 0) bitmap else {
            val m = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        }
        process(downscale(rotated))
    }

    fun onPicked(ctx: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val bmp = withContext(Dispatchers.IO) { decode(ctx, uri) }
                process(bmp)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = e) }
            }
        }
    }

    fun onCaptureError(e: Throwable) = _state.update { it.copy(error = e) }

    fun process(bitmap: Bitmap) {
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(image = bitmap, recognizing = true, ocrText = "", noText = false, result = null, error = null) }
            try {
                val text = c.ocr.recognize(bitmap, _state.value.lang)
                _state.update { it.copy(ocrText = text, recognizing = false, noText = text.isBlank()) }
                if (text.isNotBlank()) doTranslate(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(recognizing = false, error = e) }
            }
        }
    }

    fun onOcrTextEdited(text: String) = _state.update { it.copy(ocrText = text) }

    fun translate() {
        val text = _state.value.ocrText
        if (text.isBlank()) return
        job?.cancel()
        job = viewModelScope.launch { doTranslate(text) }
    }

    private suspend fun doTranslate(text: String) {
        val st = _state.value
        if (st.lang == st.target) {
            _state.update { it.copy(result = null) }
            return
        }
        _state.update { it.copy(translating = true, error = null) }
        try {
            val r = c.repository.translate(text, st.lang, st.target, origin = "camera")
            _state.update { it.copy(result = r, translating = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(translating = false, error = e) }
        }
    }

    fun downloadOcrPackAndRetry() {
        viewModelScope.launch {
            _state.update { it.copy(downloading = true, error = null) }
            try {
                c.downloadOcrPack(_state.value.lang)
                _state.update { it.copy(downloading = false) }
                _state.value.image?.let { process(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(downloading = false, error = e) }
            }
        }
    }

    fun downloadModelsAndRetry(langs: List<String>) {
        viewModelScope.launch {
            _state.update { it.copy(downloading = true, error = null) }
            try {
                c.downloadTranslationPacks(langs)
                _state.update { it.copy(downloading = false) }
                translate()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(downloading = false, error = e) }
            }
        }
    }

    fun toggleFavorite() {
        val r = _state.value.result ?: return
        viewModelScope.launch {
            val id = r.historyId
            val updated = if (id != null) {
                c.repository.setFavorite(id, !r.favorite); r.copy(favorite = !r.favorite)
            } else r.copy(favorite = true, historyId = c.repository.saveAsFavorite(r, "camera"))
            _state.update { it.copy(result = updated) }
        }
    }

    fun speak() {
        val r = _state.value.result ?: return
        if (speaking.value == SPEAK_ID) { c.tts.stop(); return }
        viewModelScope.launch {
            val res = c.tts.speak(r.text, r.target, c.settings.current().speechRate, SPEAK_ID)
            if (res != SpeakResult.OK) _state.update { it.copy(speakIssue = res) }
        }
    }

    fun reset() {
        job?.cancel()
        _state.update { it.copy(image = null, ocrText = "", result = null, error = null, noText = false, recognizing = false, translating = false) }
    }

    fun consume() = _state.update { it.copy(speakIssue = null) }

    companion object {
        const val SPEAK_ID = "camera_result"
        private const val MAX_SIDE = 2400

        fun downscale(b: Bitmap): Bitmap {
            val m = max(b.width, b.height)
            if (m <= MAX_SIDE) return b
            val f = MAX_SIDE.toFloat() / m
            return Bitmap.createScaledBitmap(b, (b.width * f).toInt(), (b.height * f).toInt(), true)
        }

        fun decode(ctx: Context, uri: Uri): Bitmap {
            val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(ctx.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val m = max(info.size.width, info.size.height)
                    if (m > MAX_SIDE) {
                        val f = MAX_SIDE.toFloat() / m
                        decoder.setTargetSize((info.size.width * f).toInt(), (info.size.height * f).toInt())
                    }
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    ?: throw IllegalStateException("Cannot decode image")
            }
            return downscale(bmp)
        }
    }
}
