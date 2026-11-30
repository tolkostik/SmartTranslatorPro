package com.smarttranslator.pro.util

import android.content.Context
import android.speech.SpeechRecognizer
import com.google.mlkit.common.MlKitException
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.DetectionFailedException
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.TextTooLongException
import com.smarttranslator.pro.data.net.BackendException
import com.smarttranslator.pro.data.ocr.OcrPackMissingException
import com.smarttranslator.pro.data.offline.MissingModelsException

fun backendMessage(ctx: Context, kind: BackendException.Kind): String = ctx.getString(
    when (kind) {
        BackendException.Kind.NOT_CONFIGURED -> R.string.err_backend_not_configured
        BackendException.Kind.NO_INTERNET -> R.string.err_no_internet
        BackendException.Kind.TIMEOUT -> R.string.err_timeout
        BackendException.Kind.UNAUTHORIZED -> R.string.err_unauthorized
        BackendException.Kind.QUOTA -> R.string.err_quota
        BackendException.Kind.BAD_REQUEST -> R.string.err_bad_request
        BackendException.Kind.SERVER -> R.string.err_server
        BackendException.Kind.BAD_RESPONSE -> R.string.err_bad_response
    }
)

/** Φιλικό μήνυμα σφάλματος στη γλώσσα της εφαρμογής. */
fun errorMessage(ctx: Context, e: Throwable): String = when (e) {
    is BackendException -> backendMessage(ctx, e.kind)
    is MissingModelsException -> {
        val names = e.languages.joinToString(", ") { Languages.displayName(it) }
        val base = ctx.getString(R.string.err_missing_models, names)
        if (e.onlineError != null) backendMessage(ctx, e.onlineError) + "\n" + base else base
    }
    is DetectionFailedException -> ctx.getString(R.string.err_detect)
    is TextTooLongException -> ctx.getString(R.string.err_too_long, e.max)
    is OcrPackMissingException -> ctx.getString(R.string.err_ocr_pack, Languages.displayName(e.lang))
    is com.smarttranslator.pro.WifiRequiredException ->
        ctx.getString(if (e.noInternet) R.string.err_no_internet else R.string.err_wifi_required)
    is MlKitException -> ctx.getString(R.string.err_mlkit, e.message ?: e.errorCode.toString())
    else -> ctx.getString(R.string.err_generic, e.message ?: e.javaClass.simpleName)
}

fun speechErrorMessage(ctx: Context, code: Int): String = ctx.getString(
    when (code) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.speech_no_match
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.speech_network
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.perm_mic_denied
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.speech_busy
        SpeechRecognizer.ERROR_AUDIO -> R.string.speech_audio
        12, 13 -> R.string.speech_lang_unsupported // ERROR_LANGUAGE_NOT_SUPPORTED / UNAVAILABLE (API 31+)
        else -> R.string.speech_generic
    }
)
