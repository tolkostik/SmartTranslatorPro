package com.smarttranslator.pro.data.offline

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.smarttranslator.pro.data.Languages
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/** Λείπουν πακέτα γλωσσών για offline μετάφραση. */
class MissingModelsException(
    val languages: List<String>,
    /** Αν φτάσαμε στο offline επειδή απέτυχε το online, ο λόγος. */
    val onlineError: com.smarttranslator.pro.data.net.BackendException.Kind? = null,
) : Exception("Missing offline models: ${languages.joinToString()}")

/**
 * Offline μετάφραση με ML Kit. Τα πακέτα (~30 MB το καθένα) κατεβαίνουν πραγματικά από τους
 * servers της Google και αποθηκεύονται στη συσκευή. Τα αγγλικά είναι πάντα ενσωματωμένα.
 */
class OfflineTranslator {
    private val manager = RemoteModelManager.getInstance()
    private val translators = HashMap<Pair<String, String>, Translator>()
    private val lock = Mutex()

    private val _downloaded = MutableStateFlow<Set<String>>(setOf(TranslateLanguage.ENGLISH))
    val downloaded: StateFlow<Set<String>> = _downloaded.asStateFlow()

    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading.asStateFlow()

    suspend fun refresh(): Set<String> {
        val models = manager.getDownloadedModels(TranslateRemoteModel::class.java).await()
        val set = models.map { it.language }.toSet() + TranslateLanguage.ENGLISH
        _downloaded.value = set
        return set
    }

    suspend fun isDownloaded(lang: String): Boolean =
        lang == TranslateLanguage.ENGLISH || manager.isModelDownloaded(model(lang)).await()

    suspend fun missingFor(source: String, target: String): List<String> =
        listOf(source, target).distinct().filter { !isDownloaded(it) }

    suspend fun download(lang: String, wifiOnly: Boolean) {
        _downloading.update { it + lang }
        try {
            val cond = DownloadConditions.Builder().apply { if (wifiOnly) requireWifi() }.build()
            manager.download(model(lang), cond).await()
        } finally {
            _downloading.update { it - lang }
            refresh()
        }
    }

    suspend fun delete(lang: String) {
        if (lang == TranslateLanguage.ENGLISH) return
        lock.withLock {
            translators.entries.removeAll { (k, v) ->
                (k.first == lang || k.second == lang).also { if (it) v.close() }
            }
        }
        manager.deleteDownloadedModel(model(lang)).await()
        refresh()
    }

    /** Μεταφράζει μόνο αν υπάρχουν ήδη τα πακέτα (δεν κατεβάζει σιωπηλά). */
    suspend fun translate(text: String, source: String, target: String): String {
        require(Languages.isSupported(source) && Languages.isSupported(target)) { "Unsupported language" }
        if (source == target) return text
        val missing = missingFor(source, target)
        if (missing.isNotEmpty()) throw MissingModelsException(missing)
        val tr = lock.withLock {
            translators.getOrPut(source to target) {
                Translation.getClient(
                    TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
                )
            }
        }
        // Διατηρούμε τις αλλαγές γραμμής: το ML Kit μεταφράζει καλύτερα ανά γραμμή.
        return text.split('\n').map { line ->
            if (line.isBlank()) line else tr.translate(line).await()
        }.joinToString("\n")
    }

    private fun model(lang: String) = TranslateRemoteModel.Builder(lang).build()
}

/** Αυτόματη αναγνώριση γλώσσας (on-device, ML Kit). */
class LanguageDetector {
    private val client = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.35f).build()
    )

    /** Επιστρέφει κωδικό του καταλόγου ή null αν δεν είναι βέβαιο. */
    suspend fun detect(text: String): String? {
        if (text.isBlank()) return null
        val raw = client.identifyLanguage(text.take(500)).await()
        return Languages.normalize(raw)
    }

    /** Πιθανότερη γλώσσα και βεβαιότητα 0..1 (για να κρίνουμε αν ένα αποτέλεσμα OCR βγάζει νόημα). */
    suspend fun detectWithConfidence(text: String): Pair<String?, Float> {
        if (text.isBlank()) return null to 0f
        val list = client.identifyPossibleLanguages(text.take(500)).await()
        val top = list.maxByOrNull { it.confidence } ?: return null to 0f
        return Languages.normalize(top.languageTag) to top.confidence
    }
}
