package id.psychotez.board

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Label
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response
import kotlin.random.Random
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

private val CITIES = listOf("Bandung", "Surabaya", "Medan", "Makassar", "Semarang", "Denpasar", "Padang", "Manado")

/** Bars or slices from a table and a few statements, or a ranking from statements alone. */
object ChartMaker : Maker("chart", "num.chart") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed)
        if (level >= 2 && rng.nextInt(3) == 0) return ranking(level, rng, lang)
        val pie = rng.nextBoolean()
        while (true) (if (pie) slices(level, rng, lang) else bars(level, rng, lang))?.let { return it }
    }

    private fun bars(level: Int, rng: Random, lang: Lang): Made? {
        val names = CITIES.shuffled(rng).take(if (level <= 2) 4 else 5); val order = names.indices.shuffled(rng); val known = order.take(if (level <= 1) 2 else 1)
        val values = IntArray(names.size); for (k in known) values[k] = 4 * (3 + rng.nextInt(16))
        val clues = ArrayList<Clue>(); val ready = known.toMutableList()
        for (target in order.drop(known.size)) {
            val clue = clue(level, rng, target, ready, values, 10..TOP) ?: return null
            clues += clue; ready += target
        }
        val task = ChartTask(ChartKind.BARS, names, "", values.toList(), known.toSet(), clues.shuffled(rng), TOP)
        val what = listOf("Jumlah kiriman per gudang" to "Deliveries per depot", "Jumlah kunjungan per cabang" to "Visits per branch", "Jumlah pesanan per toko" to "Orders per shop").random(rng)
        return finish(level, task, lang, lang.say(what.first, what.second), "")
    }

    private fun slices(level: Int, rng: Random, lang: Lang): Made? {
        val all = listOf("Sewa" to "Rent", "Gaji" to "Wages", "Listrik" to "Power", "Iklan" to "Advertising", "Angkutan" to "Transport", "Pelatihan" to "Training").shuffled(rng).take(if (level <= 2) 4 else 5)
        val order = all.indices.shuffled(rng); val values = IntArray(all.size); values[order[0]] = 2 * (5 + rng.nextInt(13))
        val clues = ArrayList<Clue>(); val ready = arrayListOf(order[0])
        for (target in order.drop(1).dropLast(1)) { clues += clue(level, rng, target, ready, values, 5..45) ?: return null; ready += target }
        val rest = 100 - values.sum(); if (rest !in 5..60) return null
        values[order.last()] = rest; clues += Clue(ClueKind.REST, order.last())
        return finish(level, ChartTask(ChartKind.PIE, all.map { lang.say(it.first, it.second) }, "%", values.toList(), setOf(order[0]), clues, 100), lang, lang.say("Pembagian biaya", "How the costs are divided"), "%")
    }

    private fun clue(level: Int, rng: Random, target: Int, ready: List<Int>, values: IntArray, range: IntRange): Clue? {
        val kinds = when (level) { 1 -> listOf(ClueKind.MORE, ClueKind.LESS); 2 -> listOf(ClueKind.MORE, ClueKind.LESS, ClueKind.TIMES, ClueKind.HALF); else -> ClueKind.entries - ClueKind.REST - (if (level == 5) setOf(ClueKind.MORE, ClueKind.LESS) else emptySet()) }
        repeat(30) {
            val from = ready.random(rng); val a = values[from]; val kind = kinds.random(rng); val other = ready.random(rng); var number = 0
            val v: Int = when (kind) {
                ClueKind.MORE -> { number = 2 + rng.nextInt(28); a + number }
                ClueKind.LESS -> { number = 2 + rng.nextInt(28); a - number }
                ClueKind.TIMES -> { number = 2 + rng.nextInt(2); a * number }
                ClueKind.HALF -> if (a % 2 == 0) a / 2 else 0
                ClueKind.TOGETHER -> { val v = range.first + rng.nextInt(range.last - range.first + 1); number = v + a; v }
                ClueKind.PERCENT_MORE -> { number = listOf(10, 20, 25, 50).random(rng); if (a * number % 100 == 0) a + a * number / 100 else 0 }
                ClueKind.MIDDLE -> if (from != other && (a + values[other]) % 2 == 0) (a + values[other]) / 2 else 0
                ClueKind.REST -> 0
            }
            if (v in range) { values[target] = v; return Clue(kind, target, from, if (kind == ClueKind.MIDDLE) other else -1, number) }
        }
        return null
    }

    private fun finish(level: Int, task: ChartTask, lang: Lang, title: String, unit: String): Made {
        val table = Block.Table(listOf("", title), task.names.mapIndexed { i, n -> listOf(n, if (i in task.known) "${task.values[i]}$unit" else "?") }, listOf(1))
        val lines = task.clues.filter { it.kind != ClueKind.REST }.map { "• " + sentence(it, task, lang, unit) }
        return board(
            level, lang.say("Atur nilai yang belum diketahui.", "Set the values that are not known yet."), play(task), seconds = 60 + 15 * level, stem = listOf(text(lines.joinToString("\n"))), shared = listOf(table),
            why = listOf(text(task.names.mapIndexed { i, n -> "$n = ${task.values[i]}$unit" }.joinToString("; "))),
        )
    }
    private fun play(task: ChartTask) = ChartBoard.play(task)

    private fun sentence(c: Clue, task: ChartTask, lang: Lang, unit: String): String {
        val t = task.names[c.target]; val a = task.names.getOrElse(c.from) { "" }; val b = task.names.getOrElse(c.other) { "" }
        val n = if (unit == "%") lang.say("${c.number} poin persen", "${c.number} percentage points") else "${c.number}"
        return when (c.kind) {
            ClueKind.MORE -> lang.say("$t lebih banyak $n daripada $a.", "$t has $n more than $a.")
            ClueKind.LESS -> lang.say("$t lebih sedikit $n daripada $a.", "$t has $n less than $a.")
            ClueKind.TIMES -> lang.say("$t adalah ${c.number} kali $a.", "$t is ${c.number} times $a.")
            ClueKind.HALF -> lang.say("$t adalah setengah dari $a.", "$t is half of $a.")
            ClueKind.TOGETHER -> lang.say("$t dan $a berjumlah ${c.number}$unit.", "$t and $a make ${c.number}$unit together.")
            ClueKind.PERCENT_MORE -> lang.say("Nilai $t adalah ${c.number} persen lebih tinggi daripada nilai $a.", "The value of $t is ${c.number} percent higher than the value of $a.")
            ClueKind.MIDDLE -> lang.say("$t tepat di tengah antara $a dan $b.", "$t lies exactly halfway between $a and $b.")
            ClueKind.REST -> ""
        }
    }

    private const val TOP = 100

    // ---- ranking ----

    private class RankClue(val text: Pair<String, String>, val holds: (List<Int>) -> Boolean)

    private fun ranking(level: Int, rng: Random, lang: Lang): Made {
        val names = CITIES.shuffled(rng).take(if (level <= 3) 4 else 5); val n = names.size; val orders = orders(n); val right = orders.random(rng)
        val pool = buildList {
            for (a in 0 until n) for (b in 0 until n) if (a != b) {
                add(RankClue("${names[a]} ada di atas ${names[b]}." to "${names[a]} is above ${names[b]}.") { it.indexOf(a) < it.indexOf(b) })
                add(RankClue("${names[a]} tepat di bawah ${names[b]}." to "${names[a]} is directly below ${names[b]}.") { it.indexOf(a) == it.indexOf(b) + 1 })
                if (a < b) add(RankClue("Ada tepat satu cabang di antara ${names[a]} dan ${names[b]}." to "There is exactly one branch between ${names[a]} and ${names[b]}.") { kotlin.math.abs(it.indexOf(a) - it.indexOf(b)) == 2 })
            }
            for (a in 0 until n) {
                add(RankClue("${names[a]} tidak ada di posisi terakhir." to "${names[a]} is not last.") { it.last() != a })
                add(RankClue("${names[a]} tidak ada di posisi pertama." to "${names[a]} is not first.") { it.first() != a })
            }
        }.filter { it.holds(right) }
        val clues = fewest(orders, pool, rng) { o, c -> c.holds(o) }
        val members = names.mapIndexed { i, name -> Label("$i", name) }.shuffled(rng)
        return Made(
            id, level, skill, ItemType.SEQUENCE,
            ItemBody(stem = listOf(text(clues.joinToString("\n") { "• " + lang.say(it.text.first, it.text.second) })), response = Response.Order(members)), AnswerKey.Order(right.map { "$it" }),
            why = texts(right.joinToString(" → ") { names[it] }), task = lang.say("Urutkan cabang dari penjualan tertinggi ke terendah.", "Put the branches in order, from the highest sales to the lowest."), seconds = 60 + 15 * level,
        )
    }
    internal fun orders(n: Int): List<List<Int>> = if (n == 0) listOf(emptyList()) else orders(n - 1).flatMap { o -> (0..o.size).map { o.take(it) + (n - 1) + o.drop(it) } }
}

