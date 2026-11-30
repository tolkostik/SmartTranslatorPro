package com.smarttranslator.pro.data

import com.google.mlkit.nl.translate.TranslateLanguage
import java.util.Locale

/**
 * Κατάλογος γλωσσών. Χρησιμοποιούμε τους κωδικούς του ML Kit (59 γλώσσες), ώστε κάθε γλώσσα της λίστας
 * να μεταφράζεται και offline. Τα ονόματα βγαίνουν από το Locale στη γλώσσα της διεπαφής (π.χ. «Γερμανικά»).
 */
object Languages {
    const val AUTO = "auto"

    val all: List<String> by lazy { TranslateLanguage.getAllLanguages().distinct() }

    fun isSupported(code: String?): Boolean = code != null && code in all

    fun displayName(code: String, uiLocale: Locale = Locale.getDefault()): String {
        if (code == AUTO) return ""
        val name = Locale.forLanguageTag(code).getDisplayLanguage(uiLocale)
        return if (name.isBlank() || name == code) code.uppercase(Locale.ROOT)
        else name.replaceFirstChar { if (it.isLowerCase()) it.titlecase(uiLocale) else it.toString() }
    }

    fun sortedByName(uiLocale: Locale = Locale.getDefault()): List<String> =
        all.sortedBy { displayName(it, uiLocale).lowercase(uiLocale) }

    /** Ετικέτα BCP-47 για αναγνώριση ομιλίας / φωνή (με περιοχή όπου βοηθάει). */
    fun speechTag(code: String): String = SPEECH_TAGS[code] ?: code

    fun locale(code: String): Locale = Locale.forLanguageTag(speechTag(code))

    /** Κωδικός από αναγνώριση γλώσσας (π.χ. «zh-Latn», «iw») → κωδικός καταλόγου ή null. */
    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank() || raw == "und") return null
        val base = raw.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        val mapped = when (base) {
            "iw" -> "he"
            "in" -> "id"
            "nb", "nn" -> "no"
            "fil" -> "tl"
            else -> base
        }
        return mapped.takeIf { isSupported(it) }
    }

    private val SPEECH_TAGS = mapOf(
        "en" to "en-US", "el" to "el-GR", "de" to "de-DE", "fr" to "fr-FR", "es" to "es-ES",
        "it" to "it-IT", "pt" to "pt-PT", "zh" to "zh-CN", "ja" to "ja-JP", "ko" to "ko-KR",
        "ru" to "ru-RU", "ar" to "ar-SA", "tr" to "tr-TR", "nl" to "nl-NL", "pl" to "pl-PL",
        "sv" to "sv-SE", "he" to "he-IL", "hi" to "hi-IN", "uk" to "uk-UA", "ro" to "ro-RO",
        "bg" to "bg-BG", "sq" to "sq-AL", "sr" to "sr-RS", "cs" to "cs-CZ", "hu" to "hu-HU",
    )
}
