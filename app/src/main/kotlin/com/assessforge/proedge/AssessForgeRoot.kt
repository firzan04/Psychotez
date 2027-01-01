package com.assessforge.proedge

import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.assessforge.proedge.assets.AssetStudioScreen
import com.assessforge.proedge.audio.AudioHealthScreen
import com.assessforge.proedge.feature.assistant.AssistantHelp
import com.assessforge.proedge.feature.assistant.AssistantNavigation
import com.assessforge.proedge.feature.assistant.AssistantScreen
import com.assessforge.proedge.feature.assistant.HomePcScreen
import com.assessforge.proedge.feature.assistant.KeyScreen
import com.assessforge.proedge.feature.assistant.ModelListScreen
import com.assessforge.proedge.feature.etray.EtrayResultScreen
import com.assessforge.proedge.feature.etray.EtrayScreen
import com.assessforge.proedge.feature.games.sheet.NumberSheetResultScreen
import com.assessforge.proedge.feature.games.sheet.NumberSheetScreen
import com.assessforge.proedge.feature.games.style.GamesResultScreen
import com.assessforge.proedge.feature.games.style.GamesScreen
import com.assessforge.proedge.feature.interview.CompareScreen
import com.assessforge.proedge.feature.interview.InterviewBriefScreen
import com.assessforge.proedge.feature.interview.InterviewHubScreen
import com.assessforge.proedge.feature.interview.InterviewNavigation
import com.assessforge.proedge.feature.interview.InterviewRunScreen
import com.assessforge.proedge.feature.interview.MirrorScreen
import com.assessforge.proedge.feature.interview.ReadyScreen
import com.assessforge.proedge.feature.interview.RecordingsScreen
import com.assessforge.proedge.feature.interview.StoriesScreen
import com.assessforge.proedge.feature.interview.StoryScreen
import com.assessforge.proedge.feature.interview.StudioScreen
import com.assessforge.proedge.feature.interview.TakeScreen
import com.assessforge.proedge.feature.interview.VideoScreen
import com.assessforge.proedge.feature.interview.VoiceScreen
import com.assessforge.proedge.feature.library.BankScreen
import com.assessforge.proedge.feature.library.BookPageScreen
import com.assessforge.proedge.feature.library.LibraryNavigation
import com.assessforge.proedge.feature.library.LibraryScreen
import com.assessforge.proedge.feature.library.QuestionScreen
import com.assessforge.proedge.feature.library.ReviewGroup
import com.assessforge.proedge.feature.library.ReviewScreen
import com.assessforge.proedge.feature.personality.AnswerScreen
import com.assessforge.proedge.feature.personality.CareerScreen
import com.assessforge.proedge.feature.personality.FormatScreen
import com.assessforge.proedge.feature.personality.InstrumentScreen
import com.assessforge.proedge.feature.personality.PersonalityHubScreen
import com.assessforge.proedge.feature.personality.PersonalityNavigation
import com.assessforge.proedge.feature.personality.ProfileScreen
import com.assessforge.proedge.feature.practice.PackBriefScreen
import com.assessforge.proedge.feature.practice.PackEditorScreen
import com.assessforge.proedge.feature.practice.PackListScreen
import com.assessforge.proedge.feature.practice.PracticeNavigation
import com.assessforge.proedge.feature.practice.ResultScreen
import com.assessforge.proedge.feature.practice.SectionPracticeScreen
import com.assessforge.proedge.feature.practice.forms.CvScreen
import com.assessforge.proedge.feature.practice.forms.FormScreen
import com.assessforge.proedge.feature.practice.forms.FormsListScreen
import com.assessforge.proedge.feature.practice.run.RunScreen
import com.assessforge.proedge.feature.results.CheckResultScreen
import com.assessforge.proedge.feature.results.CheckScreen
import com.assessforge.proedge.feature.results.EngineScreen
import com.assessforge.proedge.feature.results.HistoryScreen
import com.assessforge.proedge.feature.results.LayoutScreen
import com.assessforge.proedge.feature.results.MistakesScreen
import com.assessforge.proedge.feature.results.PositionScreen
import com.assessforge.proedge.feature.results.ResultsNavigation
import com.assessforge.proedge.feature.results.ResultsScreen
import com.assessforge.proedge.feature.results.SittingScreen
import com.assessforge.proedge.feature.results.SkillScreen
import com.assessforge.proedge.feature.results.SkillsScreen
import com.assessforge.proedge.feature.results.TrendsScreen
import com.assessforge.proedge.feature.settings.AboutScreen
import com.assessforge.proedge.feature.settings.AccessScreen
import com.assessforge.proedge.feature.settings.BackupScreen
import com.assessforge.proedge.feature.settings.DataScreen
import com.assessforge.proedge.feature.settings.LicenceScreen
import com.assessforge.proedge.feature.settings.NewsCard
import com.assessforge.proedge.feature.settings.NewsModel
import com.assessforge.proedge.feature.settings.PrivacyScreen
import com.assessforge.proedge.feature.settings.RunFilesCard
import com.assessforge.proedge.feature.settings.SettingsNavigation
import com.assessforge.proedge.feature.tapgrid.TapGridResultScreen
import com.assessforge.proedge.feature.tapgrid.TapGridScreen
import com.assessforge.proedge.feature.today.CalendarScreen
import com.assessforge.proedge.feature.today.DailyScreen
import com.assessforge.proedge.feature.today.ExamScreen
import com.assessforge.proedge.feature.today.StartScreen
import com.assessforge.proedge.feature.today.TodayNavigation
import com.assessforge.proedge.feature.today.TodayScreen
import com.assessforge.proedge.feature.today.TrainingScreen
import com.assessforge.proedge.home.HomeScreen
import com.assessforge.proedge.home.HomeViewModel
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.LocalModelHelp
import com.assessforge.proedge.ui.LocalRunFiles
import com.assessforge.proedge.ui.LocalSkills
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.TextAtMost
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import id.psychotez.ai.AiPlace
import id.psychotez.content.model.Lang
import id.psychotez.engine.AbilityDomain
import id.psychotez.pack.Runner
import id.psychotez.personality.Instrument
import id.psychotez.progress.PracticeFormat
import java.time.LocalDate
import kotlinx.coroutines.delay