/**
 * Picks rules until one case is left, then drops every rule that is not needed.
 * @param cases everything that could be; the right one is among them and all of [pool] hold for it
 */
internal fun <C, R> fewest(cases: List<C>, pool: List<R>, rng: Random, holds: (C, R) -> Boolean): List<R> {
    var left = cases; val taken = ArrayList<R>()
    for (rule in pool.shuffled(rng)) { if (left.size == 1) break; val fit = left.filter { holds(it, rule) }; if (fit.size < left.size) { left = fit; taken += rule } }
    check(left.size == 1) { "The rules leave ${left.size} cases" }
    for (rule in taken.toList()) { val rest = taken - rule; if (cases.count { c -> rest.all { holds(c, it) } } == 1) taken -= rule }
    return taken
}

/** Tasks on days with a morning and an afternoon. */
object ScheduleMaker : Maker("schedule", "num.timetable") {
    private val TASKS = listOf("Audit" to "Audit", "Stok opname" to "Stock count", "Latihan evakuasi" to "Fire drill", "Wawancara" to "Interview", "Kunjungan lokasi" to "Site visit", "Pelatihan" to "Training", "Rapat anggaran" to "Budget meeting", "Uji mesin" to "Machine test")
    private val DAYS = listOf("Senin" to "Monday", "Selasa" to "Tuesday", "Rabu" to "Wednesday", "Kamis" to "Thursday")

    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val n = listOf(4, 5, 6, 6, 7)[level - 1]; val days = DAYS.take(if (level <= 3) 3 else 4).map { lang.say(it.first, it.second) }
        val tasks = TASKS.shuffled(rng).take(n).map { lang.say(it.first, it.second) }; val places = days.size * SLOTS
        val plans = ScheduleBoard.plans(n, places).toList(); val right = plans.random(rng)
        val pool = buildList {
            for (a in 0 until n) for (b in 0 until n) if (a != b) { add(PlanRule(PlanRuleKind.BEFORE, a, b)); add(PlanRule(PlanRuleKind.RIGHT_BEFORE, a, b)); if (a < b) { add(PlanRule(PlanRuleKind.SAME_DAY, a, b)); add(PlanRule(PlanRuleKind.OTHER_DAY, a, b)) } }
            for (a in 0 until n) { add(PlanRule(PlanRuleKind.MORNING, a)); add(PlanRule(PlanRuleKind.AFTERNOON, a)); for (d in days.indices) { add(PlanRule(PlanRuleKind.NOT_ON_DAY, a, d)); if (level <= 2) add(PlanRule(PlanRuleKind.ON_DAY, a, d)) } }
        }.filter { it.holds(right::get) }
        val rules = fewest(plans, pool, rng) { plan, rule -> rule.holds(plan::get) }
        val task = ScheduleTask(tasks, days, rules, rules.map { sentence(it, tasks, days, lang) })
        return board(level, lang.say("Tempatkan setiap tugas sehingga semua aturan terpenuhi. Satu tempat untuk satu tugas.", "Place every task so that all rules hold. Each place takes one task."), ScheduleBoard.play(task), seconds = 60 + 20 * level)
    }

    private fun sentence(r: PlanRule, tasks: List<String>, days: List<String>, lang: Lang): String {
        val a = tasks[r.a]; val b = tasks.getOrElse(r.b) { "" }; val day = days.getOrElse(r.b) { "" }
        return when (r.kind) {
            PlanRuleKind.BEFORE -> lang.say("$a dilakukan sebelum $b.", "$a comes before $b.")
            PlanRuleKind.RIGHT_BEFORE -> lang.say("$b langsung menyusul setelah $a, tanpa tempat kosong di antaranya.", "$b follows right after $a, with no place in between.")
            PlanRuleKind.SAME_DAY -> lang.say("$a dan $b ada pada hari yang sama.", "$a and $b are on the same day.")
            PlanRuleKind.OTHER_DAY -> lang.say("$a dan $b ada pada hari yang berbeda.", "$a and $b are on different days.")
            PlanRuleKind.MORNING -> lang.say("$a hanya bisa pada pagi hari.", "$a is only possible in the morning.")
            PlanRuleKind.AFTERNOON -> lang.say("$a hanya bisa pada siang hari.", "$a is only possible in the afternoon.")
            PlanRuleKind.ON_DAY -> lang.say("$a ada pada hari $day.", "$a is on $day.")
            PlanRuleKind.NOT_ON_DAY -> lang.say("$a tidak bisa pada hari $day.", "$a is not possible on $day.")
        }
    }
}

