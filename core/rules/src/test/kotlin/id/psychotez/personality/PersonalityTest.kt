package id.psychotez.personality

import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases were worked out by two other scorers. They hold letters and numbers only. */
class PersonalityTest {
    private val data = ScoringData.current; private val scorer = Scorer(data); private val map = CareerMap(data)
    private val cases = Json.parseToJsonElement(checkNotNull(javaClass.getResource("/personality/cases.json")).readText()).jsonArray.map { it.jsonObject }
    private fun JsonObject.text(k: String) = getValue(k).jsonPrimitive.content
    private fun JsonObject.obj(k: String) = getValue(k).jsonObject

    private fun scores(answers: Map<String, String>): List<Score> = Instrument.entries.filter { it.code in answers || it == Instrument.P4 && "p4a" in answers }.map { i ->
        val first = Sheet.read(i, answers.getValue(if (i == Instrument.P4) "p4a" else i.code))!!; assertEquals(first, Sheet.read(i, first.toString()))
        assertNotNull(i.name, scorer.score(first, if (i == Instrument.P4) Sheet.read(i, answers.getValue("p4b")) else null)); scorer.score(first, answers["p4b"]?.let { Sheet.read(i, it) })!!
    }
    private fun JsonObject.answers() = obj("answers").mapValues { it.value.jsonPrimitive.content }
    private fun Map<String, Int>.say() = entries.joinToString(", ") { "${it.key} ${it.value}" }
    private fun List<Line>.say() = joinToString(", ") { "${it.code} ${it.value}" }
    private fun four(n: List<Int>) = n.indices.joinToString(", ") { "${"ABCD"[it]} ${n[it]}" }

    /** The result in the words of the cases. */
    private fun say(s: Score): Map<String, String> = when (s) {
        is PairScore -> { val scales = data.scales.getValue("p1").keys; val level = s.lines.associate { it.code to it.value }
            mapOf("Raw points (sum 200)" to s.raw.say(), "Level" to scales.associateWith(level::getValue).say(), "First five in order" to s.order.take(5).joinToString(" > "), "Last three in order" to s.order.takeLast(3).joinToString(" > "), "Contradiction, run" to "${s.contradictions}, ${s.run}") }
        is TraitScore -> mapOf("Score" to s.lines.say(), "Code O C E A N" to s.code, "Pair difference, agree minus disagree, threes, run" to "${s.difference}, ${s.lean}, ${s.middle}, ${s.run}")
        is StyleScore -> mapOf("Score (sum 500)" to s.lines.say(), "Order, pattern" to "${s.order}, ${s.pattern}", "Bands" to s.lines.joinToString(", ") { "${it.code} ${it.band}" }, "Spread Q, run" to "${s.spread}, ${s.run}")
        is WordScore -> { fun sheet(w: WordSheet) = "${w.ticks}; plus ${four(w.plus)}; minus ${four(w.minus)}; net ${four(w.net)}; sum ${w.sum}; ${w.code}"
            mapOf("Sheet 1: ticks, plus, minus, net, sum, code" to sheet(s.expected), "Sheet 2: ticks, plus, minus, net, sum, code" to sheet(s.own), "Both sheets: net, code" to "${four(s.both)}; ${s.bothCode}", "Gap (sheet 1 minus sheet 2)" to four(s.gaps), "Pattern from sheet 2" to s.pattern) }
        is WorkScore -> mapOf("Everyday scales" to s.lines.say(), "Code ADJ AMB SOC INP PRU INQ LRN" to s.code, "Under-pressure scales" to s.pressure.say(), "Steadiness index" to s.steadiness.toString(), "Contradicting pairs, True answers on everyday items, run" to "${s.contradictions}, ${s.agreed}, ${s.run}")
        is TypeScore -> mapOf("Counts" to s.counts.mapKeys { it.key.toString() }.say(), "Type" to s.type, "Clarity" to s.pairs.joinToString(", ") { it.clarity.name.lowercase().replace('_', ' ') }, "Run" to s.run.toString())
        is JudgementScore -> mapOf("Total, best, worst, band, run" to "${s.total}, ${s.best}, ${s.worst}, ${s.level}, ${s.run}", "Points by competency" to s.lines.joinToString("; ") { "${it.code} ${it.value}/${it.max}" })
        is MotiveScore -> mapOf("Counts" to s.counts.mapIndexed { i, n -> "${i + 1} $n" }.joinToString(", "), "Ratio numerators over 272" to s.ratios.mapIndexed { i, n -> "${i + 1} $n" }.joinToString(", "),
            "Core, wing, lead over next" to "${s.core}${if (s.coreTied) " (tie)" else ""}, ${s.wing}${if (s.wingTied) " (tie)" else ""}, ${s.lead}/272 over type ${s.second}", "Centres gut, heart, head" to s.centres.joinToString(", "), "Run" to s.run.toString())
        is FactorScore -> mapOf("Raw" to s.raw.say(), "Level in eighths" to s.eighths.say(), "Level" to s.lines.say(), "Global tenths" to s.globals.say(), "Global code EX AX TM IN SC" to s.globalCode, "Factors in conflict, middle answers, run" to "${s.conflicts}, ${s.middle}, ${s.run}")
        is StrengthScore -> mapOf("Top five" to s.top.joinToString(" > "), "Theme mean times 2" to s.lines.say(), "Domain sums" to s.domains.entries.joinToString(", ") { "${it.key} ${it.value.first}/${it.value.second}" },
            "Domain order" to s.domainOrder.joinToString(" > "), "Mixed themes, tie at fifth place" to "${s.mixed.size}, ${if (s.tied) "yes" else "no"}")
    }

