package com.assessforge.proedge.core.session

import id.psychotez.content.model.Answer
import id.psychotez.content.model.Lang
import id.psychotez.content.model.isRight
import id.psychotez.pack.Phase
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.Run
import id.psychotez.pack.RunMode
import id.psychotez.pack.mark
import id.psychotez.progress.EndState
import id.psychotez.progress.EventRow
import id.psychotez.progress.ProgressDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A run that is on the screen. Every step changes [state] at once and is saved right after it.
 * All times are milliseconds since [startedAt], which is a time of the phone's own clock.
 */
class LiveRun internal constructor(
    val runId: String, private val seed: Long, val lang: Lang, start: Run, refs: List<List<QuestionRef>>, private val startedAt: Long, private val sessions: List<String>,
    private val dao: ProgressDao, private val feeder: Feeder, private val loader: QuestionLoader, private val clock: SessionClock, private val scope: CoroutineScope, private val listener: RunListener, private val write: (Run) -> String,
) {
    private val mutableState = MutableStateFlow(start)
    private val mutableEnded = MutableStateFlow(false)
    /** True once the result is saved. Nobody may leave the screen before that, because leaving stops the work. */
    val ended: StateFlow<Boolean> = mutableEnded
    val state: StateFlow<Run> = mutableState.asStateFlow()
    private val refs = refs.map { ArrayList(it) }
    private val loaded = HashMap<Pair<Int, Int>, Question?>()
    private val lock = Mutex(); private val saving = Mutex(); private val events = ArrayList<EventRow>()
    /** The next question for a right and for a wrong answer, made while the user still thinks. */
    private var ahead: Triple<Pair<Int, Int>, Deferred<QuestionRef?>, Deferred<QuestionRef?>>? = null

    val now get() = clock.elapsed() - startedAt
    fun remaining(): Long? = state.value.remaining(now)
    fun ref(part: Int, at: Int): QuestionRef? = refs[part].getOrNull(at)
    suspend fun question(part: Int, at: Int): Question? = lock.withLock { loaded.getOrPut(part to at) { refs[part].getOrNull(at)?.let { loader.load(it, lang) } } }

    suspend fun begin() { step { it.begin(now) }; log("session_started", """{"mode":"${state.value.mode}"}"""); lookAhead() }
    fun answer(answer: Answer) { mutableState.value = state.value.answer(answer); val r = state.value; scope.launch { save(r, all = false) } }
    suspend fun flag() = step { it.flag() }
    suspend fun submit() { step { it.submit(now) }; log("item_submitted"); grow(); }
    suspend fun skip() { step { it.skip(now) }; grow() }
    /** After an answer in training. */
    suspend fun next() { grow(); if (state.value.phase == Phase.CHECKED) { step { it.next(now) } } }
    suspend fun goTo(at: Int) = step { it.goTo(at, now) }
    suspend fun overview() = step { it.overview(now) }
    suspend fun endPart() { step { it.endPart(now) } }
    suspend fun pause() { if (state.value.phase == Phase.RUNNING && state.value.mode == RunMode.TRAINING) { step { it.pause(now) }; log("session_paused") } }
    suspend fun resume() { if (state.value.phase == Phase.PAUSED) { step { it.resume(now) }; log("session_resumed") } }
    suspend fun timeUp() { log("time_up"); step { it.timeUp(now) }; grow() }
    suspend fun end() = step { it.end(now) }

    /** The app is no longer on the screen. Training stops the clock, a simulation does not. */
    suspend fun left() { log(AWAY); pause(); flush() }
    suspend fun back() { log(BACK) }

    fun log(name: String, data: String? = null) { val r = state.value; synchronized(events) { events += EventRow(sessionId = sessions[r.part], position = r.at, atMs = now, name = name, dataJson = data) } }

    private suspend fun step(change: (Run) -> Run) {
        val before = state.value; val after = change(before); mutableState.value = after
        if (after.at != before.at || after.part != before.part || (after.phase == Phase.RUNNING && before.phase != Phase.RUNNING)) log("item_shown")
        if (after.phase == Phase.FINISHED && before.phase != Phase.FINISHED) log("session_finished")
        save(after, all = true, before)
    }

    /** Adds the next question when the part chooses them one by one. */
    private suspend fun grow() {
        val r = state.value
        if (r.waits) {
            val key = r.part to r.at; val right = isRight(r.part, r.at); val ready = ahead?.takeIf { it.first == key }
            val ref = if (ready != null) (if (right) ready.second else ready.third).await() else feeder.next(r.pack, r.part, history(r.part, r.at) + (refs[r.part][r.at] to right), seed, lang)
            if (state.value.part != r.part || state.value.phase == Phase.FINISHED) return            // the time ran out meanwhile
            if (ref == null) { step { it.copy(parts = it.parts.mapIndexed { i, p -> if (i == r.part) p.copy(planned = p.slots.size) else p }) }; if (r.phase == Phase.RUNNING) step { it.next(now) }; return }
            refs[r.part] += ref
            mutableState.value = state.value.add()
            if (r.phase == Phase.RUNNING) step { it.next(now) }
        }
        lookAhead()
    }

    private suspend fun isRight(part: Int, at: Int): Boolean { val q = question(part, at) ?: return false; val key = q.key ?: return false; val slot = state.value.parts[part].slots[at]; return !slot.empty && isRight(q.fraction(slot.answer) ?: 0.0, key) }
    private suspend fun history(part: Int, until: Int) = (0 until until).map { refs[part][it] to isRight(part, it) }

    private suspend fun lookAhead() {
        val r = state.value; val key = r.part to r.at
        if (r.phase != Phase.RUNNING || !r.pack.sections[r.part].grows || r.at != r.slots.lastIndex || r.isLast || ahead?.first == key) return
        val done = history(r.part, r.at); val now = refs[r.part][r.at]
        ahead = Triple(key, scope.async { feeder.next(r.pack, r.part, done + (now to true), seed, lang) }, scope.async { feeder.next(r.pack, r.part, done + (now to false), seed, lang) })
    }

    /** @param all also the question that was open before this step */
    private suspend fun save(run: Run, all: Boolean, before: Run? = null) = saving.withLock {
        if (!all && state.value !== run) return@withLock         // a newer answer is on its way
        val places = buildSet { add(run.part to run.at); if (before != null) add(before.part to before.at) }
        dao.saveItems(places.mapNotNull { (p, at) -> refs[p].getOrNull(at)?.let { RunStore.row(sessions[p], at, it, run.parts[p].slots.getOrNull(at) ?: return@mapNotNull null) } })
        if (run.phase == Phase.FINISHED) {
            flushEvents(); finish(run)
            dao.endRun(runId, clock.wall(), EndState.FINISHED); sessions.forEach { dao.endSession(it, EndState.FINISHED) }; listener.ended(runId); mutableEnded.value = true
        } else { dao.saveState(runId, write(run)); if (all) flushEvents() }
    }

    /** Works out the points, so that lists can show them without opening every question again. */
    private suspend fun finish(run: Run) {
        run.parts.forEachIndexed { p, part -> part.slots.forEachIndexed { at, slot -> if (slot.seen) refs[p].getOrNull(at)?.let { loader.load(it, lang) }?.let { q -> dao.savePoints(sessions[p], at, run.pack.mark(slot, q.fraction(slot.answer)).fraction) } } }
    }
    suspend fun flush() = saving.withLock { flushEvents() }
    private suspend fun flushEvents() { val rows = synchronized(events) { events.toList().also { events.clear() } }; if (rows.isNotEmpty()) dao.addEvents(rows) }

    companion object { const val AWAY = "app_backgrounded"; const val BACK = "app_foregrounded" }
}
