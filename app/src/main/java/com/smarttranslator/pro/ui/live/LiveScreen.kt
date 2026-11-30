package com.smarttranslator.pro.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.smarttranslator.pro.ui.components.rememberMicAction
import com.smarttranslator.pro.util.copyText
import com.smarttranslator.pro.util.errorMessage
import com.smarttranslator.pro.util.shareText
import com.smarttranslator.pro.util.speechErrorMessage
import kotlinx.coroutines.launch

@Composable
fun LiveScreen(c: AppContainer, onOpenPacks: () -> Unit) {
    val vm: LiveViewModel = viewModel(factory = viewModelFactory { initializer { LiveViewModel(c) } })
    val st by vm.state.collectAsStateWithLifecycle()
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val mic = rememberMicAction(snackbar) { vm.toggle() }
    val list = rememberLazyListState()

    // Η οθόνη μένει αναμμένη όσο τρέχει η ζωντανή μετάφραση
    DisposableEffect(st.running) {
        view.keepScreenOn = st.running
        onDispose { view.keepScreenOn = false }
    }
    // Φεύγοντας από την οθόνη σταματά το μικρόφωνο
    DisposableEffect(Unit) { onDispose { vm.stop() } }

    LaunchedEffect(st.segments.size, st.partial.isNotEmpty()) {
        val count = st.segments.size + (if (st.partial.isNotEmpty()) 1 else 0)
        if (count > 0) list.animateScrollToItem(count - 1)
    }
    LaunchedEffect(st.unavailable, st.fatalSpeechError) {
        if (st.unavailable) { vm.consume(); snackbar.showSnackbar(ctx.getString(R.string.speech_unavailable)) }
        st.fatalSpeechError?.let { vm.consume(); snackbar.showSnackbar(ctx.getString(R.string.live_stopped, speechErrorMessage(ctx, it))) }
    }

    val transFont = (20 * st.fontScale).sp
    val origFont = (14 * st.fontScale).sp

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.live_speaker), style = MaterialTheme.typography.labelSmall)
                    LanguageButton(st.speakerLang, vm::setSpeakerLang, Modifier.fillMaxWidth(), downloaded = downloaded)
                }
                IconButton(onClick = vm::swap) { Icon(Icons.Filled.SwapHoriz, stringResource(R.string.swap)) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.live_me), style = MaterialTheme.typography.labelSmall)
                    LanguageButton(st.myLang, vm::setMyLang, Modifier.fillMaxWidth(), downloaded = downloaded)
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.changeFont(-0.15f) }) { Icon(Icons.Filled.ZoomOut, stringResource(R.string.live_smaller)) }
                IconButton(onClick = { vm.changeFont(0.15f) }) { Icon(Icons.Filled.ZoomIn, stringResource(R.string.live_bigger)) }
                IconButton(onClick = vm::toggleOriginal) {
                    Icon(if (st.showOriginal) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, stringResource(R.string.live_show_original))
                }
                Spacer(Modifier.weight(1f))
                val has = st.segments.isNotEmpty()
                IconButton(onClick = { ctx.copyText(vm.transcript()) }, enabled = has) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.copy)) }
                IconButton(onClick = { ctx.shareText(vm.transcript()) }, enabled = has) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
                IconButton(onClick = {
                    vm.saveToHistory { ok ->
                        scope.launch { snackbar.showSnackbar(ctx.getString(if (ok) R.string.live_saved else R.string.live_nothing_to_save)) }
                    }
                }, enabled = has) { Icon(Icons.Filled.Save, stringResource(R.string.live_save)) }
                IconButton(onClick = vm::clear, enabled = has && !st.running) { Icon(Icons.Filled.DeleteSweep, stringResource(R.string.clear)) }
            }

            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (st.segments.isEmpty() && st.partial.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.live_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(st.segments, key = { it.id }) { s ->
                    Column {
                        if (st.showOriginal) {
                            Text(s.original, fontSize = origFont, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        SelectionContainer {
                            when {
                                s.translated != null -> Text(s.translated, fontSize = transFont, lineHeight = transFont * 1.25f)
                                s.failed -> Text(stringResource(R.string.live_not_translated), fontSize = origFont, color = MaterialTheme.colorScheme.error)
                                else -> Text("…", fontSize = transFont, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (st.partial.isNotEmpty()) {
                    item(key = "partial") {
                        Column(
                            Modifier.fillMaxWidth()
                                .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp))
                                .padding(10.dp),
                        ) {
                            if (st.showOriginal || st.partialTranslation.isEmpty()) {
                                Text(st.partial, fontSize = origFont, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            if (st.partialTranslation.isNotEmpty()) {
                                Text(st.partialTranslation, fontSize = transFont, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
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
                    ErrorCard(errorMessage(ctx, e), stringResource(R.string.download_packs), { vm.downloadAndRetry(e.languages) }, Modifier.padding(horizontal = 12.dp))
                    TextButton(onClick = onOpenPacks, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.manage_packs)) }
                } else {
                    ErrorCard(errorMessage(ctx, e), stringResource(R.string.retry), vm::retryFailed, Modifier.padding(horizontal = 12.dp))
                }
            }
            st.warning?.let {
                Text(
                    speechErrorMessage(ctx, it),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                if (st.running) {
                    LinearProgressIndicator(
                        progress = { ((st.micLevel + 2f) / 12f).coerceIn(0.05f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                }
                Button(
                    onClick = { if (st.running) vm.stop() else mic() },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = if (st.running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors(),
                ) {
                    Icon(if (st.running) Icons.Filled.Stop else Icons.Filled.Mic, null, Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (st.running) stringResource(R.string.live_stop)
                        else stringResource(R.string.live_start, Languages.displayName(st.speakerLang), Languages.displayName(st.myLang)),
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
