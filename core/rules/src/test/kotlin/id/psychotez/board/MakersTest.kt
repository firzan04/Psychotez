package id.psychotez.board

import id.psychotez.content.imports.fits
import id.psychotez.content.imports.plain
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.asAnswer
import id.psychotez.content.model.isComplete
import id.psychotez.content.model.score
import id.psychotez.etray.TEMPLATES
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Makes thousands of questions of every kind and works each one out again, without the maker's own notes. */
class MakersTest {
    private fun each(id: String, perLevel: Int = 2000, lang: Lang = Lang.EN, check: (Made) -> Unit) { for (level in 1..5) for (seed in 0L until perLevel) { val made = Makers.of(id).make(level, seed * 7919 + level, lang); try { check(made) } catch (e: Throwable) { throw AssertionError("$id level $level seed $seed: ${e.message}", e) } } }
    private fun <T : Any> task(made: Made, board: Board<T, *>): T = board.readTask((made.body.response as Response.Play).task)
    private fun drawn(block: Block, name: String) = (block as Block.Drawn).params.getValue(name).jsonArray
    private fun Made.right() = (key as AnswerKey.Choice).ids.single()
    private fun Made.options() = (body.response as Response.Choice).options
    private fun line(block: Block) = (block as Block.Text).plain

    @Test fun everyQuestionCanBeSolvedAndSaved() {
        for (maker in Makers.all.values) for (lang in listOf(Lang.ID, Lang.EN)) for (level in 1..5) for (seed in 0L until (if (maker is MotionMaker || maker is ScheduleMaker) 3 else 40)) {
            val made = maker.make(level, seed, lang); val name = "${maker.id} $level $seed"
            assertEquals(name, made, ContentJson.decodeFromString(Made.serializer(), ContentJson.encodeToString(Made.serializer(), made)))
            assertEquals(name, made, maker.make(level, seed, lang))
            assertTrue(name, made.key.fits(made.body))
            val answer = made.key.asAnswer() ?: (made.body.response as Response.Play).let { p -> Answer.Play(solution(Boards.of(p.kind), p)) }
            assertTrue(name, made.body.response.isComplete(answer)); assertEquals(name, 1.0, score(made.body, made.key, answer), 0.0)
            assertNotNull(maker.example(lang))
        }
    }
    private fun <T : Any, S : Any> solution(board: Board<T, S>, play: Response.Play) = board.write(checkNotNull(board.solution(board.readTask(play.task))))

    @Test fun codes() {
        each("compare") { m -> val (a, b) = drawn(m.body.stem[0], "codes").map { it.jsonPrimitive.content }; assertEquals(if (a == b) "same" else "diff", m.right()) }
        each("scan") { m ->
            val code = drawn(m.body.stem[0], "codes")[0].jsonPrimitive.content; val same = m.options().filter { drawn(it.blocks[0], "codes")[0].jsonPrimitive.content == code }
            assertEquals(listOf(m.right()), same.map { it.id })
        }
        each("table_check") { m ->
            val table = (m.shared[1] as Block.Table).rows; val copy = m.body.response as Response.Cells
            val differ = table.indices.flatMap { r -> table[r].indices.filter { c -> table[r][c] != copy.labels[r * copy.cols + c] }.map { "r${r + 1}c${it + 1}" } }
            assertEquals(differ, (m.key as AnswerKey.Cells).ids); assertTrue(differ.size <= 3)
        }
        each("symbol_code") { m -> val t = task(m, SymbolsBoard); assertTrue(t.key.toSet().size == 9 && t.row.toSet().size > 1) }
    }

