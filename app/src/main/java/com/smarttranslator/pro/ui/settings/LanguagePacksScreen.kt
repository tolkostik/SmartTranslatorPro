package com.smarttranslator.pro.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.ocr.OcrScript
import com.smarttranslator.pro.ui.components.ConfirmDialog
import com.smarttranslator.pro.util.errorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun LanguagePacksScreen(c: AppContainer, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<Pair<Int, String>?>(null) }

    val downloaded by c.offline.downloaded.collectAsStateWithLifecycle()
    val downloading by c.offline.downloading.collectAsStateWithLifecycle()
    val ocrInstalled by c.tessData.installed.collectAsStateWithLifecycle()
    val ocrDownloading by c.tessData.downloading.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { runCatching { c.offline.refresh() } }

    fun runSafely(block: suspend () -> Unit) = scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            snackbar.showSnackbar(errorMessage(ctx, e))
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                Text(stringResource(R.string.manage_packs), style = MaterialTheme.typography.titleLarge)
            }
            TabRow(selectedTabIndex = tab) {
                Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.packs_translation)) })
                Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.packs_ocr)) })
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text(stringResource(R.string.search_language)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            )

            val q = query.trim().lowercase()
            if (tab == 0) {
                val langs = remember(q) { Languages.sortedByName().filter { q.isEmpty() || Languages.displayName(it).lowercase().contains(q) } }
                Text(
                    stringResource(R.string.packs_translation_desc, downloaded.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(langs, key = { it }) { code ->
                        val isDown = code in downloaded
                        val isBusy = code in downloading
                        ListItem(
                            headlineContent = { Text(Languages.displayName(code)) },
                            supportingContent = {
                                Text(
                                    stringResource(
                                        when {
                                            code == "en" -> R.string.pack_builtin
                                            isBusy -> R.string.pack_downloading
                                            isDown -> R.string.pack_installed
                                            else -> R.string.pack_not_installed
                                        }
                                    )
                                )
                            },
                            leadingContent = {
                                if (isDown) Icon(Icons.Filled.OfflinePin, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            trailingContent = {
                                when {
                                    code == "en" -> Unit
                                    isBusy -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                    isDown -> IconButton(onClick = { toDelete = 0 to code }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
                                    else -> IconButton(onClick = { runSafely { c.downloadTranslationPacks(listOf(code)) } }) {
                                        Icon(Icons.Filled.Download, stringResource(R.string.download))
                                    }
                                }
                            },
                        )
                    }
                }
            } else {
                val langs = remember(q) {
                    OcrScript.TESS_CODES.keys.sortedBy { Languages.displayName(it) }
                        .filter { q.isEmpty() || Languages.displayName(it).lowercase().contains(q) }
                }
                Text(
                    stringResource(R.string.packs_ocr_desc),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(langs, key = { it }) { code ->
                        val tess = OcrScript.TESS_CODES.getValue(code)
                        val isDown = tess in ocrInstalled
                        val progress = ocrDownloading[tess]
                        ListItem(
                            headlineContent = { Text(Languages.displayName(code)) },
                            supportingContent = {
                                Text(
                                    when {
                                        progress != null -> stringResource(R.string.pack_downloading) +
                                            if (progress >= 0f) " ${(progress * 100).toInt()}%" else ""
                                        isDown -> stringResource(if (c.tessData.isBest(tess)) R.string.pack_installed else R.string.pack_installed_basic) + " · " +
                                            android.text.format.Formatter.formatShortFileSize(ctx, c.tessData.sizeOf(tess))
                                        else -> stringResource(R.string.pack_not_installed)
                                    }
                                )
                            },
                            leadingContent = {
                                if (isDown) Icon(Icons.Filled.OfflinePin, null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            trailingContent = {
                                when {
                                    progress != null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                    isDown -> Row {
                                        if (!c.tessData.isBest(tess)) {
                                            IconButton(onClick = { runSafely { c.downloadOcrPack(code) } }) {
                                                Icon(Icons.Filled.Refresh, stringResource(R.string.pack_upgrade))
                                            }
                                        }
                                        IconButton(onClick = { toDelete = 1 to code }) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
                                    }
                                    else -> IconButton(onClick = { runSafely { c.downloadOcrPack(code) } }) {
                                        Icon(Icons.Filled.Download, stringResource(R.string.download))
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    toDelete?.let { (kind, code) ->
        ConfirmDialog(
            title = stringResource(R.string.delete_pack_title),
            text = stringResource(R.string.delete_pack_text, Languages.displayName(code)),
            confirm = stringResource(R.string.delete),
            onConfirm = {
                if (kind == 0) runSafely { c.offline.delete(code) }
                else c.tessData.delete(OcrScript.TESS_CODES.getValue(code))
            },
            onDismiss = { toDelete = null },
        )
    }
}