/** The places of the app. What a place needs to know travels in its route, so Android can bring it back after a restart. */
object Routes {
    const val TODAY = "today"; const val RESULTS = "results"; const val MORE = "more"
    const val START = "start"; const val DAILY = "daily"; const val CALENDAR = "calendar"; const val TRAINING = "training"; const val EXAM = "exam"; const val POSITION = "position"; const val LAYOUT = "layout"; const val ENGINE = "engine"
    const val ASSETS = "assets"; const val AUDIO = "audio"; const val LIBRARY = "library"; const val PACKS = "packs"; const val FORMS = "forms"
    const val PERSONALITY = "personality"; const val CAREER = "career"
    const val INTERVIEWS = "interviews"; const val VOICE_BRIEF = "voicebrief"; const val MIRROR = "mirror"; const val READY = "ready"; const val STORIES = "stories"; const val VIDEO = "video"; const val RECORDINGS = "recordings"
    const val ASSISTANT = "assistant"; const val HOME_PC = "homepc"; const val MODELS = "models"
    const val ACCESS = "access"; const val BACKUP = "backup"; const val DATA = "data"; const val PRIVACY = "privacy"; const val ABOUT = "about"
    fun licence(file: String) = "licence/$file"
    fun aiKey(place: AiPlace) = "aikey/${place.name}"
    fun bank(id: String) = "bank/${Uri.encode(id)}"
    fun question(id: String) = "question/${Uri.encode(id)}"
    fun review(group: ReviewGroup) = "review/${group.name}"
    fun page(sha: String, page: Int) = "page/$sha/$page"
    fun practise(bankId: String, sectionId: String?) = "practise/${Uri.encode(bankId)}" + (sectionId?.let { "?section=${Uri.encode(it)}" } ?: "")
    fun pack(id: String, slot: String? = null, skill: String? = null) = "pack/${Uri.encode(id)}" + query("slot" to slot, "skill" to skill)
    fun check(domain: AbilityDomain?, placement: Boolean, slot: String? = null, check: String? = null) = "check" + query("domain" to domain?.name, "placement" to "$placement", "slot" to slot, "check" to check)
    fun checked(id: String) = "checked/$id"
    fun sitting(id: String, at: Int? = null, bank: String? = null, section: String? = null) = "sitting/$id" + query("at" to at?.toString(), "bank" to bank, "section" to section)
    const val TRENDS = "trends"; const val MISTAKES = "mistakes"
    fun skill(id: String, session: String? = null, at: Int? = null) = "skill/${Uri.encode(id)}" + query("session" to session, "at" to at?.toString())
    fun history(day: LocalDate?) = "history" + query("day" to day?.toString())
    fun skills(domain: AbilityDomain?) = "skills" + query("domain" to domain?.name)
    private fun query(vararg all: Pair<String, String?>) = all.filter { it.second != null }.joinToString("&") { (k, v) -> "$k=${Uri.encode(v)}" }.let { if (it.isEmpty()) "" else "?$it" }
    fun edit(id: String) = "edit/${Uri.encode(id)}"
    fun run(runner: Runner, runId: String) = "run/${runner.name}/$runId"
    fun result(runner: Runner, runId: String) = "result/${runner.name}/$runId"
    fun form(id: String, kept: Boolean) = "form/$id?kept=$kept"
    fun find(words: String) = LIBRARY + query("find" to words)
    fun instrument(i: Instrument) = "instrument/${i.code}"
    fun answer(i: Instrument) = "answer/${i.code}"
    fun profile(attempt: String) = "profile/$attempt"
    fun format(f: PracticeFormat) = "format/${f.name}"
    fun interviewBrief(format: String) = "interviewbrief/$format"
    fun studio(run: String) = "studio/$run"
    fun voice(run: String) = "voice/$run"
    fun interview(run: String) = "interview/$run"
    fun take(id: String) = "take/$id"
    fun compare(first: String, second: String) = "compare/$first/$second"
    fun story(id: String) = "story/$id"
    fun cv(form: String? = null) = "cv" + (form?.let { "?form=$it" } ?: "")
}

