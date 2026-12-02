package com.smarttranslator.pro.ui.live

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.live.LiveSource
import com.smarttranslator.pro.data.offline.MissingModelsException
import com.smarttranslator.pro.service.LiveCaptionService
import com.smarttranslator.pro.ui.components.ErrorCard
import com.smarttranslator.pro.ui.components.LanguageButton
import com.smarttranslator.pro.ui.components.hasPermission
import com.smarttranslator.pro.ui.components.docName
import com.smarttranslator.pro.ui.components.rememberMicAction
import com.smarttranslator.pro.ui.components.rememberSaveDocument
import com.smarttranslator.pro.util.copyText
import com.smarttranslator.pro.util.errorMessage
import com.smarttranslator.pro.util.safeStart
import com.smarttranslator.pro.util.shareText
import com.smarttranslator.pro.util.speechErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveScreen(c: AppContainer, onOpenPacks: () -> Unit) {
    val live = c.live
    val st by live.state.collectAsStateWithLifecycle()
    val downloaded by c.offline.downloaded.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val list = rememberLazyListState()
    var showOptions by rememberSaveable { mutableStateOf(true) }
    var downloading by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val s = c.settings.current()
        live.initLanguages(s.convB, s.convA)
        runCatching { c.offline.refresh() }
    }

    // --- άδειες / εκκίνηση ---
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) {
            LiveCaptionService.start(ctx, LiveSource.DEVICE_AUDIO, r.resultCode, r.data)
        }
    }
    val overlayLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        live.setOverlay(Settings.canDrawOverlays(ctx))
    }
    fun begin() {
        if (Build.VERSION.SDK_INT >= 33 && !ctx.hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (st.source == LiveSource.DEVICE_AUDIO) {
            val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
            projectionLauncher.launch(mpm.createScreenCaptureIntent())
        } else {
            LiveCaptionService.start(ctx, LiveSource.MIC)
        }
    }
    val mic = rememberMicAction(snackbar) { begin() }
    val saveDoc = rememberSaveDocument(snackbar) { live.transcript() }

    fun toggleOverlay(on: Boolean) {
        if (!on) { live.setOverlay(false); return }
        if (Settings.canDrawOverlays(ctx)) live.setOverlay(true)
        else {
            val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
            runCatching { overlayLauncher.launch(i) }.onFailure { ctx.safeStart(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)) }
        }
    }

    DisposableEffect(st.running) {
        view.keepScreenOn = st.running
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(st.segments.size, st.partial.isNotEmpty()) {
        val count = st.segments.size + (if (st.partial.isNotEmpty()) 1 else 0)
        if (count > 0) list.animateScrollToItem(count - 1)
    }
    LaunchedEffect(st.unavailable, st.fatalSpeechError, st.deviceAudioUnsupported) {
        if (st.unavailable) { live.consume(); snackbar.showSnackbar(ctx.getString(R.string.speech_unavailable)) }
        st.fatalSpeechError?.let { live.consume(); snackbar.showSnackbar(ctx.getString(R.string.live_stopped, speechErrorMessage(ctx, it))) }
        if (st.deviceAudioUnsupported) snackbar.showSnackbar(ctx.getString(R.string.live_device_unsupported), duration = SnackbarDuration.Long)
    }

    val transFont = (20 * st.fontScale).sp
    val origFont = (14 * st.fontScale).sp
    val packsReady = st.speakerLang in downloaded && st.myLang in downloaded

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.live_speaker), style = MaterialTheme.typography.labelSmall)
                    LanguageButton(st.speakerLang, live::setSpeakerLang, Modifier.fillMaxWidth(), downloaded = downloaded)
                }
                IconButton(onClick = live::swap) { Icon(Icons.Filled.SwapHoriz, stringResource(R.string.swap)) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.live_me), style = MaterialTheme.typography.labelSmall)
                    LanguageButton(st.myLang, live::setMyLang, Modifier.fillMaxWidth(), downloaded = downloaded)
                }
            }

            // --- Επιλογές ---
            Row(
                Modifier.fillMaxWidth().clickable { showOptions = !showOptions }.padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.live_options), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (st.running && st.engine.isNotEmpty()) {
                    Text(
                        stringResource(
                            when (st.engine) {
                                "vosk" -> R.string.live_engine_vosk
                                "google-stream" -> R.string.live_mode_continuous
                                else -> R.string.live_mode_restart
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                    )
                }
                Icon(if (showOptions) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
            }
            if (showOptions) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    SegmentedButton(
                        selected = st.source == LiveSource.MIC, onClick = { live.setSource(LiveSource.MIC) },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) { Text(stringResource(R.string.live_src_mic), maxLines = 1) }
                    SegmentedButton(
                        selected = st.source == LiveSource.DEVICE_AUDIO, onClick = { live.setSource(LiveSource.DEVICE_AUDIO) },
                        shape = SegmentedButtonDefaults.itemShape(1, 2), enabled = Build.VERSION.SDK_INT >= 29,
                    ) { Text(stringResource(R.string.live_src_device), maxLines = 1) }
                }
                Text(
                    stringResource(
                        when {
                            Build.VERSION.SDK_INT < 29 -> R.string.live_src_device_needs10
                            st.source == LiveSource.DEVICE_AUDIO && Build.VERSION.SDK_INT < 33 && !live.vosk.supports(st.speakerLang) ->
                                R.string.live_src_device_needs13
                            st.source == LiveSource.DEVICE_AUDIO -> R.string.live_src_device_desc
                            else -> R.string.live_src_mic_desc
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
                val voskOk = live.vosk.supports(st.speakerLang)
                val voskInstalled by live.vosk.installed.collectAsStateWithLifecycle()
                Text(
                    if (voskOk) stringResource(
                        if (st.speakerLang in voskInstalled) R.string.live_asr_vosk_ready else R.string.live_asr_vosk_download,
                        Languages.displayName(st.speakerLang), live.vosk.sizeMb(st.speakerLang),
                    ) else stringResource(R.string.live_asr_system, Languages.displayName(st.speakerLang)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
                OptionRow(stringResource(R.string.live_overlay), stringResource(R.string.live_overlay_desc), st.overlay, ::toggleOverlay)
                OptionRow(
                    stringResource(R.string.live_quick),
                    stringResource(if (packsReady) R.string.live_quick_desc else R.string.live_quick_needs_packs),
                    st.quick, live::setQuick,
                )
                if (!packsReady && !downloading) {
                    TextButton(
                        onClick = {
                            downloading = true
                            scope.launch {
                                try {
                                    c.downloadTranslationPacks(listOf(st.speakerLang, st.myLang).filter { it !in downloaded }.distinct())
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    snackbar.showSnackbar(errorMessage(ctx, e))
                                } finally {
                                    downloading = false
                                }
                            }
                        },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text(stringResource(R.string.live_download_pair)) }
                }
                if (downloading) {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(stringResource(R.string.downloading_packs), style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { live.changeFont(-0.15f) }) { Icon(Icons.Filled.ZoomOut, stringResource(R.string.live_smaller)) }
                IconButton(onClick = { live.changeFont(0.15f) }) { Icon(Icons.Filled.ZoomIn, stringResource(R.string.live_bigger)) }
                IconButton(onClick = live::toggleOriginal) {
                    Icon(if (st.showOriginal) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, stringResource(R.string.live_show_original))
                }
                Spacer(Modifier.weight(1f))
                val has = st.segments.isNotEmpty()
                IconButton(onClick = { ctx.copyText(live.transcript()) }, enabled = has) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.copy)) }
                IconButton(onClick = { ctx.shareText(live.transcript()) }, enabled = has) { Icon(Icons.Filled.Share, stringResource(R.string.share)) }
                IconButton(onClick = { saveDoc.launch(docName("live")) }, enabled = has) {
                    Icon(Icons.Filled.Description, stringResource(R.string.save_document))
                }
                IconButton(onClick = {
                    scope.launch {
                        val ok = live.saveToHistory()
                        snackbar.showSnackbar(ctx.getString(if (ok) R.string.live_saved else R.string.live_nothing_to_save))
                    }
                }, enabled = has) { Icon(Icons.Filled.Save, stringResource(R.string.live_save)) }
                IconButton(onClick = live::clear, enabled = has && !st.running) { Icon(Icons.Filled.DeleteSweep, stringResource(R.string.clear)) }
            }

            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (st.segments.isEmpty() && st.partial.isEmpty()) {
                    item {
                        Text(stringResource(R.string.live_hint), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(st.segments, key = { it.id }) { s ->
                    Column {
                        if (st.showOriginal) Text(s.original, fontSize = origFont, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

            st.modelProgress?.let { p ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(
                        stringResource(R.string.live_model_downloading, Languages.displayName(st.speakerLang)) +
                            if (p >= 0f) " ${(p * 100).toInt()}%" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (p >= 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            st.error?.let { e ->
                if (e is MissingModelsException) {
                    ErrorCard(errorMessage(ctx, e), stringResource(R.string.manage_packs), onOpenPacks, Modifier.padding(horizontal = 12.dp))
                } else {
                    ErrorCard(errorMessage(ctx, e), stringResource(R.string.retry), live::retryFailed, Modifier.padding(horizontal = 12.dp))
                }
            }
            st.warning?.let {
                Text(speechErrorMessage(ctx, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp))
            }

            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                if (st.running) {
                    LinearProgressIndicator(
                        progress = { ((st.micLevel + 2f) / 12f).coerceIn(0.05f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    )
                }
                Button(
                    onClick = { if (st.running) LiveCaptionService.stop(ctx) else mic() },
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

@Composable
private fun OptionRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
