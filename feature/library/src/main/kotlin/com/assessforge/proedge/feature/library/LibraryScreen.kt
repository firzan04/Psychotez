package com.assessforge.proedge.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.ImportFailure
import com.assessforge.proedge.core.importer.ImportStep
import com.assessforge.proedge.core.importer.LibraryNotice
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.AskDialog
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SectionTitle
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.WarningLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.fileSize
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import com.assessforge.proedge.ui.R as UiR
import id.psychotez.content.db.BankCard
import id.psychotez.content.db.BookCard
import id.psychotez.content.db.JobCard
import id.psychotez.content.db.ReviewCounts
import id.psychotez.content.model.JobState
import kotlinx.coroutines.launch

/** Where the library leads. The app connects these to its screens. */
interface LibraryNavigation {
    fun back()
    fun bank(id: String)
    fun question(id: String)
    fun review(group: ReviewGroup)
    fun bookPage(sha256: String, page: Int)
    /** Starts practice with the questions of one section, or of a whole bank. */
    fun practise(bankId: String, sectionId: String?)
    fun personality()
    /** The list of all tests, with those of the user's files at the top. */
    fun tests()
}

enum class ReviewGroup(internal val title: Int) { CONFIRM(R.string.review_confirm), NO_KEY(R.string.review_no_key), REPEATS(R.string.review_repeats), TEXT(R.string.review_text) }

@Composable
fun isIndonesian(): Boolean = LocalConfiguration.current.locales[0].language in setOf("in", "id")

@Composable
fun LibraryScreen(go: LibraryNavigation, model: LibraryViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val found by model.found.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { model.add(it) }
    val snackbar = remember { SnackbarHostState() }; val scope = rememberCoroutineScope(); val context = LocalContext.current
    val exported = tr(R.string.export_done)
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX)) { uri ->
        uri?.let { context.contentResolver.openOutputStream(it) }?.let { out -> model.export(out) { scope.launch { snackbar.showSnackbar(exported.toString()) } } }
    }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val add = { picker.launch(KINDS) }; val demo = { model.demo { go.practise(DemoSet.BANK, null) } }

    ScreenFrame(tr(R.string.library_title), go::back, snackbar = snackbar, actions = { IconAction(UiR.drawable.ic_add, tr(R.string.library_add), onClick = add) }) { modifier ->
        CardList(modifier) {
            item(key = "search") { SearchField(query) { model.query.value = it } }
            if (query.isNotBlank()) { searchResults(found, go); return@CardList }
            // What goes on right now comes first. A ZIP with many books leaves several notices, and its progress would stand far below them.
            for (name in state.work.copies) item(key = "c$name") { InfoCard { CardTitle(name); LinearProgressIndicator(Modifier.fillMaxWidth()); Muted(tr(R.string.import_copying)) } }
            state.work.running?.let { run ->
                item(key = "running") {
                    InfoCard {
                        CardTitle(run.name)
                        if (run.step == ImportStep.READING) LinearProgressIndicator({ run.done.toFloat() / run.total.coerceAtLeast(1) }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                        Muted(when (run.step) { ImportStep.OPENING -> tr(R.string.import_opening); ImportStep.READING -> tr(R.string.import_reading, run.done, run.total); ImportStep.SAVING -> tr(R.string.import_saving) })
                        SideButton(tr(UiR.string.cancel)) { model.cancel(run.jobId) }
                    }
                }
            }
            items(state.work.notices, key = { "n${it.id}" }) { NoticeCard(it, go::tests) { model.dismiss(it.id) } }
            items(state.openJobs, key = { "j${it.id}" }) { JobView(it, model) }
            if (state.isEmpty) item(key = "empty") {
                InfoCard {
                    CardTitle(tr(R.string.empty_title))
                    Muted(tr(R.string.empty_text))
                    MainButton(tr(R.string.library_add), Modifier.fillMaxWidth(), onClick = add)
                    SideButton(tr(R.string.empty_demo), Modifier.fillMaxWidth(), onClick = demo)
                }
            }
            if (state.review.all > 0) { item(key = "rt") { SectionTitle(tr(R.string.review_title)) }; item(key = "rc") { ReviewCard(state.review, go) } }
            if (state.banks.isNotEmpty()) {
                item(key = "bt") { SectionTitle(tr(R.string.banks_title)) }
                items(state.banks, key = { "b${it.id}" }) { BankView(it, { go.bank(it.id) }) { on -> model.setEnabled(it.id, on) } }
            }
            if (state.books.isNotEmpty()) {
                item(key = "kt") { SectionTitle(tr(R.string.books_title)) }
                items(state.books, key = { "k${it.sha256}" }) { BookView(it, open = { go.bookPage(it.sha256, 1) }) { removing = it.sha256 } }
            }
            if (state.loaded && !state.isEmpty) item(key = "more") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MainButton(tr(R.string.library_add), Modifier.fillMaxWidth(), onClick = add)
                    SideButton(tr(R.string.empty_demo), Modifier.fillMaxWidth(), onClick = demo)
                    if (state.hasOwnQuestions) SideButton(tr(R.string.export_own), Modifier.fillMaxWidth()) { saver.launch("questions.xlsx") }
                }
            }
        }
    }
    state.books.find { it.sha256 == removing }?.let { book ->
        AskDialog(tr(R.string.remove_title, titleOf(book.name)), tr(R.string.remove_book_text), tr(UiR.string.delete), tr(UiR.string.keep), { removing = null }) { model.removeBook(book.sha256) }
    }
}

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
/** Some file managers know no type for JSON and spreadsheets, so everything can be picked. The first bytes decide. */
private val KINDS = arrayOf("*/*")

