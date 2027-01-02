package id.psychotez.board

import kotlin.math.abs
import kotlinx.serialization.Serializable

// ---- chart builder ----

@Serializable enum class ChartKind { BARS, PIE }
/** How a statement fixes the value of [target]. */
@Serializable enum class ClueKind { MORE, LESS, TIMES, HALF, TOGETHER, PERCENT_MORE, MIDDLE, REST }
/** TOGETHER: target and [from] make [number]. MIDDLE: the average of [from] and [other]. REST: what is missing to 100. */
@Serializable data class Clue(val kind: ClueKind, val target: Int, val from: Int = -1, val other: Int = -1, val number: Int = 0)
/** @property known values that the table gives */
@Serializable data class ChartTask(val kind: ChartKind, val names: List<String>, val unit: String, val values: List<Int>, val known: Set<Int>, val clues: List<Clue>, val top: Int)
/** @property set the bars that the user has set, by place */
@Serializable data class ChartState(val set: Map<Int, Int> = emptyMap())

object ChartBoard : Board<ChartTask, ChartState>("chart", ChartTask.serializer(), ChartState.serializer()) {
    override fun start(task: ChartTask) = ChartState()
    override fun isDone(task: ChartTask, state: ChartState) = task.open().all { it in state.set } && (task.kind == ChartKind.BARS || shown(task, state).sum() == 100)
    override fun points(task: ChartTask, state: ChartState) = task.open().let { open -> open.count { near(task, state, it) }.toDouble() / open.size }
    override fun solution(task: ChartTask) = ChartState(task.open().associateWith { task.values[it] })
    fun near(task: ChartTask, state: ChartState, at: Int) = state.set[at]?.let { abs(it - task.values[at]) <= 1 } == true
    fun shown(task: ChartTask, state: ChartState) = task.names.indices.map { if (it in task.known) task.values[it] else state.set[it] ?: 0 }

    /** Works only with the table and the statements. Null when they leave a value open or contradict each other. */
    fun solve(task: ChartTask): List<Int>? {
        val found = arrayOfNulls<Double>(task.names.size)
        for (i in task.known) found[i] = task.values[i].toDouble()
        var again = true
        while (again) {
            again = false
            for (clue in task.clues) if (found[clue.target] == null) result(clue, found)?.let { found[clue.target] = it; again = true }
        }
        if (found.any { it == null } || task.clues.any { abs((result(it, found) ?: return null) - found[it.target]!!) > 1e-9 }) return null
        return found.map { it!! }.takeIf { all -> all.all { it == Math.rint(it) } }?.map { it.toInt() }
    }

    private fun result(clue: Clue, found: Array<Double?>): Double? {
        val a = found.getOrNull(clue.from); val b = found.getOrNull(clue.other)
        return when (clue.kind) {
            ClueKind.MORE -> a?.plus(clue.number)
            ClueKind.LESS -> a?.minus(clue.number)
            ClueKind.TIMES -> a?.times(clue.number)
            ClueKind.HALF -> a?.div(2)
            ClueKind.TOGETHER -> a?.let { clue.number - it }
            ClueKind.PERCENT_MORE -> a?.let { it * (100 + clue.number) / 100 }
            ClueKind.MIDDLE -> if (a == null || b == null) null else (a + b) / 2
            ClueKind.REST -> found.withIndex().filter { it.index != clue.target }.fold(100.0 as Double?) { rest, (_, v) -> if (rest == null || v == null) null else rest - v }
        }
    }
}

fun ChartTask.open(): List<Int> = names.indices.filter { it !in known }

// ---- schedule board ----

