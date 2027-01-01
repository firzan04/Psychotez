package com.assessforge.proedge.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskModel
import com.assessforge.proedge.ui.BlockView
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.LocalFigures
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.AnswerArea
import com.assessforge.proedge.ui.question.RenderMode
import com.assessforge.proedge.ui.tr
import id.psychotez.ai.AiResult
import id.psychotez.ai.KeyOpinion
import id.psychotez.ai.askKey
import id.psychotez.ai.compare
import id.psychotez.ai.keyOf
import id.psychotez.content.db.SourcePlace
import id.psychotez.content.db.StoredQuestion
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Usage
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.short

@Composable
fun textLanguage(): Lang = if (isIndonesian()) Lang.ID else Lang.EN

@Composable
fun QuestionScreen(onBack: () -> Unit, model: QuestionViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); val lang = textLanguage()
    var shown by rememberSaveable { mutableStateOf(false) }; var page by remember { mutableStateOf<SourcePlace?>(null) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(lang) { model.load(lang) }
    UndoBar(state.undo, snackbar, model::undo)
    ScreenFrame(state.question?.id ?: tr(R.string.question_title), onBack, snackbar = snackbar) { modifier ->
        val question = state.question
        CompositionLocalProvider(LocalFigures provides model.pictures) {
            CardList(modifier) {
                if (question == null) { item { if (state.loaded) Muted(tr(R.string.question_gone)) else CircularProgressIndicator() }; return@CardList }
                if (question.item.status == ItemStatus.RETIRED) item { WarningLine(tr(R.string.question_retired)) }
                questionCards(question, if (shown) RenderMode.REVIEW else RenderMode.ANSWER)
                if (question.item.usage == Usage.PRACTICE && !shown) item { MainButton(tr(R.string.question_show), Modifier.fillMaxWidth()) { shown = true } }
                if (shown) {
                    question.conflict?.let { (printed, computed) -> item { ConflictBanner(printed.short(question.body), computed.short(question.body), { model.useKey(computed) }, { model.useKey(printed) }, null) } }
                    item { KeyCard(question) }
                    if (question.item.usage == Usage.PRACTICE) item { SecondSolution(question, lang, model::report.takeIf { question.item.status == ItemStatus.ACTIVE }, model::useKey) }
                    if (question.explanation.isNotEmpty()) item { InfoCard { CardTitle(tr(R.string.question_explanation)); BlockView(question.explanation) } }
                    question.hint?.let { hint -> item { InfoCard { CardTitle(tr(R.string.question_hint)); Words(hint) } } }
                }
                item { PlacesCard(state.places) { page = it } }
                if (question.item.usage == Usage.PRACTICE && question.item.status == ItemStatus.ACTIVE) item { SideButton(tr(R.string.question_report), Modifier.fillMaxWidth(), onClick = model::report) }
            }
        }
    }
    page?.let { place -> PageDialog(model.pictures, place.sourceSha256, place.page, state.question?.body?.stem?.firstWords()) { page = null } }
}

