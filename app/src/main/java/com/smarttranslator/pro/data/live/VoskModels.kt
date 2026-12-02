package com.smarttranslator.pro.data.live

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * Μοντέλα Vosk (αναγνώριση ομιλίας ΣΤΗ ΣΥΣΚΕΥΗ, συνεχής, χωρίς internet, ~40-130 MB).
 * Δουλεύουν με οποιαδήποτε πηγή ήχου (μικρόφωνο ή ήχο του κινητού), και στο παρασκήνιο,
 * σε Android 10+ – δεν εξαρτώνται από την υπηρεσία ομιλίας της Google.
 * Για γλώσσες χωρίς μικρό μοντέλο (π.χ. Ελληνικά) χρησιμοποιείται η αναγνώριση ομιλίας της συσκευής.
 */
class VoskModels(context: Context, private val http: OkHttpClient) {
    private val dir = File(context.filesDir, "vosk")

    private val _installed = MutableStateFlow(scan())
    val installed: StateFlow<Set<String>> = _installed.asStateFlow()

    /** γλώσσα → πρόοδος 0..1 (−1 άγνωστο) */
    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    fun supports(lang: String) = MODELS.containsKey(lang)
    fun sizeMb(lang: String) = SIZES[lang] ?: 50
    fun isInstalled(lang: String) = lang in _installed.value
    fun pathFor(lang: String): File? = MODELS[lang]?.let { File(dir, it) }?.takeIf { File(it, OK).exists() }

    private fun scan(): Set<String> = MODELS.filter { (_, name) -> File(File(dir, name), OK).exists() }.keys

    suspend fun download(lang: String) = withContext(Dispatchers.IO) {
        val name = MODELS[lang] ?: throw IOException("No speech model for $lang")
        dir.mkdirs()
        val tmp = File(dir, "$name.zip.part")
        _progress.update { it + (lang to -1f) }
        try {
            val req = Request.Builder().url("$BASE$name.zip").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Empty body")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        var last = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (total > 0 && read - last > 512 * 1024) {
                                last = read
                                _progress.update { it + (lang to read.toFloat() / total * 0.9f) }
                            }
                        }
                    }
                }
            }
            // Αποσυμπίεση (με προστασία από «zip slip»)
            val target = File(dir, name)
            target.deleteRecursively()
            val root = dir.canonicalPath + File.separator
            ZipInputStream(tmp.inputStream().buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val f = File(dir, e.name)
                    if (!f.canonicalPath.startsWith(root)) throw IOException("Bad zip entry")
                    if (e.isDirectory) f.mkdirs() else {
                        f.parentFile?.mkdirs()
                        f.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            if (!target.isDirectory) throw IOException("Unexpected model archive")
            File(target, OK).writeText("ok")
        } finally {
            tmp.delete()
            _progress.update { it - lang }
            _installed.value = scan()
        }
    }

    fun delete(lang: String) {
        MODELS[lang]?.let { File(dir, it).deleteRecursively() }
        _installed.value = scan()
    }

    companion object {
        private const val OK = ".installed"
        private const val BASE = "https://alphacephei.com/vosk/models/"

        /** Μικρά μοντέλα (alphacephei.com/vosk/models) */
        val MODELS = mapOf(
            "en" to "vosk-model-small-en-us-0.15",
            "de" to "vosk-model-small-de-0.15",
            "fr" to "vosk-model-small-fr-0.22",
            "es" to "vosk-model-small-es-0.42",
            "it" to "vosk-model-small-it-0.22",
            "pt" to "vosk-model-small-pt-0.3",
            "ru" to "vosk-model-small-ru-0.22",
            "uk" to "vosk-model-small-uk-v3-nano",
            "tr" to "vosk-model-small-tr-0.3",
            "nl" to "vosk-model-small-nl-0.22",
            "ca" to "vosk-model-small-ca-0.4",
            "fa" to "vosk-model-small-fa-0.42",
            "zh" to "vosk-model-small-cn-0.22",
            "ja" to "vosk-model-small-ja-0.22",
            "ko" to "vosk-model-small-ko-0.22",
            "hi" to "vosk-model-small-hi-0.22",
            "cs" to "vosk-model-small-cs-0.4-rhasspy",
            "pl" to "vosk-model-small-pl-0.22",
            "vi" to "vosk-model-small-vn-0.4",
            "ka" to "vosk-model-small-ka-0.42",
            "te" to "vosk-model-small-te-0.42",
            "gu" to "vosk-model-small-gu-0.42",
        )
        private val SIZES = mapOf(
            "en" to 40, "de" to 45, "fr" to 41, "es" to 39, "it" to 48, "pt" to 31, "ru" to 45, "uk" to 73, "tr" to 35,
            "nl" to 39, "ca" to 42, "fa" to 53, "zh" to 42, "ja" to 48, "ko" to 82, "hi" to 42, "cs" to 44, "pl" to 50,
            "vi" to 32, "ka" to 45, "te" to 58, "gu" to 100,
        )
    }
}
