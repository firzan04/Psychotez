package com.assessforge.proedge

import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.os.LocaleListCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.assessforge.proedge.assets.AssetStudioScreen
import com.assessforge.proedge.audio.AudioHealthScreen
import com.assessforge.proedge.feature.library.BankScreen
import com.assessforge.proedge.feature.library.BookPageScreen
import com.assessforge.proedge.feature.library.LibraryNavigation
import com.assessforge.proedge.feature.library.LibraryScreen
import com.assessforge.proedge.feature.library.QuestionScreen
import com.assessforge.proedge.feature.library.ReviewGroup
import com.assessforge.proedge.feature.library.ReviewScreen
import com.assessforge.proedge.feature.practice.SectionPracticeScreen
import com.assessforge.proedge.home.HomeScreen
import com.assessforge.proedge.home.HomeViewModel
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.tr
import kotlinx.coroutines.delay

/** The places of the app. What a place needs to know travels in its route, so Android can bring it back after a restart. */
object Routes {
    const val HOME = "home"; const val ASSETS = "assets"; const val AUDIO = "audio"; const val LIBRARY = "library"
    fun bank(id: String) = "bank/${Uri.encode(id)}"
    fun question(id: String) = "question/${Uri.encode(id)}"
    fun review(group: ReviewGroup) = "review/${group.name}"
    fun page(sha: String, page: Int) = "page/$sha/$page"
    fun practise(bankId: String, sectionId: String?) = "practise/${Uri.encode(bankId)}" + (sectionId?.let { "?section=${Uri.encode(it)}" } ?: "")
}

@Composable
fun AssessForgeRoot(home: HomeViewModel = hiltViewModel()) {
    val nav = rememberNavController(); val snackbar = remember { SnackbarHostState() }
    val state by home.state.collectAsStateWithLifecycle()
    AnnounceReadyPacks(state.justReady, snackbar) { home.onAction(HomeViewModel.Action.ReadyPackSeen(it)) }
    val back: () -> Unit = { if (!nav.popBackStack()) nav.navigate(Routes.HOME) }
    val library = remember(nav) {
        object : LibraryNavigation {
            override fun back() { nav.popBackStack() }
            override fun bank(id: String) = nav.navigate(Routes.bank(id))
            override fun question(id: String) = nav.navigate(Routes.question(id))
            override fun review(group: ReviewGroup) = nav.navigate(Routes.review(group))
            override fun bookPage(sha256: String, page: Int) = nav.navigate(Routes.page(sha256, page))
            override fun practise(bankId: String, sectionId: String?) = nav.navigate(Routes.practise(bankId, sectionId))
        }
    }
    val language: @Composable RowScope.() -> Unit = { LanguageButton() }
    val text = { name: String -> navArgument(name) { type = NavType.StringType } }
    NavHost(nav, Routes.HOME, Modifier.background(App.colors.background)) {
        composable(Routes.HOME) { ScreenFrame(tr(R.string.app_name), actions = language, snackbar = snackbar) { HomeScreen(state, home::onAction, open = { nav.navigate(it) }, it) } }
        composable(Routes.ASSETS) { ScreenFrame(tr(R.string.assets_title), back, language, snackbar) { AssetStudioScreen(it) } }
        composable(Routes.AUDIO) { ScreenFrame(tr(R.string.audio_title), back, language, snackbar) { AudioHealthScreen(it) } }
        composable(Routes.LIBRARY) { LibraryScreen(library) }
        composable("bank/{id}", listOf(text("id"))) { BankScreen(library) }
        composable("question/{id}", listOf(text("id"))) { QuestionScreen(back) }
        composable("review/{group}", listOf(text("group"))) { ReviewScreen(back) }
        composable("page/{sha}/{page}", listOf(text("sha"), navArgument("page") { type = NavType.IntType })) { BookPageScreen(back) }
        composable("practise/{bank}?section={section}", listOf(text("bank"), navArgument("section") { type = NavType.StringType; nullable = true })) { SectionPracticeScreen(back) }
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