/** Offers to take the last decision back, for ten seconds. */
@Composable
internal fun UndoBar(undo: Any?, snackbar: SnackbarHostState, onUndo: () -> Unit) {
    val text = tr(R.string.changed).toString(); val button = tr(UiR.string.undo).toString()
    LaunchedEffect(undo) {
        if (undo == null) return@LaunchedEffect
        if (snackbar.showSnackbar(text, button, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) onUndo()
    }
}

/** The shared text, the question and its options, without a way to answer. */
internal fun LazyListScope.questionCards(question: StoredQuestion, mode: RenderMode) {
    question.task?.let { task -> item { Muted(task) } }
    if (question.shared.isNotEmpty()) item { InfoCard { BlockView(question.shared) } }
    item {
        InfoCard {
            BlockView(question.body.stem)
            AnswerArea(question.body, question.item.type, question.body.response.emptyAnswer(), mode = RenderMode.REVIEW, key = question.key.takeIf { mode == RenderMode.REVIEW })
        }
    }
}

@Composable
private fun KeyCard(question: StoredQuestion) = InfoCard {
    CardTitle(tr(R.string.key_title))
    if (question.keys.isEmpty()) { WarningLine(tr(R.string.key_none)); return@InfoCard }
    for ((origin, key) in question.keys.toSortedMap()) {
        val text = tr(R.string.key_line, tr(origin.label()), key.short(question.body))
        if (origin == question.item.activeKeyOrigin) StatusLine(UiR.drawable.ic_check, text, App.colors.good) else Muted(text)
    }
    if (question.item.activeKeyOrigin != null) Muted(tr(R.string.key_counts, tr(question.item.activeKeyOrigin!!.label())))
}

/** Another answer, by a model that does not see the key. It never changes anything by itself. */
@Composable
internal fun SecondSolution(question: StoredQuestion, lang: Lang, onReport: (() -> Unit)?, onUse: (AnswerKey) -> Unit) {
    val i = question.item; val q = remember(question) { question.asQuestion() }; var kept by rememberSaveable(i.id) { mutableStateOf(false) }
    remember(q, lang) { q.askKey(lang) }?.let { ask -> AskModel(ask) { r ->
        if (r !is AiResult.Solution) return@AskModel; val theirs = remember(r) { q.keyOf(r) }; val opinion = remember(r) { q.compare(r, computed = i.activeKeyOrigin == KeyOrigin.COMPUTED) }; val answer = theirs?.short(question.body) ?: r.answer; val ours = question.key?.short(question.body).orEmpty()
        when (opinion) {
            KeyOpinion.SAME -> StatusLine(UiR.drawable.ic_check, tr(R.string.second_same), App.colors.good)
            KeyOpinion.UNCLEAR -> StatusLine(UiR.drawable.ic_warning, tr(R.string.second_unclear), App.colors.warn)
            KeyOpinion.COMPUTED_WINS -> InfoCard(border = App.colors.warn) { WarningLine(tr(R.string.second_differs, answer)); Words(tr(R.string.second_computed, ours)); if (onReport != null) SideButton(tr(R.string.question_report), onClick = onReport) }
            KeyOpinion.ASK -> if (!kept && theirs != null) InfoCard(border = App.colors.warn) { WarningLine(tr(R.string.second_differs, answer)); Words(tr(R.string.second_ask, ours)); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MainButton(tr(R.string.second_keep, ours)) { kept = true }; SideButton(tr(R.string.conflict_computed, answer)) { onUse(theirs) } } }
            // There is no key yet. The suggestion counts only after the user took it.
            null -> if (theirs != null) InfoCard { Words(tr(R.string.second_none)); MainButton(tr(R.string.conflict_computed, answer)) { onUse(theirs) } } else StatusLine(UiR.drawable.ic_warning, tr(R.string.second_unclear), App.colors.warn)
        }
    } }
}

internal fun KeyOrigin.label() = when (this) {
    KeyOrigin.USER -> R.string.origin_user; KeyOrigin.COMPUTED -> R.string.origin_computed; KeyOrigin.PRINTED -> R.string.origin_printed
    KeyOrigin.HIGHLIGHT -> R.string.origin_highlight; KeyOrigin.CROSS_MATCHED -> R.string.origin_matched; KeyOrigin.AI_SUGGESTED -> R.string.origin_ai
}

@Composable
private fun PlacesCard(places: List<SourcePlace>, onOpen: (SourcePlace) -> Unit) {
    if (places.isEmpty()) return
    InfoCard {
        CardTitle(tr(R.string.places_title))
        for (place in places) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Muted(if (place.page > 0) tr(R.string.place, titleOf(place.name), place.printedId, place.page) else tr(R.string.place_no_page, titleOf(place.name), place.printedId))
            if (place.page > 0) SideButton(tr(R.string.place_open)) { onOpen(place) }
        }
    }
}

/** What the source prints and what the app works out are not the same. Never shown during a test. */
@Composable
fun ConflictBanner(printed: String, computed: String, onComputed: () -> Unit, onPrinted: () -> Unit, onLater: (() -> Unit)?) = InfoCard(border = App.colors.warn) {
    WarningLine(tr(R.string.conflict_title))
    Words(tr(R.string.conflict_text, printed, computed))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MainButton(tr(R.string.conflict_computed, computed), onClick = onComputed)
        SideButton(tr(R.string.conflict_printed), onClick = onPrinted)
        if (onLater != null) SideButton(tr(R.string.conflict_later), onClick = onLater)
    }
}
