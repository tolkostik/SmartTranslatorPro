package com.smarttranslator.pro.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.smarttranslator.pro.data.offline.LanguageDetector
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
                File(tessDir, "$tessCode.best").writeText(BASE_URL)
            }
        } finally {
            tmp.delete()
            _downloading.update { it - tessCode }
            _installed.value = scan()
        }
    }

    /** Αν το πακέτο είναι η ακριβέστερη έκδοση (tessdata_best). Παλιές λήψεις ήταν «fast». */
    fun isBest(tessCode: String) = File(tessDir, "$tessCode.best").exists()

    fun delete(tessCode: String) {
        File(tessDir, "$tessCode.traineddata").delete()
        File(tessDir, "$tessCode.best").delete()
        _installed.value = scan()
    }

    companion object {
        /** Τα «best» μοντέλα είναι αισθητά ακριβέστερα σε φωτογραφίες (λίγο μεγαλύτερα/αργότερα). */
        const val BASE_URL = "https://github.com/tesseract-ocr/tessdata_best/raw/main/"
    }
}

/** Αποτέλεσμα αυτόματης αναγνώρισης: κείμενο, γλώσσα που βρέθηκε, και αν το αποτέλεσμα είναι αξιόπιστο. */
data class OcrOutput(val text: String, val lang: String?, val confident: Boolean)

/**
 * Αναγνώριση κειμένου από εικόνα, με την κατάλληλη μηχανή ανά γλώσσα.
 *
 * Για Tesseract (Ελληνικά, Κυριλλικά κ.λπ.) η ακρίβεια σε φωτογραφίες βελτιώνεται πολύ αν:
 *  1. εντοπίσουμε πρώτα τις γραμμές κειμένου με το ML Kit (βρίσκει σωστά πού είναι το κείμενο
 *     ακόμα κι όταν δεν ξέρει να το διαβάσει),
 *  2. δώσουμε στο Tesseract κάθε γραμμή χωριστά, σε γκρι και σε κατάλληλο μέγεθος.
 */
class OcrEngine(private val tessData: TessDataManager, private val detector: LanguageDetector) {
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

    private suspend fun mlkit(bitmap: Bitmap, script: OcrScript): Text =
        recognizer(script).process(InputImage.fromBitmap(bitmap, 0)).await()

    private fun Text.joined(): String =
        textBlocks.joinToString("\n\n") { block -> block.lines.joinToString("\n") { it.text } }.trim()

    /** Θέσεις γραμμών (ανά μπλοκ) όπως τις βρίσκει το ML Kit. */
    private fun Text.lineBoxes(): List<List<Rect>> =
        textBlocks.map { b -> b.lines.mapNotNull { it.boundingBox } }.filter { it.isNotEmpty() }

    /** Επιστρέφει το κείμενο της εικόνας (με αλλαγές γραμμής). Κενό αν δεν βρέθηκε κείμενο. */
    suspend fun recognize(bitmap: Bitmap, lang: String): String {
        return when (val script = OcrScript.forLanguage(lang)) {
            is OcrScript.Tesseract -> {
                if (!tessData.isInstalled(script.tessCode)) throw OcrPackMissingException(lang)
                val boxes = runCatching { mlkit(bitmap, OcrScript.Latin).lineBoxes() }.getOrDefault(emptyList())
                tesseract(bitmap, lang, script.tessCode, boxes).first
            }
            else -> mlkit(bitmap, script).joined()
        }
    }

