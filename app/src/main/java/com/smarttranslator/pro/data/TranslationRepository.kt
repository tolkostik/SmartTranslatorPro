package com.smarttranslator.pro.data

import com.smarttranslator.pro.data.db.TranslationDao
import com.smarttranslator.pro.data.db.TranslationEntity
import com.smarttranslator.pro.data.net.BackendClient
import com.smarttranslator.pro.data.net.BackendException
import com.smarttranslator.pro.data.net.BackendTranslateRequest
import com.smarttranslator.pro.data.net.NetworkMonitor
import com.smarttranslator.pro.data.offline.LanguageDetector
import com.smarttranslator.pro.data.offline.MissingModelsException
import com.smarttranslator.pro.data.offline.OfflineTranslator
import com.smarttranslator.pro.data.prefs.SettingsRepository
import com.smarttranslator.pro.data.prefs.TranslationMode
import kotlinx.coroutines.flow.Flow

data class TranslationResult(
    val sourceText: String,
    val text: String,
    /** Η πραγματική γλώσσα πηγής (μετά την αυτόματη αναγνώριση). */
    val source: String,
    val target: String,
    val detected: Boolean,
    /** «online» ή «offline» */
    val mode: String,
    val provider: String?,
    /** Id στο ιστορικό, αν αποθηκεύτηκε. */
    val historyId: Long?,
    val favorite: Boolean = false,
)

class DetectionFailedException : Exception("Language detection failed")
class TextTooLongException(val max: Int) : Exception("Text too long")

/**
 * Κεντρική λογική μετάφρασης:
 *  - ONLINE: μόνο μέσω backend.
 *  - OFFLINE: μόνο ML Kit στη συσκευή.
 *  - AUTO: backend όταν υπάρχει σύνδεση και έχει ρυθμιστεί, αλλιώς (ή σε αποτυχία δικτύου) offline.
 */
class TranslationRepository(
    private val settings: SettingsRepository,
    private val backend: BackendClient,
    private val offline: OfflineTranslator,
    private val detector: LanguageDetector,
    private val network: NetworkMonitor,
    private val dao: TranslationDao,
    private val free: com.smarttranslator.pro.data.net.FreeOnlineTranslator,
) {
    suspend fun translate(text: String, source: String, target: String, origin: String = "text", save: Boolean = true): TranslationResult {
        val input = text.trim()
        if (input.length > MAX_CHARS) throw TextTooLongException(MAX_CHARS)
        val s = settings.current()
        // Online δουλεύει πάντα: με δικό σας server αν έχει ρυθμιστεί, αλλιώς με δωρεάν πηγές (Google, MyMemory)
        val online = network.isOnline()

        val result: TranslationResult = when (s.mode) {
            TranslationMode.ONLINE -> {
                if (!network.isOnline()) throw BackendException(BackendException.Kind.NO_INTERNET)
                translateOnline(input, source, target, s.backendUrl, s.appToken)
            }
            TranslationMode.OFFLINE -> translateOffline(input, source, target)
            TranslationMode.AUTO -> if (online) {
                try {
                    translateOnline(input, source, target, s.backendUrl, s.appToken)
                } catch (e: BackendException) {
                    if (!e.isRecoverableOffline()) throw e
                    try {
                        translateOffline(input, source, target)
                    } catch (m: MissingModelsException) {
                        throw MissingModelsException(m.languages, onlineError = e.kind)
                    }
                }
            } else {
                try {
                    translateOffline(input, source, target)
                } catch (m: MissingModelsException) {
                    throw MissingModelsException(m.languages, onlineError = BackendException.Kind.NO_INTERNET)
                }
            }
        }

        settings.setLastPairIfText(origin, source, target)
        if (!save || !s.saveHistory) return result
        val id = dao.insert(result.toEntity(origin))
        return result.copy(historyId = id)
    }

    private suspend fun SettingsRepository.setLastPairIfText(origin: String, source: String, target: String) {
        if (origin == "text" || origin == "voice") setLastPair(source, target)
    }

    private suspend fun translateOnline(text: String, source: String, target: String, url: String, token: String): TranslationResult {
        if (!url.startsWith("https://")) {
            // Χωρίς δικό σας server: δωρεάν πηγές
            val local = if (source == Languages.AUTO) runCatching { detector.detect(text) }.getOrNull() else null
            if (local != null && local == target) return TranslationResult(text, text, local, target, true, "online", null, null)
            val r = free.translate(text, source, target, local)
            val resolved = if (source == Languages.AUTO) local ?: Languages.normalize(r.detected) ?: Languages.AUTO else source
            return TranslationResult(text, r.text, resolved, target, source == Languages.AUTO, "online", r.provider, null)
        }
        // Αναγνώριση γλώσσας πρώτα στη συσκευή (δουλεύει με όλους τους παρόχους, ακόμα και όσους θέλουν γνωστή πηγή)
        val local = if (source == Languages.AUTO) runCatching { detector.detect(text) }.getOrNull() else null
        val sendSource = local ?: source
        if (sendSource == target) return TranslationResult(text, text, sendSource, target, true, "online", null, null)
        val r = backend.translate(url, token, BackendTranslateRequest(text, sendSource, target))
        val resolved = if (source == Languages.AUTO) local ?: Languages.normalize(r.detectedSource) ?: Languages.AUTO else source
        return TranslationResult(text, r.translatedText, resolved, target, source == Languages.AUTO, "online", r.provider, null)
    }

    private suspend fun translateOffline(text: String, source: String, target: String): TranslationResult {
        val src = if (source == Languages.AUTO) detector.detect(text) ?: throw DetectionFailedException() else source
        val out = offline.translate(text, src, target)
        return TranslationResult(text, out, src, target, source == Languages.AUTO, "offline", "ML Kit", null)
    }

    private fun BackendException.isRecoverableOffline() = kind in setOf(
        BackendException.Kind.NO_INTERNET, BackendException.Kind.TIMEOUT,
        BackendException.Kind.SERVER, BackendException.Kind.QUOTA, BackendException.Kind.BAD_RESPONSE,
    )

    // ---- Ιστορικό / αγαπημένα ----
    fun history(query: String): Flow<List<TranslationEntity>> =
        if (query.isBlank()) dao.observeAll() else dao.search(query.trim())

    fun favorites(): Flow<List<TranslationEntity>> = dao.observeFavorites()

    suspend fun setFavorite(id: Long, fav: Boolean) = dao.setFavorite(id, fav)

    /** Αγαπημένο για αποτέλεσμα που δεν είχε αποθηκευτεί (όταν το ιστορικό είναι απενεργοποιημένο). */
    suspend fun saveAsFavorite(r: TranslationResult, origin: String): Long =
        dao.insert(r.toEntity(origin).copy(favorite = true))

    suspend fun delete(id: Long) = dao.delete(id)
    suspend fun clearHistory(keepFavorites: Boolean) = if (keepFavorites) dao.clearNonFavorites() else dao.clearAll()

    private fun TranslationResult.toEntity(origin: String) = TranslationEntity(
        sourceText = sourceText, translatedText = text, sourceLang = source, targetLang = target,
        detected = detected, mode = mode, provider = provider, origin = origin, favorite = favorite,
    )

    companion object {
        const val MAX_CHARS = 5000
    }
}
