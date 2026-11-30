package com.smarttranslator.pro.ui.translate

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.TranslationRepository
import com.smarttranslator.pro.data.net.BackendException
import com.smarttranslator.pro.data.offline.MissingModelsException
import com.smarttranslator.pro.data.prefs.AppSettings
import com.smarttranslator.pro.data.prefs.TranslationMode
import com.smarttranslator.pro.ui.components.ErrorCard
import com.smarttranslator.pro.ui.components.InfoChip
import com.smarttranslator.pro.ui.components.LanguageButton
import com.smarttranslator.pro.ui.components.ResultCard
import com.smarttranslator.pro.ui.components.ScreenHeader
import com.smarttranslator.pro.ui.components.rememberMicAction
import com.smarttranslator.pro.ui.components.showSpeakIssue
import com.smarttranslator.pro.util.copyText
import com.smarttranslator.pro.util.errorMessage
import com.smarttranslator.pro.util.readClipboard
import com.smarttranslator.pro.util.shareText
import com.smarttranslator.pro.util.speechErrorMessage

@Composable
fun TranslateScreen(c: AppContainer, onOpenSettings: () -> Unit, onOpenPacks: () -> Unit) {
    val vm: TranslateViewModel = viewModel(factory = viewModelFactory { initializer { TranslateViewModel(c) } })
    val st by vm.state.collectAsStateWithLifecycle()
    val speaking by vm.speaking.collectAsStateWithLifecycle()
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val mic = rememberMicAction(snackbar) { vm.startListening() }

    LaunchedEffect(st.message, st.speechError, st.speakIssue) {
        st.message?.let { key ->
            val res = when (key) {
                "swap_needs_source" -> R.string.swap_needs_source
                "same_language" -> R.string.same_language
                "speech_unavailable" -> R.string.speech_unavailable
                else -> R.string.err_generic_short
            }
            vm.consumeMessage()
            snackbar.showSnackbar(ctx.getString(res))
        }
        st.speechError?.let { code ->
            vm.consumeMessage()
            snackbar.showSnackbar(speechErrorMessage(ctx, code))
        }
        st.speakIssue?.let { issue ->
            vm.consumeMessage()
            showSpeakIssue(ctx, snackbar, issue)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 16.dp),
        ) {
            ScreenHeader(stringResource(R.string.app_name)) {
                val usingOnline = when (settings.mode) {
                    TranslationMode.ONLINE -> true
                    TranslationMode.OFFLINE -> false
                    TranslationMode.AUTO -> online && settings.backendConfigured
                }
                InfoChip(
                    text = stringResource(if (usingOnline) R.string.mode_online_short else R.string.mode_offline_short),
                    icon = if (usingOnline) Icons.Filled.Cloud else Icons.Filled.CloudOff,
                    onClick = onOpenSettings,
                )
                Spacer(Modifier.width(8.dp))
            }

            // Επιλογή γλωσσών
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LanguageButton(
                    code = st.source, onSelected = vm::setSource, allowAuto = true, downloaded = downloaded,
                    detected = st.result?.takeIf { it.detected }?.source, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = vm::swap) { Icon(Icons.Filled.SwapHoriz, stringResource(R.string.swap)) }
                LanguageButton(code = st.target, onSelected = vm::setTarget, downloaded = downloaded, modifier = Modifier.weight(1f))
            }

            // Είσοδος κειμένου
            OutlinedTextField(
                value = st.input,
                onValueChange = vm::onInput,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 140.dp),
                placeholder = { Text(stringResource(R.string.input_hint)) },
                textStyle = MaterialTheme.typography.titleMedium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { vm.translate() }),
                supportingText = { Text("${st.input.length} / ${TranslationRepository.MAX_CHARS}") },
                trailingIcon = if (st.input.isNotEmpty()) ({
                    IconButton(onClick = vm::clear) { Icon(Icons.Filled.Clear, stringResource(R.string.clear)) }
                }) else null,
            )
            if (st.listening) {
                LinearProgressIndicator(
                    progress = { ((st.micLevel + 2f) / 12f).coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                )
                Text(
                    stringResource(R.string.listening_in, Languages.displayName(vm.speechLanguage())),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledIconButton(
                    onClick = mic,
                    modifier = Modifier.size(52.dp),
                    colors = if (st.listening) IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
                    else IconButtonDefaults.filledIconButtonColors(),
                ) {
                    Icon(if (st.listening) Icons.Filled.Stop else Icons.Filled.Mic, stringResource(if (st.listening) R.string.stop else R.string.speak_now))
                }
                IconButton(onClick = {
                    val clip = ctx.readClipboard()
                    if (!clip.isNullOrBlank()) vm.onInput(clip)
                }) { Icon(Icons.Filled.ContentPaste, stringResource(R.string.paste)) }
                IconButton(onClick = vm::speakInput, enabled = st.input.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, stringResource(R.string.speak_source))
                }
                Spacer(Modifier.weight(1f))
                Button(onClick = vm::translate, enabled = st.input.isNotBlank() && !st.loading) {
                    if (st.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.Translate, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.translate))
                }
            }

            Spacer(Modifier.padding(6.dp))
            if (st.downloading) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Text(stringResource(R.string.downloading_packs), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }

            st.error?.let { e ->
                val (label, action) = when {
                    e is MissingModelsException -> stringResource(R.string.download_packs) to { vm.downloadAndRetry(e.languages) }
                    e is BackendException && (e.kind == BackendException.Kind.NOT_CONFIGURED || e.kind == BackendException.Kind.UNAUTHORIZED) ->
                        stringResource(R.string.open_settings) to onOpenSettings
                    e is BackendException -> stringResource(R.string.retry) to { vm.translate() }
                    e is com.smarttranslator.pro.WifiRequiredException -> stringResource(R.string.open_settings) to onOpenSettings
                    else -> stringResource(R.string.retry) to { vm.translate() }
                }
                ErrorCard(errorMessage(ctx, e), label, action, Modifier.padding(horizontal = 12.dp))
                if (e is MissingModelsException) {
                    androidx.compose.material3.TextButton(onClick = onOpenPacks, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.manage_packs))
                    }
                }
            }

            AnimatedVisibility(st.result != null) {
                val r = st.result
                if (r != null) {
                    val caption = buildString {
                        if (r.detected) append(stringResource(R.string.detected_language, Languages.displayName(r.source))).append(" · ")
                        append(stringResource(if (r.mode == "online") R.string.via_online else R.string.via_offline))
                        r.provider?.let { append(" (").append(it).append(")") }
                    }
                    ResultCard(
                        text = r.text,
                        caption = caption,
                        favorite = r.favorite,
                        speaking = speaking == TranslateViewModel.SPEAK_ID,
                        onSpeak = vm::speakResult,
                        onCopy = { ctx.copyText(r.text) },
                        onShare = { ctx.shareText(r.text) },
                        onFavorite = vm::toggleFavorite,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}
