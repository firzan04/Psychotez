package com.assessforge.proedge.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.importer.LibraryRepository
import com.assessforge.proedge.core.importer.SavedCounts
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import com.assessforge.proedge.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.db.BankEntity
import id.psychotez.content.db.ImportIssueEntity
import id.psychotez.content.db.JobCard
import id.psychotez.content.db.LanguageCount
import id.psychotez.content.db.LibraryDao
import id.psychotez.content.db.SectionCard
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class BankViewModel @Inject constructor(saved: SavedStateHandle, dao: LibraryDao, private val library: LibraryRepository) : ViewModel() {
    class Report(val job: JobCard, val counts: SavedCounts, val issues: List<ImportIssueEntity>)
    class State(val bank: BankEntity?, val sections: List<SectionCard>, val reports: List<Report>, val languages: LanguageCount)

    val bankId: String = checkNotNull(saved["id"])
    val state: StateFlow<State?> = combine(dao.bank(bankId), dao.sections(bankId), dao.jobsOf(bankId).map { jobs -> jobs.map { Report(it, SavedCounts.of(it.report), dao.issues(it.id, MOST_ISSUES)) } }, dao.languages(bankId), ::State)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setEnabled(on: Boolean) = library.setEnabled(bankId, on)
    fun remove(done: () -> Unit) { viewModelScope.launch { library.removeBank(bankId); done() } }

    private companion object { const val MOST_ISSUES = 30 }
}

@Composable
fun BankScreen(go: LibraryNavigation, model: BankViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle(); val bank = state?.bank
    var asking by rememberSaveable { mutableStateOf(false) }
    val title = if (bank == null) "" else if (isIndonesian()) bank.titleId else bank.titleEn
    ScreenFrame(title, go::back) { modifier ->
        val now = state ?: return@ScreenFrame
        CardList(modifier) {
            item { SwitchRow(tr(R.string.bank_switch), bank?.enabled == true, text = tr(R.string.bank_switch_text), onChange = model::setEnabled) }
            if (now.sections.sumOf { it.active } > 0) item { MainButton(tr(R.string.practise_all), Modifier.fillMaxWidth()) { go.practise(model.bankId, null) } }
            if (now.languages.twice > 0) item { Muted(tr(R.string.bank_languages, now.languages.twice, now.languages.total)) }
            if (model.bankId == QUESTIONNAIRES) item { MainButton(tr(R.string.bank_questionnaires), Modifier.fillMaxWidth(), onClick = go::personality) }
            items(now.sections, key = { it.id }) { SectionView(it) { go.practise(model.bankId, it.id) } }
            if (now.reports.isNotEmpty()) item { SectionTitle(tr(R.string.report_title)) }
            items(now.reports, key = { "r${it.job.id}" }) { ReportView(it) }
            item { SideButton(tr(R.string.bank_remove), Modifier.fillMaxWidth()) { asking = true } }
        }
    }
    if (asking) AskDialog(tr(R.string.remove_title, title), tr(R.string.remove_bank_text), tr(UiR.string.delete), tr(UiR.string.keep), { asking = false }) { model.remove(go::back) }
}

/** The book with the ten personality instruments. They have screens of their own. */
private const val QUESTIONNAIRES = "ppm"

@Composable
private fun SectionView(section: SectionCard, onPractise: () -> Unit) = InfoCard {
    CardTitle((if (isIndonesian()) section.titleId else section.titleEn) ?: section.skillId ?: section.id.substringAfter(':'))
    Muted(if (section.active > 0) tr(R.string.section_counts, section.active, section.total) else trCount(R.plurals.bank_other, section.total))
    if (section.review > 0) Muted(trCount(R.plurals.bank_review, section.review))
    if (section.active > 0) SideButton(tr(R.string.practise_section), onClick = onPractise)
}

@Composable
private fun ReportView(report: BankViewModel.Report) = InfoCard {
    var open by rememberSaveable { mutableStateOf(false) }
    val c = report.counts
    CardTitle(titleOf(report.job.name))
    if (c.again) Muted(tr(R.string.report_again))
    StatusLine(UiR.drawable.ic_check, trCount(R.plurals.report_added, c.added), App.colors.good)
    if (c.merged > 0) Muted(trCount(R.plurals.report_merged, c.merged))
    if (c.toReview > 0) Muted(trCount(R.plurals.bank_review, c.toReview))
    if (c.withoutKey > 0) Muted(trCount(R.plurals.report_no_key, c.withoutKey))
    if (c.blocked > 0) WarningLine(trCount(R.plurals.report_blocked, c.blocked))
    if (c.pagesFailed > 0) WarningLine(trCount(R.plurals.report_pages, c.pagesFailed))
    if (report.issues.isNotEmpty()) {
        SideButton(tr(if (open) R.string.report_less else R.string.report_more)) { open = !open }
        if (open) for (issue in report.issues) Muted(tr(R.string.report_issue, issue.printedId ?: "–", tr(issueText(issue.code)), issue.page ?: 0))
    }
}

/** What is wrong with a question, in words. */
internal fun issueText(code: String?): Int = when (code?.substringBefore(':')) {
    "EMPTY_STEM" -> R.string.issue_empty; "OPTION_COUNT", "OPTION_EMPTY" -> R.string.issue_options; "OPTIONS_EQUAL" -> R.string.issue_equal
    "KEY_MISSING" -> R.string.issue_no_key; "KEY_NOT_AN_OPTION" -> R.string.issue_key_outside; "KEY_MISMATCH" -> R.string.issue_key_differs
    "REPEATED_ID" -> R.string.issue_repeated; "LEVEL_MISMATCH" -> R.string.issue_level; "TABLE_GAP" -> R.string.issue_table; "BLANK_COUNT" -> R.string.issue_blanks
    "FIGURE_MISSING" -> R.string.issue_figure; "CROP_SHOWS_KEY" -> R.string.issue_shows_key; "BAD_CHARACTER" -> R.string.issue_character
    "STIMULUS_BROKEN" -> R.string.issue_shared; "PERSONAL_DETAIL" -> R.string.issue_personal; "SAME_TEXT_DIFFERENT_KEY" -> R.string.issue_same
    "SECTION_COUNT" -> R.string.issue_section; "PAGE_FAILED" -> R.string.issue_page; "OCR_LOW", "OCR_UNREADABLE" -> R.string.issue_scan
    "EXPLANATION_MISSING" -> R.string.issue_no_explanation; "ORPHAN_LINE" -> R.string.issue_line; "REPORTED" -> R.string.issue_reported; "CONFIRM_KEY" -> R.string.issue_confirm
    "FIRST_IMPORT" -> R.string.issue_first; else -> R.string.issue_check_text
}