    @Test fun charts() = each("chart") { m ->
        if (m.key is AnswerKey.Order) {
            val names = (m.body.response as Response.Order).members.associate { it.id to it.text }; val lines = line(m.body.stem[0]).lines().map { it.removePrefix("• ") }
            val fitting = ChartMaker.orders(names.size).map { o -> o.map { names.getValue("$it") } }.filter { o -> lines.all { holds(it, o) } }
            assertEquals(listOf((m.key as AnswerKey.Order).ids.map(names::getValue)), fitting)
        } else { val t = task(m, ChartBoard); assertEquals(t.values, ChartBoard.solve(t)); assertTrue(t.values.all { it in 1..t.top }); if (t.kind == ChartKind.PIE) assertEquals(100, t.values.sum()) }
    }
    private fun holds(line: String, order: List<String>): Boolean {
        fun at(n: String) = order.indexOf(n).also { check(it >= 0) { n } }
        Regex("^(\\w+) is above (\\w+)\\.$").find(line)?.let { return at(it.groupValues[1]) < at(it.groupValues[2]) }
        Regex("^(\\w+) is directly below (\\w+)\\.$").find(line)?.let { return at(it.groupValues[1]) == at(it.groupValues[2]) + 1 }
        Regex("^There is exactly one branch between (\\w+) and (\\w+)\\.$").find(line)?.let { return kotlin.math.abs(at(it.groupValues[1]) - at(it.groupValues[2])) == 2 }
        Regex("^(\\w+) is not last\\.$").find(line)?.let { return at(it.groupValues[1]) != order.lastIndex }
        Regex("^(\\w+) is not first\\.$").find(line)?.let { return at(it.groupValues[1]) != 0 }
        error("Unknown sentence: $line")
    }

    @Test fun schedules() = each("schedule", 60) { m ->
        val t = task(m, ScheduleBoard); assertEquals(1, ScheduleBoard.plans(t.tasks.size, t.places).count { p -> t.rules.all { it.holds(p::get) } }); assertEquals(t.rules.size, t.ruleTexts.toSet().size)
    }

    @Test fun chains() = each("chain") { m ->
        val t = task(m, ChainBoard); assertEquals(1, ChainRule.ALL.count { it.chain(t.nodes, t.nodes[0]) != null }); assertTrue(t.nodes.size in 5..8 && t.nodes.toSet().size == t.nodes.size)
    }

    @Test fun shapeGrids() = each("shape_grid", 400) { m ->
        val p = (m.body.stem[0] as Block.Drawn).params; val n = p.getValue("n").jsonPrimitive.content.toInt(); val ask = p.getValue("ask").jsonPrimitive.content.toInt()
        val signs = m.options().map { (it.blocks[0] as Block.Drawn).params.getValue("sign").jsonPrimitive.content }; val grid = p.getValue("cells").jsonArray.map { signs.indexOf(it.jsonPrimitive.content) }.toIntArray()
        val seen = HashSet<Int>()
        // A plain search in reading order, unlike the one of the maker.
        fun fill(at: Int): Boolean {
            if (at == n * n) return true
            if (grid[at] >= 0) return fill(at + 1)
            for (v in 0 until n) if ((0 until n).none { grid[at / n * n + it] == v || grid[it * n + at % n] == v }) { grid[at] = v; val ok = fill(at + 1); grid[at] = -1; if (ok) return true }
            return false
        }
        for (v in 0 until n) if ((0 until n).none { grid[ask / n * n + it] == v || grid[it * n + ask % n] == v }) { grid[ask] = v; if (fill(0)) seen += v; grid[ask] = -1 }
        assertEquals(setOf("ABCDE".indexOf(m.right())), seen)
    }

    @Test fun ruleSorter() = each("rule_sorter", 1000) { m ->
        fun tables(b: Block) = drawn(b, "tables").map { t -> t.jsonArray.map { c -> c.jsonArray.let { RuleSorterMaker.Cell(it[0].jsonPrimitive.content[0], it[1].jsonPrimitive.content.toInt()) } } }
        val a = tables(m.shared[1]); val b = tables(m.shared[3]); assertEquals(1, RuleSorterMaker.fitting(a, b))
        // With the tables that had to be sorted added to their groups, one rule still fits.
        val key = (m.key as AnswerKey.Matrix).columnByRow; val asked = (m.body.response as Response.Matrix).rows.groupBy({ key.getValue(it.id) }) { tables(it.blocks[0])[0] }
        assertEquals(1, RuleSorterMaker.fitting(a + asked["A"].orEmpty(), b + asked["B"].orEmpty()))
    }