/** Five to eight nodes in one chain. */
object ChainMaker : Maker("chain", "log.letter_pattern") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val size = listOf(5, 6, 6, 7, 8)[level - 1]
        val rules = ChainRule.ALL.filter { r -> val biggest = r.steps.flatten().maxOf { kotlin.math.abs(it) }; if (r.steps.size == 2) level >= 4 else when (level) { 1 -> biggest == 1; 2 -> biggest <= 2; 3 -> biggest in 2..3; else -> false } }
        while (true) {
            val rule = rules.random(rng); val chain = arrayListOf(Node(rng.nextInt(10), 'A' + rng.nextInt(26)))
            while (chain.size < size) chain += rule.after(chain.last(), chain.size - 1)
            if (chain.any { it.digit !in 0..9 || it.letter !in 'A'..'Z' }) continue
            // The user has to find one rule. A second rule that also works would make the task unfair.
            if (ChainRule.ALL.count { it.chain(chain, chain[0]) != null } != 1) continue
            val rest = chain.drop(1); val mixed = rest.shuffled(rng); if (mixed == rest) continue
            val first = lang.say("angka", "digit"); val second = lang.say("huruf", "letter")
            fun step(n: Int) = if (n == 0) lang.say("tetap", "stays") else if (n > 0) "+$n" else "\u2212${-n}"
            return board(
                level, lang.say("Hubungkan semua titik menjadi satu rantai. Mulai dari titik yang tebal dan cari aturannya.", "Link all nodes in one chain. Start at the bold one and find the rule."), ChainBoard.play(ChainTask(listOf(chain[0]) + mixed, rule)), seconds = 30 + 10 * level,
                why = texts(rule.steps.joinToString(lang.say(", lalu ", ", then ")) { (d, l) -> "$first ${step(d)}, $second ${step(l)}" } + ": " + chain.joinToString(" → ") { it.label }),
            )
        }
    }
}

