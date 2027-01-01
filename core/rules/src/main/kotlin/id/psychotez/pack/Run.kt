package id.psychotez.pack

import id.psychotez.content.model.Answer
import id.psychotez.content.model.isEmpty
import kotlinx.serialization.Serializable

@Serializable enum class RunMode { TRAINING, SIMULATION }
enum class Phase {
    /** The card before a part. No clock runs. */
    PART, RUNNING,
    /** Training only: the answer is on the screen and the clock stands still. */
    CHECKED, PAUSED,
    /** All questions of a part that allows going back. */
    OVERVIEW, FINISHED
}

/** One question of a run. All times are milliseconds since the start of the run, and -1 means not yet. */
@Serializable data class Slot(val answer: Answer? = null, val openedMs: Long = -1, val closedMs: Long = -1, val activeMs: Long = 0, val submitted: Boolean = false, val timedOut: Boolean = false, val flagged: Boolean = false) {
    val seen get() = openedMs >= 0
    val empty get() = answer == null || answer.isEmpty()
}
/** @property planned how many questions there will be, or null until the time is up */
@Serializable data class Part(val slots: List<Slot>, val planned: Int?, val startedMs: Long = -1, val endedMs: Long = -1)

/**
 * A run of a pack, from the first card to the result. It knows no Android and no clock: every change is told the time.
 * @property idleMs time that does not count: pauses, cards between the parts and answers on the screen in training
 * @property factor extra time; null means no limit at all
 */
data class Run(val pack: Pack, val mode: RunMode, val factor: Double?, val parts: List<Part>, val part: Int = 0, val at: Int = 0, val phase: Phase = Phase.PART, val idleMs: Long = 0, val idleSince: Long? = 0, val visitedMs: Long = 0) {
    val section get() = pack.sections[part]
    val slots get() = parts[part].slots
    val slot get() = slots[at]
    /** In training every answer is shown at once, so there is nothing to go back to. */
    val canGoBack get() = pack.back != Back.NO && mode == RunMode.SIMULATION
    /** The last question that is planned. */
    val isLast get() = parts[part].planned?.let { at >= it - 1 } == true

    /** Time that counts, up to [now]. */
    private fun counted(now: Long) = (idleSince ?: now) - idleMs
    private fun scaled(seconds: Int?): Long? = if (factor == null || seconds == null) null else (seconds * 1000L * factor).toLong()
    /** How long the open question has been on the screen, without pauses. */
    fun activeNow(now: Long) = slot.activeMs + if (phase == Phase.RUNNING) counted(now) - visitedMs else 0

    /** What the clock shows. Null without a clock. */
    fun remaining(now: Long): Long? = when (pack.clock) {
        ClockKind.NONE -> null
        ClockKind.TOTAL -> scaled(pack.seconds)?.let { it - counted(now) }
        ClockKind.SECTION -> scaled(section.seconds)?.let { limit -> if (parts[part].startedMs < 0) limit else limit - (counted(now) - parts[part].startedMs) }
        ClockKind.ITEM -> scaled(section.itemSeconds(at))?.let { limit -> if (slots.isEmpty()) limit else limit - activeNow(now) }
    }

    private fun inPart(f: (Part) -> Part): Run = copy(parts = parts.mapIndexed { i, p -> if (i == part) f(p) else p })
    private fun inSlot(at: Int, f: (Slot) -> Slot): Run = inPart { p -> p.copy(slots = p.slots.mapIndexed { i, s -> if (i == at) f(s) else s }) }
    private fun resumed(now: Long): Run = if (idleSince == null) this else copy(idleMs = idleMs + now - idleSince, idleSince = null)
    private fun rested(now: Long): Run = if (idleSince != null) this else copy(idleSince = now)
    /** Books the time since the question was opened. */
    private fun left(now: Long): Run = if (phase != Phase.RUNNING) this else { val t = counted(now); inSlot(at) { it.copy(activeMs = it.activeMs + t - visitedMs, closedMs = t) }.copy(visitedMs = t) }
    private fun shown(at: Int, now: Long): Run { val r = resumed(now); val t = r.counted(now); return r.copy(at = at, phase = Phase.RUNNING, visitedMs = t).inSlot(at) { if (it.seen) it else it.copy(openedMs = t) } }

    /** Starts the part whose card is on the screen. */
    fun begin(now: Long): Run = resumed(now).let { r -> r.inPart { it.copy(startedMs = r.counted(now)) }.shown(0, now) }
    /** Adds a question that was chosen only now. */
    fun add(slot: Slot = Slot()): Run = inPart { it.copy(slots = it.slots + slot) }

    fun answer(answer: Answer): Run = if (phase != Phase.RUNNING) this else inSlot(at) { it.copy(answer = answer) }
    fun flag(): Run = if (phase != Phase.RUNNING) this else inSlot(at) { it.copy(flagged = !it.flagged) }

