package com.smarttranslator.pro.ui.conversation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.offline.MissingModelsException
import com.smarttranslator.pro.ui.components.ErrorCard
import com.smarttranslator.pro.ui.components.LanguageButton
import com.smarttranslator.pro.ui.components.ScreenHeader
import com.smarttranslator.pro.ui.components.rememberMicAction
import com.smarttranslator.pro.ui.components.showSpeakIssue
import com.smarttranslator.pro.util.copyText
import com.smarttranslator.pro.util.shareText
import com.smarttranslator.pro.util.errorMessage
import com.smarttranslator.pro.util.speechErrorMessage

/** Καρτέλα «Συνομιλία»: δύο άτομα ή ζωντανή μετάφραση ομιλίας/διάλεξης. */
@Composable
fun ConversationScreen(c: AppContainer, onOpenPacks: () -> Unit) {
    var mode by rememberSaveable { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        androidx.compose.material3.TabRow(selectedTabIndex = mode) {
            androidx.compose.material3.Tab(mode == 0, { mode = 0 }, text = { Text(stringResource(R.string.conv_two_people)) })
            androidx.compose.material3.Tab(mode == 1, { mode = 1 }, text = { Text(stringResource(R.string.conv_live)) })
        }
        Box(Modifier.weight(1f)) {
            if (mode == 0) TwoPersonScreen(c, onOpenPacks)
            else com.smarttranslator.pro.ui.live.LiveScreen(c, onOpenPacks)
        }
    }
}

