package com.assessforge.proedge.core.session

import androidx.room3.withWriteTransaction
import id.psychotez.content.model.Answer
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Lang
import id.psychotez.content.model.isEmpty
import id.psychotez.content.model.isRight
import id.psychotez.pack.Both
import id.psychotez.pack.ClockKind
import id.psychotez.pack.Mark
import id.psychotez.pack.Pack
import id.psychotez.pack.PackGroup
import id.psychotez.pack.PackJson
import id.psychotez.pack.PackSection
import id.psychotez.pack.Part
import id.psychotez.pack.Phase
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.Run
import id.psychotez.pack.RunMode
import id.psychotez.pack.Runner
import id.psychotez.pack.Score
import id.psychotez.pack.Slot
import id.psychotez.pack.mark
import id.psychotez.pack.score
import id.psychotez.progress.EndState
import id.psychotez.progress.EventRow
import id.psychotez.progress.ItemRow
import id.psychotez.progress.OwnPackRow
import id.psychotez.progress.PackPartRow
import id.psychotez.progress.PackRunRow
import id.psychotez.progress.ProgressDatabase
import id.psychotez.progress.RunCard
import id.psychotez.progress.SessionRow
import id.psychotez.review.Share
import id.psychotez.review.Timed
import id.psychotez.review.target
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

/** Where a run stands, apart from the questions themselves. */
@Serializable
internal data class RunState(val mode: RunMode, val factor: Double?, val part: Int, val at: Int, val phase: Phase, val idleMs: Long, val idleSince: Long?, val visitedMs: Long, val started: List<Long>, val ended: List<Long>, val planned: List<Int?>, val lang: Lang)

/** How often and how long somebody was away from the app during a test. */
data class Away(val part: Int, val position: Int, val atMs: Long, val ms: Long)
data class QuestionResult(val part: Int, val position: Int, val ref: QuestionRef, val question: Question?, val answer: Answer?, val slot: Slot, val mark: Mark)
/** @property remarked how many answers have other points than on the day of the run, because their key was corrected */
class RunResult(val run: PackRunRow, val pack: Pack, val mode: RunMode, val factor: Double?, val lang: Lang, val questions: List<QuestionResult>, val away: List<Away>, val remarked: Int = 0) {
    fun score(part: Int): Score = pack.score(questions.filter { it.part == part }.map { it.mark })
    val total: Score get() = pack.sections.indices.map(::score).fold(Score.NONE) { a, b -> a + b }
    /** Each question with its time and the time that it should take. */
    val timed: List<Timed> by lazy { questions.mapIndexed { i, q -> Timed(i, q.mark.right.takeIf { q.mark.fraction != null }, q.mark.empty, q.mark.activeMs, pack.target(q.part, q.position, q.question?.seconds), q.ref.skill) } }
    /** Right answers among the questions that have one. */
    val share get() = questions.filter { it.mark.fraction != null }.let { q -> Share(q.count { it.mark.right }, q.size) }
    /** Seconds for one question, or null when none was seen. */
    val pace get() = questions.filter { it.slot.seen }.let { q -> if (q.isEmpty()) null else q.sumOf { it.mark.activeMs } / 1000.0 / q.size }
    /** Questions that were not right, so that they can be practised again. */
    val missed: List<QuestionRef> get() = questions.filter { it.question != null && it.mark.fraction != null && !it.mark.right }.map { it.ref }
    fun session(q: QuestionResult) = "${run.runId}-${q.part}"
    /** No pack stands behind this run, so there is no page to start it from, and the run before it had other questions. */
    val loose get() = pack.id.startsWith(RunStore.AGAIN) || pack.id == RunStore.DRILLS
}

/** Hears about every run that is over, also one that was stopped early. */
fun interface RunListener { suspend fun ended(runId: String) }

/** Takes note of questions that were answered neither in a pack nor in the plan of the day. */
interface FreePractice { suspend fun answered(sitting: String, place: Int, itemId: String, answer: Answer, right: Boolean, millis: Long, lang: Lang) }

