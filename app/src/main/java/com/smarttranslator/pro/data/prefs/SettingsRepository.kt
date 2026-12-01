package com.smarttranslator.pro.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.smarttranslator.pro.BuildConfig
import com.smarttranslator.pro.data.Languages
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** AUTO: online όταν υπάρχει σύνδεση και backend, αλλιώς offline. */
enum class TranslationMode { AUTO, ONLINE, OFFLINE }

data class AppSettings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val mode: TranslationMode = TranslationMode.AUTO,
    val backendUrl: String = BuildConfig.DEFAULT_BACKEND_URL,
    val appToken: String = "",
    val wifiOnlyDownloads: Boolean = true,
    val saveHistory: Boolean = true,
    val speechRate: Float = 1.0f,
    val autoSpeakConversation: Boolean = true,
    val lastSource: String = Languages.AUTO,
    val lastTarget: String = "en",
    val convA: String = "el",
    val convB: String = "en",
    val cameraLang: String = Languages.AUTO,
    val cameraTarget: String = "el",
) {
    val backendConfigured: Boolean get() = backendUrl.startsWith("https://")
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val mode = stringPreferencesKey("mode")
        val backendUrl = stringPreferencesKey("backend_url")
        val appToken = stringPreferencesKey("app_token")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val saveHistory = booleanPreferencesKey("save_history")
        val speechRate = floatPreferencesKey("speech_rate")
        val autoSpeak = booleanPreferencesKey("auto_speak")
        val lastSource = stringPreferencesKey("last_source")
        val lastTarget = stringPreferencesKey("last_target")
        val convA = stringPreferencesKey("conv_a")
        val convB = stringPreferencesKey("conv_b")
        val cameraLang = stringPreferencesKey("camera_lang")
        val cameraTarget = stringPreferencesKey("camera_target")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    suspend fun current(): AppSettings = flow.first()

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            theme = this[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            mode = this[K.mode]?.let { runCatching { TranslationMode.valueOf(it) }.getOrNull() } ?: d.mode,
            backendUrl = this[K.backendUrl] ?: d.backendUrl,
            appToken = this[K.appToken] ?: d.appToken,
            wifiOnlyDownloads = this[K.wifiOnly] ?: d.wifiOnlyDownloads,
            saveHistory = this[K.saveHistory] ?: d.saveHistory,
            speechRate = this[K.speechRate] ?: d.speechRate,
            autoSpeakConversation = this[K.autoSpeak] ?: d.autoSpeakConversation,
            lastSource = this[K.lastSource] ?: d.lastSource,
            lastTarget = this[K.lastTarget] ?: d.lastTarget,
            convA = this[K.convA] ?: d.convA,
            convB = this[K.convB] ?: d.convB,
            cameraLang = this[K.cameraLang] ?: d.cameraLang,
            cameraTarget = this[K.cameraTarget] ?: d.cameraTarget,
        )
    }

    suspend fun setTheme(v: ThemeMode) = context.dataStore.edit { it[K.theme] = v.name }
    suspend fun setMode(v: TranslationMode) = context.dataStore.edit { it[K.mode] = v.name }
    suspend fun setBackend(url: String, token: String) = context.dataStore.edit {
        it[K.backendUrl] = url.trim().trimEnd('/')
        it[K.appToken] = token.trim()
    }
    suspend fun setWifiOnly(v: Boolean) = context.dataStore.edit { it[K.wifiOnly] = v }
    suspend fun setSaveHistory(v: Boolean) = context.dataStore.edit { it[K.saveHistory] = v }
    suspend fun setSpeechRate(v: Float) = context.dataStore.edit { it[K.speechRate] = v }
    suspend fun setAutoSpeak(v: Boolean) = context.dataStore.edit { it[K.autoSpeak] = v }
    suspend fun setLastPair(source: String, target: String) = context.dataStore.edit {
        it[K.lastSource] = source
        it[K.lastTarget] = target
    }
    suspend fun setConversation(a: String, b: String) = context.dataStore.edit {
        it[K.convA] = a
        it[K.convB] = b
    }
    suspend fun setCamera(lang: String, target: String) = context.dataStore.edit {
        it[K.cameraLang] = lang
        it[K.cameraTarget] = target
    }
}
