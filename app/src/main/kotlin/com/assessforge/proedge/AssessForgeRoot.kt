package com.assessforge.proedge

import androidx.activity.compose.BackHandler
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.os.LocaleListCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.assets.AssetStudioScreen
import com.assessforge.proedge.audio.AudioHealthScreen
import com.assessforge.proedge.home.HomeScreen
import com.assessforge.proedge.home.HomeViewModel
import kotlinx.coroutines.delay

enum class Screen(val title: Int) {
    HOME(R.string.app_name), ASSETS(R.string.assets_title), AUDIO(R.string.audio_title)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssessForgeRoot(home: HomeViewModel = hiltViewModel()) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    val snackbar = remember { SnackbarHostState() }
    val state by home.state.collectAsStateWithLifecycle()
    BackHandler(screen != Screen.HOME) { screen = Screen.HOME }
    AnnounceReadyPacks(state.justReady, snackbar) { home.onAction(HomeViewModel.Action.ReadyPackSeen(it)) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(screen.title), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    if (screen != Screen.HOME) {
                        IconButton(onClick = { screen = Screen.HOME }) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
                    }
                },
                actions = { LanguageButton() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Palette.VoidBlack, scrolledContainerColor = Palette.ObsidianSurface),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val modifier = Modifier.padding(padding).consumeWindowInsets(padding)
        when (screen) {
            Screen.HOME -> HomeScreen(state, home::onAction, open = { screen = it }, modifier)
            Screen.ASSETS -> AssetStudioScreen(modifier)
            Screen.AUDIO -> AudioHealthScreen(modifier)
        }
    }
}

/** The second way to hear that a pack is ready. It waits until the app is open, so it also works without notifications. */
@Composable
private fun AnnounceReadyPacks(packs: List<HomeViewModel.ReadyPackName>, snackbar: SnackbarHostState, onSeen: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val next = packs.firstOrNull() ?: return
    val message = stringResource(R.string.pack_ready_snackbar, next.name)
    LaunchedEffect(next.id) {
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        delay(120)
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        snackbar.showSnackbar(message, withDismissAction = true)
        onSeen(next.id)
    }
}

@Composable
private fun LanguageButton() {
    val indonesian = LocalConfiguration.current.locales[0].language in setOf("in", "id")
    val description = stringResource(R.string.switch_language)
    TextButton(
        onClick = { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (indonesian) "en" else "id")) },
        modifier = Modifier.semantics { contentDescription = description },
    ) { Text(if (indonesian) "ID" else "EN") }
}