@Serializable enum class PlanRuleKind { BEFORE, RIGHT_BEFORE, SAME_DAY, OTHER_DAY, MORNING, AFTERNOON, ON_DAY, NOT_ON_DAY }
/** @property b another task, or a day for ON_DAY and NOT_ON_DAY */
@Serializable data class PlanRule(val kind: PlanRuleKind, val a: Int, val b: Int = -1) {
    /** [at] is the place of each task: day x 2, plus 1 for the afternoon. */
    fun holds(at: (Int) -> Int): Boolean = when (kind) {
        PlanRuleKind.BEFORE -> at(a) < at(b)
        PlanRuleKind.RIGHT_BEFORE -> at(a) + 1 == at(b)
        PlanRuleKind.SAME_DAY -> at(a) / SLOTS == at(b) / SLOTS
        PlanRuleKind.OTHER_DAY -> at(a) / SLOTS != at(b) / SLOTS
        PlanRuleKind.MORNING -> at(a) % SLOTS == 0
        PlanRuleKind.AFTERNOON -> at(a) % SLOTS == 1
        PlanRuleKind.ON_DAY -> at(a) / SLOTS == b
        PlanRuleKind.NOT_ON_DAY -> at(a) / SLOTS != b
    }
}
/** A morning and an afternoon. */
const val SLOTS = 2
/** @property ruleTexts one sentence per rule, in the same order */
@Serializable data class ScheduleTask(val tasks: List<String>, val days: List<String>, val rules: List<PlanRule>, val ruleTexts: List<String>) { val places get() = days.size * SLOTS }
@Serializable data class Plan(val at: Map<Int, Int> = emptyMap())

object ScheduleBoard : Board<ScheduleTask, Plan>("schedule", ScheduleTask.serializer(), Plan.serializer()) {
    override fun start(task: ScheduleTask) = Plan()
    override fun isDone(task: ScheduleTask, state: Plan) = state.at.size == task.tasks.size
    /** The rules decide, not a stored plan. */
    override fun points(task: ScheduleTask, state: Plan) = if (isDone(task, state) && state.at.values.toSet().size == state.at.size && broken(task, state).isEmpty()) 1.0 else 0.0
    override fun solution(task: ScheduleTask) = plans(task.tasks.size, task.places).firstOrNull { p -> task.rules.all { it.holds(p::get) } }?.let { p -> Plan(p.indices.associateWith { p[it] }) }
    fun broken(task: ScheduleTask, state: Plan): List<Int> = task.rules.indices.filter { i -> val r = task.rules[i]; val b = if (r.kind == PlanRuleKind.ON_DAY || r.kind == PlanRuleKind.NOT_ON_DAY) r.a else r.b; r.a !in state.at || (b >= 0 && b !in state.at) || !r.holds(state.at::getValue) }
    /** A task that lands on a taken place sends the other one back to the pile. */
    fun put(state: Plan, task: Int, place: Int): Plan = Plan(state.at.filter { it.key != task && it.value != place } + (task to place))

    /** Every way to put [tasks] on [places], each place at most once. */
    fun plans(tasks: Int, places: Int): Sequence<IntArray> = sequence {
        val at = IntArray(tasks); val used = BooleanArray(places)
        suspend fun SequenceScope<IntArray>.next(t: Int) {
            if (t == tasks) { yield(at.copyOf()); return }
            for (p in 0 until places) if (!used[p]) { used[p] = true; at[t] = p; next(t + 1); used[p] = false }
        }
        next(0)
    }
}

// ---- node connector ----

/** A sign made of a digit and a letter, such as 3C. */
@Serializable data class Node(val digit: Int, val letter: Char) { val label get() = "$digit$letter" }
/** Steps from one node to the next. With two steps they take turns. */
@Serializable data class ChainRule(val steps: List<List<Int>>) {
    fun after(node: Node, i: Int): Node = steps[i % steps.size].let { (d, l) -> Node(node.digit + d, node.letter + l) }
    /** The chain from [first] through all [nodes], or null when the rule loses its way. */
    fun chain(nodes: List<Node>, first: Node): List<Node>? {
        val out = arrayListOf(first)
        while (out.size < nodes.size) { val next = after(out.last(), out.size - 1); if (next !in nodes || next in out) return null; out += next }
        return out
    }
    companion object {
        /** All rules that a puzzle may use. A puzzle fits exactly one of them. */
        val ALL: List<ChainRule> = buildList {
            for (d in -3..3) for (l in -3..3) if (d != 0 || l != 0) add(ChainRule(listOf(listOf(d, l))))
            for (d in listOf(-2, -1, 1, 2)) for (l in listOf(-2, -1, 1, 2)) { add(ChainRule(listOf(listOf(d, 0), listOf(0, l)))); add(ChainRule(listOf(listOf(0, l), listOf(d, 0)))) }
        }
    }
}
/** The chain starts at the first of [nodes]. The others lie in a mixed order. */
@Serializable data class ChainTask(val nodes: List<Node>, val rule: ChainRule)
@Serializable data class Chain(val at: List<Int> = listOf(0))