/** Each shape once in every row and every column. Which one belongs in the marked cell? */
object ShapeGridMaker : Maker("shape_grid", "log.symbol_square", ItemType.SINGLE_CHOICE) {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val n = if (level <= 2) 4 else 5; val signs = CUBE_SIGNS.shuffled(rng).take(n)
        val rows = (0 until n).shuffled(rng); val cols = (0 until n).shuffled(rng); val names = (0 until n).shuffled(rng)
        val full = IntArray(n * n) { names[(rows[it / n] + cols[it % n]) % n] }; val ask = rng.nextInt(n * n); val grid = full.copyOf().also { it[ask] = -1 }
        var filled = n * n - 1; val keep = listOf(10, 7, 14, 11, 8)[level - 1]
        for (cell in (0 until n * n).shuffled(rng)) { if (filled <= keep) break; if (cell == ask || grid[cell] < 0) continue; val old = grid[cell]; grid[cell] = -1; if (values(grid, n, ask).size == 1) filled-- else grid[cell] = old }
        val options = signs.indices.toList(); val right = full[ask]
        val alt = (0 until n).joinToString("; ") { r -> lang.say("baris ${r + 1}: ", "row ${r + 1}: ") + (0 until n).joinToString { c -> val i = r * n + c; if (i == ask) "?" else if (grid[i] < 0) "–" else signs[grid[i]].word(lang) } }
        return choice(
            level, lang.say("Setiap bentuk muncul tepat satu kali di setiap baris dan kolom. Bentuk apa yang mengisi kotak bertanda tanya?", "Every shape appears exactly once in each row and column. Which one belongs in the cell with the question mark?"),
            listOf(drawn("latin", alt) { put("n", n); put("ask", ask); putJsonArray("cells") { grid.forEach { add(if (it < 0) "" else signs[it].name) } } }),
            options.map { "ABCDE"[it].toString() to listOf(drawn("sign", signs[it].word(lang)) { put("sign", signs[it].name) }) }, "ABCDE"[right].toString(), seconds = 12 + 6 * level,
            why = texts(lang.say("Hanya ${signs[right].word(lang)} yang belum ada di baris dan kolom itu atau yang tersisa setelah kotak lain diisi.", "Only the ${signs[right].word(lang)} is missing from that row and column, or is left over once the other cells are filled.")),
        )
    }
    /** What the cell can hold in any full grid that agrees with [grid]. Found by a full search. */
    fun values(grid: IntArray, n: Int, ask: Int): Set<Int> = (0 until n).filter { v -> free(grid, n, ask, v) && solvable(grid.copyOf().also { it[ask] = v }, n) }.toSet()
    private fun free(g: IntArray, n: Int, at: Int, v: Int) = (0 until n).none { g[at / n * n + it] == v || g[it * n + at % n] == v }
    private fun solvable(g: IntArray, n: Int): Boolean {
        // The cell with the fewest choices first. That keeps the search short.
        var at = -1; var best: List<Int> = emptyList()
        for (i in g.indices) if (g[i] < 0) { val can = (0 until n).filter { free(g, n, i, it) }; if (at < 0 || can.size < best.size) { at = i; best = can } }
        if (at < 0) return true
        for (v in best) { g[at] = v; if (solvable(g, n)) return true }
        g[at] = -1; return false
    }
}

fun Sign.word(lang: Lang): String = when (this) {
    Sign.SQUARE -> lang.say("persegi", "square"); Sign.TRIANGLE -> lang.say("segitiga", "triangle"); Sign.CIRCLE -> lang.say("lingkaran", "circle"); Sign.DOT -> lang.say("titik", "dot"); Sign.STAR -> lang.say("bintang", "star")
    Sign.DIAMOND -> lang.say("belah ketupat", "diamond"); Sign.DAGGER -> lang.say("belati", "dagger"); Sign.ASTERISK -> lang.say("asterisk", "asterisk"); Sign.BARS -> lang.say("dua garis", "two bars")
}

/** Small tables of letters, digits and colours. A hidden rule puts each in group A or B. */
object RuleSorterMaker : Maker("rule_sorter", "log.figure_rule", ItemType.MATRIX) {
    class Cell(val sign: Char, val colour: Int) { val digit get() = sign.isDigit() }
    private class SortRule(val hard: Int, val idn: String, val en: String, val holds: (List<Cell>) -> Boolean)
    private const val SIDE = 3; const val COLOURS = 3
    /** The fixed list. A puzzle fits exactly one of these rules. */
    private val RULES = listOf(
        SortRule(1, "kotak pertama berisi angka", "the first cell holds a digit") { it[0].digit },
        SortRule(1, "kotak tengah berwarna biru", "the middle cell is blue") { it[4].colour == 0 },
        SortRule(1, "ada lebih banyak angka daripada huruf", "there are more digits than letters") { t -> t.count { it.digit } > 4 },
        SortRule(2, "ada huruf vokal", "there is a vowel") { t -> t.any { it.sign in "AE" } },
        SortRule(2, "kotak terakhir berisi huruf", "the last cell holds a letter") { !it[8].digit },
        SortRule(2, "ada sedikitnya empat kotak biru", "at least four cells are blue") { t -> t.count { it.colour == 0 } >= 4 },
        SortRule(3, "ada tanda yang muncul dua kali", "one sign appears twice") { t -> t.map { it.sign }.toSet().size < 9 },
        SortRule(3, "baris atas tidak berisi angka", "the top row holds no digit") { t -> t.take(3).none { it.digit } },
        SortRule(3, "jumlah semua angka genap", "all digits add up to an even number") { t -> t.filter { it.digit }.sumOf { it.sign.digitToInt() } % 2 == 0 },
        SortRule(4, "kolom tengah berwarna sama", "the middle column has one colour") { t -> t[1].colour == t[4].colour && t[4].colour == t[7].colour },
        SortRule(4, "kotak sudut kiri atas dan kanan bawah berwarna sama", "the top left and bottom right cells have the same colour") { it[0].colour == it[8].colour },
        SortRule(4, "angka terbesar adalah 7 atau lebih", "the largest digit is 7 or more") { t -> t.filter { it.digit }.maxOfOrNull { it.sign.digitToInt() }.let { it != null && it >= 7 } },
    )

    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val rule = RULES.filter { it.hard <= level && it.hard >= level - 1 }.ifEmpty { RULES }.random(rng); val shown = if (level <= 2) 3 else 4
        while (true) {
            val yes = table(rng, rule, true, shown); val no = table(rng, rule, false, shown)
            // Another rule that separates the examples would lead to another right answer.
            if (fitting(yes, no) != 1) continue
            val flip = rng.nextBoolean(); val asked = List(4) { val kind = if (it < 2) it == 0 else rng.nextBoolean(); table(rng, rule, kind, 1)[0] to kind }.shuffled(rng)
            fun name(kind: Boolean) = if (kind != flip) "A" else "B"
            return Made(
                id, level, skill, type,
                ItemBody(stem = emptyList(), response = Response.Matrix(asked.mapIndexed { i, (t, _) -> Option("${i + 1}", listOf(drawing(t, lang))) }, listOf(Label("A", lang.say("Kelompok A", "Group A")), Label("B", lang.say("Kelompok B", "Group B"))))),
                AnswerKey.Matrix(asked.withIndex().associate { (i, a) -> "${i + 1}" to name(a.second) }),
                shared = listOf(true, false).sortedBy(::name).flatMap { kind -> listOf(text(lang.say("Kelompok ${name(kind)}", "Group ${name(kind)}"), 1), row(if (kind) yes else no, lang)) },
                why = texts(lang.say("Kelompok ${name(true)}: ${rule.idn}. Kelompok ${name(false)}: tidak.", "Group ${name(true)}: ${rule.en}. Group ${name(false)}: not so.")),
                task = lang.say("Cari aturan yang memisahkan kedua kelompok, lalu masukkan setiap tabel ke kelompoknya.", "Find the rule that separates the two groups, then put each table in its group."), seconds = 40 + 8 * level, guess = 1.0 / 16,
            )
        }
    }

    /** How many rules of the list tell the two groups apart. */
    internal fun fitting(a: List<List<Cell>>, b: List<List<Cell>>) = RULES.count { r -> (a.all(r.holds) && b.none(r.holds)) || (a.none(r.holds) && b.all(r.holds)) }

    private fun table(rng: Random, rule: SortRule, want: Boolean, count: Int): List<List<Cell>> = List(count) {
        while (true) { val t = List(SIDE * SIDE) { Cell(if (rng.nextBoolean()) ('1'..'9').random(rng) else "ABCDEFGHKLMNPRT".random(rng), rng.nextInt(COLOURS)) }; if (rule.holds(t) == want) return@List t }
        @Suppress("UNREACHABLE_CODE") emptyList()
    }
    private fun spoken(t: List<Cell>, lang: Lang) = t.chunked(SIDE).joinToString("; ") { r -> r.joinToString { "${it.sign} ${listOf(lang.say("biru", "blue"), lang.say("oranye", "orange"), lang.say("hijau", "green"))[it.colour]}" } }
    private fun drawing(t: List<Cell>, lang: Lang) = row(listOf(t), lang)
    private fun row(tables: List<List<Cell>>, lang: Lang) = drawn("sorted", tables.joinToString(" | ") { spoken(it, lang) }) {
        putJsonArray("tables") { for (t in tables) addJsonArray { for (c in t) addJsonArray { add(c.sign.toString()); add(c.colour) } } }
    }
}