internal fun titleOf(fileName: String) = fileName.removeSuffix(".pdf").substringBefore(" (z-lib").trim()

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        query, onChange, Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Words(tr(R.string.search_hint)) },
        leadingIcon = { Icon(painterResource(UiR.drawable.ic_search), null) },
        trailingIcon = { if (query.isNotEmpty()) IconAction(UiR.drawable.ic_close, tr(R.string.search_clear)) { onChange("") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

private fun LazyListScope.searchResults(found: LibraryViewModel.Found, go: LibraryNavigation) {
    if (found.query.isNotEmpty() && found.questions.isEmpty() && found.pages.isEmpty()) item { Muted(tr(R.string.search_nothing, found.query)) }
    for ((_, hits) in found.questions.groupBy { it.bankId }) {
        item { SectionTitle(if (isIndonesian()) hits[0].titleId else hits[0].titleEn) }
        items(hits, key = { "q${it.itemId}" }) { hit -> InfoCard(onClick = { go.question(hit.itemId) }) { Muted(hit.itemId); Words(marked(hit.snippet)) } }
    }
    for ((_, hits) in found.pages.groupBy { it.sourceSha256 }) {
        item { SectionTitle(titleOf(hits[0].name)) }
        items(hits, key = { "p${it.sourceSha256}${it.page}" }) { hit ->
            InfoCard(onClick = { go.bookPage(hit.sourceSha256, hit.page) }) {
                Muted(tr(R.string.page, hit.page))
                Words(marked(hit.snippet))
                if ((hit.confidence ?: 1f) < WEAK) WarningLine(tr(R.string.page_weak))
            }
        }
    }
}

private const val WEAK = 0.8f

@Composable
private fun ReviewCard(counts: ReviewCounts, go: LibraryNavigation) = InfoCard {
    for ((group, count) in listOf(ReviewGroup.CONFIRM to counts.confirm, ReviewGroup.NO_KEY to counts.noKey, ReviewGroup.REPEATS to counts.repeats, ReviewGroup.TEXT to counts.text)) {
        if (count > 0) SideButton(tr(R.string.group_count, tr(group.title), count), Modifier.fillMaxWidth()) { go.review(group) }
    }
}

@Composable
private fun BankView(bank: BankCard, open: () -> Unit, onSwitch: (Boolean) -> Unit) = InfoCard(onClick = open) {
    val title = if (isIndonesian()) bank.titleId else bank.titleEn
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            CardTitle(title)
            Muted(if (bank.active > 0 || bank.other == 0) trCount(R.plurals.bank_active, bank.active) else trCount(R.plurals.bank_other, bank.other))
            if (bank.review + bank.unkeyed > 0) Muted(trCount(R.plurals.bank_review, bank.review + bank.unkeyed))
        }
        val name = tr(R.string.bank_use, title).toString()
        Switch(bank.enabled, onSwitch, Modifier.semantics { contentDescription = name })
    }
    if (!bank.enabled) Muted(tr(R.string.bank_off))
}

