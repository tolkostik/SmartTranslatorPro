package com.smarttranslator.pro.data.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@Serializable
data class BackendTranslateRequest(val text: String, val source: String, val target: String)

@Serializable
data class BackendTranslateResponse(
    val translatedText: String,
    val detectedSource: String? = null,
    val provider: String? = null,
)

@Serializable
data class BackendHealth(val ok: Boolean = false, val provider: String? = null, val version: String? = null)

@Serializable
data class BackendError(val error: String = "", val code: String? = null)

class BackendException(val kind: Kind, message: String? = null, cause: Throwable? = null) :
    Exception(message, cause) {
    enum class Kind { NOT_CONFIGURED, NO_INTERNET, TIMEOUT, UNAUTHORIZED, QUOTA, BAD_REQUEST, SERVER, BAD_RESPONSE }
}

/**
 * Επικοινωνία με το δικό μας backend (π.χ. Cloudflare Worker). Το κλειδί του παρόχου μετάφρασης
 * (DeepL/Google/LibreTranslate) βρίσκεται ΜΟΝΟ στο backend· η εφαρμογή στέλνει μόνο το προαιρετικό
 * app token, που περιορίζει ποιος μπορεί να χρησιμοποιήσει το backend.
 */
class BackendClient(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val mediaJson = "application/json; charset=utf-8".toMediaType()

    suspend fun translate(baseUrl: String, token: String, req: BackendTranslateRequest): BackendTranslateResponse =
        call(baseUrl, token, "/v1/translate", json.encodeToString(req)) { body ->
            val r = json.decodeFromString<BackendTranslateResponse>(body)
            if (r.translatedText.isBlank() && req.text.isNotBlank()) throw BackendException(BackendException.Kind.BAD_RESPONSE)
            r
        }

    suspend fun health(baseUrl: String, token: String): BackendHealth =
        call(baseUrl, token, "/v1/health", null) { body -> json.decodeFromString<BackendHealth>(body) }

    private suspend fun <T> call(baseUrl: String, token: String, path: String, body: String?, parse: (String) -> T): T =
        withContext(Dispatchers.IO) {
            val base = baseUrl.trim().trimEnd('/')
            if (!base.startsWith("https://")) throw BackendException(BackendException.Kind.NOT_CONFIGURED)
            val builder = Request.Builder().url(base + path).header("Accept", "application/json")
            if (token.isNotBlank()) builder.header("X-App-Token", token)
            if (body != null) builder.post(body.toRequestBody(mediaJson)) else builder.get()
            try {
                http.newCall(builder.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    when {
                        resp.isSuccessful -> try {
                            parse(text)
                        } catch (e: BackendException) {
                            throw e
                        } catch (e: Exception) {
                            throw BackendException(BackendException.Kind.BAD_RESPONSE, e.message, e)
                        }
                        else -> {
                            val msg = runCatching { json.decodeFromString<BackendError>(text).error }.getOrNull()
                            throw BackendException(kindFor(resp.code), msg ?: "HTTP ${resp.code}")
                        }
                    }
                }
            } catch (e: BackendException) {
                throw e
            } catch (e: SocketTimeoutException) {
                throw BackendException(BackendException.Kind.TIMEOUT, e.message, e)
            } catch (e: UnknownHostException) {
                throw BackendException(BackendException.Kind.NO_INTERNET, e.message, e)
            } catch (e: IOException) {
                throw BackendException(BackendException.Kind.NO_INTERNET, e.message, e)
            } catch (e: IllegalArgumentException) {
                throw BackendException(BackendException.Kind.NOT_CONFIGURED, e.message, e)
            }
        }

    companion object {
        fun kindFor(code: Int): BackendException.Kind = when (code) {
            401, 403 -> BackendException.Kind.UNAUTHORIZED
            429, 456 -> BackendException.Kind.QUOTA
            in 400..499 -> BackendException.Kind.BAD_REQUEST
            else -> BackendException.Kind.SERVER
        }
    }
}