/** True, false, or cannot say, from tables behind tabs. */
object StatementMaker : Maker("statement", "num.table", ItemType.SINGLE_CHOICE) {
    private class Topic(val idn: String, val en: String, val tabId: String, val tabEn: String, val low: Int, val high: Int)
    private val TOPICS = listOf(
        Topic("jumlah unit terjual", "the number of units sold", "Penjualan", "Sales", 120, 980), Topic("jumlah karyawan", "the number of staff", "Karyawan", "Staff", 25, 140),
        Topic("jumlah keluhan", "the number of complaints", "Keluhan", "Complaints", 30, 190), Topic("jumlah pengiriman", "the number of deliveries", "Pengiriman", "Deliveries", 210, 2400),
        Topic("biaya operasional (juta rupiah)", "the running cost (million rupiah)", "Biaya", "Costs", 90, 860), Topic("pemakaian listrik (MWh)", "the use of electricity (MWh)", "Listrik", "Electricity", 40, 520),
        Topic("jumlah pelanggan baru", "the number of new customers", "Pelanggan", "Customers", 60, 640), Topic("jumlah jam pelatihan", "the number of training hours", "Pelatihan", "Training", 40, 480),
    )
    /** Never in a table. Statements about them cannot be judged. */
    private val MISSING = listOf(Topic("laba (juta rupiah)", "the profit (million rupiah)", "", "", 0, 0), Topic("jumlah barang yang dikembalikan", "the number of returned goods", "", "", 0, 0), Topic("lama rata-rata bekerja karyawan (tahun)", "the average years of service", "", "", 0, 0))

