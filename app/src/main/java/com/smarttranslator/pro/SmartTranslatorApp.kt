package com.smarttranslator.pro

import android.app.Application
import android.content.Context
import com.smarttranslator.pro.data.TranslationRepository
import com.smarttranslator.pro.data.db.AppDatabase
import com.smarttranslator.pro.data.net.BackendClient
import com.smarttranslator.pro.data.net.NetworkMonitor
import com.smarttranslator.pro.data.ocr.OcrEngine
import com.smarttranslator.pro.data.ocr.TessDataManager
import com.smarttranslator.pro.data.offline.LanguageDetector
import com.smarttranslator.pro.data.offline.OfflineTranslator
import com.smarttranslator.pro.data.prefs.SettingsRepository
import com.smarttranslator.pro.data.speech.SpeechInput
import com.smarttranslator.pro.data.speech.TtsManager
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Κείμενο που πρέπει να ανοίξει στην οθόνη μετάφρασης (από κοινοποίηση ή από το ιστορικό). */
data class PendingInput(val text: String, val source: String? = null, val target: String? = null)

/** Χειροκίνητο dependency injection: ένα στιγμιότυπο ανά εφαρμογή. */
class AppContainer(context: Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val settings = SettingsRepository(context)
    val database = AppDatabase.create(context)
    val network = NetworkMonitor(context)
    val backend = BackendClient(http)
    val offline = OfflineTranslator()
    val detector = LanguageDetector()
    val tessData = TessDataManager(context, http)
    val ocr = OcrEngine(tessData, detector)
    val speech = SpeechInput(context)
    val tts = TtsManager(context)
    val repository = TranslationRepository(settings, backend, offline, detector, network, database.translations(),
        com.smarttranslator.pro.data.net.FreeOnlineTranslator(http))

    val pendingInput = MutableStateFlow<PendingInput?>(null)
    val voskModels = com.smarttranslator.pro.data.live.VoskModels(context, http)
    val live = com.smarttranslator.pro.data.live.LiveSession(context, speech, voskModels, offline, repository, network)

    /**
     * Κατεβάζει πακέτα offline μετάφρασης. Με «μόνο Wi-Fi» ενεργό και χρεώσιμη σύνδεση
     * αποτυγχάνει αμέσως (αλλιώς το ML Kit θα περίμενε επ' αόριστον για Wi-Fi).
     */
    suspend fun downloadTranslationPacks(langs: List<String>) {
        if (!network.isOnline()) throw WifiRequiredException(noInternet = true)
        val wifiOnly = settings.current().wifiOnlyDownloads
        if (wifiOnly && !network.isUnmetered()) throw WifiRequiredException(noInternet = false)
        // Τον έλεγχο Wi-Fi τον κάναμε ήδη· δεν βάζουμε requireWifi ώστε να μην «κολλάει» σε Ethernet κ.λπ.
        langs.forEach { offline.download(it, wifiOnly = false) }
    }

    suspend fun downloadOcrPack(lang: String) {
        val code = com.smarttranslator.pro.data.ocr.OcrScript.TESS_CODES[lang] ?: return
        if (!network.isOnline()) throw WifiRequiredException(noInternet = true)
        if (settings.current().wifiOnlyDownloads && !network.isUnmetered()) throw WifiRequiredException(noInternet = false)
        tessData.download(code)
    }
}

class WifiRequiredException(val noInternet: Boolean) : Exception(if (noInternet) "No internet" else "Wi-Fi required")

class SmartTranslatorApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

val Context.container: AppContainer get() = (applicationContext as SmartTranslatorApp).container