@Composable
private fun BookView(book: BookCard, open: () -> Unit, onRemove: () -> Unit) = InfoCard {
    CardTitle(titleOf(book.name))
    Muted(tr(R.string.book_pages, book.searchable, book.pages))
    if (book.weak > 0) WarningLine(trCount(R.plurals.book_weak, book.weak))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SideButton(tr(R.string.book_open), onClick = open); SideButton(tr(UiR.string.delete), onClick = onRemove) }
}

@Composable
private fun JobView(job: JobCard, model: LibraryViewModel) = InfoCard(border = if (job.state == JobState.QUEUED) App.colors.outline else App.colors.warn) {
    CardTitle(titleOf(job.name))
    val failure = ImportFailure.of(job.failureCode); val detail = job.failureCode?.substringAfter(':', "").orEmpty()
    var password by remember { mutableStateOf("") }
    when {
        job.state == JobState.QUEUED || job.state == JobState.RUNNING -> Muted(tr(R.string.job_waiting))
        job.state == JobState.CANCELLED -> StatusLine(UiR.drawable.ic_warning, tr(R.string.job_cancelled), App.colors.warn)
        else -> WarningLine(
            when (failure) {
                ImportFailure.NOT_A_PDF -> tr(R.string.fail_not_a_pdf)
                ImportFailure.PASSWORD -> tr(R.string.fail_password)
                ImportFailure.NO_SPACE -> tr(R.string.fail_space)
                ImportFailure.PRIVATE_FILE -> tr(R.string.fail_private)
                ImportFailure.COACHING_FILE -> tr(R.string.fail_coaching)
                ImportFailure.UNKNOWN_LAYOUT -> tr(R.string.fail_unknown)
                ImportFailure.LAYOUT_CHANGED -> tr(R.string.fail_layout, detail.substringBefore('/'), detail.substringAfter('/'))
                ImportFailure.OCR_SOURCE_TOO_POOR -> if (detail.toIntOrNull() ?: 0 > 0) tr(R.string.fail_scan_dpi, detail) else tr(R.string.fail_scan)
                ImportFailure.PAGES_HANG -> tr(R.string.fail_hang)
                ImportFailure.FILE_GONE -> tr(R.string.fail_gone)
                ImportFailure.UNEXPECTED, null -> tr(R.string.fail_unexpected, detail)
            },
        )
    }
    if (failure == ImportFailure.PASSWORD) OutlinedTextField(
        password, { password = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Words(tr(R.string.password)) }, supportingText = { Words(tr(R.string.password_note)) },
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            job.state == JobState.QUEUED || job.state == JobState.RUNNING -> SideButton(tr(UiR.string.cancel)) { model.cancel(job.id) }
            failure == ImportFailure.PASSWORD -> MainButton(tr(R.string.job_open), enabled = password.isNotEmpty()) { model.resume(job.id, password); password = "" }
            failure == ImportFailure.UNKNOWN_LAYOUT -> MainButton(tr(R.string.job_as_book)) { model.readAsBook(job.id) }
            job.state == JobState.CANCELLED -> MainButton(tr(R.string.job_continue)) { model.resume(job.id) }
            failure in setOf(ImportFailure.NO_SPACE, ImportFailure.PAGES_HANG, ImportFailure.UNEXPECTED) -> MainButton(tr(R.string.job_again)) { model.resume(job.id) }
        }
        if (job.state != JobState.QUEUED && job.state != JobState.RUNNING) SideButton(tr(R.string.job_remove)) { model.forget(job.id) }
    }
}

