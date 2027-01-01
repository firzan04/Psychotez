package id.psychotez.engine

import java.time.LocalDate
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.random.asJavaRandom
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learners made of numbers. They show that the rules are stable, not that practice helps people. */
class SimulationTest {
    private val p = EngineParams.current
    private fun Random.normal(mean: Double = 0.0, sd: Double = 1.0) = mean + sd * asJavaRandom().nextGaussian()
    private val monday = LocalDate.of(2027, 1, 4)

    /** S1 and S2: does the range of a Check hold the true ability? Level errors 0.50, question errors 0.40, skills differ by 0.40. */
    @Test fun `a Check finds the true ability`() {
        val skills = listOf("num.a", "num.b", "num.c", "num.d", "num.e", "num.f", "num.g", "num.h")
        val library = Library(skills.flatMap { s -> (1..5).flatMap { l -> List(6) { EngineItem("$s-$l-$it", "adu", s, l, options = 4, seconds = 40) } } }, p)
        for (seed in 1..3) for (placement in listOf(false, true)) {
            val rng = Random(seed); var inside = 0; var square = 0.0; var asked = 0; val n = 1000
            repeat(n) { k ->
                val ability = rng.normal(); val own = skills.associateWith { rng.normal(0.0, .4) }; val level = HashMap<Pair<String, Int>, Double>(); val question = HashMap<String, Double>()
                var id = 0; val c = Coach(EngineMemory(library)) { "${id++}" }; c.startCheck(AbilityDomain.NUM, placement, k.toLong() * 7 + seed, 0); var reason: Stop? = null
                while (reason == null) {
                    val next = c.checkNext()!!; reason = c.picker.stop(c.memory.check!!, next); if (reason != null) break; val q = next.item!!
                    val b = library.scale.b0(q) + level.getOrPut(q.skill to q.level!!) { rng.normal(0.0, .5) } + question.getOrPut(q.id) { rng.normal(0.0, .4) }
                    c.answerCheck(q.id, Answer(rng.nextDouble() < pCorrect(ability + own.getValue(q.skill) - b, p.irt.a0, .25), 30_000), 0, null)
                }
                val r = c.endCheck(reason!!, 0, null)!!.second.result!!; asked += r.answers.size; square += (r.mean - ability).pow(2); if (kotlin.math.abs(r.mean - ability) <= 1.96 * r.se) inside++
            }
            val error = sqrt(square / n); val hold = inside.toDouble() / n
            assertTrue("$hold", hold >= .90); if (!placement) { assertTrue("${asked / n}", asked.toDouble() / n in 14.0..18.0); assertTrue("$error", error <= .52) }
        }
    }

    /** S3: who passes as having learned a skill within 40 answers at the target level? */
    @Test fun `mastery lets the right people pass`() {
        // A skill without printed levels, so that every surprise belongs to the person.
        val library = Library(List(40) { EngineItem("q%02d".format(it), "b51", "num.a", options = 4, seconds = 40) }, p); val target = library.skills.getValue("num.a").hardest
        for (seed in 1..3) {
            val rng = Random(seed)
            fun passes(rating: Double) = List(500) {
                val m = EngineMemory(library); var learned = false
                library.skills.getValue("num.a").items.forEachIndexed { i, q -> m.apply(Attempt("$i", i + 1L, Kind.PRACTICE, monday.plusDays(i / 8L), 0, q.id, q.skill, correct = rng.nextDouble() < pCorrect(rating - target - rng.normal(0.0, .4), p.irt.a0, .25), millis = 30_000, seconds = 40)); if (m.skills.getValue("num.a").stage == Stage.MAINTAIN) learned = true }
                learned
            }.count { it } / 500.0
            val low = passes(target - .5); val high = passes(target + .6); assertTrue("$low", low <= .15); assertTrue("$high", high >= .95)
        }
    }

