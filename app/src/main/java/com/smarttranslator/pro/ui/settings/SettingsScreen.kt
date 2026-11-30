package com.smarttranslator.pro.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.BuildConfig
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.net.BackendException
import com.smarttranslator.pro.data.prefs.AppSettings
import com.smarttranslator.pro.data.prefs.ThemeMode
import com.smarttranslator.pro.data.prefs.TranslationMode
import com.smarttranslator.pro.data.speech.TtsManager
import com.smarttranslator.pro.ui.components.ConfirmDialog
import com.smarttranslator.pro.ui.components.ScreenHeader
import com.smarttranslator.pro.util.backendMessage
import com.smarttranslator.pro.util.safeStart
import kotlinx.coroutines.launch

private sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Ok(val provider: String?) : TestState
    data class Fail(val message: String) : TestState
}

@Composable
fun SettingsScreen(c: AppContainer, onOpenPacks: () -> Unit) {
    val s by c.settings.flow.collectAsStateWithLifecycle(initialValue = null)
    val settings = s ?: return
    SettingsContent(c, settings, onOpenPacks)
}

@Composable
private fun SettingsContent(c: AppContainer, s: AppSettings, onOpenPacks: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf(s.backendUrl) }
    var token by rememberSaveable { mutableStateOf(s.appToken) }
    var showToken by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<TestState>(TestState.Idle) }
    var rate by remember { mutableFloatStateOf(s.speechRate) }
    var confirmClear by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(url, token) { saved = false }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        ScreenHeader(stringResource(R.string.tab_settings))

        // --- Εμφάνιση ---
        Section(stringResource(R.string.set_appearance))
        Label(stringResource(R.string.set_theme))
        Segmented(
            options = listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark).map { stringResource(it) },
            selected = s.theme.ordinal,
            onSelect = { scope.launch { c.settings.setTheme(ThemeMode.entries[it]) } },
        )
        Label(stringResource(R.string.set_app_language))
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val langIndex = when {
            tags.startsWith("el") -> 1
            tags.startsWith("en") -> 2
            else -> 0
        }
        Segmented(
            options = listOf(stringResource(R.string.theme_system), "Ελληνικά", "English"),
            selected = langIndex,
            onSelect = {
                val list = when (it) {
                    1 -> LocaleListCompat.forLanguageTags("el")
                    2 -> LocaleListCompat.forLanguageTags("en")
                    else -> LocaleListCompat.getEmptyLocaleList()
                }
                AppCompatDelegate.setApplicationLocales(list)
            },
        )

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        // --- Μετάφραση ---
        Section(stringResource(R.string.set_translation))
        Label(stringResource(R.string.set_mode))
        Segmented(
            options = listOf(R.string.mode_auto, R.string.mode_online, R.string.mode_offline).map { stringResource(it) },
            selected = s.mode.ordinal,
            onSelect = { scope.launch { c.settings.setMode(TranslationMode.entries[it]) } },
        )
        Text(
            stringResource(
                when (s.mode) {
                    TranslationMode.AUTO -> R.string.mode_auto_desc
                    TranslationMode.ONLINE -> R.string.mode_online_desc
                    TranslationMode.OFFLINE -> R.string.mode_offline_desc
                }
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        Label(stringResource(R.string.set_backend))
        Text(
            stringResource(R.string.set_backend_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        OutlinedTextField(
            value = url, onValueChange = { url = it.trim() },
            label = { Text(stringResource(R.string.backend_url)) },
            placeholder = { Text("https://smart-translator.<name>.workers.dev") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            isError = url.isNotEmpty() && !url.startsWith("https://"),
            supportingText = if (url.isNotEmpty() && !url.startsWith("https://")) ({ Text(stringResource(R.string.https_required)) }) else null,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        OutlinedTextField(
            value = token, onValueChange = { token = it.trim() },
            label = { Text(stringResource(R.string.app_token)) },
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showToken = !showToken }) {
                    Icon(if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, stringResource(R.string.show_hide))
                }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { scope.launch { c.settings.setBackend(url, token); saved = true } },
                enabled = url.isEmpty() || url.startsWith("https://"),
            ) { Text(stringResource(if (saved) R.string.saved else R.string.save)) }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = {
                    test = TestState.Running
                    scope.launch {
                        test = try {
                            val h = c.backend.health(url, token)
                            if (h.ok) TestState.Ok(h.provider) else TestState.Fail(ctx.getString(R.string.err_server))
                        } catch (e: BackendException) {
                            TestState.Fail(backendMessage(ctx, e.kind) + (e.message?.let { "\n$it" } ?: ""))
                        } catch (e: Exception) {
                            TestState.Fail(e.message ?: e.javaClass.simpleName)
                        }
                    }
                },
                enabled = url.startsWith("https://") && test != TestState.Running,
            ) { Text(stringResource(R.string.test_connection)) }
        }
        when (val t = test) {
            TestState.Running -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.testing))
            }
            is TestState.Ok -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.test_ok, t.provider ?: "?"))
            }
            is TestState.Fail -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                Spacer(Modifier.width(8.dp)); Text(t.message, color = MaterialTheme.colorScheme.error)
            }
            TestState.Idle -> Unit
        }

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        // --- Πακέτα ---
        Section(stringResource(R.string.set_packs))
        ListItem(
            headlineContent = { Text(stringResource(R.string.manage_packs)) },
            supportingContent = { Text(stringResource(R.string.manage_packs_desc)) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
            modifier = Modifier.clickable(onClick = onOpenPacks),
        )
        SwitchRow(stringResource(R.string.wifi_only), stringResource(R.string.wifi_only_desc), s.wifiOnlyDownloads) {
            scope.launch { c.settings.setWifiOnly(it) }
        }

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        // --- Ομιλία ---
        Section(stringResource(R.string.set_speech))
        Label(stringResource(R.string.speech_rate, String.format(java.util.Locale.ROOT, "%.1f", rate)))
        Slider(
            value = rate, onValueChange = { rate = it }, valueRange = 0.5f..2f, steps = 14,
            onValueChangeFinished = { scope.launch { c.settings.setSpeechRate(rate) } },
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        SwitchRow(stringResource(R.string.auto_speak), stringResource(R.string.auto_speak_desc), s.autoSpeakConversation) {
            scope.launch { c.settings.setAutoSpeak(it) }
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.install_voices)) },
            supportingContent = { Text(stringResource(R.string.install_voices_desc)) },
            trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
            modifier = Modifier.clickable { ctx.safeStart(TtsManager.installVoicesIntent()) },
        )

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        // --- Ιστορικό ---
        Section(stringResource(R.string.tab_history))
        SwitchRow(stringResource(R.string.save_history), stringResource(R.string.save_history_desc), s.saveHistory) {
            scope.launch { c.settings.setSaveHistory(it) }
        }
        ListItem(
            headlineContent = { Text(stringResource(R.string.clear_history), color = MaterialTheme.colorScheme.error) },
            supportingContent = { Text(stringResource(R.string.clear_history_text)) },
            modifier = Modifier.clickable { confirmClear = true },
        )

        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text(
            stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.clear_history),
            text = stringResource(R.string.clear_history_text),
            confirm = stringResource(R.string.clear_keep_favorites),
            onConfirm = { scope.launch { c.repository.clearHistory(keepFavorites = true) } },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
private fun Section(title: String) = Text(
    title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
)

@Composable
private fun Label(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        options.forEachIndexed { i, label ->
            SegmentedButton(
                selected = i == selected,
                onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(desc) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}