@Composable
private fun NoticeCard(notice: LibraryNotice, onTests: () -> Unit, onClose: () -> Unit) {
    val good = notice.kind in GOOD
    InfoCard(border = if (good) App.colors.good else App.colors.warn) {
        CardTitle(notice.file)
        val text = when (notice.kind) {
            LibraryNotice.Kind.NOT_KNOWN -> tr(R.string.notice_not_known)
            LibraryNotice.Kind.NO_SPACE -> tr(R.string.notice_no_space, fileSize(notice.number))
            LibraryNotice.Kind.UNREADABLE -> tr(R.string.notice_unreadable)
            LibraryNotice.Kind.CORRECTIONS_ADDED -> trCount(R.plurals.notice_corrections, notice.number.toInt())
            LibraryNotice.Kind.CORRECTIONS_DAMAGED -> tr(R.string.notice_corrections_damaged)
            LibraryNotice.Kind.SHEET_ADDED -> trCount(R.plurals.notice_sheet, notice.number.toInt())
            LibraryNotice.Kind.QUESTIONS_ADDED -> if (notice.number > 0) trCount(R.plurals.notice_questions, notice.number.toInt()) else trCount(R.plurals.notice_tests, notice.tests)
            LibraryNotice.Kind.QUESTIONS_DAMAGED -> tr(R.string.notice_questions_damaged)
            LibraryNotice.Kind.QUESTIONS_NEWER -> tr(R.string.notice_questions_newer)
            LibraryNotice.Kind.FILES_ADDED -> trCount(R.plurals.notice_files, notice.number.toInt())
            LibraryNotice.Kind.TEXTS_ADDED -> trCount(R.plurals.notice_texts, notice.number.toInt()); LibraryNotice.Kind.TEXTS_DAMAGED -> tr(R.string.notice_texts_damaged)
            LibraryNotice.Kind.BACKUP -> tr(R.string.notice_backup)
            LibraryNotice.Kind.SHEET_REFUSED -> when (notice.details.firstOrNull()) {
                "NO_HEADERS" -> tr(R.string.sheet_headers); "TOO_MANY_ROWS" -> tr(R.string.sheet_rows); "TOO_LARGE", "TOO_MANY_SHEETS" -> tr(R.string.sheet_large); else -> tr(R.string.notice_not_known)
            }
        }
        if (good) StatusLine(UiR.drawable.ic_check, text, App.colors.good) else WarningLine(text)
        if (notice.kind == LibraryNotice.Kind.SHEET_ADDED && notice.details.isNotEmpty()) {
            Muted(trCount(R.plurals.sheet_left_out, notice.details.size))
            for (problem in notice.details.take(PROBLEMS)) { val (sheet, row, kind) = problem.split('|'); Muted(tr(R.string.sheet_row, sheet, row, tr(sheetProblem(kind)))) }
        }
        if (notice.tests > 0) { if (notice.number > 0) Words(trCount(R.plurals.notice_tests, notice.tests)); MainButton(tr(R.string.notice_open_tests), Modifier.fillMaxWidth(), onClick = onTests) }
        SideButton(tr(UiR.string.close), onClick = onClose)
    }
}

private val GOOD = setOf(LibraryNotice.Kind.CORRECTIONS_ADDED, LibraryNotice.Kind.SHEET_ADDED, LibraryNotice.Kind.QUESTIONS_ADDED, LibraryNotice.Kind.FILES_ADDED, LibraryNotice.Kind.TEXTS_ADDED)
private const val PROBLEMS = 12

private fun sheetProblem(kind: String) = when (kind) {
    "NO_QUESTION" -> R.string.row_no_question; "FEW_OPTIONS" -> R.string.row_options; "ANSWER" -> R.string.row_answer; "SKILL" -> R.string.row_skill
    "LEVEL" -> R.string.row_level; "SECONDS" -> R.string.row_seconds; "LANGUAGE" -> R.string.row_language; "SAME_QUESTION" -> R.string.row_same; else -> R.string.row_long
}