/** The four tabs. The first is where the app starts, and where Back from the others leads. */
enum class Tab(val route: String, val icon: Int, val label: Int) { TODAY(Routes.TODAY, UiR.drawable.ic_today, R.string.tab_today), PRACTISE(Routes.PACKS, UiR.drawable.ic_target, R.string.tab_practise), RESULTS(Routes.RESULTS, UiR.drawable.ic_results, R.string.tab_results), MORE(Routes.MORE, UiR.drawable.ic_menu, R.string.tab_more) }

/** Places without tabs: sessions, and forms with a bar of their own at the bottom. */
private val ALONE = setOf(Routes.START, Routes.DAILY, Routes.EXAM, Routes.LAYOUT, "check", "checked", "run", "pack", "edit", "sitting", "form", "cv", "practise", "page", "question", "review", "answer", "format", "studio", "voice", Routes.MIRROR, Routes.READY)
/** Where somebody is in the middle of something. A tap on a widget leaves these as they are. */
private val BUSY = setOf(Routes.START, Routes.DAILY, Routes.EXAM, Routes.LAYOUT, "check", "run", "edit", "form", "cv", "practise", "answer", "studio", "voice")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssessForgeRoot(root: RootViewModel = hiltViewModel()) {
    val started by root.started.collectAsStateWithLifecycle(); val nav = rememberNavController(); val snackbar = remember { SnackbarHostState() }
    Column(Modifier.fillMaxSize().background(App.colors.background)) {
        // Until the settings are read nobody knows where to start. That takes a few milliseconds.
        val first = started ?: return@Column; val entry by nav.currentBackStackEntryAsState(); val place = entry?.destination?.route?.takeWhile { it != '?' && it != '/' }
        val tabs = place != null && place !in ALONE && !WindowInsets.isImeVisible
        val help = remember(nav) { AssistantHelp({ nav.navigate(Routes.ASSISTANT) }, { nav.navigate(Routes.aiKey(it)) }) }
        Box(Modifier.weight(1f).then(if (tabs) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier)) { CompositionLocalProvider(LocalSkills provides root.skills, LocalModelHelp provides help, LocalRunFiles provides { RunFilesCard(it) }) { Places(nav, if (first) Routes.TODAY else Routes.START, snackbar) } }
        val tap by root.tap.collectAsStateWithLifecycle(); val goal by root.goal.collectAsStateWithLifecycle(); var busy by remember { mutableStateOf(false) }
        LaunchedEffect(tap, place == null) { val t = tap; if (t != null && place != null) root.answer(t, busy = place in BUSY) }
        LaunchedEffect(goal) { goal?.let { nav.follow(it); root.arrived() } }
        LaunchedEffect(place) { val now = place in BUSY; if (busy && !now) root.sessionOver(); busy = now }
        // Kept here, because the bar itself goes away while a session fills the screen.
        var last by rememberSaveable { mutableStateOf(Tab.TODAY) }; val root = Tab.entries.find { it.route == place }; LaunchedEffect(root) { root?.let { last = it } }
        if (tabs) Tabs(nav, root ?: last) { last = it }
    }
}