    class Data(val cities: List<String>, val years: List<Int>, internal val topics: List<Any>, val values: List<List<IntArray>>)
    private fun data(level: Int, group: Long): Data {
        val rng = Random(group); val pages = listOf(1, 2, 3, 4, 6)[level - 1]; val cities = CITIES.shuffled(rng).take(if (level <= 2) 4 else 5); val first = 2021 + rng.nextInt(3); val years = (first..first + (if (level <= 1) 2 else 3)).toList()
        val topics = TOPICS.shuffled(rng).take(pages)
        return Data(cities, years, topics, topics.map { t -> cities.map { val base = t.low + rng.nextInt(t.high - t.low); IntArray(years.size) { (base * (80 + rng.nextInt(45)) / 100).coerceIn(t.low, t.high) } } })
    }

    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val d = data(level, group); val rng = Random(seed * 31 + 7); val want = listOf("true", "true", "true", "false", "false", "false", "unknown", "unknown").random(rng)
        while (true) {
            val at = d.topics.indices.random(rng); val said = statement(level, d, at, rng, lang, if (want == "unknown") MISSING.random(rng) else d.topics[at] as Topic) ?: continue
            if (want != "unknown" && said.second != (want == "true")) continue
            val tab = (d.topics[at] as Topic).let { lang.say(it.tabId, it.tabEn) }
            val pages = d.topics.mapIndexed { p, t -> t as Topic; Block.Page(lang.say(t.tabId, t.tabEn), listOf(text(lang.say(t.idn, t.en).replaceFirstChar { it.uppercase() } + lang.say(" per cabang dan tahun", " per branch and year")), Block.Table(listOf("") + d.years.map { "$it" }, d.cities.mapIndexed { c, name -> listOf(name) + d.values[p][c].map { lang.number(it) } }, d.years.indices.map { it + 1 }))) }
            return choice(
                level, lang.say("Nilai pernyataan ini berdasarkan tabel saja.", "Judge this statement by the tables alone."), texts(said.first),
                listOf("true" to texts(lang.say("Benar", "True")), "false" to texts(lang.say("Salah", "False")), "unknown" to texts(lang.say("Tidak bisa dipastikan", "Cannot say"))), want, seconds = 15 + 5 * level, shared = listOf(Block.Tabs(pages)),
                why = texts(if (want == "unknown") lang.say("Tidak ada tabel yang memuat angka itu.", "No table holds that figure.") else lang.say("Tabel $tab: ", "Table $tab: ") + said.third),
            )
        }
    }

    /** The sentence, whether it is true, and the numbers behind it. Null when the numbers are too close to judge. */
    private fun statement(level: Int, d: Data, page: Int, rng: Random, lang: Lang, topic: Topic): Triple<String, Boolean, String>? {
        val v = d.values[page]; val (a, b) = d.cities.indices.shuffled(rng); val y = d.years.indices.random(rng); val what = lang.say(topic.idn, topic.en); val year = d.years[y]
        fun n(x: Int) = lang.number(x)
        fun clear(x: Double, limit: Double) = kotlin.math.abs(x - limit) >= 0.02 * kotlin.math.abs(limit)
        val up = rng.nextBoolean(); val word = if (up) lang.say("lebih tinggi", "higher") else lang.say("lebih rendah", "lower")
        return when (rng.nextInt(if (level == 1) 2 else 5)) {
            0 -> { val x = v[a][y]; val z = v[b][y]; if (!clear(x.toDouble(), z.toDouble())) null else Triple(lang.say("Pada tahun $year, $what di ${d.cities[a]} $word daripada di ${d.cities[b]}.", "In $year, $what was $word in ${d.cities[a]} than in ${d.cities[b]}."), (x > z) == up, "${n(x)}, ${n(z)}") }
            1 -> {
                val order = d.cities.indices.sortedByDescending { v[it][y] }; val sorted = order.map { v[it][y] }; val place = rng.nextInt(2); val name = if (rng.nextBoolean()) order[place] else a
                if (sorted.zipWithNext().any { (p, q) -> !clear(p.toDouble(), q.toDouble()) }) null
                else Triple(if (place == 0) lang.say("Pada tahun $year, $what di ${d.cities[name]} adalah yang tertinggi dari semua cabang.", "In $year, $what was the highest of all branches in ${d.cities[name]}.") else lang.say("Pada tahun $year, $what di ${d.cities[name]} adalah yang tertinggi kedua.", "In $year, $what was the second highest in ${d.cities[name]}."), order[place] == name, order.joinToString { "${d.cities[it]} ${n(v[it][y])}" })
            }
            2 -> { val x = v[a].sum(); val z = v[b].sum(); if (!clear(x.toDouble(), z.toDouble())) null else Triple(lang.say("Jika semua tahun dijumlahkan, $what di ${d.cities[a]} $word daripada di ${d.cities[b]}.", "Over all years together, $what was $word in ${d.cities[a]} than in ${d.cities[b]}."), (x > z) == up, "${n(x)}, ${n(z)}") }
            3 -> {
                val from = rng.nextInt(d.years.size - 1); val x = v[a][from]; val z = v[a][from + 1]; val change = 100.0 * (z - x) / x; if (kotlin.math.abs(change) < 4) null else {
                    val limit = listOf(5, 10, 15, 20, 25).random(rng); val rose = change > 0
                    // Two percentage points of room, so that rounding never decides.
                    if (kotlin.math.abs(kotlin.math.abs(change) - limit) < 2) null
                    else Triple(lang.say("Dari ${d.years[from]} ke ${d.years[from + 1]}, $what di ${d.cities[a]} ${if (rose) "naik" else "turun"} lebih dari $limit persen.", "From ${d.years[from]} to ${d.years[from + 1]}, $what in ${d.cities[a]} ${if (rose) "rose" else "fell"} by more than $limit percent."), kotlin.math.abs(change) > limit, "${n(x)} → ${n(z)} (${lang.number(change)}%)")
                }
            }
            else -> {
                val all = d.cities.indices.sumOf { v[it][y] }; val share = 100.0 * v[a][y] / all; val limit = 5 * (2 + rng.nextInt(7))
                if (kotlin.math.abs(share - limit) < 2) null
                else Triple(lang.say("Pada tahun $year, ${d.cities[a]} menyumbang lebih dari $limit persen dari total semua cabang untuk $what.", "In $year, ${d.cities[a]} made up more than $limit percent of the total of all branches for $what."), share > limit, "${n(v[a][y])} / ${n(all)} = ${lang.number(share)}%")
            }
        }
    }
}