    /** S4 and S5: the spacing between levels is learned from one person who meets all of them, and predictions stay honest. */
    @Test fun `levels move to their true places`() {
        val skills = List(12) { "num.%02d".format(it) }; val items = skills.flatMap { s -> (1..5).flatMap { l -> List(60) { EngineItem("$s-$l-%02d".format(it), "adu", s, l, options = 4, seconds = 40) } } }; val library = Library(items, p)
        for (seed in 1..3) {
            val rng = Random(seed); var start = 0.0; var end = 0.0; val predictions = mutableListOf<Pair<Double, Boolean>>(); val learners = 12
            repeat(learners) {
                val bank = DoubleArray(5) { rng.normal(0.0, .4) }; val cell = skills.associateWith { DoubleArray(5) { rng.normal(0.0, .3) } }; val rating = skills.associateWith { rng.normal(.3, .7) }; val m = EngineMemory(library); val picker = Picker(m)
                fun error() = sqrt(skills.sumOf { s ->
                    val truth = DoubleArray(5) { bank[it] + cell.getValue(s)[it] }; val seen = DoubleArray(5) { l -> (m.ladders["adu"]?.offset?.get(l) ?: 0.0) + (m.ladders["adu|$s"]?.offset?.get(l) ?: 0.0) }
                    val a = truth.average(); val b = seen.average(); (0..4).sumOf { (truth[it] - a - seen[it] + b).pow(2) }
                } / (5 * skills.size))
                start += error()
                repeat(1500) { k ->
                    val skill = skills[k % 12]; val day = monday.plusDays(k / 40L); val q = picker.practice(skill, .3 + .035 * (k % 20), day, rng) ?: return@repeat; val said = m.predict(q, day)
                    val right = rng.nextDouble() < pCorrect(rating.getValue(skill) - library.scale.b0(q) - bank[q.level!! - 1] - cell.getValue(skill)[q.level - 1] - rng.normal(0.0, .4), p.irt.a0, .25)
                    if (k > 300) predictions += said.p to right
                    m.apply(Attempt("$k", k + 1L, Kind.PRACTICE, day, 0, q.id, skill, correct = right, millis = 30_000, seconds = 40))
                }
                end += error()
            }
            val h = honesty(predictions, p.copy(mon = p.mon.copy(window = Int.MAX_VALUE)))
            assertTrue("${end / start}", end <= .85 * start); assertTrue("${h.error}", h.error <= .06)
        }
    }

    /** S6: ninety days in each tier, with 90 kinds of questions that have between 2 and 40 templates. */
    @Test fun `ninety days of training`() {
        for (seed in 1..3) {
            val rng = Random(seed); val domains = listOf("log.figure_", "spa.", "num.", "log.", "ver.")
            for ((tier, atLeast) in listOf(Tier.LIGHT to 5.0, Tier.MEDIUM to 16.0, Tier.BOLD to 22.0)) {
                var learned = 0; var leftover = 0; var last = 0; val learners = 6
                repeat(learners) {
                    val items = (0 until 90).flatMap { s -> val skill = (if (s % 5 == 0) listOf("log.figure_rule", "log.figure_matrix", "log.figure_series", "log.figure_odd", "log.figure_analogy", "log.moving_dot", "log.letter_pattern", "log.symbol_square", "num.custom_operator").getOrElse(s / 5) { "spa.x$s" } else domains[s % 5] + "x$s")
                        val kinds = rng.nextInt(2, 41); val leveled = rng.nextBoolean(); List(kinds * 6) { i -> EngineItem("$skill-%03d".format(i), if (leveled) "adu" else "b51", skill, if (leveled) i % 5 + 1 else null, options = 4, seconds = 40, template = "$skill-t${i % kinds}") } }
                    val library = Library(items, p); val rating = HashMap<String, Double>(); val stable = HashMap<String, Double>(); val lastDay = HashMap<String, LocalDate>(); var id = 0
                    val c = Coach(EngineMemory(library)) { "${id++}" }; val fsrs = Fsrs(); var day = monday
                    repeat(90) { d ->
                        val plan = c.makePlan(day, tier, TrainingRule(), rng.nextLong()); val reviews = plan.slots.count { it.kind == Kind.REVIEW }; if (plan.input.due.size > reviews) leftover++; if (d == 89) last += plan.input.due.size - reviews
                        while (true) {
                            val s = c.next(day) ?: break; val at = World.at(day, 0)
                            when (s.kind) {
                                Kind.EXAMPLE -> c.exampleRead(s.id, 30_000, at); Kind.SPEED -> c.drill(s.id, s.ref, 15, 1, 4, 60_000, at); Kind.BLOCK -> c.block(s.id, 9_999, at)
                                else -> {
                                    val q = library[s.itemId]!!; val skill = rating.getOrPut(q.skill) { rng.normal(-.3, .6) }; val st = stable[q.skill] ?: .5; val recall = lastDay[q.skill]?.let { fsrs.recall((day.toEpochDay() - it.toEpochDay()).toInt(), st) } ?: 1.0
                                    val remembered = rng.nextDouble() < recall; val right = rng.nextDouble() < pCorrect(skill - (if (remembered) 0.0 else 1.5) - library.scale.b0(q), aEff(.16), .25)
                                    c.answer(s.id, Answer(right, 30_000), at); rating[q.skill] = skill + .05 * max(0.0, 1 - skill / 2.5); stable[q.skill] = (if (right) st * (1 + 6 * (1 - recall)) else .6 * st + .3).coerceIn(.5, 200.0); lastDay[q.skill] = day
                                }
                            }
                        }
                        day = day.plusDays(1)
                    }
                    learned += c.memory.skills.values.count { it.stage == Stage.MAINTAIN }
                }
                assertTrue("$tier learned $learned", learned.toDouble() / learners >= atLeast); assertTrue("$tier left $leftover", leftover <= .15 * 90 * learners); assertTrue("$tier last $last", last <= 5 * learners)
            }
        }
    }
}
