package com.assessforge.proedge.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.importer.ContentPictures
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.content.db.LibraryDao
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.db.SourcePlace
import id.psychotez.content.db.StoredQuestion
import id.psychotez.content.db.Undo
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Lang
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One question from the library, only to read. */
@HiltViewModel
class QuestionViewModel @Inject constructor(saved: SavedStateHandle, private val questions: QuestionStore, private val dao: LibraryDao, private val review: ReviewStore, val pictures: ContentPictures) : ViewModel() {
    data class State(val question: StoredQuestion? = null, val places: List<SourcePlace> = emptyList(), val loaded: Boolean = false, val undo: Undo? = null)

    private val itemId: String = checkNotNull(saved["id"])
    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var lang = Lang.ID

    fun load(lang: Lang) {
        this.lang = lang
        viewModelScope.launch { val question = questions.load(itemId, lang); val places = dao.places(itemId); mutableState.update { it.copy(question = question, places = places, loaded = true) } }
    }

    fun useKey(key: AnswerKey) = change { review.useKey(itemId, key) }
    fun report() = change { review.report(itemId) }
    fun undo() { state.value.undo?.let { undo -> viewModelScope.launch { review.undo(undo); mutableState.update { it.copy(undo = null) }; load(lang) } } }

    private fun change(act: suspend () -> Undo) { viewModelScope.launch { val undo = act(); mutableState.update { it.copy(undo = undo) }; load(lang) } }
}

class PageText(val text: String, val confidence: Float?)

/** A page of a book: the picture from the kept file, and the text that was read from it. */
@HiltViewModel
class BookPageViewModel @Inject constructor(saved: SavedStateHandle, private val dao: LibraryDao, val pictures: ContentPictures) : ViewModel() {
    val sha256: String = checkNotNull(saved["sha"])
    private val mutablePage = MutableStateFlow<Int>(checkNotNull(saved["page"]))
    val page: StateFlow<Int> = mutablePage.asStateFlow()
    private val mutableText = MutableStateFlow<PageText?>(null)
    val text: StateFlow<PageText?> = mutableText.asStateFlow()
    private val mutablePages = MutableStateFlow(0 to "")
    /** Number of pages and the name of the book. */
    val book: StateFlow<Pair<Int, String>> = mutablePages.asStateFlow()

    init { viewModelScope.launch { dao.sources().find { it.sha256 == sha256 }?.let { mutablePages.value = it.pageCount to it.displayName } }; load() }

    fun turn(to: Int) { mutablePage.value = to; load() }
    private fun load() { viewModelScope.launch { val now = page.value; mutableText.value = dao.bookPage(sha256, now)?.let { PageText(it.text, it.confidence) } } }
}