/** A case walks through rules R1 to R6 and leaves at the first that fits. */
object RoutingMaker : Maker("routing", "log.rule_routing") {
    private class Kind(val idn: String, val en: String, val values: List<Pair<String, String>> = emptyList(), val range: IntRange = 0..0)
    private val KINDS = listOf(
        Kind("Nilai pesanan (ribu rupiah)", "Order value (thousand rupiah)", range = 5..95), Kind("Hari sejak pembelian", "Days since purchase", range = 1..45), Kind("Jumlah barang", "Number of items", range = 1..12),
        Kind("Wilayah", "Region", listOf("Utara" to "North", "Selatan" to "South", "Timur" to "East", "Barat" to "West")), Kind("Jenis pelanggan", "Type of customer", listOf("baru" to "new", "tetap" to "regular", "perusahaan" to "business")), Kind("Kondisi barang", "State of the goods", listOf("utuh" to "whole", "rusak" to "damaged", "terbuka" to "opened")),
    )
    private val EXITS = listOf("Tim A" to "Team A", "Tim B" to "Team B", "Tim C" to "Team C", "Penyelia" to "Supervisor", "Gudang" to "Store room", "Kantor pusat" to "Head office", "Arsip" to "Archive")

    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val count = if (level <= 2) 4 else 6; val kinds = KINDS.shuffled(rng).take(if (level <= 2) 4 else 5); val exits = EXITS.shuffled(rng)
        val facts = kinds.map { k -> val v = if (k.values.isEmpty()) k.range.random(rng) * (if (k.range.last > 50) 10 else 1) else k.values.indices.random(rng); Fact(lang.say(k.idn, k.en), v, if (k.values.isEmpty()) lang.number(v) else k.values[v].let { lang.say(it.first, it.second) }) }
        val values = facts.map { it.value }; val exit = if (level == 1) 1 + rng.nextInt(count - 1) else rng.nextInt(count)
        val rules = (0 until count).map { r ->
            if (r == count - 1) return@map RouteRule(lang.say("Semua kasus lain", "All other cases"), emptyList(), lang.say(exits[r].first, exits[r].second))
            val size = if (level <= 1) 1 else if (level <= 3) 1 + rng.nextInt(2) else 2
            var conditions: List<Condition>
            do conditions = kinds.indices.shuffled(rng).take(size).sorted().map { condition(kinds[it], it, values[it], rng) } while (when { r < exit -> conditions.all { it.holds(values) }; r == exit -> !conditions.all { it.holds(values) }; else -> false })
            RouteRule(conditions.joinToString(lang.say(" dan ", " and ")) { words(it, kinds[it.fact], lang) }, conditions, lang.say(exits[r].first, exits[r].second))
        }
        return board(
            level, lang.say("Periksa kasus ini aturan demi aturan. Berhentilah di aturan pertama yang cocok.", "Take this case through the rules one by one. Stop at the first rule that fits."), RoutingBoard.play(RoutingTask(facts, rules)), seconds = 20 + 8 * level, guess = 1.0 / count,
            why = texts(lang.say("Kasus ini keluar di R${exit + 1}: ${rules[exit].exit}.", "This case leaves at R${exit + 1}: ${rules[exit].exit}.")),
        )
    }
    private fun condition(k: Kind, at: Int, value: Int, rng: Random): Condition =
        if (k.values.isEmpty()) { val unit = if (k.range.last > 50) 10 else 1; val limit = (k.range.random(rng) * unit).let { if (it == value) it + unit else it }; Condition(at, if (rng.nextBoolean()) Test.MORE_THAN else Test.LESS_THAN, limit) }
        else Condition(at, if (rng.nextInt(3) == 0) Test.IS_NOT else Test.IS, k.values.indices.random(rng))
    private fun words(c: Condition, k: Kind, lang: Lang): String {
        val name = lang.say(k.idn, k.en).lowercase(); val v = if (k.values.isEmpty()) lang.number(c.value) else k.values[c.value].let { lang.say(it.first, it.second) }
        return when (c.test) { Test.MORE_THAN -> lang.say("$name lebih dari $v", "$name more than $v"); Test.LESS_THAN -> lang.say("$name kurang dari $v", "$name less than $v"); Test.IS -> lang.say("$name: $v", "$name: $v"); Test.IS_NOT -> lang.say("$name bukan $v", "$name not $v") }
    }
}

