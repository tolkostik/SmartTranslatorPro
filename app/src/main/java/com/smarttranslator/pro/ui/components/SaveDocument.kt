package com.smarttranslator.pro.ui.components

import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.smarttranslator.pro.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Προτεινόμενο όνομα αρχείου, π.χ. «Ομιλία_2026-12-02_14-05.txt». */
fun docName(kind: String): String {
    val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ROOT).format(Date())
    val prefix = if (kind == "conversation") "Synomilia" else "Omilia"
    return "${prefix}_$stamp.txt"
}

/**
 * Αποθήκευση κειμένου σε έγγραφο (.txt, UTF-8) όπου διαλέξει ο χρήστης (Λήψεις, Drive κ.λπ.).
 * Τα .txt ανοίγουν στο Word, στο Google Docs και σε κάθε επεξεργαστή κειμένου.
 */
@Composable
fun rememberSaveDocument(snackbar: SnackbarHostState, content: () -> String): ManagedActivityResultLauncher<String, android.net.Uri?> {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val text = rememberUpdatedState(content)
    return rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())) // BOM: σωστά ελληνικά στο Word/Σημειωματάριο
                        out.write(text.value().replace("\n", "\r\n").toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            }
            snackbar.showSnackbar(ctx.getString(if (ok) R.string.document_saved else R.string.document_not_saved))
        }
    }
}