    @Test fun statements() {
        val seen = HashMap<String, Int>()
        each("statement") { m -> val right = verdict(line(m.body.stem[0]), (m.shared[0] as Block.Tabs).pages); assertEquals(line(m.body.stem[0]), right, m.right()); seen.merge(right, 1, Int::plus) }
        assertTrue("$seen", seen.values.all { it > 1500 } && seen.size == 3)
        // Questions of one group stand under the same tables.
        assertEquals(1, (0L until 30L).map { StatementMaker.make(5, it, Lang.EN, group = 4).shared }.toSet().size)
    }
    private fun verdict(said: String, pages: List<Block.Page>): String {
        val page = pages.firstOrNull { p -> line(p.blocks[0]).removeSuffix(" per branch and year").lowercase() in said.lowercase() } ?: return "unknown"
        val t = page.blocks[1] as Block.Table; val years = t.header.drop(1).map { it.toInt() }; val v = t.rows.associate { r -> r[0] to r.drop(1).map { it.replace(",", "").toInt() } }
        val cities = v.keys.filter { it in said }.sortedBy { said.indexOf(it) }; val said4 = Regex("\\d{4}").findAll(said).map { years.indexOf(it.value.toInt()) }.toList()
        val truth = when {
            "Over all years" in said -> { val (a, b) = cities.map { v.getValue(it).sum() }; if ("higher" in said) a > b else a < b }
            "second highest" in said -> v.entries.sortedByDescending { it.value[said4[0]] }[1].key == cities[0]
            "the highest" in said -> v.maxBy { it.value[said4[0]] }.key == cities[0]
            "by more than" in said -> { val (x, z) = said4.map { v.getValue(cities[0])[it] }; val limit = Regex("than (\\d+) percent").find(said)!!.groupValues[1].toInt(); if ("rose" in said) z * 100 > x * (100 + limit) else z * 100 < x * (100 - limit) }
            "made up more than" in said -> { val limit = Regex("than (\\d+) percent").find(said)!!.groupValues[1].toInt(); v.getValue(cities[0])[said4[0]] * 100 > limit * v.values.sumOf { it[said4[0]] } }
            else -> { val (a, b) = cities.map { v.getValue(it)[said4[0]] }; if ("higher" in said) a > b else a < b }
        }
        return "$truth"
    }

    @Test fun routes() = each("routing") { m ->
        val t = task(m, RoutingBoard); val exits = t.rules.indices.filter(t::fits); assertTrue(exits.isNotEmpty()); assertEquals(t.exit, exits.first()); assertEquals(t.rules.size, t.rules.map { it.exit }.toSet().size)
        assertEquals("This case leaves at R${t.exit + 1}: ${t.rules[t.exit].exit}.", line(m.why[0]))
    }

    @Test fun loops() = each("loop") { m ->
        val t = task(m, LoopBoard)
        // The sign has to follow from the words alone.
        t.links.forEachIndexed { i, link -> assertEquals(link, link.split(" goes ").drop(1).map { it.startsWith("up") }.let { (a, b) -> a == b }, t.plus[i]) }
        assertEquals(t.plus.fold(true) { same, plus -> same == plus }, t.reinforcing)
    }

    @Test fun operations() = each("operation") { m ->
        val table = m.shared[0] as Block.Table; val names = table.header.drop(1); val key = (m.key as AnswerKey.Fields).values
        fun op(a: String, b: String) = table.rows[names.indexOf(a)][names.indexOf(b) + 1]
        assertEquals(if (names.all { a -> names.all { b -> op(a, b) == op(b, a) } }) "Yes" else "No", key.getValue("even").single())
        assertEquals(names.filter { e -> names.all { op(e, it) == it && op(it, e) == it } }.singleOrNull() ?: "None", key.getValue("neutral").single())
        key["value"]?.let { v -> val (a, b, c) = Regex("\\((\\w) ∘ (\\w)\\) ∘ (\\w)").find((m.body.response as Response.Fields).fields.last().label)!!.destructured; assertEquals(op(op(a, b), c), v.single()) }
    }

