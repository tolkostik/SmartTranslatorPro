package com.smarttranslator.pro.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages

@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        actions()
    }
}

/** Όνομα γλώσσας για εμφάνιση (με «Αυτόματη αναγνώριση» για το auto). */
@Composable
fun languageLabel(code: String): String =
    if (code == Languages.AUTO) stringResource(R.string.lang_auto) else Languages.displayName(code)

/** Κουμπί που ανοίγει την επιλογή γλώσσας. */
@Composable
fun LanguageButton(
    code: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    allowAuto: Boolean = false,
    downloaded: Set<String> = emptySet(),
    detected: String? = null,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = modifier) {
        Column(Modifier.weight(1f, fill = false)) {
            Text(languageLabel(code), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (code == Languages.AUTO && detected != null) {
                Text(Languages.displayName(detected), style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
        Icon(Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
    }
    if (open) {
        LanguagePickerSheet(
            selected = code,
            allowAuto = allowAuto,
            downloaded = downloaded,
            onDismiss = { open = false },
            onSelected = { open = false; onSelected(it) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguagePickerSheet(
    selected: String,
    allowAuto: Boolean,
    downloaded: Set<String>,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val all = remember { Languages.sortedByName() }
    val filtered = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) all else all.filter {
            Languages.displayName(it).lowercase().contains(q) || it.contains(q) ||
                Languages.displayName(it, java.util.Locale.ENGLISH).lowercase().contains(q)
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            placeholder = { Text(stringResource(R.string.search_language)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxWidth().height(480.dp)) {
            if (allowAuto && query.isBlank()) {
                item {
                    LangRow(stringResource(R.string.lang_auto), selected == Languages.AUTO, offline = false, icon = true) {
                        onSelected(Languages.AUTO)
                    }
                    HorizontalDivider()
                }
            }
            items(filtered, key = { it }) { code ->
                LangRow(Languages.displayName(code), selected == code, offline = code in downloaded) { onSelected(code) }
            }
        }
    }
}

@Composable
private fun LangRow(name: String, selected: Boolean, offline: Boolean, icon: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(name, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        leadingContent = if (icon) ({ Icon(Icons.Filled.AutoAwesome, null) }) else null,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (offline) Icon(Icons.Filled.OfflinePin, stringResource(R.string.offline_available), tint = MaterialTheme.colorScheme.secondary)
                if (selected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** Κάρτα αποτελέσματος με εκφώνηση, αντιγραφή, κοινοποίηση και αγαπημένο. */
@Composable
fun ResultCard(
    text: String,
    caption: String?,
    favorite: Boolean,
    speaking: Boolean,
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onFavorite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            SelectionContainer {
                Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            if (caption != null) {
                Spacer(Modifier.height(6.dp))
                Text(caption, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f))
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = onSpeak) {
                    Icon(if (speaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp, stringResource(if (speaking) R.string.stop else R.string.speak))
                }
                IconButton(onClick = onCopy) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.copy)) }
                IconButton(onClick = onShare) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
                IconButton(onClick = onFavorite) {
                    Icon(
                        if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        stringResource(if (favorite) R.string.unfavorite else R.string.favorite),
                        tint = if (favorite) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

/** Κάρτα σφάλματος με προαιρετική ενέργεια επίλυσης. */
@Composable
fun ErrorCard(message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(message, color = MaterialTheme.colorScheme.onErrorContainer)
                if (actionLabel != null && onAction != null) {
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = onAction) { Text(actionLabel) }
                }
            }
        }
    }
}

@Composable
fun InfoChip(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit = {}) {
    AssistChip(onClick = onClick, label = { Text(text, maxLines = 1) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) })
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
