package id.psychotez.engine

import java.time.Instant
import java.time.LocalDate
import kotlin.random.Random

/** The plan of one training day. */
data class DayPlan(val day: LocalDate, val tier: Tier, val seed: Long, val input: PlanInput, val slots: List<PlanSlot>) { val open get() = slots.filter { it.state == SlotState.OPEN } }

/** What the person did with the question on the screen. */
data class Answer(val correct: Boolean, val millis: Long, val guessed: Boolean = false, val aided: Boolean = false, val broken: Boolean = false)

/**
 * What one step changed. The one who saves it writes everything at once or nothing.
 * @property second the same card asks one more question
 * @property reached the tier of the day after this step
 */
data class Step(val rows: List<Attempt> = emptyList(), val plan: DayPlan? = null, val result: CheckResult? = null, val second: Boolean = false, val closed: Boolean = false, val reached: Tier? = null)

/** What an event of the log is, besides an answer. */
sealed interface LogEvent { val seq: Long
    data class Row(val row: Attempt) : LogEvent { override val seq get() = row.seq }
    data class CheckBegins(override val seq: Long, val start: CheckStart) : LogEvent
    data class CheckEnds(override val seq: Long, val checkId: String, val reason: Stop, val at: Long) : LogEvent
    data class Aim(override val seq: Long, val bar: Double?) : LogEvent
}
/**
 * Works through the log in its order. The result equals the state that live use had.
 * @param before sees the state as it was just before each event
 */
fun replay(library: Library, log: Collection<LogEvent>, before: (LogEvent, EngineMemory) -> Unit = { _, _ -> }): EngineMemory = EngineMemory(library).also { m ->
    for (e in log.sortedBy { it.seq }) {
        before(e, m)
        when (e) {
            is LogEvent.Row -> m.apply(e.row)
            is LogEvent.CheckBegins -> m.startCheck(e.start)
            is LogEvent.CheckEnds -> if (m.check?.start?.id == e.checkId) m.endCheck(e.reason, e.at)
            is LogEvent.Aim -> m.aim(e.bar)
        }
    }
}

/**
 * Leads one person through the day: picks the question of each slot, gives every answer its class and its credit, and closes slots.
 * @param seq the last number used in the log
 * @param newId makes the ids of slots and rows
 */
class Coach(val memory: EngineMemory, var seq: Long = 0, private val newId: () -> String) {
    private val p = memory.p
    val picker = Picker(memory); val meter = PositionMeter(memory); val planner = Planner(memory, meter, picker)
    var plan: DayPlan? = null
    var target: Target? = null
        set(value) { field = value; memory.aim(value?.takeIf { it.domainWeights() != null }?.let { p.pos.bars.getValue(it.bar) }) }

    /** The training day of a moment. A clock that went back by a day at most stays on the last day. */
    fun day(at: Long): LocalDate = resolveDay(trainingDay(Instant.ofEpochMilli(at), p), memory.days.lastEntry()?.key, p).day
    fun reached(day: LocalDate): Tier? = memory.days[day]?.let { tierReached(it.credit, it.finished, p) }

    // ---------- the plan ----------
    fun makePlan(day: LocalDate, tier: Tier, rule: TrainingRule, seed: Long, check: AbilityDomain? = null): DayPlan {
        val input = planner.input(day, rule, target, check)
        return DayPlan(day, tier, seed, input, planner.plan(day, input, tier, newId)).also { plan = it }
    }
    fun changeTier(tier: Tier): DayPlan? { val old = plan ?: return null; return old.copy(tier = tier, slots = planner.change(old.day, old.input, tier, old.slots, newId)).also { plan = it } }
    /**
     * Makes room for kinds of questions that came after the plan was made, for example with a book that was added today.
     * What was done stays done. Null when nothing is new.
     */
    fun refill(rule: TrainingRule): DayPlan? {
        val old = plan ?: return null; val now = planner.input(old.day, rule, target, old.input.check); val known = old.input.skills.mapTo(HashSet()) { it.id }
        val fresh = now.skills.filter { it.id !in known }; if (fresh.isEmpty()) return null
        val input = if (old.slots.all { it.state == SlotState.OPEN && it.credited == 0 }) now else old.input.copy(skills = (old.input.skills + fresh).sortedBy { it.id })
        return old.copy(input = input, slots = planner.change(old.day, input, old.tier, old.slots, newId)).also { plan = it }
    }
    fun doMore(day: LocalDate): DayPlan? { val old = plan ?: return null; return old.copy(slots = old.slots + planner.more(day, old.tier, target, old.slots.size, newId)).also { plan = it } }

    private fun put(slot: PlanSlot) { plan = plan?.let { pl -> pl.copy(slots = pl.slots.map { if (it.id == slot.id) slot else it }) } }
    private fun slot(id: String) = plan?.slots?.find { it.id == id && it.state == SlotState.OPEN }

