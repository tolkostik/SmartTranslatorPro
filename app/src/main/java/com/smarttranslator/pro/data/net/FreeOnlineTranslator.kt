package com.smarttranslator.pro.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Δωρεάν online μετάφραση ΧΩΡΙΣ server και χωρίς κλειδί, για να δουλεύει η εφαρμογή αμέσως:
 *  1. Google (η ίδια δωρεάν υπηρεσία με το translate.google.com – ανεπίσημη χρήση)
 *  2. MyMemory (δωρεάν, ημερήσιο όριο)
 * Αν έχει ρυθμιστεί δικός σας server, προτιμάται εκείνος.
 */
class FreeOnlineTranslator(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    data class Result(val text: String, val detected: String?, val provider: String)

    /** [source] μπορεί να είναι «auto». [fallbackSource]: γλώσσα από αναγνώριση στη συσκευή (για MyMemory). */
    suspend fun translate(text: String, source: String, target: String, fallbackSource: String?): Result =
        withContext(Dispatchers.IO) {
            try {
                google(text, source, target)
            } catch (e: Exception) {
                val src = if (source == "auto") fallbackSource else source
                if (src == null) throw toBackend(e)
                try {
                    myMemory(text, src, target)
                } catch (e2: Exception) {
                    throw toBackend(e2)
                }
            }
        }

    private fun toBackend(e: Exception): BackendException = when (e) {
        is BackendException -> e
        is SocketTimeoutException -> BackendException(BackendException.Kind.TIMEOUT, e.message, e)
        is IOException -> BackendException(BackendException.Kind.NO_INTERNET, e.message, e)
        else -> BackendException(BackendException.Kind.BAD_RESPONSE, e.message, e)
    }

    private fun get(url: okhttp3.HttpUrl): String {
        http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw BackendException(BackendClient.kindFor(r.code), "HTTP ${r.code}")
            return body
        }
    }

    private fun google(text: String, source: String, target: String): Result {
        val m = { c: String -> when (c) { "zh" -> "zh-CN"; "he" -> "iw"; else -> c } }
        val out = StringBuilder()
        var detected: String? = null
        for (part in chunks(text, 1800)) {
            if (part.isBlank()) { out.append(part); continue }
            val url = "https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
                .addQueryParameter("client", "gtx")
                .addQueryParameter("sl", if (source == "auto") "auto" else m(source))
                .addQueryParameter("tl", m(target))
                .addQueryParameter("dt", "t")
                .addQueryParameter("q", part.trim())
                .build()
            val root = json.parseToJsonElement(get(url)).jsonArray
            val segs = root[0].jsonArray
            val t = segs.joinToString("") { seg ->
                (seg as? JsonArray)?.getOrNull(0)?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            if (t.isBlank()) throw BackendException(BackendException.Kind.BAD_RESPONSE, "empty")
            if (detected == null) detected = runCatching { root.getOrNull(2)?.jsonPrimitive?.contentOrNull }.getOrNull()
            out.append(part.takeWhile { it.isWhitespace() }).append(t).append(part.takeLastWhile { it.isWhitespace() })
        }
        return Result(out.toString(), detected?.let { if (it == "iw") "he" else it.substringBefore('-') }, "Google")
    }

    private fun myMemory(text: String, source: String, target: String): Result {
        val m = { c: String -> if (c == "zh") "zh-CN" else c }
        val out = StringBuilder()
        for (part in chunks(text, 450)) {
            if (part.isBlank()) { out.append(part); continue }
            val url = "https://api.mymemory.translated.net/get".toHttpUrl().newBuilder()
                .addQueryParameter("q", part.trim())
                .addQueryParameter("langpair", "${m(source)}|${m(target)}")
                .build()
            val obj: JsonObject = json.parseToJsonElement(get(url)).jsonObject
            val status = obj["responseStatus"]?.jsonPrimitive?.intOrNull ?: 0
            val t = obj["responseData"]?.jsonObject?.get("translatedText")?.jsonPrimitive?.contentOrNull.orEmpty()
            if (status == 429 || t.contains("USED ALL AVAILABLE", ignoreCase = true)) {
                throw BackendException(BackendException.Kind.QUOTA, "MyMemory quota")
            }
            if (status != 200 || t.isBlank()) throw BackendException(BackendException.Kind.BAD_REQUEST, "MyMemory $status")
            out.append(part.takeWhile { it.isWhitespace() }).append(t).append(part.takeLastWhile { it.isWhitespace() })
        }
        return Result(out.toString(), source, "MyMemory")
    }

    companion object {
        /** Κομμάτια ≤ max χαρακτήρες, κατά προτίμηση σε αλλαγή γραμμής / τέλος πρότασης / κενό. */
        fun chunks(text: String, max: Int): List<String> {
            val out = mutableListOf<String>()
            var rest = text
            while (rest.length > max) {
                val head = rest.substring(0, max)
                var cut = maxOf(head.lastIndexOf('\n'), head.lastIndexOf(". "), head.lastIndexOf("? "), head.lastIndexOf("! "))
                cut = if (cut > max * 0.4) cut + 1 else head.lastIndexOf(' ')
                if (cut <= 0) cut = max
                out += rest.substring(0, cut)
                rest = rest.substring(cut)
            }
            if (rest.isNotEmpty()) out += rest
            return out
        }
    }
}