    @Test fun every46CasesGiveTheExpectedValues() {
        assertEquals(46, cases.size)
        for (c in cases) {
            val id = c.text("id"); val got = scores(c.answers()); val expected = c.obj("expected"); assertEquals(id, expected.keys, got.map { it.instrument.code }.toSet())
            for (s in got) assertEquals("$id ${s.instrument}", expected.obj(s.instrument.code).mapValues { it.value.jsonPrimitive.content }, say(s))
            assertEquals(id, c.obj("flags").mapValues { f -> f.value.jsonArray.map { it.jsonPrimitive.content } }, got.filter { it.flags.isNotEmpty() }.associate { s -> s.instrument.code to s.flags.map { it.name } })
            for ((cluster, fit) in c.obj("fit")) assertEquals("$id $cluster", fit.jsonObject.mapValues { it.value.jsonPrimitive.int }, map.fit(got, cluster).fits.mapKeys { it.key.code })
            assertEquals("$id twice", got, scores(c.answers())); c["outcome"]?.jsonObject?.let { outcome(id, it, map.career(got)) }
        }
    }
    private fun outcome(id: String, o: JsonObject, r: Career) {
        assertEquals(id, o.text("state"), r.state.name); val ranking = o["ranking"] as? JsonArray ?: return assertTrue(id, r.ranking.isEmpty() && r.positions.isEmpty())
        assertEquals(id, ranking.map { it.jsonObject.run { listOf(text("cluster"), text("total"), text("maximum"), text("core")) } }, r.ranking.map { listOf(it.cluster, it.total.toString(), it.max.toString(), it.core.toString()) })
        assertEquals(id, o.getValue("k").jsonPrimitive.int, r.selfReports); assertEquals(id, o.getValue("full").jsonPrimitive.boolean, r.full); assertEquals(id, o.getValue("sub9").jsonPrimitive.int, r.ranking.maxOf { it.total - (it.fits[Instrument.P7] ?: 0) })
        assertEquals(id, o.obj("positions").mapValues { (_, l) -> l.jsonArray.map { p -> p.jsonObject.run { listOf(text("no"), text("position"), text("score240"), text("tenths")) } } }, r.positions.mapValues { (_, l) -> l.map { listOf(it.position.no.toString(), it.position.name, it.score.toString(), it.tenths.toString()) } })
    }