    /** Hands in the open question. In training the answer comes up and the clock waits. */
    fun submit(now: Long): Run {
        if (phase != Phase.RUNNING) return this
        val closed = left(now).inSlot(at) { it.copy(submitted = true) }
        return if (mode == RunMode.TRAINING) closed.rested(now).copy(phase = Phase.CHECKED) else closed.next(now)
    }
    /** Leaves the open question without an answer. It counts as empty. */
    fun skip(now: Long): Run = if (phase != Phase.RUNNING) this else left(now).inSlot(at) { it.copy(answer = null) }.next(now)
    /** Goes on after an answer. */
    fun next(now: Long): Run = when {
        at + 1 < slots.size -> shown(at + 1, now)
        parts[part].planned?.let { slots.size < it } ?: true -> this         // the next question has not been chosen yet
        canGoBack -> copy(phase = Phase.OVERVIEW)
        else -> endPart(now)
    }
    /** True when [next] waits for a question from [add]. */
    val waits get() = (phase == Phase.RUNNING || phase == Phase.CHECKED) && slots.getOrNull(at)?.let { it.closedMs >= 0 } == true && at + 1 >= slots.size && (parts[part].planned?.let { slots.size < it } ?: true)

    /** Opens another question of the part. Only where the format lets the user go back. */
    fun goTo(at: Int, now: Long): Run = if (!canGoBack || at !in slots.indices || (phase != Phase.RUNNING && phase != Phase.OVERVIEW)) this else left(now).shown(at, now)
    fun overview(now: Long): Run = if (!canGoBack || phase != Phase.RUNNING) this else left(now).copy(phase = Phase.OVERVIEW)

    /** The clock is at zero. What is selected counts or not, as the pack says. */
    fun timeUp(now: Long): Run {
        if (phase != Phase.RUNNING && phase != Phase.OVERVIEW) return this
        val closed = if (phase == Phase.RUNNING && !slot.submitted) left(now).inSlot(at) { it.copy(submitted = !it.empty, timedOut = true) } else left(now)
        return when (pack.clock) {
            ClockKind.TOTAL -> closed.end(now)
            ClockKind.SECTION -> closed.endPart(now)
            ClockKind.ITEM -> if (mode == RunMode.TRAINING) closed.rested(now).copy(phase = Phase.CHECKED) else closed.next(now)
            ClockKind.NONE -> this
        }
    }

    /** Closes the part for good. Nobody can come back to it. With one clock for everything the next part starts at once. */
    fun endPart(now: Long): Run {
        val t = counted(now); val closed = left(now).inPart { it.copy(endedMs = t) }
        val next = closed.copy(part = part + 1, at = 0, phase = Phase.PART)
        return when { part == parts.lastIndex -> closed.end(now); pack.clock == ClockKind.TOTAL -> next.begin(now); else -> next.rested(now) }
    }
    /** Ends the run early or at the end of the time. */
    fun end(now: Long): Run { val t = counted(now); return left(now).inPart { if (it.endedMs < 0 && it.startedMs >= 0) it.copy(endedMs = t) else it }.rested(now).copy(phase = Phase.FINISHED) }

    fun pause(now: Long): Run = if (phase != Phase.RUNNING || mode != RunMode.TRAINING) this else left(now).rested(now).copy(phase = Phase.PAUSED)
    fun resume(now: Long): Run = if (phase != Phase.PAUSED) this else resumed(now).let { it.copy(phase = Phase.RUNNING, visitedMs = it.counted(now)) }

    companion object {
        /** @param slots how many questions of each part are chosen already */
        fun start(pack: Pack, mode: RunMode, factor: Double?, slots: List<Int>) = Run(pack, mode, factor, pack.sections.mapIndexed { i, s -> Part(List(slots[i]) { Slot() }, s.count) })
    }
}

/** @property fraction how much of the answer is right, or null when nothing can be right or wrong */
data class Mark(val fraction: Double?, val right: Boolean, val empty: Boolean, val activeMs: Long)
data class Score(val points: Double, val plain: Double, val right: Int, val wrong: Int, val empty: Int, val unscored: Int, val activeMs: Long) {
    val all get() = right + wrong + empty
    operator fun plus(o: Score) = Score(points + o.points, plain + o.plain, right + o.right, wrong + o.wrong, empty + o.empty, unscored + o.unscored, activeMs + o.activeMs)
    companion object { val NONE = Score(0.0, 0.0, 0, 0, 0, 0, 0) }
}

/** @param fraction of the saved answer, worked out again every time */
fun Pack.mark(slot: Slot, fraction: Double?, isRight: (Double) -> Boolean = { it == 1.0 }): Mark {
    val empty = slot.empty && !slot.submitted
    if (fraction == null) return Mark(null, right = false, empty = empty, slot.activeMs)
    val f = if (empty || (slot.timedOut && onTimeout == OnTimeout.COUNT_WRONG)) 0.0 else fraction
    return Mark(f, right = !empty && isRight(f), empty = empty, slot.activeMs)
}
/** An empty answer costs nothing, a wrong one what the pack says. */
fun Pack.score(marks: List<Mark>): Score {
    val rated = marks.filter { it.fraction != null }; val plain = rated.sumOf { it.fraction!! }; val wrong = rated.count { !it.right && !it.empty }
    return Score(plain + wrongPoints * wrong, plain, rated.count { it.right }, wrong, rated.count { it.empty }, marks.size - rated.size, marks.sumOf { it.activeMs })
}
