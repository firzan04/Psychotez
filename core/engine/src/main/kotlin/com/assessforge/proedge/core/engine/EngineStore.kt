package com.assessforge.proedge.core.engine

import android.util.Log
import androidx.room3.withWriteTransaction
import com.assessforge.proedge.core.session.Feeder
import com.assessforge.proedge.core.session.FreePractice
import com.assessforge.proedge.core.session.QuestionLoader
import com.assessforge.proedge.core.session.RunListener
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.model.Answer as Given
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Lang
import id.psychotez.content.model.isRight
import id.psychotez.engine.*
import id.psychotez.engine.Target
import id.psychotez.pack.Pack
import id.psychotez.pack.PackJson
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.RunMode
import id.psychotez.pack.Runner
import id.psychotez.progress.*
import id.psychotez.review.Minutes
import id.psychotez.review.Span
import id.psychotez.review.Speed
import id.psychotez.review.Timed
import id.psychotez.review.Trends
import id.psychotez.review.WeekCount
import id.psychotez.review.WeekShare
import id.psychotez.review.week
import id.psychotez.widget.WidgetState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** What the daily session shows next. [number] of [total] counts the slots of the plan. */
sealed interface Work {
    val slot: PlanSlot; val number: Int; val total: Int
    /**
     * @property closesAfterMs when the question closes by itself, or null
     * @property second the same method is asked once more because the first answer was wrong
     */
    class Ask(override val slot: PlanSlot, override val number: Int, override val total: Int, val ref: QuestionRef.Book, val question: Question, val seconds: Int, val closesAfterMs: Long?, val second: Boolean) : Work
    class Example(override val slot: PlanSlot, override val number: Int, override val total: Int, val question: Question) : Work
    class Drill(override val slot: PlanSlot, override val number: Int, override val total: Int, val seconds: Int) : Work
    class Block(override val slot: PlanSlot, override val number: Int, override val total: Int) : Work { val secondsLeft get() = slot.planned - slot.credited }
    class Check(override val slot: PlanSlot, override val number: Int, override val total: Int, val domain: AbilityDomain) : Work
}

/** What an answer led to. @property slow right, but too slow to count as learned */
@Serializable data class Feedback(val right: Boolean, val cls: AnswerClass, val second: Boolean, val closed: Boolean, val before: Stage?, val after: Stage?, val slow: Boolean, val reached: Tier?, val newTier: Boolean)

/** An open Check, or its result. */
sealed interface CheckWork {
    class Ask(val checkId: String, val domain: AbilityDomain, val placement: Boolean, val number: Int, val ref: QuestionRef.Book, val question: Question, val seconds: Int, val closesAfterMs: Long) : CheckWork
    class Done(val result: CheckRow) : CheckWork
}

enum class HistoryKind { PACK, DAILY, CHECK, FREE }
/** @property pack set for a pack, and [check] for a Check. @property number of the run among all runs of its pack */
data class HistoryLine(val id: String, val kind: HistoryKind, val at: Long, val pack: Pack?, val check: CheckRow?, val questions: Int, val points: Double?, val max: Double, val seconds: Int, val interrupted: Boolean, val number: Int = 0)

/** One question of a sitting. @property right null when it did not count. @property position its place in the saved session. @property there the question can still be shown */
class PastAnswer(val ref: QuestionRef, val answer: Given?, val right: Boolean?, val millis: Long, val position: Int, val target: Int?, val timedOut: Boolean, val there: Boolean)
/** @property screen one of [EngineStore.DAILY], [EngineStore.CHECK] and [EngineStore.FREE], or null when nothing is left of it. @property remarked answers whose key was corrected later */
class Sitting(val screen: String?, val at: Long, val answers: List<PastAnswer>, val remarked: Int) {
    val timed: List<Timed> by lazy { answers.mapIndexed { i, a -> Timed(i, a.right, a.answer == null, a.millis, a.target, a.ref.skill) } }
}

/** What the page of trends draws. @property checks the results that count, oldest first. @property due reviews that wait today. @property best the field in which practice brings most for the chosen position */
class TrendData(val day: LocalDate, val minutes: List<Minutes>, val checks: List<CheckRow>, val learned: List<WeekCount>, val success: List<WeekShare>, val speed: List<Speed>, val due: Int, val best: AbilityDomain?)

/** Everything that the Today screen shows, apart from the exam. */
data class Today(
    val day: LocalDate, val streak: Streak, val rule: TrainingRule, val plan: DayPlan, val credit: Int, val goal: Int, val reached: Tier?, val rest: Boolean,
    val target: Target?, val best: AbilityDomain?, val checkOffer: AbilityDomain?, val placement: List<AbilityDomain>, val openCheck: CheckRow?, val suggestion: Tier?,
    /** A missed day that a freeze covered and that the person has not heard about. */
    val frozen: LocalDate?,
    /** The plan asks for more questions than the books still have. */
    val short: Boolean,
    /** When the training day ends on this phone, if that is not midnight. */
    val endsAt: Instant?,
    /** The tier that each day reached. */
    val tiers: Map<LocalDate, Tier?>,
) {
    val done get() = reached != null && reached >= plan.tier
    /** How full the ring is. A finished plan fills it also with a little less credit. */
    val share get() = if (done) 1f else (credit.toFloat() / goal).coerceIn(0f, 1f)
}

/** One kind of question, with all that is known about the person's work on it. */
data class SkillCard(val id: String, val domain: AbilityDomain, val state: SkillState?, val target: Double, val active: Int, val unseen: Int, val due: LocalDate?, val slow: Int)
data class Standing(val target: Target?, val readiness: Readiness?, val abilities: Map<AbilityDomain, AbilityState>, val focus: Map<AbilityDomain, Double>, val best: AbilityDomain?, val results: List<RealResultRow>, val shift: Shift)

