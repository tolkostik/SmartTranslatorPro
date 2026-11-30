package com.smarttranslator.pro.util

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.smarttranslator.pro.R

fun Context.copyText(text: String) {
    val cm = getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
    // Από Android 13 το σύστημα δείχνει δικό του μήνυμα αντιγραφής.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(R.string.copied)
}

fun Context.readClipboard(): String? {
    val cm = getSystemService(ClipboardManager::class.java)
    val clip = cm.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0).coerceToText(this)?.toString()
}

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    startActivity(Intent.createChooser(send, getString(R.string.share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun Context.openAppSettings() {
    val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    startActivity(i)
}

/** Ξεκινά intent χωρίς να «σκάσει» αν δεν υπάρχει εφαρμογή που το χειρίζεται. */
fun Context.safeStart(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    toast(R.string.error_no_app)
    false
}

fun Context.toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
