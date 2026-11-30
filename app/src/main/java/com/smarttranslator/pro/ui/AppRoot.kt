package com.smarttranslator.pro.ui

import android.app.Activity
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.prefs.AppSettings
import com.smarttranslator.pro.data.prefs.ThemeMode
import com.smarttranslator.pro.ui.camera.CameraScreen
import com.smarttranslator.pro.ui.conversation.ConversationScreen
import com.smarttranslator.pro.ui.history.HistoryScreen
import com.smarttranslator.pro.ui.settings.LanguagePacksScreen
import com.smarttranslator.pro.ui.settings.SettingsScreen
import com.smarttranslator.pro.ui.theme.SmartTranslatorTheme
import com.smarttranslator.pro.ui.translate.TranslateScreen
import androidx.compose.foundation.isSystemInDarkTheme

object Routes {
    const val TRANSLATE = "translate"
    const val CONVERSATION = "conversation"
    const val CAMERA = "camera"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val PACKS = "packs"
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab(Routes.TRANSLATE, R.string.tab_translate, Icons.Filled.Translate),
    Tab(Routes.CONVERSATION, R.string.tab_conversation, Icons.Filled.Forum),
    Tab(Routes.CAMERA, R.string.tab_camera, Icons.Filled.PhotoCamera),
    Tab(Routes.HISTORY, R.string.tab_history, Icons.Filled.History),
    Tab(Routes.SETTINGS, R.string.tab_settings, Icons.Filled.Settings),
)

@Composable
fun AppRoot(container: AppContainer) {
    val settings by container.settings.flow.collectAsStateWithLifecycle(initialValue = AppSettings())
    SmartTranslatorTheme(settings.theme) {
        SystemBarsAppearance(settings.theme)
        val nav = rememberNavController()
        val backStack by nav.currentBackStackEntryAsState()
        val current = backStack?.destination?.route
        val pending by container.pendingInput.collectAsStateWithLifecycle()

        // Κείμενο από κοινοποίηση/ιστορικό → πάμε στην οθόνη μετάφρασης.
        LaunchedEffect(pending) {
            if (pending != null && current != Routes.TRANSLATE) {
                nav.navigate(Routes.TRANSLATE) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                }
            }
        }

        fun go(route: String) = nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }

        Scaffold(
            bottomBar = {
                NavigationBar {
                    tabs.forEach { tab ->
                        val selected = current == tab.route || (tab.route == Routes.SETTINGS && current == Routes.PACKS)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { go(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label), maxLines = 1) },
                        )
                    }
                }
            },
        ) { padding ->
            NavHost(nav, startDestination = Routes.TRANSLATE, modifier = Modifier.padding(padding)) {
                composable(Routes.TRANSLATE) { TranslateScreen(container, onOpenSettings = { go(Routes.SETTINGS) }, onOpenPacks = { nav.navigate(Routes.PACKS) }) }
                composable(Routes.CONVERSATION) { ConversationScreen(container, onOpenPacks = { nav.navigate(Routes.PACKS) }) }
                composable(Routes.CAMERA) { CameraScreen(container, onOpenPacks = { nav.navigate(Routes.PACKS) }) }
                composable(Routes.HISTORY) { HistoryScreen(container) }
                composable(Routes.SETTINGS) { SettingsScreen(container, onOpenPacks = { nav.navigate(Routes.PACKS) }) }
                composable(Routes.PACKS) { LanguagePacksScreen(container, onBack = { nav.popBackStack() }) }
            }
        }
    }
}

@Composable
private fun SystemBarsAppearance(mode: ThemeMode) {
    val view = LocalView.current
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val c = WindowCompat.getInsetsController(window, view)
            c.isAppearanceLightStatusBars = !dark
            c.isAppearanceLightNavigationBars = !dark
        }
    }
}
