package com.assessforge.proedge.core.session

import id.psychotez.content.model.Lang
import id.psychotez.pack.Pack
import id.psychotez.pack.RunMode
import id.psychotez.progress.EndState
import id.psychotez.progress.EventRow
import id.psychotez.progress.ItemRow
import id.psychotez.progress.PackRunRow
import id.psychotez.progress.ProgressDao
import id.psychotez.progress.SessionRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * A run with a screen of its own: a sheet to tap, an inbox, a set of games. The screen keeps its state as text and
 * saves it here after every step, so that a phone that closes the app loses nothing.
 * @property saved the state from before the app was closed
 */
class SoloRun internal constructor(
    val run: PackRunRow, val pack: Pack, val session: SessionRow, val saved: String?, private val dao: ProgressDao, private val clock: SessionClock, private val scope: CoroutineScope, private val listener: RunListener,
) {
    val mode = RunMode.valueOf(session.mode); val lang = Lang.valueOf(session.language); val factor: Double? = session.timeFactor
    val seed: Long get() = run.seed
    /** Milliseconds since the start of the run, on the phone's own clock. */
    val now: Long get() = clock.elapsed() - session.startedAtElapsed
    /** Turns the time of a touch, counted in uptime, into the time of this run. */
    fun at(uptimeMs: Long): Long = now - (android.os.SystemClock.uptimeMillis() - uptimeMs).coerceAtLeast(0)
    fun scaled(ms: Long): Long? = factor?.let { (ms * it).toLong() }

    private val lock = Mutex(); private var newest = 0
    private val events = ArrayList<EventRow>()

    /** Only the newest state is written when many follow each other quickly. */
    fun save(state: () -> String) { val n = synchronized(events) { ++newest }; scope.launch { lock.withLock { if (synchronized(events) { n == newest }) { dao.saveState(run.runId, state()); write() } } } }
    fun log(name: String, position: Int = 0, data: String? = null) { synchronized(events) { events += EventRow(sessionId = session.id, position = position, atMs = now, name = name, dataJson = data) } }
    private suspend fun write() { val rows = synchronized(events) { events.toList().also { events.clear() } }; if (rows.isNotEmpty()) dao.addEvents(rows) }

    /** @param ref the name of the sheet or game. [content] and [answer] must be enough to work out every number again */
    fun item(position: Int, ref: String, skill: String, content: String, answer: String, openedMs: Long, closedMs: Long, submitted: Boolean = true, points: Double? = null, max: Double = 1.0, level: Int? = session.level) =
        ItemRow(session.id, position, ref, skill, level, content, answer, openedMs, closedMs, closedMs - openedMs, submitted, points = points, maxPoints = max)
    suspend fun saveItems(items: List<ItemRow>) = lock.withLock { dao.saveItems(items); write() }
    suspend fun finish(end: EndState = EndState.FINISHED) = lock.withLock { synchronized(events) { newest++ }; write(); dao.endSession(session.id, end); dao.endRun(run.runId, clock.wall(), end); listener.ended(run.runId) }
}

/**
 * The clock of a run with a screen of its own, as it is saved. It counts from the start of the run and leaves out the
 * time in which it stood still: before the first sheet was on the screen, and in a pause while training.
 */
@Serializable
data class RunTimer(val limitMs: Long?, val stoodMs: Long = 0, val stoppedAt: Long? = null) {
    /** Milliseconds that count. */
    fun active(now: Long): Long = (stoppedAt ?: now) - stoodMs
    fun remaining(now: Long): Long? = limitMs?.minus(active(now))
    fun stop(now: Long): RunTimer = if (stoppedAt != null) this else copy(stoppedAt = now)
    fun go(now: Long): RunTimer = stoppedAt?.let { copy(stoodMs = stoodMs + now - it, stoppedAt = null) } ?: this
}

class SoloResult(val run: PackRunRow, val pack: Pack, val session: SessionRow, val items: List<ItemRow>, val events: List<EventRow>) {
    val lang get() = Lang.valueOf(session.language)
    /** Times when the user was not in the app, in milliseconds. */
    val away: List<Pair<Long, Long>> get() { var since: Long? = null; return buildList { for (e in events) if (e.name == LiveRun.AWAY) since = e.atMs else if (e.name == LiveRun.BACK) since?.let { add(it to e.atMs - it); since = null } } }
}
