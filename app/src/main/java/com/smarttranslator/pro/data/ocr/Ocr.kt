package com.smarttranslator.pro.data.ocr

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Ποια μηχανή OCR χρησιμοποιείται για κάθε γλώσσα. */
sealed interface OcrScript {
    data object Latin : OcrScript
    data object Chinese : OcrScript
    data object Japanese : OcrScript
    data object Korean : OcrScript
    data object Devanagari : OcrScript
    /** Tesseract με κατεβάσιμο πακέτο tessdata (π.χ. «ell» για Ελληνικά). */
    data class Tesseract(val tessCode: String) : OcrScript

    companion object {
        /**
         * Το ML Kit αναγνωρίζει μόνο Λατινικά, Κινέζικα, Ιαπωνικά, Κορεατικά και Devanagari.
         * Για Ελληνικά, Κυριλλικά, Αραβικά, Εβραϊκά κ.λπ. χρησιμοποιούμε Tesseract.
         */
        val TESS_CODES = mapOf(
            "el" to "ell", "ru" to "rus", "uk" to "ukr", "bg" to "bul", "be" to "bel", "mk" to "mkd",
            "ar" to "ara", "fa" to "fas", "he" to "heb", "th" to "tha", "ka" to "kat", "bn" to "ben",
            "gu" to "guj", "kn" to "kan", "ta" to "tam", "te" to "tel", "ur" to "urd",
        )

        fun forLanguage(lang: String): OcrScript = when {
            TESS_CODES.containsKey(lang) -> Tesseract(TESS_CODES.getValue(lang))
            lang == "zh" -> Chinese
            lang == "ja" -> Japanese
            lang == "ko" -> Korean
            lang == "hi" || lang == "mr" -> Devanagari
            else -> Latin
        }
    }
}

class OcrPackMissingException(val lang: String) : Exception("OCR pack missing for $lang")

/** Διαχείριση πακέτων tessdata_fast (κατέβασμα από το επίσημο repo του Tesseract). */
class TessDataManager(context: Context, private val http: OkHttpClient) {
    /** Ο φάκελος που περνάμε στο TessBaseAPI.init (πρέπει να περιέχει υποφάκελο tessdata). */
    val dataPath: File = File(context.filesDir, "tesseract")
    private val tessDir = File(dataPath, "tessdata")

    private val _installed = MutableStateFlow(scan())
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()

    private val _downloading = MutableStateFlow<Map<String, Float>>(emptyMap())
    /** tessCode → πρόοδος 0..1 (ή -1 αν άγνωστο μέγεθος). */
    val downloading: StateFlow<Map<String, Float>> = _downloading.asStateFlow()

    private fun scan(): Set<String> =
        tessDir.listFiles { f -> f.name.endsWith(".traineddata") && f.length() > 0 }
            ?.map { it.name.removeSuffix(".traineddata") }?.toSet() ?: emptySet()

    fun isInstalled(tessCode: String) = File(tessDir, "$tessCode.traineddata").let { it.exists() && it.length() > 0 }

    fun sizeOf(tessCode: String): Long = File(tessDir, "$tessCode.traineddata").length()

    suspend fun download(tessCode: String) = withContext(Dispatchers.IO) {
        tessDir.mkdirs()
        val target = File(tessDir, "$tessCode.traineddata")
        val tmp = File(tessDir, "$tessCode.part")
        _downloading.update { it + (tessCode to -1f) }
        try {
            val req = Request.Builder().url("$BASE_URL$tessCode.traineddata").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Empty body")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0 && read - lastReport > 128 * 1024) {
                                lastReport = read
                                _downloading.update { it + (tessCode to read.toFloat() / total) }
                            }
                        }
                    }
                }
                if (tmp.length() < 1024) throw IOException("Corrupt download")
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) throw IOException("Rename failed")
            }
        } finally {
            tmp.delete()
            _downloading.update { it - tessCode }
            _installed.value = scan()
        }
    }

    fun delete(tessCode: String) {
        File(tessDir, "$tessCode.traineddata").delete()
        _installed.value = scan()
    }

    companion object {
        const val BASE_URL = "https://github.com/tesseract-ocr/tessdata_fast/raw/main/"
    }
}

/** Αναγνώριση κειμένου από εικόνα, με την κατάλληλη μηχανή ανά γλώσσα. */
class OcrEngine(private val tessData: TessDataManager) {
    private val recognizers = HashMap<OcrScript, TextRecognizer>()
    private val tessLock = Mutex()

    private fun recognizer(script: OcrScript): TextRecognizer = synchronized(recognizers) {
        recognizers.getOrPut(script) {
            when (script) {
                OcrScript.Chinese -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                OcrScript.Japanese -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                OcrScript.Korean -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                OcrScript.Devanagari -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                else -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }
        }
    }

    /**
     * Αναγνωριστής για ζωντανή κάμερα (ML Kit, αρκετά γρήγορος για κάθε καρέ).
     * null για γλώσσες που χρειάζονται Tesseract (πολύ αργό για ζωντανή εικόνα).
     */
    fun liveRecognizer(lang: String): TextRecognizer? {
        val script = OcrScript.forLanguage(lang)
        return if (script is OcrScript.Tesseract) null else recognizer(script)
    }

    /** Επιστρέφει το κείμενο της εικόνας (με αλλαγές γραμμής). Κενό αν δεν βρέθηκε κείμενο. */
    suspend fun recognize(bitmap: Bitmap, lang: String): String {
        return when (val script = OcrScript.forLanguage(lang)) {
            is OcrScript.Tesseract -> recognizeTesseract(bitmap, lang, script.tessCode)
            else -> {
                val result = recognizer(script).process(InputImage.fromBitmap(bitmap, 0)).await()
                result.textBlocks.joinToString("\n\n") { block -> block.lines.joinToString("\n") { it.text } }.trim()
            }
        }
    }

    private suspend fun recognizeTesseract(bitmap: Bitmap, lang: String, code: String): String =
        tessLock.withLock {
            withContext(Dispatchers.Default) {
                if (!tessData.isInstalled(code)) throw OcrPackMissingException(lang)
                // Αν υπάρχει και το αγγλικό πακέτο, το συνδυάζουμε για μικτά κείμενα.
                val langs = if (code != "eng" && tessData.isInstalled("eng")) "$code+eng" else code
                val api = TessBaseAPI()
                try {
                    if (!api.init(tessData.dataPath.absolutePath, langs)) throw OcrPackMissingException(lang)
                    val argb = if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
                    else bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    api.setImage(argb)
                    api.getUTF8Text().orEmpty()
                        .lines().joinToString("\n") { it.trimEnd() }
                        .replace(Regex("\n{3,}"), "\n\n").trim()
                } finally {
                    api.recycle()
                }
            }
        }
}