/**
 * The practice engine with its memory on the phone. Every answer is one transaction: the row of the log, all that
 * follows from it, the slot and the numbers for the widget are saved together or not at all.
 *
 * At its first use it works through the whole log. So the state in memory can never drift away from the log.
 */
class EngineStore(
    private val db: ProgressDatabase, private val content: ContentDatabase, private val feeder: Feeder, private val loader: QuestionLoader, private val clock: SessionClock, val settings: AppSettings, scope: CoroutineScope,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : RunListener, FreePractice {
    private val dao = db.engine(); private val progress = db.progress()
    private val lock = Mutex(); private var held: Held? = null
    private val changes = MutableStateFlow(0)
    private val newId = { UUID.randomUUID().toString() }
    private var sitting = newId(); private var place = 0

    private class Held(val coach: Coach, val mark: String, val ownKeys: Set<String>, var rules: List<Pair<LocalDate, TrainingRule>>, var checks: List<CheckRow>) {
        val memory get() = coach.memory; val p get() = coach.memory.p
        val saved = HashMap<String, PlanSlot>()
        /** The plan was changed while everything was read, and is not saved yet. */
        var refilled = false
        fun rule(day: LocalDate) = rules.lastOrNull { it.first <= day }?.second ?: TrainingRule()
        val measured get() = checks.mapNotNull { it.measured() }
        fun isRest(day: LocalDate) = day.dayOfWeek.value in rule(day).rest
        fun streak(day: LocalDate) = evaluateStreak(memory.days.mapValues { tierReached(it.value.credit, it.value.finished, p) }, day, ::isRest, { rule(it).minTier }, { rule(it).autoFreeze }, p)
    }

    init { @OptIn(FlowPreview::class) scope.launch { content.items().libraryMark().distinctUntilChanged().debounce(QUIET).collect { mark -> lock.withLock { if (held != null && held?.mark != mark) held = null }; changes.value++ } } }

    /** What has begun is finished, also when the screen that asked for it closes meanwhile. When something goes wrong while saving, the memory is thrown away and read again. */
    private suspend fun <T> use(block: suspend Held.() -> T): T = withContext(Dispatchers.Default + NonCancellable) { lock.withLock { val h = held ?: load().also { held = it }; try { h.block() } catch (e: Throwable) { held = null; throw e } } }
    private fun changed() { changes.value++ }
    /**
     * Runs [block] while nobody else uses the log, for example when a backup brings other answers. Afterwards everything is worked out again from
     * the log, with the next question that anyone asks. What follows from real results is, too.
     */
    suspend fun <T> replaceLog(block: suspend () -> T): T = withContext(Dispatchers.Default + NonCancellable) {
        lock.withLock { held = null; try { block() } finally { held = null; settings.forgetDerived() } }.also { use { saveShift(); save() }; changed() }
    }
    /** Another look at the clock, for example when the app comes back to the screen. */
    fun refresh() = changed()

    // ---------- reading everything ----------
    private suspend fun load(): Held {
        val newest = EngineParams.current; val stored = dao.params()
        val p = if (stored == null || stored.engineVersion < newest.version) newest.also { dao.saveParams(ParamsRow(it.version, it.write())) } else EngineParams.read(stored.json)
        val mark = content.items().libraryMark().first(); val rows = content.items().forEngine(); val library = Library(rows.map { it.item() }, p); val ownKeys = rows.filter { it.ownKey }.mapTo(HashSet()) { it.id }
        val checks = dao.checks(); val targets = dao.targets(); val memory = replay(library, events(p, checks, targets, ownKeys)); val coach = Coach(memory, dao.lastSeq() ?: 0, newId); coach.target = targets.lastOrNull()?.target()
        val results = memory.results.associateBy { it.start.id }; memory.results.clear()
        val fresh = checks.map { c -> results[c.checkId]?.let(c::with) ?: c }
        val h = Held(coach, mark, ownKeys, dao.rules().map { LocalDate.parse(it.effectiveFrom) to it.rule() }, fresh)
        val derived = "${p.version}|$mark"
        if (settings.now().derived != derived) { rewrite(h, results.values, fresh); settings.derived(derived) }
        memory.touched.clear()
        val day = coach.day(clock.wall()); dao.plan(day.toString())?.let { pl -> coach.plan = pl.plan(dao.slots(pl.dayKey)).also { p -> p.slots.forEach { h.saved[it.id] = it } }; h.refilled = coach.refill(h.rule(day)) != null }
        // Runs that ended just before the app was closed, or before this version of the app.
        for (run in dao.uncounted()) h.countRun(run)
        return h
    }
    /** Everything that ever happened, in the order of the log. */
    private suspend fun events(p: EngineParams, checks: List<CheckRow>, targets: List<TargetRow>, ownKeys: Set<String>): List<LogEvent> {
        val log = ArrayList<LogEvent>()
        dao.attempts().mapTo(log) { LogEvent.Row(it.attempt(if (it.itemId in ownKeys) again(it) ?: it.correct else it.correct)) }
        for (c in checks) { log += LogEvent.CheckBegins(c.startSeq, c.start()); if (c.endSeq != null) log += LogEvent.CheckEnds(c.endSeq!!, c.checkId, c.stopReason ?: Stop.EXPIRED, c.endedAt ?: 0) }
        targets.mapTo(log) { t -> LogEvent.Aim(t.seq, t.target().let { if (it.domainWeights() == null) null else p.pos.bars.getValue(it.bar) }) }
        return log
    }
    /** An answer under the right answer that the person chose later. Null when the answer itself was not saved. */
    private suspend fun again(row: AttemptRow): Boolean? {
        val item = progress.items(row.sessionId ?: return null).find { it.position == row.position } ?: return null; val given = item.answerJson?.let { ContentJson.decodeFromString(Given.serializer(), it) } ?: return null
        val q = loader.load(QuestionRef.read(item.contentJson), Lang.EN) ?: return null; return q.right(given)
    }
    private suspend fun rewrite(h: Held, results: Collection<CheckResult>, checks: List<CheckRow>) = db.withWriteTransaction {
        val m = h.memory; dao.clearDerived()
        dao.saveLadders(m.ladders.map { (k, l) -> l.row(k) }); dao.saveSkills(m.skills.values.map { it.row() }); dao.saveAbilities(m.abilities.values.map { it.row() }); dao.saveCards(m.cards.values.map { it.row() }); dao.saveDays(m.days.map { (d, l) -> l.row(d) })
        checks.forEach { dao.saveCheck(it) }; results.forEach { dao.saveCheckItems(it.rows()) }
    }

    // ---------- saving ----------
    private suspend fun Held.save(rows: List<Attempt> = emptyList(), at: Pair<String, Int>? = null, also: suspend () -> Unit = {}) {
        db.withWriteTransaction {
            dao.addAttempts(rows.map { it.row(at.takeIf { _ -> it.itemId != null }, p.version) })
            val t = memory.touched; val gone = t.days.filter { it !in memory.days }
            dao.saveLadders(t.ladders.map { memory.ladders.getValue(it).row(it) }); dao.saveSkills(t.skills.map { memory.skills.getValue(it).row() }); dao.saveAbilities(t.abilities.map { memory.abilities.getValue(it).row() }); dao.saveCards(t.cards.map { memory.cards.getValue(it).row() })
            dao.saveDays((t.days - gone.toSet()).map { memory.days.getValue(it).row(it) }); if (gone.isNotEmpty()) dao.dropDays(gone.map { it.toString() })
            savePlan(); also(); dao.saveSnapshot(snapshot())
        }
        memory.touched.clear(); coach.plan?.let { pl -> saved.clear(); pl.slots.forEach { saved[it.id] = it } }
        changed()
    }
    private suspend fun Held.savePlan() {
        val pl = coach.plan ?: return; val now = pl.slots.associateBy { it.id }
        val old = dao.plan(pl.day.toString()); val finished = memory.days[pl.day]?.finished
        val row = pl.row(old?.createdAt ?: clock.wall(), finished); if (row != old) dao.savePlan(row)
        val gone = saved.values.filter { it.day == pl.day && it.id !in now }.map { it.id }; if (gone.isNotEmpty()) dao.dropSlots(gone)
        dao.saveSlots(pl.slots.filter { saved[it.id] != it }.map { it.row() })
    }

    private fun Held.snapshot(): SnapshotRow {
        val day = coach.day(clock.wall()); val s = streak(day); val tier = coach.plan?.takeIf { it.day == day }?.tier ?: rule(day).tier
        return SnapshotRow(day.toString(), s.current, s.freezeHalves, tier, memory.days[day]?.credit ?: 0, p.tier(tier).finish, coach.planner.due(day).size, s.days[day] ?: if (isRest(day)) DayState.REST else DayState.PENDING)
    }
    /** The sitting in which today's answers are saved. It looks like any other session, so the history can show it. */
    private fun Held.keep(ref: QuestionRef, answer: Given?, millis: Long, right: Boolean?, screen: String, lang: Lang, session: String = sitting, place: Int = this@EngineStore.place, timedOut: Boolean = false): suspend () -> Unit = {
        if (progress.session(session) == null) progress.addSession(SessionRow(session, screen, (if (screen == CHECK) RunMode.SIMULATION else RunMode.TRAINING).name, lang.name, null, null, null, clock.wall(), clock.elapsed(), clock.bootCount, EndState.FINISHED, RunStore.RULES))
        progress.saveItems(listOf(ItemRow(session, place, ref.name, ref.skill, ref.level, ref.write(), answer?.let { ContentJson.encodeToString(Given.serializer(), it) }, 0, millis, millis, submitted = true, timedOut = timedOut, points = right?.let { if (it) 1.0 else 0.0 })))
    }

    // ---------- today ----------
    private suspend fun Held.plan(): DayPlan {
        val day = coach.day(clock.wall()); val old = coach.plan; if (old != null && old.day == day) { if (refilled) { refilled = false; save() }; return old }
        // A plan that midnight caught halfway may still be finished, but only from the session that is open.
        saved.clear(); val rule = rule(day)
        return coach.makePlan(day, rule.tier, rule, clock.wall()).also { save() }
    }

    val today: Flow<Today> = combine(changes, settings.values) { _, s -> s }.map { s -> use { today(s) } }.flowOn(Dispatchers.Default)

    private suspend fun Held.today(s: AppSettings.Values): Today {
        endOldCheck(); val plan = plan(); val day = plan.day; val log = memory.days[day]; val streak = streak(day); val target = coach.target
        val frozen = streak.days.entries.lastOrNull { it.value == DayState.FROZEN }?.key?.takeIf { f -> s.toldFreeze.let { it == null || it < f.toString() } && ChronoUnit.DAYS.between(f, day) <= 7 }
        val open = plan.open.filter { it.kind == Kind.PRACTICE || it.kind == Kind.STRETCH }; val left = (open.map { it.ref }.toSet() + memory.skills.values.filter { it.stage != Stage.NEW }.map { it.id }).filter { memory.library.skills[it]?.domain != AbilityDomain.SPEED }.sumOf { coach.picker.left(it, day) }
        val end = trainingEnd(day, p); val offer = if (s.checkLater == day.toString() || memory.check != null || plan.input.check != null) null else coach.planner.checkOffer(day, target, measured)
        val placement = if (s.placementLater) emptyList() else placementLeft()
        return Today(
            day, streak, rule(day), plan, log?.credit ?: 0, p.tier(plan.tier).finish, coach.reached(day), isRest(day), target, coach.meter.bestNext(target), offer, placement, checks.lastOrNull { it.endSeq == null },
            suggestion(s, day), frozen, short = open.size > left, endsAt = end.takeIf { it.atZone(zone()).toLocalTime().toSecondOfDay() != 0 }, tiers = memory.days.keys.associateWith { coach.reached(it) },
        )
    }
    /** Parts of the first measurement that are left. With books for fewer than three domains it would only use them up. */
    private fun Held.placementLeft(): List<AbilityDomain> {
        val (done, open) = AbilityDomain.CORE.partition { d -> checks.any { it.domain == d && it.used } }; val ready = open.filter { coach.picker.enoughForCheck(it, placement = true) }
        return if (done.size + ready.size >= PLACEMENT_FROM) ready else emptyList()
    }
    private suspend fun Held.suggestion(s: AppSettings.Values, day: LocalDate): Tier? {
        if (s.suggested != null && ChronoUnit.DAYS.between(LocalDate.parse(s.suggested), day) < p.plan.suggestDays) return null
        val days = generateSequence(day.minusDays(1)) { it.minusDays(1) }.take(4 * p.plan.suggestDays).filter { !isRest(it) && it >= (memory.days.keys.firstOrNull() ?: day) }.take(p.plan.suggestDays).toList().reversed(); if (days.size < p.plan.suggestDays) return null
        val kinds = dao.kindsSince(days.first().toString()).groupBy { it.dayKey }; val plans = dao.plans().associateBy { it.dayKey }
        return suggestTier(days.map { d ->
            val pl = plans[d.toString()]; val due = pl?.plan(emptyList())?.input?.due?.size ?: 0; val k = kinds[d.toString()].orEmpty().filter { it.kind == Kind.PRACTICE }
            PastDay(pl?.tier ?: rule(d).tier, coach.reached(d), (due - dao.reviewsDone(d.toString())).coerceAtLeast(0), k.sumOf { it.good }, k.sumOf { it.n })
        }, p)
    }

    suspend fun chooseTier(tier: Tier) = use { plan(); coach.changeTier(tier); save() }
    suspend fun doMore() = use { val pl = plan(); coach.doMore(pl.day); save() }
    /** The person wants the Check today. At Medium and Bold it takes the place of practice. */
    suspend fun acceptCheck(domain: AbilityDomain) = use {
        val pl = plan(); if (pl.tier == Tier.LIGHT) return@use
        coach.plan = pl.copy(input = pl.input.copy(check = domain)); coach.changeTier(pl.tier); save()
    }
    suspend fun checkLater() = settings.checkLater(use { coach.day(clock.wall()) }.toString())
    suspend fun suggestionSeen() = settings.suggested(use { coach.day(clock.wall()) }.toString())
    suspend fun freezeSeen(day: LocalDate) = settings.toldFreeze(day.toString())
    suspend fun opened() = settings.opened(use { coach.day(clock.wall()) }.toString())

    // ---------- the daily session ----------
    /** A new visit to the daily session. It gets a line of its own in the history. */
    suspend fun sitDown() = use { if (place > 0) { sitting = newId(); place = 0 } }
    suspend fun next(lang: Lang): Work? = use {
        val open = coach.plan; val day = coach.day(clock.wall()); val plan = if (open != null && open.open.isNotEmpty() && ChronoUnit.DAYS.between(open.day, day) <= 1) open else plan()
        var s: PlanSlot; var ref: QuestionRef.Book? = null; var q: Question? = null
        while (true) {
            s = coach.next(day) ?: run { save(); return@use null }
            if (s.itemId == null) break
            ref = feeder.single(s.itemId!!, plan.seed + s.position * 31L + s.replaced); q = ref?.let { loader.load(it, lang) }
            if (q != null) break
            coach.skip(s.id, clock.wall())!!.let { save(it.rows) }                  // the book was removed in the meantime
        }
        if (coach.plan?.slots?.any { saved[it.id] != it } == true) save()
        val own = coach.plan!!.slots; val number = own.count { it.state != SlotState.OPEN } + 1; val item = memory.library[s.itemId]
        when (s.kind) {
            Kind.EXAMPLE -> Work.Example(s, number, own.size, q!!)
            Kind.SPEED -> Work.Drill(s, number, own.size, p.speed.drillSeconds)
            Kind.BLOCK -> Work.Block(s, number, own.size)
            Kind.CHECK -> Work.Check(s, number, own.size, AbilityDomain.valueOf(s.ref))
            else -> Work.Ask(s, number, own.size, ref!!, q!!, item!!.seconds, if (coach.plan!!.tier == Tier.BOLD) (p.plan.boldTimeout * item.seconds * 1000).toLong() else null, memory.needsSecond(s.ref, s.id))
        }
    }

    suspend fun answer(w: Work.Ask, given: Given?, millis: Long, guessed: Boolean, aided: Boolean, broken: Boolean, lang: Lang, id: String): Feedback? = use {
        if (dao.hasAttempt(id)) return@use null
        val right = w.question.right(given); val before = memory.skills[w.ref.skill]?.stage; val was = coach.reached(coach.day(clock.wall()))
        val step = coach.answer(w.slot.id, Answer(right, millis, guessed, aided, broken), clock.wall(), id) ?: return@use null; val at = sitting to place
        save(step.rows, at, keep(w.ref, given, millis, right.takeIf { !broken }, DAILY, lang, timedOut = w.closesAfterMs?.let { millis >= it } == true)); place++
        val row = step.rows.single()
        Feedback(right, row.cls, step.second, step.closed, before, memory.skills[w.ref.skill]?.stage, right && row.cls == AnswerClass.SCORED && row.millis > p.bkt.slow * row.seconds * 1000, step.reached, step.reached != was)
    }
    suspend fun exampleRead(slotId: String, millis: Long) = use { coach.exampleRead(slotId, millis, clock.wall())?.let { save(it.rows) } }
    suspend fun drillDone(slotId: String?, skill: String, right: Int, wrong: Int, secondsEach: Int, millis: Long) = use { save(coach.drill(slotId, skill, right, wrong, secondsEach, millis, clock.wall()).rows) }
    suspend fun skip(slotId: String) = use { coach.skip(slotId, clock.wall())?.let { save(it.rows) } }

    // ---------- work outside the plan ----------
    /** A result must open even if this fails. The run is then counted the next time that the log is read. */
    override suspend fun ended(runId: String) { try { use { countRun(runId) } } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e(TAG, "run not counted", e) } }
    private suspend fun Held.countRun(runId: String): Boolean {
        val id = "run:$runId"; val run = progress.run(runId)?.takeIf { it.endState != null } ?: return false; if (dao.hasAttempt(id)) return false
        val pack = PackJson.decodeFromString(Pack.serializer(), run.packJson); val now = run.endedAt ?: clock.wall(); var active = 0L; val rows = ArrayList<Attempt>(); val places = HashMap<String, Pair<String, Int>>()
        for (part in progress.parts(runId)) for (item in progress.items(part.sessionId)) {
            if (item.openedMs < 0 || item.activeMs <= 0) continue
            val ref = if (pack.runner == Runner.QUESTIONS) QuestionRef.read(item.contentJson) else null
            val seconds = when (ref) { is QuestionRef.Book -> memory.library[ref.id]?.seconds; is QuestionRef.Own -> ref.made.seconds; null -> null }
            active += if (pack.runner == Runner.QUESTIONS) activeCredit(item.activeMs, seconds, p).toLong() else item.activeMs / 1000
            if (ref is QuestionRef.Book) { val a = coach.shown(ref.id, item.points?.let { it == item.maxPoints }, item.activeMs, now, run.slotId); rows += a; places[a.id] = part.sessionId to item.position }
        }
        val seconds = minOf(active, (now - run.startedAt) / 1000).toInt().coerceAtLeast(0)
        val slot = coach.plan?.slots?.find { it.id == run.slotId && it.state == SlotState.OPEN && it.kind == Kind.BLOCK }
        val step = if (slot != null) coach.block(slot.id, seconds, now)!! else coach.free(seconds, now)
        // The closing row bears the name of the run, so that a run is never counted twice.
        val closing = step.rows.single().copy(id = id)
        save { dao.addAttempts(rows.map { it.row(places[it.id], p.version) } + closing.row(null, p.version)) }
        return true
    }

    /** Time spent on something without questions of its own, such as an interview. @param id names the stretch of work, so that it counts once */
    suspend fun worked(id: String, seconds: Int) = use { if (seconds <= 0 || dao.hasAttempt(id)) return@use; val row = coach.free(seconds, clock.wall()).rows.single().copy(id = id); save { dao.addAttempts(listOf(row.row(null, p.version))) } }

    override suspend fun answered(sitting: String, place: Int, itemId: String, answer: Given, right: Boolean, millis: Long, lang: Lang) = use {
        val i = content.items().item(itemId) ?: return@use; val now = clock.wall(); val ref = QuestionRef.Book(i.id, i.skillId, i.levelKey, i.bankId, i.optionCount, i.levelConflict)
        val shown = coach.shown(itemId, right, millis, now); val time = coach.free(activeCredit(millis, memory.library[itemId]?.seconds, p), now).rows.single()
        save(listOf(shown, time), sitting to place, keep(ref, answer, millis, right, FREE, lang, sitting, place))
    }

    // ---------- Checks ----------
    private fun Held.put(c: CheckRow) { checks = checks.filter { it.checkId != c.checkId } + c }
    suspend fun startCheck(domain: AbilityDomain, placement: Boolean, slotId: String?): String = use {
        memory.check?.let { finish(Stop.EXPIRED) }
        val e = coach.startCheck(domain, placement, clock.wall() xor UUID.randomUUID().leastSignificantBits, clock.wall())
        val row = CheckRow(e.start.id, e.seq, null, e.start.seed, domain, if (placement) CheckKind.PLACEMENT else CheckKind.REGULAR, slotId, e.start.day.toString(), clock.wall(), null, null, null)
        put(row); save { dao.saveCheck(row) }; row.checkId
    }
    /** The next question of the open Check, or the result when it is over. */
    suspend fun checkWork(checkId: String, lang: Lang): CheckWork? = use {
        endOldCheck(); val run = memory.check
        if (run == null || run.start.id != checkId) return@use checks.find { it.checkId == checkId && it.endSeq != null }?.let(CheckWork::Done)
        var work: CheckWork? = null
        while (work == null) {
            val next = coach.checkNext()!!; val stop = coach.picker.stop(run, next); if (stop != null) { work = CheckWork.Done(finish(stop)); break }
            val item = next.item!!; val ref = feeder.single(item.id, run.start.seed + item.id.hashCode()); val q = ref?.let { loader.load(it, lang) }
            if (q != null) work = CheckWork.Ask(checkId, run.start.domain, run.start.placement, run.answers.size + 1, ref, q, item.seconds, (p.check.itemTimeout * item.seconds * 1000).toLong())
            else coach.answerCheck(item.id, Answer(false, 0, broken = true), clock.wall(), slotOf(checkId))?.let { save(it.rows) }   // the book was removed in the meantime
        }
        work
    }
    private fun Held.slotOf(checkId: String) = checks.find { it.checkId == checkId }?.slotId
    /** @param left the person was away for too long, so the question is replaced */
    suspend fun answerCheck(w: CheckWork.Ask, given: Given?, millis: Long, left: Boolean, lang: Lang, id: String) = use {
        if (memory.check?.start?.id != w.checkId || dao.hasAttempt(id)) return@use
        val n = memory.check!!.shown.size; val right = w.question.right(given); val step = coach.answerCheck(w.ref.id, Answer(right, millis, broken = left), clock.wall(), slotOf(w.checkId), id) ?: return@use
        val row = checks.first { it.checkId == w.checkId }.copy(leftAt = null); put(row)
        save(step.rows, w.checkId to n) { keep(w.ref, given, millis, right.takeIf { !left }, CHECK, lang, w.checkId, n, timedOut = millis >= w.closesAfterMs)(); dao.saveCheck(row) }
    }
    suspend fun checkLeft(checkId: String) = use { val c = checks.find { it.checkId == checkId && it.endSeq == null } ?: return@use; val row = c.copy(leftAt = clock.wall()); put(row); dao.saveCheck(row) }
    /** @return true when the person was away so long that the question on the screen has to be replaced */
    suspend fun checkBack(checkId: String): Boolean = use {
        endOldCheck(); val c = checks.find { it.checkId == checkId && it.endSeq == null && it.leftAt != null } ?: return@use false
        val row = c.copy(leftAt = null); put(row); dao.saveCheck(row); clock.wall() - c.leftAt!! > p.check.awayVoidMs
    }
    suspend fun endCheck(checkId: String): CheckRow? = use { if (memory.check?.start?.id == checkId) finish(Stop.EXPIRED) else null }
    /** Half an hour away from a Check ends it. */
    private suspend fun Held.endOldCheck() {
        val run = memory.check ?: return; val c = checks.find { it.checkId == run.start.id } ?: return
        // Without a note of when the app was left, the phone closed it. Then the last answer counts.
        val last = c.leftAt ?: if (c.checkId in openHere) return else dao.attempts().lastOrNull { it.checkId == c.checkId }?.answeredAt ?: c.startedAt
        if (clock.wall() - last > p.check.resumeMs) finish(Stop.EXPIRED)
    }
    /** Checks that were shown since the app started. */
    private val openHere = HashSet<String>()
    private suspend fun Held.finish(reason: Stop): CheckRow {
        val id = memory.check!!.start.id; val (end, step) = coach.endCheck(reason, clock.wall(), slotOf(id))!!; val r = step.result!!; memory.results.clear()
        val row = checks.first { it.checkId == id }.with(r).copy(endSeq = end.seq, endedAt = end.at, leftAt = null); put(row)
        save(step.rows) { dao.saveCheck(row); dao.saveCheckItems(r.rows()) }
        return row
    }
    suspend fun checkShown(checkId: String) = use { openHere += checkId }
    val finishedChecks: Flow<List<CheckRow>> = dao.finishedChecks()
    suspend fun check(id: String): CheckRow? = dao.check(id)
    suspend fun checkable(): List<AbilityDomain> = use { coach.planner.checkable(coach.day(clock.wall()), measured) }

    // ---------- rules, position, results ----------
    suspend fun rule(): TrainingRule = use { rules.lastOrNull()?.second ?: TrainingRule() }
    /** New rules hold from tomorrow on, so they never repair or spoil the past. On the very first day they hold at once. */
    suspend fun saveRule(rule: TrainingRule) = use {
        val day = coach.day(clock.wall()); val from = if (memory.days.isEmpty()) day else day.plusDays(1)
        rules = rules.filter { it.first < from } + (from to rule); dao.saveRule(rule.row(from))
        if (from == day) { saved.clear(); coach.plan?.slots?.map { it.id }?.let { dao.dropSlots(it) }; coach.makePlan(day, rule.tier, rule, clock.wall()); save() } else changed()
    }
    suspend fun aim(target: Target?) = use {
        val t = target ?: Target(null, emptyMap(), null, Bar.ABOVE, true, null); if (t == coach.target) return@use
        coach.target = t; dao.addTarget(t.row(++coach.seq)); changed()
    }
    suspend fun standing(): Standing = use {
        val rows = dao.results(); val shift = coach.meter.shift(rows.map { RealResult(it.resultId, it.testName, LocalDate.parse(it.takenOn), it.band, Composite(it.compositeThen, it.varianceThen)) }); val t = coach.target
        Standing(t, t?.takeIf { it.domainWeights() != null }?.let { coach.meter.readiness(it, measured, coach.day(clock.wall()), shift) }, memory.abilities.toMap(), coach.meter.focus(t), coach.meter.bestNext(t), rows, shift)
    }
    /** Keeps the band of a real test. False when nothing was measured around that day, so that it cannot be compared. */
    suspend fun addResult(test: String, day: LocalDate, band: Band): Boolean = use {
        val c = coach.target?.let { coach.meter.compositeNear(it, measured, day) } ?: return@use false
        db.withWriteTransaction { dao.saveResult(RealResultRow(newId(), test.trim(), day.toString(), band, c.value, c.variance)); saveShift() }; changed(); true
    }
    suspend fun dropResult(id: String) = use { db.withWriteTransaction { dao.dropResult(id); saveShift() }; changed() }
    private suspend fun Held.saveShift() { val s = coach.meter.shift(dao.results().map { RealResult(it.resultId, it.testName, LocalDate.parse(it.takenOn), it.band, Composite(it.compositeThen, it.varianceThen)) }); dao.saveShift(ShiftRow(s.value, s.variance)) }

    /** Skills of a layout with too few questions in the person's books. */
    suspend fun uncovered(layout: TestLayout): List<String> = use { layout.parts.flatMap { it.skills }.distinct().filter { (memory.library.skills[it]?.items?.size ?: 0) < p.plan.minActive } }
    /** How many skills of the layout each tier would open before the day of the test. */
    suspend fun forecast(target: Target): Map<Tier, Int> = use { val day = coach.day(clock.wall()); val input = coach.planner.input(day, rule(day), target); Tier.entries.associateWith { coach.planner.forecast(input, it) } }
    suspend fun skills(): List<SkillCard> = use {
        val day = coach.day(clock.wall()); val slow = dao.slowSince(day.minusDays(30).toString(), p.bkt.slow).associate { it.skillId to it.n }
        (memory.library.skills.keys + memory.skills.keys).mapNotNull { id -> val d = p.domainOf(id) ?: return@mapNotNull null; val f = memory.library.skills[id]
            SkillCard(id, d, memory.skills[id], memory.target(id), f?.items?.size ?: 0, f?.items?.count { it.id !in memory.seen } ?: 0, memory.cards[Card.method(id)]?.due, slow[id] ?: 0) }.sortedWith(compareBy({ it.domain }, { it.id }))
    }
    /** The state of every day, from the first one on, with its credit. */
    suspend fun calendar(): Triple<Streak, Map<LocalDate, DayLog>, Map<LocalDate, Tier?>> = use { val day = coach.day(clock.wall()); Triple(streak(day), memory.days.toMap(), memory.days.keys.associateWith { coach.reached(it) }) }
    /** A question that was on the screen before, as it stood there. */
    suspend fun question(ref: QuestionRef, lang: Lang): Question? = loader.load(ref, lang)
    /** What was done on a day, or ever, newest first. */
    suspend fun history(day: LocalDate? = null): List<HistoryLine> = withContext(Dispatchers.Default) {
        val p = EngineParams.current; val from = day?.let { trainingEnd(it.minusDays(1), p).toEpochMilli() } ?: 0; val to = day?.let { trainingEnd(it, p).toEpochMilli() } ?: Long.MAX_VALUE; val checks = dao.checks().associateBy { it.checkId }
        val runs = progress.runsBetween(from, to).map { r -> val pack = PackJson.decodeFromString(Pack.serializer(), r.packJson); HistoryLine(r.runId, HistoryKind.PACK, r.startedAt, pack, null, r.n, r.points, r.max, (r.activeMs / 1000).toInt(), r.endState == EndState.INTERRUPTED, r.runNo) }
        val rest = progress.sittings(from, to).map { s -> HistoryLine(s.id, when (s.screen) { CHECK -> HistoryKind.CHECK; DAILY -> HistoryKind.DAILY; else -> HistoryKind.FREE }, s.startedAt, null, checks[s.id], s.n, s.points, s.max, (s.activeMs / 1000).toInt(), false) }
        (runs + rest).sortedByDescending { it.at }
    }
    /** The questions of one sitting with the answers that were given, also after their book was removed. Right and wrong follow the key of today. */
    suspend fun sitting(id: String): Sitting = withContext(Dispatchers.Default) {
        val session = progress.session(id)
        val answers = progress.items(id).map { i ->
            val ref = QuestionRef.read(i.contentJson); val given = i.answerJson?.let { ContentJson.decodeFromString(Given.serializer(), it) }; val q = loader.load(ref, Lang.EN)
            val was = i.points?.let { it == i.maxPoints }; val now = if (was == null || q?.key == null) was else q.right(given)
            if (now != was) { progress.savePoints(id, i.position, if (now == true) i.maxPoints else 0.0); progress.addEvents(listOf(EventRow(sessionId = id, position = i.position, atMs = i.closedMs, name = RunStore.REMARKED))); db.review().examined(id, i.position, 0) }
            PastAnswer(ref, given, now, i.activeMs, i.position, q?.seconds, i.timedOut, q != null)
        }
        Sitting(session?.screen, session?.startedAtWall ?: 0, answers, progress.events(id).filter { it.name == RunStore.REMARKED }.distinctBy { it.position }.size)
    }

    /** All questions of today's plan, whenever they were answered, each with the sitting that holds it. */
    suspend fun plannedToday(): List<Pair<String, Sitting>> = history(use { coach.day(clock.wall()) }).filter { it.kind == HistoryKind.DAILY && it.questions > 0 }.sortedBy { it.at }.map { it.id to sitting(it.id) }
    /** Right answers in one minute of a speed drill, the oldest first. */
    suspend fun drills(skill: String, most: Int = 12): List<Pair<Long, Double>> = dao.drills(skill, most).filter { it.activeMillis > 0 }.map { it.at to it.right * 60_000.0 / it.activeMillis }.reversed()

    // ---------- looking back ----------
    private var learned: Pair<String, List<WeekCount>>? = null
    /** Everything for the charts, worked out from the log. */
    suspend fun trends(span: Span): TrendData {
        class Base(val day: LocalDate, val minutes: List<Minutes>, val speed: List<Speed>, val due: Int, val best: AbilityDomain?, val library: Library, val ownKeys: Set<String>, val stamp: String, val checks: List<CheckRow>)
        val b = use {
            val day = coach.day(clock.wall())
            Base(day, Trends.minutes(memory.days, coach::reached, day, span), Trends.speed(memory.skills.values, p::domainOf, p.speed.minCount), coach.planner.due(day).size, coach.meter.bestNext(coach.target), memory.library, ownKeys, "${coach.seq}|$mark|${day.week()}", checks.toList())
        }
        return withContext(Dispatchers.Default) {
            val from = span.from(b.day)
            val weeks = learned?.takeIf { it.first == b.stamp }?.second ?: Trends.learned(b.library, events(b.library.p, b.checks, dao.targets(), b.ownKeys), b.day).also { learned = b.stamp to it }
            val checks = b.checks.filter { it.used && it.endSeq != null && it.mean != null && it.se != null && LocalDate.parse(it.dayKey) >= from }.sortedBy { it.endSeq }
            TrendData(b.day, b.minutes, checks, weeks.filter { it.monday >= from.week() }, Trends.success(dao.shares(from.week().toString()).map { Triple(LocalDate.parse(it.dayKey), it.good, it.n) }), b.speed, b.due, b.best)
        }
    }
    /** The rating of a skill at the end of each day of practice. The log holds it from before each answer, so a day ends with what the next one began with. */
    suspend fun ratings(skill: String): List<Pair<LocalDate, Double>> {
        val now = use { memory.skills[skill]?.rating } ?: return emptyList(); val days = dao.ratings(skill)
        return days.mapIndexed { i, d -> LocalDate.parse(d.dayKey) to (days.getOrNull(i + 1)?.rating ?: now) }
    }

    /** What the widgets may show. Nothing in it says how good anybody is. */
    suspend fun widget(language: String): WidgetState {
        val running = progress.openRuns().isNotEmpty(); val exams = dao.exams().first()
        return use {
            val now = clock.wall(); val day = coach.day(now); val s = streak(day); val plan = coach.plan?.takeIf { it.day == day }; val tier = plan?.tier ?: rule(day).tier; val log = memory.days[day]; val reached = coach.reached(day)
            val seven = (6L downTo 0L).map(day::minusDays); val states = seven.map { d -> (s.days[d] ?: if (d == day) (if (isRest(day)) DayState.REST else DayState.PENDING) else null)?.name.orEmpty() }
            WidgetState(
                dayKey = day.toString(), language = language, streak = s.current, freezes = s.freezeHalves / 2, tier = reached?.name, creditSeconds = log?.credit ?: 0, goalSeconds = p.tier(tier).finish, dueReviews = coach.planner.due(day).size,
                lastSeven = states, minutes = seven.map { (memory.days[it]?.credit ?: 0) / 60 }, nextDomain = coach.meter.bestNext(coach.target)?.name, examOpensAt = exams.map { it.opensAt }.filter { it > now }.minOrNull(),
                canResume = running || memory.check != null || ((log?.credit ?: 0) > 0 && plan?.open?.isNotEmpty() == true), open = plan == null || plan.open.isNotEmpty(), done = reached != null && reached >= tier,
            )
        }
    }
    /** The log without any question text, one line for each answer. */
    suspend fun log(): String = dao.attempts().joinToString("\n", "seq,day,kind,class,skill,item,correct,ms,target_s,credit_s,predicted\n") { a -> listOf(a.seq, a.dayKey, a.kind, a.cls, a.skillId.orEmpty(), a.itemId.orEmpty(), a.correct ?: "", a.activeMillis, a.targetSeconds, a.credit, a.predictedP?.let { "%.4f".format(java.util.Locale.ROOT, it) }.orEmpty()).joinToString(",") }
    /** When each pack was last started. */
    suspend fun lastRuns(): Map<String, Long> = progress.lastRuns().associate { it.ref to it.at }
    suspend fun day(): LocalDate = use { coach.day(clock.wall()) }
    suspend fun kinds(day: LocalDate): List<DayKind> = dao.kindsSince(day.toString()).filter { it.dayKey == day.toString() }
    suspend fun honesty(): Honesty = use { honesty(dao.predictions(p.mon.window).map { it.predictedP to it.correct }, p) }
    suspend fun suspects(): List<String> = use { dao.suspects(p.diff.suspectP, p.diff.suspectTime).mapNotNull { it.itemId }.distinct() }
    val snapshot: Flow<SnapshotRow?> = dao.snapshot()

    // ---------- the test to come ----------
    val exams: Flow<List<ExamPlanRow>> = dao.exams()
    suspend fun examParts(id: String): List<ExamPartRow> = dao.parts(id)
    suspend fun saveExam(row: ExamPlanRow, parts: List<ExamPartRow>) {
        dao.replaceExam(row.copy(updatedAt = clock.wall()), parts); val day = use { trainingDay(Instant.ofEpochMilli(row.opensAt), p) }
        val old = use { coach.target }; val weights = Positions.cluster(row.clusterCode)?.weights
        aim(Target(row.clusterCode ?: old?.cluster, if (row.clusterCode == null || row.clusterCode == old?.cluster) old?.weights ?: weights.orEmpty() else weights.orEmpty(), old?.layout, old?.bar ?: Bar.ABOVE, old?.timeScored ?: true, day)); changed()
    }
    suspend fun dropExam(id: String) { dao.dropExam(id); use { coach.target }?.let { aim(it.copy(exam = null)) }; changed() }
    suspend fun resultAsked(row: ExamPlanRow) { dao.saveExam(row.copy(resultAsked = true)); changed() }
    /** How much was right in the finished runs of a pack, newest first. */
    suspend fun shares(packId: String): List<Double> = progress.runs(packId).first().filter { it.endState == EndState.FINISHED && it.max > 0 }.map { (it.points ?: 0.0) / it.max }


    companion object { const val DAILY = "DAILY"; const val CHECK = "CHECK"; const val FREE = "FREE"; private const val QUIET = 1_500L; private const val PLACEMENT_FROM = 3; private const val TAG = "Engine" }
}

/** Whether an answer counts as right. Several blanks count only together. */
fun Question.right(given: Given?): Boolean = key?.let { k: AnswerKey -> isRight(fraction(given) ?: 0.0, k) } ?: false