/** Causes that lead back to where they began. */
object LoopMaker : Maker("loop", "log.causal_loop") {
    private class Loop(val names: List<Pair<String, String>>, val plus: String)
    /** One sign per arrow: + both move the same way, - they move in opposite ways. */
    private val LOOPS = listOf(
        Loop(listOf("lama antrean" to "waiting time", "jumlah keluhan" to "the number of complaints", "jumlah petugas" to "the number of staff"), "++-"),
        Loop(listOf("suhu ruangan" to "the room temperature", "angka di termometer" to "the reading of the thermometer", "daya pemanas" to "the power of the heater"), "+-+"),
        Loop(listOf("harga" to "the price", "penjualan" to "sales", "stok di gudang" to "stock in the store room"), "---"),
        Loop(listOf("jumlah pengguna" to "the number of users", "jumlah tulisan baru" to "the number of new posts", "minat orang untuk datang" to "the interest in coming back"), "+++"),
        Loop(listOf("kemacetan" to "traffic", "waktu tempuh" to "travel time", "minat memakai mobil" to "the wish to go by car"), "+-+"),
        Loop(listOf("keterampilan" to "skill", "hasil yang baik" to "good results", "semangat" to "motivation", "waktu latihan" to "practice time"), "++++"),
        Loop(listOf("kebisingan" to "noise", "konsentrasi" to "concentration", "jumlah kesalahan" to "the number of mistakes", "pekerjaan ulang" to "rework"), "--++"),
        Loop(listOf("beban kerja" to "the workload", "lembur" to "overtime", "kelelahan" to "tiredness", "kecepatan kerja" to "working speed"), "++--"),
        Loop(listOf("keausan mesin" to "wear of the machine", "jumlah kerusakan" to "the number of breakdowns", "waktu perawatan" to "maintenance time", "mutu pelumasan" to "the quality of lubrication"), "+++-"),
        Loop(listOf("kepercayaan" to "trust", "informasi yang dibagikan" to "shared information", "kejutan buruk" to "bad surprises", "pertengkaran" to "conflict", "jarak antarrekan" to "the distance between colleagues"), "+-++-"),
        Loop(listOf("tabungan" to "savings", "bunga yang diterima" to "the interest received", "uang yang tersisa" to "the money left over", "setoran bulanan" to "the monthly deposit"), "++++"),
        Loop(listOf("jumlah ikan" to "the number of fish", "hasil tangkapan" to "the catch", "jumlah perahu" to "the number of boats", "tekanan pada laut" to "pressure on the sea", "tempat bertelur" to "breeding places"), "+++-+"),
    )

    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val size = if (level <= 2) 3 else if (level <= 4) 4 else 5; val loop = LOOPS.filter { it.names.size == size }.random(rng); val turn = rng.nextInt(size)
        val names = List(size) { loop.names[(it + turn) % size].let { n -> lang.say(n.first, n.second) } }; val plus = List(size) { loop.plus[(it + turn) % size] == '+' }
        val links = names.indices.map { i ->
            val a = names[i]; val b = names[(i + 1) % size]; val up = level == 1 || rng.nextBoolean()
            if (plus[i]) { if (up) lang.say("Jika $a naik, $b ikut naik.", "When $a goes up, $b goes up too.") else lang.say("Jika $a turun, $b ikut turun.", "When $a goes down, $b goes down too.") }
            else if (up) lang.say("Jika $a naik, $b turun.", "When $a goes up, $b goes down.") else lang.say("Jika $a turun, $b naik.", "When $a goes down, $b goes up.")
        }
        val task = LoopTask(names, links, plus); val minus = plus.count { !it }
        return board(
            level, lang.say("Beri tanda pada setiap panah: + jika keduanya bergerak searah, \u2212 jika berlawanan. Lalu tentukan jenis lingkarannya.", "Give every arrow a sign: + if both move the same way, \u2212 if they move in opposite ways. Then name the loop."), LoopBoard.play(task), seconds = 30 + 8 * level,
            why = texts(lang.say("Ada $minus tanda minus, jumlah ${if (minus % 2 == 0) "genap" else "ganjil"}. Jadi lingkaran ini ${if (minus % 2 == 0) "menguatkan" else "menyeimbangkan"}.", "There ${if (minus == 1) "is 1 minus sign" else "are $minus minus signs"}, an ${if (minus % 2 == 0) "even" else "odd"} number. So the loop is ${if (minus % 2 == 0) "reinforcing" else "balancing"}.")),
        )
    }
}

/** A made-up way to join two letters, given as a table. */
object OperationMaker : Maker("operation", "log.new_system", ItemType.FIELDS) {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val n = listOf(3, 3, 4, 4, 5)[level - 1]; val names = (if (rng.nextBoolean()) "PQRST" else "KLMNO").take(n).map { "$it" }
        val even = rng.nextBoolean(); val neutral = if (rng.nextInt(3) > 0) rng.nextInt(n) else null
        var t: Array<IntArray>
        do {
            t = Array(n) { IntArray(n) { rng.nextInt(n) } }
            if (neutral != null) for (i in 0 until n) { t[neutral][i] = i; t[i][neutral] = i }
            for (i in 0 until n) for (j in 0 until i) t[i][j] = t[j][i]
            // One pair out of place is enough, and harder to see than many.
            if (!even) { val (i, j) = (0 until n).filter { it != neutral }.shuffled(rng); t[i][j] = (t[j][i] + 1 + rng.nextInt(n - 1)) % n }
        } while (symmetric(t) != even || neutral(t) != neutral)
        val yes = lang.say("Ya", "Yes"); val no = lang.say("Tidak", "No"); val none = lang.say("Tidak ada", "None"); val fields = ArrayList<Field>(); val key = LinkedHashMap<String, List<String>>()
        fields += Field("even", lang.say("Apakah a ∘ b selalu sama dengan b ∘ a?", "Is a ∘ b always the same as b ∘ a?"), FieldKind.CHOICE, listOf(yes, no)); key["even"] = listOf(if (even) yes else no)
        fields += Field("neutral", lang.say("Huruf mana yang tidak mengubah apa pun, dari kiri maupun kanan?", "Which letter changes nothing, from the left and from the right?"), FieldKind.CHOICE, names + none); key["neutral"] = listOf(neutral?.let { names[it] } ?: none)
        if (level >= 3) { val (a, b, c) = List(3) { rng.nextInt(n) }; fields += Field("value", "(${names[a]} ∘ ${names[b]}) ∘ ${names[c]} = ?", FieldKind.CHOICE, names); key["value"] = listOf(names[t[t[a][b]][c]]) }
        return Made(
            id, level, skill, type, ItemBody(stem = texts(lang.say("Baris menunjukkan huruf pertama, kolom huruf kedua. Contoh: ${names[0]} ∘ ${names[1]} = ${names[t[0][1]]}.", "The row is the first letter, the column the second. Example: ${names[0]} ∘ ${names[1]} = ${names[t[0][1]]}.")), response = Response.Fields(fields)), AnswerKey.Fields(key),
            shared = listOf(Block.Table(listOf("∘") + names, names.mapIndexed { i, a -> listOf(a) + t[i].map { names[it] } })), why = texts(fields.joinToString("\n") { "${it.label} ${key.getValue(it.id)[0]}" }),
            task = lang.say("Baca tabel operasi ∘ yang dibuat untuk soal ini.", "Read the table of the operation ∘, which was made up for this question."), seconds = 30 + 10 * level, guess = 1.0 / (2 * (n + 1)),
        )
    }
    internal fun symmetric(t: Array<IntArray>) = t.indices.all { i -> t.indices.all { j -> t[i][j] == t[j][i] } }
    internal fun neutral(t: Array<IntArray>): Int? = t.indices.firstOrNull { e -> t.indices.all { t[e][it] == it && t[it][e] == it } }
}
