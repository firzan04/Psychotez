package com.assessforge.proedge.feature.today

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.engine.Feedback
import com.assessforge.proedge.core.engine.Today
import com.assessforge.proedge.core.engine.Work
import com.assessforge.proedge.core.importer.ContentPictures
import com.assessforge.proedge.core.session.MistakeBook
import com.assessforge.proedge.core.session.PastWork
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.question.BoardView
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.board.Made
import id.psychotez.board.Makers
import id.psychotez.content.db.ReviewStore
import id.psychotez.content.model.Answer
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Lang
import id.psychotez.content.model.emptyAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.isRight
import id.psychotez.content.model.score
import id.psychotez.pack.BlockPicks
import id.psychotez.engine.Kind
import id.psychotez.pack.Pack
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.review.Basis
import id.psychotez.review.Insight
import id.psychotez.review.Timed
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The plan of the day, one part after the other. Everything is saved with each answer, so the screen can be left at any
 * time. What is on the screen but not handed in yet travels in [saved].
 */
@HiltViewModel
class DailyModel @Inject constructor(
    private val saved: SavedStateHandle, private val engine: EngineStore, private val runs: RunStore, private val content: PracticeContent, private val review: ReviewStore, private val book: MistakeBook, private val past: PastWork, private val clock: SessionClock,
    val pictures: ContentPictures, views: Set<@JvmSuppressWildcards BoardView>,
) : ViewModel() {
    val boards: Map<String, BoardView> = views.associateBy { it.kind }

    /** A question with what the person did to it. @property feedback set once it has been checked. @property notes the user's own words about this kind of question, only after the answer to a review */
    data class Shown(val question: Question, val number: Int, val total: Int, val answer: Answer, val guessed: Boolean = false, val aided: Boolean = false, val feedback: Feedback? = null, val notes: List<String> = emptyList())
    /** @property made the question on the screen, or null before the drill begins and while it is paused */
    data class Drill(val made: Made?, val answer: Answer?, val begun: Boolean, val right: Int, val wrong: Int, val seconds: Int)
    /** All questions of the day together. @property places the sitting of each one, and its place there */
    class Day(val timed: List<Timed>, val places: List<Pair<String, Int>>, val insight: Insight)
    /** Exactly one of the parts is set when [loaded]. All are null when the plan is finished. @property speeds right answers in a minute, in this drill and in those before it */
    data class State(val loaded: Boolean = false, val work: Work? = null, val shown: Shown? = null, val drill: Drill? = null, val drilled: Drill? = null, val picks: List<Pack> = emptyList(), val today: Today? = null, val day: Day? = null, val speeds: List<Pair<Long, Double>> = emptyList())

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()
    private var lang: Lang? = null; private var acting: Job? = null; private var sitting = false

    // ---------- time ----------
    private var since = clock.elapsed(); private var away = false
    private var active: Long get() = saved["active"] ?: 0; set(v) { saved["active"] = v }
    private fun millis() = active + if (away) 0 else clock.elapsed() - since
    private fun restart(from: Long = 0) { active = from; since = clock.elapsed() }
    /** What is left of a question that closes by itself, or of a drill. */
    fun remaining(): Long? {
        val s = state.value
        return when {
            s.drill != null -> s.drill.seconds * 1000L - if (s.drill.made == null) active else millis()
            s.shown != null && s.shown.feedback == null -> (s.work as? Work.Ask)?.closesAfterMs?.let { it - millis() }
            else -> null
        }
    }
    fun left() { if (!away) { active = millis(); away = true }; state.value.drill?.let { d -> if (d.made != null) mutableState.update { it.copy(drill = d.copy(made = null, answer = null)) } } }
    fun back() { away = false; since = clock.elapsed() }

    init { viewModelScope.launch { while (true) { delay(100); val s = state.value; if (!away && (remaining() ?: 1) <= 0 && acting?.isActive != true) if (s.drill?.made != null) endDrill() else if (s.shown != null) check() } } }

    // ---------- the next part ----------
    /** Called whenever the screen comes to the front, also after a pack that filled a part of the plan. */
    fun start(lang: Lang) {
        val s = state.value; val same = this.lang == lang; this.lang = lang
        if (s.shown != null || s.drill != null || s.drilled != null) { if (!same) translate(lang); return }
        act { if (!sitting) { sitting = true; if (saved.get<String>("slot") == null) engine.sitDown() }; if (!restored(lang)) next() }
    }
    private fun translate(lang: Lang) { viewModelScope.launch {
        state.value.shown?.let { s -> engine.question(s.question.ref, lang)?.let { q -> mutableState.update { it.copy(shown = it.shown?.copy(question = q)) } } }
        state.value.drill?.let { d -> if (d.made != null) mutableState.update { it.copy(drill = d.copy(made = make(), answer = null)) } }
    } }

    /** A checked question stays on the screen when Android ended the app in the meantime. */
    private suspend fun restored(lang: Lang): Boolean {
        val checked = saved.get<String>("checked") ?: return false; val q = engine.question(QuestionRef.read(saved.get<String>("ref")!!), lang) ?: return false
        mutableState.value = State(true, null, Shown(q, saved["number"]!!, saved["total"]!!, answer() ?: q.body.response.emptyAnswer(), feedback = ContentJson.decodeFromString(Feedback.serializer(), checked), notes = if (saved["review"] ?: false) notes(q) else emptyList())); return true
    }
    private suspend fun notes(q: Question) = book.notes(q.ref.skill).first().map { it.text }
    private fun answer(): Answer? = saved.get<String>("answer")?.let { ContentJson.decodeFromString(Answer.serializer(), it) }

    private suspend fun next() {
        saved.remove<String>("checked"); val lang = lang!!; val w = engine.next(lang)
        if (w == null) { forget(null); mutableState.value = State(true, today = engine.today.first()); val d = day(); mutableState.update { if (it.today == null) it else it.copy(day = d) }; return }
        // The same slot shows the same question again after a restart, with the answer as far as it was given.
        val key = w.slot.id + "/" + w.slot.itemId + "/" + w.slot.replaced; val same = saved.get<String>("slot") == key; if (!same) forget(key)
        restart(if (same) active else 0)
        mutableState.value = when (w) {
            is Work.Ask -> { saved["ref"] = w.ref.write(); State(true, w, Shown(w.question, w.number, w.total, answer().takeIf { same } ?: w.question.body.response.emptyAnswer(), saved["guessed"] ?: false, saved["aided"] ?: false)) }
            is Work.Example -> State(true, w)
            is Work.Drill -> State(true, w, drill = Drill(null, null, same && active > 0, saved["right"] ?: 0, saved["wrong"] ?: 0, w.seconds))
            is Work.Block -> State(true, w, picks = BlockPicks.of(w.slot.ref, content.packs + runs.ownPacks.first(), w.secondsLeft, engine.lastRuns()).take(PICKS))
            is Work.Check -> State(true, w)
        }
    }
    private suspend fun day(): Day? {
        val all = engine.plannedToday().filter { it.second.answers.isNotEmpty() }.ifEmpty { return null }; val timed = all.flatMap { it.second.timed }.mapIndexed { i, t -> t.copy(at = i) }
        return Day(timed, all.flatMap { (id, s) -> s.answers.map { id to it.position } }, past.of(timed, Basis.PLANNED, all.last().second.at))
    }
    /** A few questions of one kind, straight away. */
    fun practise(skill: String, onNone: () -> Unit, onRun: (String) -> Unit) { viewModelScope.launch { runs.drill(listOf(skill), lang!!, KIND)?.let(onRun) ?: onNone() } }
    private fun forget(key: String?) {
        for (k in listOf("answer", "guessed", "aided", "right", "wrong", "ref", "checked", "active", "seed")) saved.remove<Any>(k)
        if (key == null) saved.remove<String>("slot") else saved["slot"] = key; saved["id"] = UUID.randomUUID().toString()
    }
    private fun act(step: suspend () -> Unit) { if (acting?.isActive == true) return; acting = viewModelScope.launch { step() } }

    // ---------- a question ----------
    fun onAnswer(answer: Answer) {
        val s = state.value.shown ?: return; if (s.feedback != null) return
        saved["answer"] = ContentJson.encodeToString(Answer.serializer(), answer); mutableState.update { it.copy(shown = it.shown?.copy(answer = answer)) }
    }
    fun guess() { val s = state.value.shown ?: return; saved["guessed"] = !s.guessed; mutableState.update { it.copy(shown = s.copy(guessed = !s.guessed)) } }
    fun hint() { val s = state.value.shown ?: return; saved["aided"] = true; mutableState.update { it.copy(shown = s.copy(aided = true)) } }
    fun check() = hand(false)
    /** No answer counts as a wrong one, and the explanation follows. */
    fun unknown() = hand(true)
    private fun hand(unknown: Boolean) = act {
        val w = state.value.work as? Work.Ask ?: return@act; val s = state.value.shown?.takeIf { it.feedback == null } ?: return@act
        val given = s.answer.takeIf { !unknown && w.question.body.response.isComplete(it) }
        val f = engine.answer(w, given, millis(), s.guessed, s.aided, false, lang!!, saved["id"]!!) ?: return@act next()
        saved["number"] = s.number; saved["total"] = s.total; if (given == null) saved.remove<String>("answer"); saved["checked"] = ContentJson.encodeToString(Feedback.serializer(), f); val again = w.slot.kind == Kind.REVIEW; saved["review"] = again
        val notes = if (again) notes(w.question) else emptyList()
        mutableState.update { it.copy(shown = s.copy(answer = given ?: w.question.body.response.emptyAnswer(), feedback = f, notes = notes)) }
    }
    fun report() = act {
        val s = state.value.shown ?: return@act; val w = state.value.work as? Work.Ask; val ref = s.question.ref as? QuestionRef.Book ?: return@act
        if (w != null && s.feedback == null) engine.answer(w, null, millis(), false, s.aided, true, lang!!, saved["id"]!!)
        review.report(ref.id); next()
    }
    fun goOn() = act { next() }

    // ---------- the other parts ----------
    fun exampleRead() = act { (state.value.work as? Work.Example)?.let { engine.exampleRead(it.slot.id, millis()) }; next() }
    fun skip() = act { state.value.work?.let { engine.skip(it.slot.id) }; next() }
    fun more() = act { engine.doMore(); next() }

    private fun make(): Made { val w = state.value.work as Work.Drill; val n = (saved.get<Int>("right") ?: 0) + (saved.get<Int>("wrong") ?: 0); val seed = saved.get<Long>("seed") ?: clock.wall().also { saved["seed"] = it }; return Makers.of(w.slot.ref.removePrefix("spd.")).make(DRILL_LEVEL, seed + n * 7919L, lang!!, seed) }
    /** Starts the drill, or goes on with it after a break. */
    fun beginDrill() { val d = state.value.drill ?: return; val m = make(); since = clock.elapsed(); mutableState.update { it.copy(drill = d.copy(made = m, answer = m.body.response.emptyAnswer(), begun = true)) } }
    /** A complete answer is handed in at once. There is no time for a button. */
    fun onDrill(answer: Answer) {
        val d = state.value.drill ?: return; val m = d.made ?: return
        if (!m.body.response.isComplete(answer)) return mutableState.update { it.copy(drill = d.copy(answer = answer)) }
        val good = isRight(score(m.body, m.key, answer), m.key); val right = d.right + if (good) 1 else 0; val wrong = d.wrong + if (good) 0 else 1; saved["right"] = right; saved["wrong"] = wrong; saved["each"] = m.seconds
        val n = make(); mutableState.update { it.copy(drill = d.copy(made = n, answer = n.body.response.emptyAnswer(), right = right, wrong = wrong)) }
    }
    private fun endDrill() = act {
        val d = state.value.drill ?: return@act; val w = state.value.work as Work.Drill
        engine.drillDone(w.slot.id, w.slot.ref, d.right, d.wrong, d.made?.seconds ?: saved["each"] ?: 1, d.seconds * 1000L); forget(null); mutableState.value = State(true, w, drilled = d, speeds = engine.drills(w.slot.ref))
    }

    private companion object { const val PICKS = 3; const val DRILL_LEVEL = 2; const val KIND = 10 }
}
