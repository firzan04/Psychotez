package com.assessforge.proedge.feature.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.importer.DemoSet
import com.assessforge.proedge.core.importer.ImportProgress
import com.assessforge.proedge.core.importer.LibraryNotice
import com.assessforge.proedge.core.importer.LibraryRepository
import com.assessforge.proedge.core.importer.SheetImporter
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.db.BankCard
import id.psychotez.content.db.BookCard
import id.psychotez.content.db.BookHit
import id.psychotez.content.db.JobCard
import id.psychotez.content.db.LibraryDao
import id.psychotez.content.db.QuestionHit
import id.psychotez.content.db.ReviewCounts
import id.psychotez.content.model.JobState
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class LibraryViewModel @Inject constructor(saved: SavedStateHandle, private val dao: LibraryDao, private val library: LibraryRepository, private val sheets: SheetImporter, private val demo: DemoSet) : ViewModel() {
    data class Work(val running: ImportProgress? = null, val copies: List<String> = emptyList(), val notices: List<LibraryNotice> = emptyList())
    data class State(
        val loaded: Boolean = false, val banks: List<BankCard> = emptyList(), val books: List<BookCard> = emptyList(),
        val review: ReviewCounts = ReviewCounts(0, 0, 0, 0), val jobs: List<JobCard> = emptyList(), val work: Work = Work(),
    ) {
        /** Imports that wait, failed or were stopped. Finished ones are found at their bank. */
        val openJobs get() = jobs.filter { it.state != JobState.DONE && it.id != work.running?.jobId }
        val isEmpty get() = loaded && banks.all { it.id == DemoSet.BANK } && books.isEmpty() && jobs.isEmpty() && work.copies.isEmpty()
        val hasOwnQuestions get() = banks.any { it.id == SheetImporter.BANK }
    }
    data class Found(val query: String = "", val questions: List<QuestionHit> = emptyList(), val pages: List<BookHit> = emptyList())

    /** Another screen may have sent the user here to look something up. */
    val query = MutableStateFlow(saved.get<String>("find").orEmpty())

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val found: StateFlow<Found> = query.debounce(250).mapLatest { text -> search(text) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Found())

    private val work = combine(library.running, library.copies, library.notices, ::Work)
    val state: StateFlow<State> = combine(dao.banks(), dao.books(), dao.reviewCounts(), dao.jobs(), work) { banks, books, review, jobs, work -> State(true, banks, books, review, jobs, work) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    private suspend fun search(text: String): Found {
        val match = matchOf(text) ?: return Found(text.trim())
        // A question that is there in two languages counts once.
        val questions = dao.searchQuestions(match, HITS).distinctBy { it.itemId }; val pages = dao.searchBooks(match, HITS)
        // Both lists are sorted by how well they fit. Together they show fifty.
        val forPages = minOf(pages.size, maxOf(HITS / 2, HITS - questions.size))
        return Found(text.trim(), questions.take(HITS - forPages), pages.take(forPages))
    }

    fun add(uris: List<Uri>) = uris.forEach(library::add)
    fun cancel(jobId: Long) = library.cancel(jobId)
    fun resume(jobId: Long, password: String? = null) = library.resume(jobId, password)
    fun readAsBook(jobId: Long) = library.readAsBook(jobId)
    fun forget(jobId: Long) = library.forget(jobId)
    fun dismiss(noticeId: Long) = library.dismiss(noticeId)
    fun setEnabled(bankId: String, on: Boolean) = library.setEnabled(bankId, on)
    /** Brings the demo questions back if they were removed. */
    fun demo(ready: () -> Unit) { viewModelScope.launch { demo.install(); ready() } }
    fun removeBook(sha256: String) { viewModelScope.launch { library.removeBook(sha256) } }
    fun export(output: OutputStream, done: (Int) -> Unit) { viewModelScope.launch { done(withContext(Dispatchers.IO) { output.use { sheets.export(it) } }) } }

    companion object {
        private const val HITS = 50

        /** Every word has to occur, the last one may be unfinished. Signs of the search language are taken as text. */
        fun matchOf(text: String): String? {
            val words = Regex("[\\p{L}\\p{N}]+").findAll(text).map { it.value }.toList()
            if (words.isEmpty() || words.sumOf { it.length } < 2) return null
            return words.withIndex().joinToString(" ") { (i, w) -> if (i == words.lastIndex) "\"$w\"*" else "\"$w\"" }
        }
    }
}
