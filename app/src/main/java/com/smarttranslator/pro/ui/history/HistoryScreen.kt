package com.smarttranslator.pro.ui.history

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.PendingInput
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.db.TranslationEntity
import com.smarttranslator.pro.ui.components.ScreenHeader
import com.smarttranslator.pro.util.copyText
import com.smarttranslator.pro.util.shareText
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(c: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val flow = remember(tab, query) {
        if (tab == 0) c.repository.history(query) else c.repository.favorites()
    }
    val items by flow.collectAsState(initial = emptyList())
    val speaking by c.tts.speaking.collectAsState()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(stringResource(R.string.tab_history)) {
            IconButton(onClick = { confirmClear = true }) { Icon(Icons.Filled.DeleteSweep, stringResource(R.string.clear_history)) }
        }
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(stringResource(R.string.history_all)) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(stringResource(R.string.history_favorites)) })
        }
        if (tab == 0) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, stringResource(R.string.clear)) } }) else null,
                placeholder = { Text(stringResource(R.string.search_history)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            )
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp)) {
                Text(
                    stringResource(if (tab == 0) R.string.history_empty else R.string.favorites_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(12.dp), modifier = Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item ->
                    HistoryItem(
                        item = item,
                        speaking = speaking == "hist_${item.id}",
                        onOpen = { c.pendingInput.value = PendingInput(item.sourceText, item.sourceLang, item.targetLang) },
                        onFavorite = { scope.launch { c.repository.setFavorite(item.id, !item.favorite) } },
                        onCopy = { ctx.copyText(item.translatedText) },
                        onShare = { ctx.shareText("${item.sourceText}\n\n${item.translatedText}") },
                        onSpeak = {
                            if (speaking == "hist_${item.id}") c.tts.stop()
                            else scope.launch { c.tts.speak(item.translatedText, item.targetLang, c.settings.current().speechRate, "hist_${item.id}") }
                        },
                        onDelete = { scope.launch { c.repository.delete(item.id) } },
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_history)) },
            text = { Text(stringResource(R.string.clear_history_text)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; scope.launch { c.repository.clearHistory(keepFavorites = true) } }) {
                    Text(stringResource(R.string.clear_keep_favorites))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) }
                    TextButton(onClick = { confirmClear = false; scope.launch { c.repository.clearHistory(keepFavorites = false) } }) {
                        Text(stringResource(R.string.clear_all), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
        )
    }
}

@Composable
private fun HistoryItem(
    item: TranslationEntity,
    speaking: Boolean,
    onOpen: () -> Unit,
    onFavorite: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onSpeak: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 4.dp, bottom = 4.dp)) {
            Text(
                "${if (item.sourceLang == Languages.AUTO) "?" else Languages.displayName(item.sourceLang)} → ${Languages.displayName(item.targetLang)} · " +
                    DateUtils.getRelativeTimeSpanString(item.createdAt).toString() +
                    " · " + stringResource(if (item.mode == "online") R.string.mode_online_short else R.string.mode_offline_short),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(item.sourceText, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 10.dp))
            Text(item.translatedText, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(end = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onSpeak) { Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.speak), tint = if (speaking) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) }
                IconButton(onClick = onCopy) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.copy)) }
                IconButton(onClick = onShare) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
                IconButton(onClick = onFavorite) {
                    Icon(
                        if (item.favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        stringResource(if (item.favorite) R.string.unfavorite else R.string.favorite),
                        tint = if (item.favorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, stringResource(R.string.delete)) }
            }
        }
    }
}