    private fun random(i: Instrument, r: Random): Sheet = if (i == Instrument.P10) Sheet(i, Sheet.COLUMNS.flatMapIndexed { c, n -> List(n) { (c + 1).toString() } }.shuffled(r)) else Sheet(i, List(50) {
        when (i) {
            Instrument.P1, Instrument.P7 -> "ABCD".toList().shuffled(r).take(2).joinToString(""); Instrument.P2 -> "${r.nextInt(1, 6)}"; Instrument.P3 -> "1234".toList().shuffled(r).joinToString(""); Instrument.P4 -> "0123456789ABCDEF".random(r).toString()
            Instrument.P5 -> "TF".random(r).toString(); Instrument.P6 -> "ab".random(r).toString(); Instrument.P8 -> "ABC".random(r).toString(); else -> "abc".random(r).toString()
        }
    })

    @Test fun tenThousandRandomSheetsAddUp() {
        val r = Random(5); var clear = 0; val rounds = 10_000
        repeat(rounds) { n ->
            val s = Instrument.entries.map { scorer.score(random(it, r), if (it == Instrument.P4) random(it, r) else null)!! }
            assertEquals(200, (s[0] as PairScore).raw.values.sum()); assertEquals(500, s[2].lines.sumOf { it.value }); assertEquals(50, (s[5] as TypeScore).counts.values.sum()); assertEquals(50, (s[7] as MotiveScore).counts.sum()); assertEquals(50, (s[7] as MotiveScore).centres.sum())
            assertEquals(100, s[6].lines.sumOf { it.max }); if (map.career(s).state == CareerState.CLEAR) clear++
            val cards = random(Instrument.P10, r).cells.sumOf { it.toInt() - 4 }; assertEquals("$n", 0, cards)
        }
        assertTrue("Random answers must hardly ever look clear: $clear", clear < rounds / 50)
    }

    @Test fun anythingMissingGivesNoScore() {
        val r = Random(1)
        for (i in Instrument.entries) {
            val all = random(i, r); val second = random(i, r); val gap = all.with(26, Sheet.NONE.toString().repeat(i.width)); assertNotNull(scorer.score(all, second)); assertNull("$i", scorer.score(gap, second)); assertEquals(26, gap.next); assertEquals(49, gap.answered)
            assertEquals(0, Sheet.empty(i).next); assertEquals(gap, Sheet.read(i, gap.toString())); assertNull(Sheet.read(i, all.toString().dropLast(1)))
        }
        assertNull("one sheet is not enough", scorer.score(random(Instrument.P4, r))); assertNull("a rank twice", scorer.score(random(Instrument.P3, r).with(3, "1224"))); assertNull("most and least are the same", scorer.score(random(Instrument.P1, r).with(3, "AA")))
        val cards = random(Instrument.P10, r); assertNull("wrong columns", scorer.score(cards.with(cards.cells.indexOf("1"), "4")))
    }

    @Test fun tapsChangeACell() {
        assertEquals("B-", pairCell("--", 0, 'B')); assertEquals("-B", pairCell("B-", 1, 'B')); assertEquals("BC", pairCell("B-", 1, 'C')); assertEquals("B-", pairCell("BC", 1, 'C'))
        assertEquals("--1-", rankCell("----", 2)); assertEquals("2-1-", rankCell("--1-", 0)); assertEquals("3124", "----".let { rankCell(it, 1) }.let { rankCell(it, 2) }.let { rankCell(it, 0) }.let { rankCell(it, 3) }); assertEquals("-123", rankCell("1234", 0))
        assertEquals("9", tickCell(setOf(0, 3))); assertEquals(setOf(0, 3), ticks("9")); assertEquals("0", tickCell(emptySet())); assertEquals(setOf(0, 2, 3), ticks("B")); assertTrue(ticks("-").isEmpty())
    }

    @Test fun theTypeRuleHoldsForAllSixteen() {
        fun say(t: String) = typeTheory(t).let { (a, b) -> "${a.letter}${if (a.outward) "e" else "i"} ${b.letter}${if (b.outward) "e" else "i"}" }
        assertEquals(listOf("Ni Te", "Ne Fi", "Ti Se", "Fe Si"), listOf("INTJ", "ENFP", "ISTP", "ESFJ").map(::say))
        val all = "EI".flatMap { a -> "SN".flatMap { b -> "TF".flatMap { c -> "JP".map { "$a$b$c$it" } } } }; assertEquals(16, all.toSet().size)
        for (t in all) typeTheory(t).let { (lead, support) -> assertTrue(t, lead.outward != support.outward); assertEquals(t, t[0] == 'E', lead.outward); assertEquals(t, setOf(t[1], t[2]), setOf(lead.letter, support.letter)) }
        assertEquals(16, all.map(::say).toSet().size)
    }