/** Runs of packs: starts them, saves every step, opens them again and works out the result. */
class RunStore(
    private val db: ProgressDatabase, private val practice: PracticeContent, private val feeder: Feeder, private val loader: QuestionLoader, private val clock: SessionClock,
    private val scope: CoroutineScope, private val listener: RunListener = RunListener { },
) {
    private val dao = db.progress()

    // ---- packs ----

    /** True while no book and no question file has been added. */
    val onlySamples: Flow<Boolean> get() = feeder.onlySamples
    val ownPacks: Flow<List<Pack>> get() = dao.ownPacks().map { rows -> rows.map { PackJson.decodeFromString(Pack.serializer(), it.packJson) } }
    suspend fun pack(id: String): Pack? = practice.pack(id)?.let { if (it.screen == "skills") it.copy(sections = feeder.skillParts()) else it } ?: dao.ownPack(id)?.let { PackJson.decodeFromString(Pack.serializer(), it.packJson) }
    suspend fun saveOwn(pack: Pack) = dao.saveOwnPack(OwnPackRow(pack.id, PackJson.encodeToString(Pack.serializer(), pack), clock.wall()))
    suspend fun deleteOwn(id: String) = dao.deleteOwnPack(id)
    fun newId(): String = "own-" + UUID.randomUUID().toString().take(8)

    // ---- runs ----

    /**
     * @param slotId the part of today's plan that this run fills
     * @param given the questions of each part, when they are chosen already
     * @return the id of the new run. It waits on the card of its first part
     */
    suspend fun start(pack: Pack, mode: RunMode, factor: Double?, lang: Lang, repeats: Boolean = false, seed: Long = clock.wall(), slotId: String? = null, given: List<List<QuestionRef>>? = null): String {
        val refs = given ?: feeder.plan(pack, seed, lang, repeats); val runId = UUID.randomUUID().toString()
        val planned = pack.sections.mapIndexed { i, s -> if (s.grows) s.count else refs[i].size }
        val run = Run(pack, mode, factor, refs.mapIndexed { i, r -> Part(List(r.size) { Slot() }, planned[i]) })
        val now = clock.elapsed(); val wall = clock.wall()
        db.withWriteTransaction {
            dao.addRun(PackRunRow(runId, pack.id, pack.v, PackJson.encodeToString(Pack.serializer(), pack), dao.nextRunNo(pack.id), seed, wall, stateJson = if (pack.sections.isEmpty()) "" else state(run, lang), slotId = slotId))
            if (pack.sections.isEmpty()) {
                val size = pack.sizes.singleOrNull(); val limit = pack.seconds?.let { l -> factor?.let { (l * 1000L * it).toLong() } }
                dao.addSession(SessionRow("$runId-0", pack.runner.name, mode.name, lang.name, size?.n, limit, factor, wall, now, clock.bootCount, rulesVersion = RULES)); dao.addPart(PackPartRow(runId, 0, "$runId-0"))
            }
            pack.sections.forEachIndexed { i, s ->
                val sessionId = "$runId-$i"; val limit = when (pack.clock) { ClockKind.TOTAL -> pack.seconds; ClockKind.SECTION -> s.seconds; else -> null }
                dao.addSession(SessionRow(sessionId, pack.runner.name, mode.name, lang.name, s.level, limit?.let { l -> factor?.let { (l * 1000L * it).toLong() } }, factor, wall, now, clock.bootCount, rulesVersion = RULES))
                dao.addPart(PackPartRow(runId, i, sessionId))
                dao.saveItems(refs[i].mapIndexed { at, ref -> row(sessionId, at, ref, Slot()) })
            }
        }
        return runId
    }

    /** The same questions once more, without a clock. They are repeats, so they earn credit and say nothing about ability. */
    suspend fun again(of: String, title: Both, refs: List<QuestionRef>, lang: Lang): String = start(Pack(AGAIN + of.removePrefix(AGAIN), title = title, group = PackGroup.OWN, clock = ClockKind.NONE, sections = listOf(PackSection(title, count = refs.size))), RunMode.TRAINING, 1.0, lang, given = listOf(refs))
    /** A few questions of some kinds, one kind after the other. Null when neither the books nor the app have any. */
    suspend fun drill(skills: List<String>, lang: Lang, count: Int = DRILL): String? {
        val seed = clock.wall(); val section = feeder.drill(skills, count); val refs = section?.let { feeder.plan(Pack(DRILLS, title = it.title, sections = listOf(it)), seed, lang, repeats = false) }?.takeIf { it.single().isNotEmpty() } ?: return null
        return start(Pack(DRILLS, title = section.title, group = PackGroup.OWN, clock = ClockKind.NONE, sections = listOf(section.copy(count = refs.single().size))), RunMode.TRAINING, 1.0, lang, seed = seed, given = refs)
    }

    /** Opens a run again. Null when it has ended or its clock is worthless because the phone was restarted. */
    suspend fun open(runId: String): LiveRun? {
        val row = dao.run(runId) ?: return null; val json = row.stateJson ?: return null
        val s = ContentJson.decodeFromString(RunState.serializer(), json); val pack = PackJson.decodeFromString(Pack.serializer(), row.packJson)
        val sessions = dao.parts(runId).map { checkNotNull(dao.session(it.sessionId)) }
        if (sessions.isEmpty() || sessions[0].bootCount != clock.bootCount) { interrupt(runId); return null }
        val items = sessions.map { dao.items(it.id) }
        val parts = items.mapIndexed { i, rows -> Part(rows.map(::slot), s.planned[i], s.started[i], s.ended[i]) }
        val run = Run(pack, s.mode, s.factor, parts, s.part, s.at, s.phase, s.idleMs, s.idleSince, s.visitedMs)
        return LiveRun(runId, row.seed, s.lang, run, items.map { rows -> rows.map { QuestionRef.read(it.contentJson) } }, sessions[0].startedAtElapsed, sessions.map { it.id }, dao, feeder, loader, clock, scope, listener) { r -> state(r, s.lang) }
    }

    /** A run with a screen of its own. Null when it has ended or the phone was restarted. */
    suspend fun solo(runId: String): SoloRun? {
        val row = dao.run(runId) ?: return null; val json = row.stateJson ?: return null; val session = dao.session("$runId-0") ?: return null
        if (session.bootCount != clock.bootCount) { interrupt(runId); return null }
        return SoloRun(row, PackJson.decodeFromString(Pack.serializer(), row.packJson), session, json.ifEmpty { null }, dao, clock, scope, listener)
    }
    /** What a run with a screen of its own has left behind. */
    suspend fun soloResult(runId: String): SoloResult? {
        val row = dao.run(runId) ?: return null; val session = dao.session("$runId-0") ?: return null
        return SoloResult(row, PackJson.decodeFromString(Pack.serializer(), row.packJson), session, dao.items(session.id), dao.events(session.id))
    }

    /** Finished runs before this one that can be compared with it: the same pack, size and time. The newest first. */
    suspend fun soloBefore(now: SoloResult, most: Int = 5): List<SoloResult> = dao.runs(now.run.packId).first().filter { it.startedAt < now.run.startedAt && it.endState == EndState.FINISHED }.mapNotNull { soloResult(it.runId) }.filter { it.session.level == now.session.level && it.session.timeFactor == now.session.timeFactor }.sortedByDescending { it.run.startedAt }.take(most)

    suspend fun interrupt(runId: String) = db.withWriteTransaction { dao.parts(runId).forEach { dao.endSession(it.sessionId, EndState.INTERRUPTED) }; dao.endRun(runId, clock.wall(), EndState.INTERRUPTED) }.also { listener.ended(runId) }
    val openRun: Flow<PackRunRow?> get() = dao.openRun()
    /** The run that can be taken up again, with the screen that it belongs to. */
    suspend fun waiting(): Pair<Runner, String>? {
        val row = openRun.first() ?: return null; val runner = PackJson.decodeFromString(Pack.serializer(), row.packJson).runner
        return (runner to row.runId).takeIf { if (runner == Runner.QUESTIONS) open(row.runId) != null else solo(row.runId) != null }
    }

    fun history(packId: String): Flow<List<RunCard>> = dao.runs(packId)
    suspend fun delete(runId: String) = dao.deleteRun(runId)
    suspend fun saveNote(runId: String, note: String) = dao.saveNote(runId, note.trim().ifEmpty { null })

    /** Always worked out from the saved answers, so a corrected key also corrects old results. */
    suspend fun result(runId: String): RunResult? {
        val row = dao.run(runId) ?: return null; val pack = PackJson.decodeFromString(Pack.serializer(), row.packJson); val parts = dao.parts(runId)
        val sessions = parts.map { checkNotNull(dao.session(it.sessionId)) }; val lang = Lang.valueOf(sessions.firstOrNull()?.language ?: return null)
        val questions = parts.flatMap { p ->
            dao.items(p.sessionId).filter { it.openedMs >= 0 || pack.sections[p.position].count != null }.map { item ->
                val ref = QuestionRef.read(item.contentJson); val question = loader.load(ref, lang); val slot = slot(item)
                // Without its book a question cannot be marked again. The old points stay.
                val mark = pack.mark(slot, if (question == null) item.points else question.fraction(slot.answer)) { f -> question?.key?.let { isRight(f, it) } ?: (f == 1.0) }
                if (question != null && mark.fraction != item.points) {
                    dao.savePoints(p.sessionId, item.position, mark.fraction)
                    if (item.points != null) { dao.addEvents(listOf(EventRow(sessionId = p.sessionId, position = item.position, atMs = item.closedMs, name = REMARKED))); db.review().examined(p.sessionId, item.position, 0) }
                }
                QuestionResult(p.position, item.position, ref, question, slot.answer, slot, mark)
            }
        }
        val away = parts.flatMap { p ->
            var since: EventRow? = null
            buildList { for (e in dao.events(p.sessionId)) if (e.name == LiveRun.AWAY) since = e else if (e.name == LiveRun.BACK) since?.let { add(Away(p.position, it.position, it.atMs, e.atMs - it.atMs)); since = null } }
        }
        val changed = parts.sumOf { p -> dao.events(p.sessionId).filter { it.name == REMARKED }.distinctBy { it.position }.size }
        return RunResult(row, pack, RunMode.valueOf(sessions[0].mode), sessions[0].timeFactor, lang, questions, away, changed)
    }

    /** The newest finished run before this one with the same pack, size, rules and clock. Nothing else can be compared. */
    suspend fun before(now: RunResult): RunResult? = dao.runs(now.run.packId).first().filter { it.startedAt < now.run.startedAt && it.endState == EndState.FINISHED }.sortedByDescending { it.startedAt }.take(MOST_BEFORE)
        .firstOrNull { card -> dao.run(card.runId)?.packJson == now.run.packJson && dao.session("${card.runId}-0")?.let { it.mode == now.mode.name && it.timeFactor == now.factor } == true }?.let { result(it.runId) }

    private fun state(run: Run, lang: Lang) = ContentJson.encodeToString(RunState.serializer(), RunState(run.mode, run.factor, run.part, run.at, run.phase, run.idleMs, run.idleSince, run.visitedMs, run.parts.map { it.startedMs }, run.parts.map { it.endedMs }, run.parts.map { it.planned }, lang))

    companion object {
        /** Goes up when the way of scoring changes. */
        const val RULES = 1
        /** Runs that no pack stands behind: wrong answers once more, and short drills. */
        const val AGAIN = "again-"; const val DRILLS = "drill"
        private const val DRILL = 6; private const val MOST_BEFORE = 20
        /** A saved answer was marked by another key than the question has now. */
        const val REMARKED = "key_changed"
        internal fun row(sessionId: String, at: Int, ref: QuestionRef, s: Slot) = ItemRow(
            sessionId, at, ref.name, ref.skill, ref.level, ref.write(), s.answer?.takeIf { s.submitted || !it.isEmpty() }?.let { ContentJson.encodeToString(Answer.serializer(), it) },
            s.openedMs, s.closedMs, s.activeMs, s.submitted, s.timedOut, s.flagged,
        )
        internal fun slot(r: ItemRow) = Slot(r.answerJson?.let { ContentJson.decodeFromString(Answer.serializer(), it) }, r.openedMs, r.closedMs, r.activeMs, r.submitted, r.timedOut, r.flagged)
    }
}