    /**
     * The slot to work on, with its question. Slots that no question is left for are closed on the way.
     * Blocks and the Check are run by other screens, so they come back without a question.
     */
    fun next(day: LocalDate): PlanSlot? {
        while (true) {
            val s = plan?.slots?.filter { it.state == SlotState.OPEN }?.minByOrNull { it.position } ?: return null
            if (s.itemId != null || s.kind == Kind.CHECK || s.kind == Kind.SPEED || s.kind == Kind.BLOCK) return s
            val filled = fill(s, day); put(filled ?: s.copy(state = SlotState.CLOSED)); if (filled != null) return filled
        }
    }
    private fun fill(s: PlanSlot, day: LocalDate): PlanSlot? {
        val rng = Random((plan!!.seed * 31 + s.position) * 31 + memory.seen.size)
        return when (s.kind) {
            Kind.REVIEW -> memory.cards[s.ref]?.let { picker.review(it, day, rng) }?.let { s.copy(itemId = it.id) }
            Kind.EXAMPLE -> example(s.ref, rng)?.let { s.copy(itemId = it.id) }
            else -> {
                val tried = mutableSetOf<String>(); var skill: String? = s.ref
                while (skill != null) {
                    val last = plan!!.slots.lastOrNull { it.ref == skill && it.state == SlotState.DONE && (it.kind == Kind.PRACTICE || it.kind == Kind.STRETCH) }?.itemId
                    picker.practice(skill, s.targetP, day, rng, last = memory.library[last])?.let { return s.copy(ref = skill!!, itemId = it.id) }
                    tried += skill; skill = planner.instead(day, target, tried)
                }
                null
            }
        }
    }
    /** An easy question with a written solution, if possible one that was seen before. */
    private fun example(skill: String, rng: Random): EngineItem? {
        val all = memory.library.skills[skill]?.items.orEmpty(); val pool = all.filter { it.explained }.ifEmpty { all }; if (pool.isEmpty()) return null
        val known = pool.filter { it.id in memory.seen }.ifEmpty { pool }; val least = known.minOf(memory.library.scale::b0)
        return known.filter { memory.library.scale.b0(it) == least }.sortedBy { it.id }.random(rng)
    }

    // ---------- answers ----------
    private fun row(kind: Kind, at: Long, id: String? = null) = Attempt(id ?: newId(), ++seq, kind, day(at), at)
    /** Applies a row, and notes in it when it finished the plan. */
    private fun commit(row: Attempt, slot: PlanSlot?): Attempt {
        if (slot != null) put(slot.copy(credited = slot.credited + row.credit))
        val done = plan?.takeIf { slot != null && slot.state != SlotState.OPEN && !slot.extra && it.day == row.day }?.let { finishedPlan(it.slots, it.tier, p) }
        return row.copy(planFinished = done).also(memory::apply)
    }
    private fun step(row: Attempt, second: Boolean = false, closed: Boolean = true) = Step(listOf(row), plan, second = second, closed = closed, reached = reached(row.day))