    @Test fun games() {
        each("switch") { m ->
            val b = m.body.stem[0]; val start = drawn(b, "in").map { it.jsonPrimitive.content }; val end = drawn(b, "out").map { it.jsonPrimitive.content }; val codes = drawn(b, "codes").map { it.jsonPrimitive.content }
            val fitting = m.options().filter { o ->
                var row = start
                for (c in codes) { val code = (if (c == "?") line(o.blocks[0]) else c).split(" ").map { it.toInt() }; val next = arrayOfNulls<String>(4); for (p in 0 until 4) next[p] = row[code[p] - 1]; row = next.map { it!! } }
                row == end
            }
            assertEquals(listOf(m.right()), fitting.map { it.id })
        }
        each("digit", 400) { m -> val t = task(m, DigitBoard); assertTrue(DigitBoard.fillings(t).any()); assertTrue(t.boxes in 2..5) }
        each("dots") { m -> val t = task(m, DotsBoard); assertTrue(t.dots.size == m.level + 1 && t.dots.toSet().size == t.dots.size && t.patterns.size == t.dots.size - 1) }
        assertEquals(8, DigitBoard.value("\u00F7\u00D7", listOf(8, 2, 2))); assertEquals(null, DigitBoard.value("\u00F7", listOf(7, 2))); assertEquals(10, DigitBoard.value("+\u00D7\u2212", listOf(1, 2, 6, 3)))
    }

    /** Compared with a slow search that knows nothing of the packed one. */
    @Test fun motion() {
        val lengths = HashMap<Int, IntRange>()
        for (level in 1..5) for (seed in 1L..8L) {
            val t = task(Makers.of("motion").make(level, seed, Lang.EN), MotionBoard)
            var layer = setOf(t.slabs); val seen = HashSet(layer); var steps = 0
            while (layer.none { MotionSearch.isFree(t, it) }) { layer = layer.flatMap { s -> s.indices.flatMap { i -> MotionBoard.room(t, s, i).filter { it != 0 }.map { by -> s.toMutableList().also { l -> l[i] = l[i].moved(by) } } } }.filter { seen.add(it) }.toSet(); steps++; check(layer.isNotEmpty()) }
            assertEquals("level $level seed $seed", steps, t.best); assertTrue(t.best in 3..15); assertEquals(t.best, MotionSearch.shortest(t)!!.size)
            lengths.merge(level, t.best..t.best) { a, b -> minOf(a.first, b.first)..maxOf(a.last, b.last) }
        }
        println("Slides by level: $lengths")
    }

    @Test fun triageTextsAreComplete() = assertEquals(TriageMaker.texts.second.toSet(), TriageMaker.texts.first)

    @Test fun taps() {
        val net = makeNet(1, 5, ask = false); var s = FacePairs()
        s = PairsBoard.tap(PairsBoard.tap(s, 0), 1); assertEquals(listOf(listOf(0, 1)), s.pairs)
        s = PairsBoard.tap(s, 1); assertEquals(FacePairs(emptyList(), 1), s); s = PairsBoard.tap(s, 1); assertEquals(FacePairs(), s)
        assertEquals(3, PairsBoard.rightPairs(net, PairsBoard.solution(net)!!))
        val tiles = TilesBoard.example(false); assertEquals(null, TilesBoard.tap(tiles, Marked(setOf(0, 1)), 2)); assertEquals(TilesBoard.Slip.MIRRORED, TilesBoard.slip(tiles, 1))
        val plan = ScheduleBoard.put(ScheduleBoard.put(Plan(), 0, 3), 1, 3); assertEquals(mapOf(1 to 3), plan.at)
        assertEquals(listOf(0, 2), ChainBoard.tap(Chain(listOf(0, 2, 3)), 2).at); assertEquals(listOf(0), ChainBoard.tap(Chain(listOf(0)), 0).at)
    }
}