@Composable
private fun TwoPersonScreen(c: AppContainer, onOpenPacks: () -> Unit) {
    val vm: ConversationViewModel = viewModel(factory = viewModelFactory { initializer { ConversationViewModel(c) } })
    val st by vm.state.collectAsStateWithLifecycle()
    val speaking by vm.speaking.collectAsStateWithLifecycle()
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var pendingSide by remember { mutableStateOf(Side.A) }
    val mic = rememberMicAction(snackbar) { vm.listen(pendingSide) }
    val saveDoc = com.smarttranslator.pro.ui.components.rememberSaveDocument(snackbar) { vm.transcript() }
    var typing by rememberSaveable { mutableStateOf<Side?>(null) }
    val list = rememberLazyListState()

    LaunchedEffect(st.messages.size) {
        if (st.messages.isNotEmpty()) list.animateScrollToItem(st.messages.size - 1)
    }
    LaunchedEffect(st.speechError, st.speakIssue, st.unavailable) {
        st.speechError?.let { vm.consume(); snackbar.showSnackbar(speechErrorMessage(ctx, it)) }
        st.speakIssue?.let { vm.consume(); showSpeakIssue(ctx, snackbar, it) }
        if (st.unavailable) { vm.consume(); snackbar.showSnackbar(ctx.getString(R.string.speech_unavailable)) }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(stringResource(R.string.tab_conversation)) {
                IconButton(onClick = vm::toggleFaceToFace) {
                    Icon(Icons.Filled.ScreenRotation, stringResource(R.string.face_to_face),
                        tint = if (st.faceToFace) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { saveDoc.launch(com.smarttranslator.pro.ui.components.docName("conversation")) }, enabled = st.messages.isNotEmpty()) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Description, stringResource(R.string.save_document))
                }
                IconButton(onClick = { ctx.shareText(vm.transcript()) }, enabled = st.messages.isNotEmpty()) {
                    Icon(androidx.compose.material.icons.Icons.Filled.Share, stringResource(R.string.share))
                }
                IconButton(onClick = vm::clear, enabled = st.messages.isNotEmpty()) {
                    Icon(Icons.Filled.DeleteSweep, stringResource(R.string.clear_conversation))
                }
            }

            // Πρόσωπο με πρόσωπο: η τελευταία φράση για το άτομο Β εμφανίζεται ανάποδα στο πάνω μέρος.
            if (st.faceToFace) {
                val last = st.messages.lastOrNull()
                val forB = when {
                    last == null -> stringResource(R.string.face_to_face_hint)
                    last.side == Side.A -> last.translated
                    else -> last.original
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(12.dp).rotate(180f),
                ) {
                    Text(forB, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(20.dp))
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                LanguageButton(st.langA, { vm.setLang(Side.A, it) }, Modifier.weight(1f), downloaded = downloaded)
                IconButton(onClick = vm::swapLanguages) { Icon(Icons.Filled.SwapVert, stringResource(R.string.swap)) }
                LanguageButton(st.langB, { vm.setLang(Side.B, it) }, Modifier.weight(1f), downloaded = downloaded)
            }

            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
            ) {
                if (st.messages.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.conversation_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(st.messages, key = { it.id }) { m ->
                    Bubble(
                        m = m,
                        speaking = speaking == "conv_${m.id}",
                        onSpeak = { vm.speak(m) },
                        onCopy = { ctx.copyText(m.translated) },
                    )
                }
            }

            if (st.listening != null || st.translating != null) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    val side = st.listening ?: st.translating!!
                    Text(
                        if (st.listening != null) stringResource(R.string.listening_in, Languages.displayName(vm.lang(side)))
                        else stringResource(R.string.translating),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (st.partial.isNotBlank()) Text(st.partial, style = MaterialTheme.typography.bodyLarge)
                    if (st.listening != null) LinearProgressIndicator(
                        progress = { ((st.micLevel + 2f) / 12f).coerceIn(0.05f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                }
            }
            if (st.downloading) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.downloading_packs))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            st.error?.let { e ->
                if (e is MissingModelsException) {
                    ErrorCard(errorMessage(ctx, e), stringResource(R.string.download_packs), { vm.downloadAndRetry(e.languages) }, Modifier.padding(12.dp))
                    TextButton(onClick = onOpenPacks, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.manage_packs)) }
                } else {
                    ErrorCard(errorMessage(ctx, e), stringResource(R.string.retry), vm::retry, Modifier.padding(12.dp))
                }
            }

            // Κουμπιά μικροφώνου για τα δύο άτομα
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SpeakerPanel(
                    label = Languages.displayName(st.langA),
                    listening = st.listening == Side.A,
                    busy = st.translating == Side.A,
                    color = MaterialTheme.colorScheme.primary,
                    onMic = { pendingSide = Side.A; mic() },
                    onType = { typing = Side.A },
                    modifier = Modifier.weight(1f),
                )
                SpeakerPanel(
                    label = Languages.displayName(st.langB),
                    listening = st.listening == Side.B,
                    busy = st.translating == Side.B,
                    color = MaterialTheme.colorScheme.secondary,
                    onMic = { pendingSide = Side.B; mic() },
                    onType = { typing = Side.B },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    typing?.let { side ->
        var text by rememberSaveable(side) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { typing = null },
            title = { Text(stringResource(R.string.type_in, Languages.displayName(vm.lang(side)))) },
            text = { OutlinedTextField(text, { text = it }, minLines = 2, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = { typing = null; vm.send(side, text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.translate)) }
            },
            dismissButton = { TextButton(onClick = { typing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun SpeakerPanel(
    label: String,
    listening: Boolean,
    busy: Boolean,
    color: Color,
    onMic: () -> Unit,
    onType: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        ExtendedFloatingActionButton(
            onClick = onMic,
            containerColor = if (listening) MaterialTheme.colorScheme.error else color,
            contentColor = Color.White,
            modifier = Modifier.fillMaxWidth().height(64.dp),
            icon = {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                else Icon(if (listening) Icons.Filled.Stop else Icons.Filled.Mic, null)
            },
            text = { Text(label, maxLines = 1) },
        )
        TextButton(onClick = onType) {
            Icon(Icons.Filled.Keyboard, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.type))
        }
    }
}

@Composable
private fun Bubble(m: ConvMessage, speaking: Boolean, onSpeak: () -> Unit, onCopy: () -> Unit) {
    val isA = m.side == Side.A
    val bg = if (isA) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
    val fg = if (isA) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isA) Arrangement.Start else Arrangement.End) {
        Column(
            Modifier.widthIn(max = 320.dp)
                .background(bg, RoundedCornerShape(16.dp))
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 4.dp),
        ) {
            Text(m.original, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.7f), modifier = Modifier.padding(end = 10.dp))
            Spacer(Modifier.height(4.dp))
            SelectionContainer {
                Text(m.translated, style = MaterialTheme.typography.titleMedium, color = fg, modifier = Modifier.padding(end = 10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${Languages.displayName(m.sourceLang)} → ${Languages.displayName(m.targetLang)}",
                    style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.6f), modifier = Modifier.weight(1f, fill = false),
                )
                IconButton(onClick = onSpeak) {
                    Icon(if (speaking) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.speak), tint = fg)
                }
                IconButton(onClick = onCopy) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.copy), tint = fg) }
            }
        }
    }
}