    @Test fun fourInstrumentsGiveNoCareer() {
        val first = scores(cases.first().answers()).filter { it.instrument in listOf(Instrument.P2, Instrument.P3, Instrument.P5, Instrument.P7, Instrument.P9) }; val r = map.career(first)
        assertEquals(CareerState.TOO_FEW, r.state); assertEquals(4, r.selfReports); assertTrue(r.ranking.isEmpty() && r.positions.isEmpty())
    }

    @Test fun twoAttemptsAreCompared() {
        val a = scores(cases[0].answers()); val b = scores(cases[1].answers())
        for ((old, new) in a.zip(b)) changes(old, new).let { c -> assertEquals(new.lines.size, c.size + new.lines.count { n -> old.lines.none { it.code == n.code } }); c.filter { it.new.max == 10 }.forEach { assertEquals(kotlin.math.abs(it.new.value - it.old.value) >= 3 || setOf(it.old.band, it.new.band) == setOf(Level.L, Level.H), it.notable) } }
        assertTrue(changes(a[0], a[0]).none { it.notable }); assertFalse(changes(a[0], b[0]).none { it.notable })
    }

    @Test fun everyNameIsThereInBothLanguages() {
        for (i in Instrument.entries) { assertEquals(50, data.key(i).size); assertTrue(data.scales.getValue(i.code).values.all { it.en.isNotBlank() && it.id.isNotBlank() }) }
        assertEquals(30, data.targets.size); assertEquals(257, ScoringData.positions.size); assertEquals(id.psychotez.engine.Positions.clusters.map { it.code }, data.targets.keys.toList())
        assertTrue(ScoringData.positions.all { p -> p.clusters.size in 1..3 && data.targets.keys.containsAll(p.clusters) }); assertTrue(data.competencies.all { it in data.scales.getValue("p7") })
    }

    @Test fun formatPracticeStatesFactsOnly() {
        val own = OwnStatements.current; assertEquals(30, own.blocks.size); assertTrue(own.blocks.all { it.size == 4 }); assertEquals(104, own.statements.size); assertEquals(104, own.statements.map { it.id }.toSet().size); assertEquals(120, own.blocks.flatten().map { it.en }.toSet().size)
        assertEquals(ListFacts(10, 30, 20, 3), listFacts("1112233445".map { "$it" }.let { it.dropLast(1) + "4" } + List(94) { "-" }, 5)); assertNull("six options have no middle", listFacts(List(104) { "${it % 6 + 1}" }, 6).middle); assertEquals(104, listFacts(List(104) { "6" }, 6).run)
        val calm = List(104) { "3" }; assertFalse(soundsHeavy(calm, 5)); assertTrue(soundsHeavy(calm.toMutableList().also { it[63] = "4" }, 5)); assertFalse("4 of 6 is not yet heavy", soundsHeavy(calm.toMutableList().also { it[63] = "4" }, 6)); assertTrue(soundsHeavy(calm.toMutableList().also { it[6] = "5" }, 6))
        val ranks = MutableList(30) { "1234" }.also { it[26] = "4321" }; assertEquals(listOf(listOf(4, 1)), tornPairs(ranks.also { it[22] = "2413" }).map { it.first }); assertEquals(7, own.pairs.size); assertTrue(tornPairs(List(30) { "----" }).isEmpty())
    }

    @Test fun theKeysAreReadableForTheImporter() {
        val keys = data.bookKeys(); assertEquals(500, keys.size); assertEquals(setOf("1.01", "10.50"), setOf("1.01", "10.50").filter { it in keys }.toSet())
        fun of(id: String) = (keys.getValue(id) as id.psychotez.content.model.AnswerKey.Scales).points
        assertEquals(data.key(Instrument.P1)[0].split(' '), "ABCD".map { of("1.01").getValue("$it").keys.single() }); assertEquals(setOf("B", "W"), of("7.01").values.flatMap { it.keys }.toSet()); assertEquals(setOf("a", "b"), of("6.10").keys)
    }
}