object ChainBoard : Board<ChainTask, Chain>("chain", ChainTask.serializer(), Chain.serializer()) {
    override fun start(task: ChainTask) = Chain()
    override fun isDone(task: ChainTask, state: Chain) = state.at.size == task.nodes.size
    override fun points(task: ChainTask, state: Chain) = if (state == solution(task)) 1.0 else 0.0
    override fun solution(task: ChainTask) = task.rule.chain(task.nodes, task.nodes[0])?.let { c -> Chain(c.map { task.nodes.indexOf(it) }) }
    /** A tap on the last node takes it away, a tap on an earlier one cuts the chain there. */
    fun tap(state: Chain, node: Int): Chain = when (val i = state.at.indexOf(node)) {
        -1 -> Chain(state.at + node)
        state.at.lastIndex -> if (i == 0) state else Chain(state.at.dropLast(1))
        else -> Chain(state.at.take(i + 1))
    }
}

// ---- routing ----

@Serializable enum class Test { MORE_THAN, LESS_THAN, IS, IS_NOT }
@Serializable data class Condition(val fact: Int, val test: Test, val value: Int) {
    fun holds(facts: List<Int>) = when (test) { Test.MORE_THAN -> facts[fact] > value; Test.LESS_THAN -> facts[fact] < value; Test.IS -> facts[fact] == value; Test.IS_NOT -> facts[fact] != value }
}
@Serializable data class Fact(val name: String, val value: Int, val text: String)
/** Fits when all [conditions] hold. A rule without conditions always fits. */
@Serializable data class RouteRule(val text: String, val conditions: List<Condition>, val exit: String)
@Serializable data class RoutingTask(val facts: List<Fact>, val rules: List<RouteRule>) {
    fun fits(rule: Int) = rules[rule].conditions.all { c -> c.holds(facts.map { it.value }) }
    val exit get() = rules.indices.first(::fits)
}
/** One decision per rule. The walk ends at the first yes. */
@Serializable data class Walk(val steps: List<Boolean> = emptyList()) { val exit get() = steps.indexOf(true).takeIf { it >= 0 } }

object RoutingBoard : Board<RoutingTask, Walk>("routing", RoutingTask.serializer(), Walk.serializer()) {
    override fun start(task: RoutingTask) = Walk()
    override fun isDone(task: RoutingTask, state: Walk) = state.exit != null
    override fun points(task: RoutingTask, state: Walk) = if (state.exit == task.exit) 1.0 else 0.0
    override fun solution(task: RoutingTask) = Walk((0..task.exit).map { it == task.exit })
    fun firstSlip(task: RoutingTask, state: Walk): Int? = state.steps.indices.firstOrNull { state.steps[it] != task.fits(it) }
}

// ---- cause loops ----

/** Arrow i leads from name i to the next one, and the last back to the first. True means that both move the same way. */
@Serializable data class LoopTask(val names: List<String>, val links: List<String>, val plus: List<Boolean>) { val reinforcing get() = plus.count { !it } % 2 == 0 }
@Serializable data class LoopState(val plus: Map<Int, Boolean> = emptyMap(), val reinforcing: Boolean? = null)

object LoopBoard : Board<LoopTask, LoopState>("loop", LoopTask.serializer(), LoopState.serializer()) {
    override fun start(task: LoopTask) = LoopState()
    override fun isDone(task: LoopTask, state: LoopState) = state.plus.size == task.plus.size && state.reinforcing != null
    override fun points(task: LoopTask, state: LoopState) = (task.plus.indices.count { state.plus[it] == task.plus[it] } + (if (state.reinforcing == task.reinforcing) 1 else 0)).toDouble() / (task.plus.size + 1)
    override fun solution(task: LoopTask) = LoopState(task.plus.withIndex().associate { (i, p) -> i to p }, task.reinforcing)
}