@Composable
private fun Tabs(nav: NavHostController, now: Tab, onOpen: (Tab) -> Unit) {
    NavigationBar(containerColor = App.colors.surface) { for (tab in Tab.entries) NavigationBarItem(tab == now, { onOpen(tab); nav.open(tab, now) }, { Icon(painterResource(tab.icon), null) }, label = { TextAtMost(1.2f) { Words(tr(tab.label), maxLines = 1) } }) }
}

/** Every tab remembers where it was. A tap on the open tab, and on the first one, leads to its first page. */
private fun NavHostController.open(tab: Tab, now: Tab) {
    if (tab == now || tab == Tab.TODAY) { popBackStack(tab.route, inclusive = false, saveState = tab != now) }
    else navigate(tab.route) { popUpTo(Routes.TODAY) { saveState = true }; launchSingleTop = true; restoreState = true }
}

/** From a widget. Back leads to the Today page. */
private fun NavHostController.follow(route: String) { if (route == Routes.TODAY) popBackStack(route, inclusive = false) else navigate(route) { popUpTo(Routes.TODAY); launchSingleTop = true } }

@Composable
private fun Places(nav: NavHostController, start: String, snackbar: SnackbarHostState, home: HomeViewModel = hiltViewModel()) {
    val state by home.state.collectAsStateWithLifecycle()
    AnnounceReadyPacks(state.justReady, snackbar) { home.onAction(HomeViewModel.Action.ReadyPackSeen(it)) }
    val back: () -> Unit = { if (!nav.popBackStack()) nav.navigate(Routes.TODAY) }
    val library = remember(nav) {
        object : LibraryNavigation {
            override fun back() = back()
            override fun bank(id: String) = nav.navigate(Routes.bank(id))
            override fun question(id: String) = nav.navigate(Routes.question(id))
            override fun review(group: ReviewGroup) = nav.navigate(Routes.review(group))
            override fun bookPage(sha256: String, page: Int) = nav.navigate(Routes.page(sha256, page))
            override fun practise(bankId: String, sectionId: String?) = nav.navigate(Routes.practise(bankId, sectionId))
            override fun personality() = nav.navigate(Routes.PERSONALITY)
            override fun tests() = nav.navigate(Routes.PACKS) { popUpTo(Routes.TODAY); launchSingleTop = true }
        }
    }
    val practice = remember(nav) {
        object : PracticeNavigation {
            override fun back() = back()
            override fun brief(packId: String) = nav.navigate(Routes.pack(packId))
            override fun edit(packId: String) = nav.navigate(Routes.edit(packId))
            // A pack that fills a part of today's plan leads back to the plan, not to its own first page.
            override fun run(runner: Runner, runId: String) = nav.navigate(Routes.run(runner, runId)) { if (nav.currentBackStackEntry?.arguments?.getString("slot") != null) popUpTo(PACK) { inclusive = true } }
            override fun result(runner: Runner, runId: String) = nav.navigate(Routes.result(runner, runId))
            override fun library() = nav.navigate(Routes.LIBRARY)
            override fun sounds() = nav.navigate(Routes.AUDIO)
            override fun forms() = nav.navigate(Routes.FORMS)
            override fun personality() = nav.navigate(Routes.PERSONALITY)
            override fun interviews() = nav.navigate(Routes.INTERVIEWS)
        }
    }
    val today = remember(nav) {
        object : TodayNavigation {
            override fun back() = back()
            override fun daily() = nav.navigate(Routes.DAILY) { launchSingleTop = true }
            override fun calendar() = nav.navigate(Routes.CALENDAR)
            override fun training() = nav.navigate(Routes.TRAINING)
            override fun exam() = nav.navigate(Routes.EXAM)
            override fun readiness() = nav.navigate(Routes.READY)
            override fun position() = nav.navigate(Routes.POSITION)
            override fun results() = nav.open(Tab.RESULTS, Tab.TODAY)
            override fun skills(domain: AbilityDomain) = nav.navigate(Routes.skills(domain))
            override fun history(day: LocalDate) = nav.navigate(Routes.history(day))
            override fun check(domain: AbilityDomain, placement: Boolean, slot: String?) = nav.navigate(Routes.check(domain, placement, slot))
            override fun openCheck(checkId: String) = nav.navigate(Routes.check(null, false, check = checkId))
            override fun pack(packId: String, slot: String?) = nav.navigate(Routes.pack(packId, slot))
            override fun run(runner: Runner, runId: String) = nav.navigate(Routes.run(runner, runId))
            override fun sitting(id: String, at: Int) = nav.navigate(Routes.sitting(id, at))
            override fun skill(id: String) = nav.navigate(Routes.skill(id))
            override fun library() = nav.navigate(Routes.LIBRARY)
        }
    }
    val results = remember(nav) {
        object : ResultsNavigation {
            override fun back() = back()
            override fun check(domain: AbilityDomain, placement: Boolean) = nav.navigate(Routes.check(domain, placement)) { popUpTo("checked/{check}") { inclusive = true } }
            override fun checkOver(checkId: String) = nav.navigate(Routes.checked(checkId)) { popUpTo(CHECK) { inclusive = true } }
            override fun checkResult(checkId: String) = nav.navigate(Routes.checked(checkId))
            override fun skills(domain: AbilityDomain?) = nav.navigate(Routes.skills(domain))
            override fun history(day: LocalDate?) = nav.navigate(Routes.history(day))
            override fun sitting(id: String, at: Int?) = nav.navigate(Routes.sitting(id, at))
            override fun practiseAgain(bank: String, section: String?) = nav.navigate(Routes.practise(bank, section)) { popUpTo(SITTING) { inclusive = true } }
            override fun result(runner: Runner, runId: String) = nav.navigate(Routes.result(runner, runId))
            override fun run(runner: Runner, runId: String) = nav.navigate(Routes.run(runner, runId))
            override fun daily() = nav.navigate(Routes.DAILY) { launchSingleTop = true }
            override fun trends() = nav.navigate(Routes.TRENDS)
            override fun mistakes() = nav.navigate(Routes.MISTAKES)
            override fun skill(id: String, session: String?, at: Int?) = nav.navigate(Routes.skill(id, session, at))
            override fun practise(skill: String) = nav.navigate(Routes.pack(SKILLS, skill = skill))
            override fun position() = nav.navigate(Routes.POSITION)
            override fun layout() = nav.navigate(Routes.LAYOUT)
            override fun exam() = nav.navigate(Routes.EXAM)
            override fun library() = nav.navigate(Routes.LIBRARY)
            override fun question(id: String) = nav.navigate(Routes.question(id))
            override fun engine() = nav.navigate(Routes.ENGINE)
        }
    }
    val personality = remember(nav) {
        object : PersonalityNavigation {
            override fun back() = back()
            // "Once more" on a result leads to the one page of the questionnaire, not to a second copy of it.
            override fun instrument(i: Instrument) { if (!nav.popBackStack(Routes.instrument(i), inclusive = false)) nav.navigate(Routes.instrument(i)) }
            override fun answer(i: Instrument) = nav.navigate(Routes.answer(i)) { launchSingleTop = true }
            override fun profile(attemptId: String, finished: Boolean) = nav.navigate(Routes.profile(attemptId)) { if (finished) popUpTo(ANSWER) { inclusive = true } }
            override fun career() = nav.navigate(Routes.CAREER)
            override fun format(f: PracticeFormat) = nav.navigate(Routes.format(f))
            override fun library() = nav.navigate(Routes.LIBRARY)
            override fun find(words: String) = nav.navigate(Routes.find(words))
        }
    }
    val interview = remember(nav) {
        object : InterviewNavigation {
            override fun back() = back()
            override fun brief(formatId: String) = nav.navigate(Routes.interviewBrief(formatId))
            override fun voiceBrief() = nav.navigate(Routes.VOICE_BRIEF)
            // The page with the rules gives way, so that Back from the recordings leads to the list of interviews.
            override fun studio(runId: String) = nav.navigate(Routes.studio(runId)) { popUpTo("interviewbrief/{format}") { inclusive = true } }
            override fun voice(runId: String) = nav.navigate(Routes.voice(runId)) { popUpTo(Routes.VOICE_BRIEF) { inclusive = true } }
            override fun run(runId: String, finished: Boolean) { if (finished) nav.popBackStack(); nav.navigate(Routes.interview(runId)) { launchSingleTop = true } }
            override fun take(takeId: String) = nav.navigate(Routes.take(takeId))
            override fun compare(first: String, second: String) = nav.navigate(Routes.compare(first, second))
            override fun mirror() = nav.navigate(Routes.MIRROR)
            override fun ready() = nav.navigate(Routes.READY)
            override fun stories() = nav.navigate(Routes.STORIES)
            override fun story(id: String) = nav.navigate(Routes.story(id))
            override fun video() = nav.navigate(Routes.VIDEO)
            override fun recordings() = nav.navigate(Routes.RECORDINGS)
            override fun packs() = nav.navigate(Routes.ASSETS)
            override fun sounds() = nav.navigate(Routes.AUDIO)
        }
    }
    val assistant = remember(nav) {
        object : AssistantNavigation {
            override fun back() = back()
            override fun key(place: AiPlace) = nav.navigate(Routes.aiKey(place))
            override fun home() = nav.navigate(Routes.HOME_PC)
            override fun models() = nav.navigate(Routes.MODELS)
            override fun packs() = nav.navigate(Routes.ASSETS)
        }
    }
    val settings = remember(nav) {
        object : SettingsNavigation {
            override fun back() = back()
            override fun backup() = nav.navigate(Routes.BACKUP)
            override fun privacy() = nav.navigate(Routes.PRIVACY)
            override fun library() = nav.navigate(Routes.LIBRARY)
            override fun licence(file: String) = nav.navigate(Routes.licence(file))
        }
    }
    // A finished run gives way to its result, so that Back does not open it again. The same goes for "Once more".
    val toPack: (String) -> Unit = { pack -> nav.navigate(Routes.pack(pack)) { popUpTo(Routes.PACKS) } }
    val language: @Composable RowScope.() -> Unit = { LanguageButton() }
    val text = { name: String -> navArgument(name) { type = NavType.StringType } }; val maybe = { name: String -> navArgument(name) { type = NavType.StringType; nullable = true } }
    val calm = App.calm
    NavHost(nav, start, Modifier.background(App.colors.background), enterTransition = { if (calm) EnterTransition.None else fadeIn(tween(FADE_MS)) }, exitTransition = { if (calm) ExitTransition.None else fadeOut(tween(FADE_MS)) }) {
        composable(Routes.START) { StartScreen(today, ::speak, { nav.navigate(Routes.TODAY) { popUpTo(Routes.START) { inclusive = true } } }) }
        composable(Routes.TODAY) {
            val model = hiltViewModel<NewsModel>(); val news by model.news.collectAsStateWithLifecycle(); LifecycleResumeEffect(Unit) { model.look(); onPauseOrDispose { } }
            TodayScreen(today, language, snackbar, news?.let { n -> { NewsCard(n, settings, model) } })
        }
        composable(Routes.DAILY) { DailyScreen(today) }
        composable(Routes.CALENDAR) { CalendarScreen(today) }
        composable(Routes.TRAINING) { TrainingScreen(today) }
        composable(Routes.EXAM) { ExamScreen(today) }
        composable(Routes.RESULTS) { ResultsScreen(results, language, snackbar) }
        composable("skills?domain={domain}", listOf(maybe("domain"))) { SkillsScreen(results) }
        composable("history?day={day}", listOf(maybe("day"))) { HistoryScreen(results) }
        composable(SITTING, listOf(text("sitting"), maybe("at"), maybe("bank"), maybe("section"))) { SittingScreen(results) }
        composable(Routes.TRENDS) { TrendsScreen(results) }
        composable(Routes.MISTAKES) { MistakesScreen(results) }
        composable("skill/{skill}?session={session}&at={at}", listOf(text("skill"), maybe("session"), maybe("at"))) { SkillScreen(results) }
        composable(Routes.POSITION) { PositionScreen(results) }
        composable(Routes.LAYOUT) { LayoutScreen(results) }
        composable(Routes.ENGINE) { EngineScreen(results) }
        composable(CHECK, listOf(maybe("domain"), navArgument("placement") { type = NavType.BoolType; defaultValue = false }, maybe("slot"), maybe("check"))) { CheckScreen(results) }
        composable("checked/{check}", listOf(text("check"))) { CheckResultScreen(results) }
        composable(Routes.MORE) { ScreenFrame(tr(R.string.tab_more), actions = language, snackbar = snackbar) { HomeScreen(state, home::onAction, open = { nav.navigate(it) }, it) } }
        composable(Routes.ASSETS) { ScreenFrame(tr(R.string.assets_title), back, language, snackbar) { AssetStudioScreen(it) } }
        composable(Routes.AUDIO) { ScreenFrame(tr(R.string.audio_title), back, language, snackbar) { AudioHealthScreen(it) } }
        composable(Routes.ASSISTANT) { AssistantScreen(assistant) }
        composable("aikey/{place}", listOf(text("place"))) { KeyScreen(assistant) }
        composable(Routes.HOME_PC) { HomePcScreen(assistant) }
        composable(Routes.MODELS) { ModelListScreen(back) }
        composable(Routes.ACCESS) { AccessScreen(settings) }
        composable(Routes.BACKUP) { BackupScreen(settings) }
        composable(Routes.DATA) { DataScreen(settings) }
        composable(Routes.PRIVACY) { PrivacyScreen(settings) }
        composable(Routes.ABOUT) { AboutScreen(settings, BuildConfig.VERSION_NAME, BuildConfig.COMMIT) }
        composable("licence/{file}", listOf(text("file"))) { entry -> LicenceScreen(checkNotNull(entry.arguments?.getString("file")), back) }
        composable("library?find={find}", listOf(maybe("find"))) { LibraryScreen(library) }
        composable(Routes.PERSONALITY) { PersonalityHubScreen(personality) }
        composable("instrument/{instrument}", listOf(text("instrument"))) { InstrumentScreen(personality) }
        composable(ANSWER, listOf(text("instrument"))) { AnswerScreen(personality) }
        composable("profile/{attempt}", listOf(text("attempt"))) { ProfileScreen(personality) }
        composable(Routes.CAREER) { CareerScreen(personality) }
        composable("format/{format}", listOf(text("format"))) { FormatScreen(personality) }
        composable(Routes.INTERVIEWS) { InterviewHubScreen(interview) }
        composable("interviewbrief/{format}", listOf(text("format"))) { InterviewBriefScreen(interview) }
        composable(Routes.VOICE_BRIEF) { InterviewBriefScreen(interview) }
        composable("studio/{run}", listOf(text("run"))) { StudioScreen(interview) }
        composable("voice/{run}", listOf(text("run"))) { VoiceScreen(interview) }
        composable("interview/{run}", listOf(text("run"))) { InterviewRunScreen(interview) }
        composable("take/{take}", listOf(text("take"))) { TakeScreen(interview) }
        composable("compare/{first}/{second}", listOf(text("first"), text("second"))) { CompareScreen(interview) }
        composable(Routes.MIRROR) { MirrorScreen(interview) }
        composable(Routes.READY) { ReadyScreen(interview) }
        composable(Routes.STORIES) { StoriesScreen(interview) }
        composable("story/{story}", listOf(text("story"))) { StoryScreen(interview) }
        composable(Routes.VIDEO) { VideoScreen(interview) }
        composable(Routes.RECORDINGS) { RecordingsScreen(interview) }
        composable("bank/{id}", listOf(text("id"))) { BankScreen(library) }
        composable("question/{id}", listOf(text("id"))) { QuestionScreen(back) }
        composable("review/{group}", listOf(text("group"))) { ReviewScreen(back) }
        composable("page/{sha}/{page}", listOf(text("sha"), navArgument("page") { type = NavType.IntType })) { BookPageScreen(back) }
        composable("practise/{bank}?section={section}", listOf(text("bank"), maybe("section"))) { SectionPracticeScreen(back, { sitting, bank, section -> nav.navigate(Routes.sitting(sitting, bank = bank, section = section)) { popUpTo("practise/{bank}?section={section}") { inclusive = true } } }) }
        composable(Routes.PACKS) { PackListScreen(practice, language, snackbar) }
        composable(PACK, listOf(text("pack"), maybe("slot"), maybe("skill"))) { PackBriefScreen(practice) }
        composable("edit/{pack}", listOf(text("pack"))) { PackEditorScreen(back, toPack) }
        composable("run/{runner}/{run}", listOf(text("runner"), text("run"))) { entry ->
            val runner = Runner.valueOf(checkNotNull(entry.arguments?.getString("runner")))
            val done: (String) -> Unit = { run -> nav.navigate(Routes.result(runner, run)) { popUpTo("run/{runner}/{run}") { inclusive = true } } }
            when (runner) { Runner.QUESTIONS -> RunScreen(back, done); Runner.TAP_GRID -> TapGridScreen(back, done); Runner.NUMBER_SHEET -> NumberSheetScreen(back, done); Runner.ETRAY -> EtrayScreen(back, done); Runner.GAMES -> GamesScreen(back, done) }
        }
        composable("result/{runner}/{run}", listOf(text("runner"), text("run"))) { entry ->
            when (Runner.valueOf(checkNotNull(entry.arguments?.getString("runner")))) { Runner.QUESTIONS -> ResultScreen(back, toPack, { nav.navigate(Routes.run(Runner.QUESTIONS, it)) { popUpTo("result/{runner}/{run}") { inclusive = true } } }, results::skill, { results.skill(it) }); Runner.TAP_GRID -> TapGridResultScreen(back, toPack); Runner.NUMBER_SHEET -> NumberSheetResultScreen(back, toPack); Runner.ETRAY -> EtrayResultScreen(back, toPack); Runner.GAMES -> GamesResultScreen(back, toPack) }
        }
        composable(Routes.FORMS) { FormsListScreen(back, { id, kept -> nav.navigate(Routes.form(id, kept)) }, { nav.navigate(Routes.cv()) }) }
        composable("form/{form}?kept={kept}", listOf(text("form"), navArgument("kept") { type = NavType.BoolType; defaultValue = false })) { FormScreen(back, { nav.navigate(Routes.cv(it)) }) }
        composable("cv?form={form}", listOf(maybe("form"))) { CvScreen(back) }
    }
}

private const val FADE_MS = 200
private const val SITTING = "sitting/{sitting}?at={at}&bank={bank}&section={section}"
private const val PACK = "pack/{pack}?slot={slot}&skill={skill}"; private const val CHECK = "check?domain={domain}&placement={placement}&slot={slot}&check={check}"; private const val SKILLS = "skills-custom"; private const val ANSWER = "answer/{instrument}"

private fun speak(lang: Lang) = AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (lang == Lang.ID) "id" else "en"))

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
        onClick = { speak(if (indonesian) Lang.EN else Lang.ID) },
        modifier = Modifier.semantics { contentDescription = description },
    ) { Text(if (indonesian) "ID" else "EN") }
}