    /** Takes the answer to the question of a practice, stretch or review slot. Null when the slot is no longer open. */
    fun answer(slotId: String, a: Answer, at: Long, id: String? = null): Step? {
        val s = slot(slotId) ?: return null; val item = memory.library[s.itemId] ?: return null; val day = day(at)
        val cls = classify(a.broken, a.aided, item.id in memory.seen, a.millis, item.seconds, p)
        val card = s.ref.takeIf { s.kind == Kind.REVIEW }; val card0 = memory.cards[card]
        val lost = cls == AnswerClass.RAPID || cls == AnswerClass.VOID
        val second = card0 != null && !card0.fact && !lost && !a.correct && cls != AnswerClass.AIDED && !memory.needsSecond(card, s.id)
        val state = when { lost -> if (s.replaced >= p.answers.maxReplacements) SlotState.CLOSED else SlotState.OPEN; second -> SlotState.OPEN; else -> SlotState.DONE }
        val n = s.copy(state = state, itemId = if (state == SlotState.OPEN) null else s.itemId, replaced = s.replaced + if (lost) 1 else 0)
        val r = row(s.kind, at, id).copy(
            itemId = item.id, skillId = item.skill, cardId = card, slotId = s.id, cls = cls, correct = a.correct, guessed = a.guessed, millis = a.millis, seconds = item.seconds,
            credit = if (state == SlotState.DONE) s.planned else 0, before = memory.predict(item, day),
        )
        return step(commit(r, n), second, state != SlotState.OPEN)
    }
    /** The worked example was read. Rushing through it opens the skill too, but brings nothing for the day. */
    fun exampleRead(slotId: String, millis: Long, at: Long): Step? {
        val s = slot(slotId)?.takeIf { it.kind == Kind.EXAMPLE } ?: return null; val quick = millis < p.answers.rapidFloorMs
        return step(commit(row(Kind.EXAMPLE, at).copy(itemId = s.itemId, skillId = s.ref, slotId = s.id, cls = if (quick) AnswerClass.RAPID else AnswerClass.SCORED, millis = millis, credit = if (quick) 0 else s.planned), s.copy(state = SlotState.DONE)))
    }
    /** @param seconds the usual time for one question of this drill */
    fun drill(slotId: String?, skill: String, right: Int, wrong: Int, seconds: Int, millis: Long, at: Long): Step {
        val s = slotId?.let(::slot); val any = right + wrong > 0
        val r = row(Kind.SPEED, at).copy(skillId = skill, slotId = s?.id, cls = if (any) AnswerClass.SCORED else AnswerClass.VOID, drillRight = right, drillWrong = wrong, millis = millis, seconds = seconds, credit = if (any) s?.planned ?: p.plan.drillCost else 0)
        return step(commit(r, s?.copy(state = SlotState.DONE)))
    }
    /** Time spent in a part that another screen runs. It may be continued until its time is used. */
    fun block(slotId: String, seconds: Int, at: Long): Step? {
        val s = slot(slotId)?.takeIf { it.kind == Kind.BLOCK } ?: return null; val credit = seconds.coerceIn(0, s.planned - s.credited)
        val full = s.credited + credit >= s.planned
        return step(commit(row(Kind.BLOCK, at).copy(slotId = s.id, millis = seconds * 1000L, credit = credit), s.copy(state = if (full) SlotState.DONE else SlotState.OPEN)), closed = full)
    }
    /** Scored work outside the plan. */
    fun free(seconds: Int, at: Long): Step = step(commit(row(Kind.FREE, at).copy(millis = seconds * 1000L, credit = seconds.coerceAtLeast(0)), null))
    /** A question of the bank was shown outside the plan. It counts as seen and changes nothing else. */
    fun shown(itemId: String, correct: Boolean?, millis: Long, at: Long, slotId: String? = null): Attempt {
        val item = memory.library[itemId]; val seconds = item?.seconds ?: 0
        return row(if (slotId == null) Kind.FREE else Kind.BLOCK, at).copy(itemId = itemId, skillId = item?.skill, slotId = slotId, cls = classify(false, false, itemId in memory.seen, millis, seconds, p), correct = correct, millis = millis, seconds = seconds).also(memory::apply)
    }
    /** Leaves a slot out. */
    fun skip(slotId: String, at: Long): Step? {
        val s = slot(slotId) ?: return null; val n = s.copy(state = SlotState.CLOSED, itemId = null); put(n)
        val done = plan?.takeIf { it.day == day(at) && !s.extra }?.let { finishedPlan(it.slots, it.tier, p) }
        // Only a row can say that the plan was finished.
        return if (done == null) Step(plan = plan, closed = true, reached = reached(day(at))) else step(commit(row(s.kind, at).copy(slotId = s.id, cls = AnswerClass.VOID), n))
    }

    // ---------- Checks ----------
    /** @return the event to save */
    fun startCheck(domain: AbilityDomain, placement: Boolean, seed: Long, at: Long): LogEvent.CheckBegins {
        val start = CheckStart(newId(), domain, placement, seed, day(at)); memory.startCheck(start); return LogEvent.CheckBegins(++seq, start)
    }
    fun checkNext(): Picker.Next? = memory.check?.let(picker::check)
    /** @param slotId the slot of today's plan that this Check fills, or null when the person asked for it */
    fun answerCheck(itemId: String, a: Answer, at: Long, slotId: String?, id: String? = null): Step? {
        val c = memory.check ?: return null; val item = memory.library[itemId] ?: return null; if (itemId in c.shown) return null
        val h = memory.hardnessIn(c, item)
        val r = row(Kind.CHECK, at, id).copy(
            itemId = itemId, skillId = item.skill, checkId = c.start.id, slotId = slotId, cls = classify(a.broken, false, false, a.millis, item.seconds, p), correct = a.correct, millis = a.millis, seconds = item.seconds,
            before = Prediction(pCorrect(c.mean - h.b, aEff(h.vItem + h.cov + c.se * c.se, p), h.guess, p), null, h.b, h.vItem + h.cov),
        )
        memory.apply(r)
        return Step(listOf(r), plan, reached = reached(r.day))
    }
    /** Ends the Check. It brings credit when it could be scored. */
    fun endCheck(reason: Stop, at: Long, slotId: String?): Pair<LogEvent.CheckEnds, Step>? {
        val id = memory.check?.start?.id ?: return null; val end = LogEvent.CheckEnds(++seq, id, reason, at); val result = memory.endCheck(reason, at) ?: return null
        val s = slotId?.let(::slot); val n = result.answers.size; val scored = n >= (if (result.start.placement) p.check.placement else p.check.min) || (reason == Stop.POOL_EMPTY && n > 0)
        if (!scored) return end to Step(plan = plan, result = result, reached = reached(day(at)))
        val credit = s?.planned ?: result.answers.sumOf { a -> cost(memory.library[a.itemId]?.seconds ?: 0, p) }
        return end to step(commit(row(Kind.CHECK, at).copy(slotId = s?.id, checkId = id, credit = credit), s?.copy(state = SlotState.DONE))).copy(result = result)
    }
}
