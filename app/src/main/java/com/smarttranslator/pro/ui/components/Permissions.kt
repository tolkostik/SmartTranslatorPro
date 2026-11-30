package com.smarttranslator.pro.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.speech.SpeakResult
import com.smarttranslator.pro.data.speech.TtsManager
import com.smarttranslator.pro.util.openAppSettings
import com.smarttranslator.pro.util.safeStart
import kotlinx.coroutines.launch

fun Context.hasPermission(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Επιστρέφει συνάρτηση που εκτελεί το [onGranted] αφού εξασφαλίσει την άδεια μικροφώνου.
 * Αν ο χρήστης την έχει αρνηθεί μόνιμα, προτείνει άνοιγμα των ρυθμίσεων της εφαρμογής.
 */
@Composable
fun rememberMicAction(snackbar: SnackbarHostState, onGranted: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val granted = rememberUpdatedState(onGranted)
    val deniedMsg = ctx.getString(R.string.perm_mic_denied)
    val settingsLabel = ctx.getString(R.string.open_settings)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) granted.value() else scope.launch {
            val act = ctx.findActivity()
            val permanent = act != null && !ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.RECORD_AUDIO)
            val r = snackbar.showSnackbar(deniedMsg, actionLabel = if (permanent) settingsLabel else null, duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) ctx.openAppSettings()
        }
    }
    return {
        if (ctx.hasPermission(Manifest.permission.RECORD_AUDIO)) granted.value()
        else launcher.launch(Manifest.permission.RECORD_AUDIO)
    }
}

/** Μήνυμα για αποτυχία εκφώνησης, με κουμπί εγκατάστασης φωνών όπου βοηθάει. */
suspend fun showSpeakIssue(ctx: Context, snackbar: SnackbarHostState, issue: SpeakResult) {
    val msg = ctx.getString(
        when (issue) {
            SpeakResult.MISSING_DATA -> R.string.tts_missing_data
            SpeakResult.NOT_SUPPORTED -> R.string.tts_not_supported
            SpeakResult.NOT_READY -> R.string.tts_not_ready
            else -> R.string.tts_error
        }
    )
    val action = if (issue == SpeakResult.MISSING_DATA || issue == SpeakResult.NOT_SUPPORTED) ctx.getString(R.string.install_voices) else null
    val r = snackbar.showSnackbar(msg, actionLabel = action, duration = SnackbarDuration.Long)
    if (r == SnackbarResult.ActionPerformed) ctx.safeStart(TtsManager.installVoicesIntent())
}