    /**
     * Αυτόματη αναγνώριση: δοκιμάζει ML Kit (λατινικοί χαρακτήρες) και τα εγκατεστημένα πακέτα Tesseract
     * και κρατά το αποτέλεσμα που «βγάζει νόημα» (αναγνώριση γλώσσας / βεβαιότητα Tesseract).
     */
    suspend fun recognizeAuto(bitmap: Bitmap, preferred: List<String>): OcrOutput {
        val latin = runCatching { mlkit(bitmap, OcrScript.Latin) }.getOrNull()
        val latinText = latin?.joined().orEmpty()
        val (latinLang, latinConf) = runCatching { detector.detectWithConfidence(latinText) }.getOrDefault(null to 0f)
        val latinScriptLang = latinLang != null && !OcrScript.TESS_CODES.containsKey(latinLang) &&
            OcrScript.forLanguage(latinLang) == OcrScript.Latin
        if (latinText.isNotBlank() && latinScriptLang && latinConf >= 0.6f) return OcrOutput(latinText, latinLang, true)

        val installed = OcrScript.TESS_CODES.filter { tessData.isInstalled(it.value) }.keys
        val order = (preferred.filter { it in installed } + installed).distinct().take(3)
        val boxes = latin?.lineBoxes().orEmpty()
        var best: Triple<String, Int, String>? = null
        for (lang in order) {
            val (t, conf) = tesseract(bitmap, lang, OcrScript.TESS_CODES.getValue(lang), boxes)
            if (t.isNotBlank() && (best == null || conf > best.second)) best = Triple(t, conf, lang)
        }
        if (best != null && best.second >= 60) return OcrOutput(best.first, best.third, true)
        if (latinText.isNotBlank() && latinScriptLang && latinConf >= 0.4f) return OcrOutput(latinText, latinLang, true)
        if (best != null && (latinText.isBlank() || best.second >= 45)) return OcrOutput(best.first, best.third, false)
        return OcrOutput(latinText, latinLang.takeIf { latinScriptLang }, false)
    }

    /** Tesseract ανά γραμμή (ή σε όλη την εικόνα αν δεν βρέθηκαν γραμμές). Επιστρέφει κείμενο και μέση βεβαιότητα 0..100. */
    private suspend fun tesseract(bitmap: Bitmap, lang: String, code: String, blocks: List<List<Rect>>): Pair<String, Int> =
        tessLock.withLock {
            withContext(Dispatchers.Default) {
                if (!tessData.isInstalled(code)) throw OcrPackMissingException(lang)
                // Αν υπάρχει και το αγγλικό πακέτο, το συνδυάζουμε για μικτά κείμενα.
                val langs = if (code != "eng" && tessData.isInstalled("eng")) "$code+eng" else code
                val api = TessBaseAPI()
                try {
                    if (!api.init(tessData.dataPath.absolutePath, langs)) throw OcrPackMissingException(lang)
                    if (blocks.isEmpty()) {
                        api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                        api.setImage(prepare(bitmap, null))
                        val t = api.getUTF8Text().orEmpty()
                        val conf = api.meanConfidence()
                        return@withContext t.lines().joinToString("\n") { it.trimEnd() }
                            .replace(Regex("\n{3,}"), "\n\n").trim() to conf
                    }
                    api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_LINE)
                    var weighted = 0L
                    var chars = 0L
                    val out = blocks.map { lines ->
                        lines.mapNotNull { r ->
                            api.setImage(prepare(bitmap, r))
                            val t = api.getUTF8Text().orEmpty().replace('\n', ' ').trim()
                            if (t.isEmpty()) return@mapNotNull null
                            val c = api.meanConfidence()
                            weighted += c.toLong() * t.length
                            chars += t.length
                            t
                        }.joinToString("\n")
                    }.filter { it.isNotBlank() }.joinToString("\n\n")
                    out to (if (chars == 0L) 0 else (weighted / chars).toInt())
                } finally {
                    api.recycle()
                }
            }
        }

    /** Περικοπή γραμμής (με περιθώριο), μετατροπή σε γκρι και κλιμάκωση ώστε τα γράμματα να έχουν ~50 px ύψος. */
    private fun prepare(src: Bitmap, r: Rect?): Bitmap {
        val area = if (r == null) Rect(0, 0, src.width, src.height) else {
            val padV = (r.height() * 0.25f).toInt() + 2
            val padH = (r.height() * 0.4f).toInt() + 2
            Rect(
                (r.left - padH).coerceAtLeast(0), (r.top - padV).coerceAtLeast(0),
                (r.right + padH).coerceAtMost(src.width), (r.bottom + padV).coerceAtMost(src.height),
            )
        }
        if (area.width() <= 1 || area.height() <= 1) return src.copy(Bitmap.Config.ARGB_8888, false)
        val scale = if (r == null) 1f else (72f / area.height()).coerceIn(0.5f, 4f)
        val w = (area.width() * scale).toInt().coerceAtLeast(1)
        val h = (area.height() * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        canvas.drawBitmap(src, area, Rect(0, 0, w, h), paint)
        return out
    }
}
