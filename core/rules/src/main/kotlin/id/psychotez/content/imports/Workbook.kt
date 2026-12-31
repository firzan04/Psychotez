package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Label
import id.psychotez.content.model.Option
import id.psychotez.content.model.Response

/**
 * A workbook in 14 chapters: questions with one table or text per section, scenarios with four actions to rate,
 * blocks of statements to rank, and interview questions. Its chapters with plans for one person are never read.
 */
class WorkbookBank : BankReader {
    override val profileId = "sova-workbook"
    override val version = 1
    override val bankId = "sova"
    override val passes = 1

    private var privateWords: Set<String> = emptySet()
    override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = if (section.startsWith("3.") || section == "13.3") 3..3 else 5..5, privateWords = privateWords)

    private class Part(val code: String) {
        val all = ParsedSection(code)
        /** Printed number to the shared text that stood before it. */
        val shared = HashMap<String, String>()
        val stimuli = LinkedHashMap<String, MutableList<TextLine>>()
        val hint = ArrayList<TextLine>()
    }

    override fun sections(file: PageSource) = sequence {
        val hyphens = Hyphens(); val pages = HashMap<Int, PdfPage>()
        val parts = LinkedHashMap<String, Part>(); val explained = ParsedSection("explained"); val keys = HashMap<String, MutableSet<String>>()
        var mode = Mode.SKIP; var part: Part? = null; var open: MutableList<TextLine>? = null; var stimulus: String? = null; var owner = false
        for (n in 1..file.pageCount) {
            val page = file.page(n) ?: continue
            for (l in buildLines(page, MIN_Y, MAX_Y, 1, joinBroken = true)) {
                val t = l.text.trim()
                if (owner) privateWords = words(t)
                owner = t.endsWith(OWNER)
                hyphens.learn(l)
                val heading = if (l.bold && l.size > 9.5f) HEADING.find(t) else null
                if (heading != null || (l.bold && l.size > 9.5f)) {
                    val code = heading?.groupValues?.get(1)
                    part?.all?.lines?.add(l); part = null; open = null; stimulus = null
                    mode = when (code) {
                        in QUESTIONS -> { part = parts.getOrPut(code!!) { Part(code) }; Mode.ITEMS }
                        STATEMENTS -> { part = parts.getOrPut("6") { Part("6") }; Mode.ITEMS }
                        in KEYS -> Mode.KEYS
                        in EXPLANATIONS -> Mode.HINT
                        else -> if (t.startsWith("Lampiran E ")) Mode.KEYS else Mode.SKIP
                    }
                    if (part != null) pages[n] = page
                    continue
                }
                when (mode) {
                    Mode.ITEMS -> {
                        val now = part!!; now.all.lines += l; pages[n] = page
                        val m = if (l.bold) ITEM.find(l.text) else null
                        when {
                            m != null -> {
                                val id = m.groupValues[1].substringAfterLast(' ')
                                val q = RawQuestion(id, now.code, null, arrayListOf(l))
                                if (now.all.items.putIfAbsent(id, q) != null) now.all.repeated += q
                                stimulus?.let { now.shared[id] = it }
                                open = q.lines
                            }
                            l.bold && SUBHEADING.containsMatchIn(t) -> open = null
                            l.bold && READING.matches(t) -> { stimulus = "${now.code}.${t.substringAfter(' ')}"; open = now.stimuli.getOrPut(stimulus) { ArrayList() } }
                            t.startsWith(SCALE_HINT) -> now.hint += l
                            open != null -> open += l
                            now.code in SHARED && now.all.items.isEmpty() -> { stimulus = now.code; open = now.stimuli.getOrPut(now.code) { ArrayList() }; open += l }
                            now.all.items.isEmpty() -> now.hint += l
                            else -> now.all.orphans += l
                        }
                    }
                    Mode.KEYS -> for (m in KEY.findAll(t)) keys.getOrPut(m.groupValues[1]) { LinkedHashSet() } += m.groupValues[2].let { SHORT[it] ?: it }
                    Mode.HINT -> {
                        explained.lines += l
                        val m = if (l.bold) EXPLAINED.find(l.text) else null
                        if (m != null) {
                            open = RawQuestion(m.groupValues[1], "", null, arrayListOf(l)).also { explained.keys[m.groupValues[1]] = it }.lines
                            keys.getOrPut(m.groupValues[1]) { LinkedHashSet() } += m.groupValues[2]
                        } else if (l.bold && SUBHEADING.containsMatchIn(t)) open = null
                        else if (open != null && open.last().let { it.page == n && it.y - l.y > END_GAP }) open = null
                        else open?.add(l)
                    }
                    else -> Unit
                }
            }
        }
        requireEnough(parts.values.sumOf { it.all.items.size }, EXPECTED)
        val pool = FigurePool(); val explaining = RichReader(hyphens, explained.lines)
        for (p in parts.values) {
            val reader = QuestionReader(p.all, hyphens, MIN_Y, MAX_Y, 1, pool) { pages.getValue(it) }
            val stimuli = p.stimuli.map { (id, lines) ->
                val table = p.code.startsWith("2.")
                // A passage stands in a frame, which is no drawing.
                val blocks = if (table) reader.read(RawQuestion(id, p.code, null, lines), 0, withOptions = false).stem else reader.rich.paragraphs(lines.map { Piece(it) })
                StimulusDraft(id, if (p.code in ENGLISH) "en" else "id", blocks, lines[0].page)
            }
            val items = p.all.items.values.mapIndexed { i, q ->
                val found = keys[q.printedId].orEmpty()
                val printed = explained.keys[q.printedId]
                val body = body(p.code, q, reader)
                Draft(
                    ItemDraft(
                        printedId = q.printedId, sectionCode = p.code, lang = if (p.code in ENGLISH) "en" else "id", body = body,
                        key = if (found.size == 1) key(found.first(), body.response) else null, keyOrigin = if (found.size == 1) "PRINTED" else null,
                        explanation = printed?.let { e -> explaining.paragraphs(e.lines.mapIndexed { n, l -> if (n == 0) Piece(l, EXPLAINED.find(l.text)!!.value.length) else Piece(l) }).withoutFractions() }.orEmpty(),
                        stimulusId = p.shared[q.printedId], stimulusOrdinal = if (q.printedId in p.shared) i + 1 else null,
                        page = q.lines[0].page, keyPage = printed?.lines?.get(0)?.page,
                    ),
                    emptyMap(), if (found.size > 1) setOf(IssueCode.KEY_MISMATCH) else emptySet(),
                )
            }
            yield(SectionDrafts(p.code, items, stimuli, hint = if (p.hint.isEmpty()) emptyList() else explaining.paragraphs(p.hint.map { Piece(it) }), orphans = p.all.orphans.size, repeated = p.all.repeated.map { it.printedId }))
        }
    }

    private fun body(code: String, q: RawQuestion, reader: QuestionReader): ItemBody {
        val skip = ITEM.find(q.lines[0].text)!!.value.length
        fun cut(pieces: List<Piece>) = pieces.mapNotNull { p -> if (p.line !== q.lines[0] || p.from >= skip) p else if (p.to <= skip) null else Piece(p.line, skip, p.to) }
        fun text(pieces: List<Piece>) = reader.rich.paragraphs(pieces, paragraphs = false, skipBold = true)
        return when {
            code in PROMPTS -> ItemBody(stem = text(cut(q.lines.map { Piece(it) })), response = Response.Free(PROMPT_SECONDS))
            code == "6" -> {
                val rows = q.lines.drop(1)
                ItemBody(stem = text(cut(listOf(Piece(q.lines[0])))), response = Response.Matrix(
                    rows.mapIndexed { i, l -> Option((i + 1).toString(), text(listOf(Piece(l, l.chars.indexOfFirst { Character.isLetterOrDigit(it.u) })))) },
                    (1..rows.size).map { Label(it.toString(), it.toString()) }, columnsUnique = true,
                ))
            }
            code in SCENARIOS -> {
                val (stem, rows) = splitAt(q.lines, Labels.ROMAN)
                ItemBody(stem = text(cut(stem)), response = Response.Matrix(rows.mapIndexed { i, r -> Option(Labels.ROMAN[i].trim('(', ')'), text(r)) }, (1..5).map { Label(it.toString(), it.toString()) }))
            }
            else -> {
                val (stem, options) = splitAt(q.lines, Labels.CAPITAL)
                val signs = code in SIGNS
                val rows = if (signs) stem.drop(1).map { signGroups(it.chars) } else emptyList()
                val blocks: List<Block> = when {
                    !signs -> text(cut(stem))
                    rows.isNotEmpty() && rows.any { it != null } -> cut(stem).filterIndexed { i, _ -> i == 0 || rows[i - 1] == null }.let { listOf(signText(it)) } + Block.Table(emptyList(), rows.filterNotNull())
                    else -> listOf(signText(cut(stem)))
                }
                ItemBody(stem = blocks, response = Response.Choice(options.mapIndexed { i, o -> Option(('A' + i).toString(), if (signs) listOf(signText(o)) else text(o)) }))
            }
        }
    }

    /** A fraction falls apart into three lines. The sentence that holds it goes, and the next one starts the text. */
    private fun List<Block.Text>.withoutFractions(): List<Block.Text> {
        val at = indexOfLast { b -> b.runs.any { it.s and BLANK != 0 } }
        if (at < 0) return this
        val rest = this[at].plain.substringAfter(". ", "")
        return (if (rest.isEmpty()) emptyList() else listOf(textBlock(rest))) + drop(at + 1)
    }

    private fun words(name: String) = name.split(Regex("[^\\p{L}]+")).filter { it.length > 3 }.map { it.lowercase() }.toSet()

    private fun key(printed: String, response: Response): AnswerKey? = when (response) {
        is Response.Matrix -> printed.split('/').takeIf { it.size == response.rows.size }?.let { v -> AnswerKey.Ratings(response.rows.mapIndexed { i, r -> r.id to v[i].toInt() }.toMap()) }
        is Response.Choice -> if (printed.length == 1) AnswerKey.Choice(listOf(printed)) else response.options.find { it.blocks.plainText() == printed }?.let { AnswerKey.Choice(listOf(it.id)) }
        else -> null
    }

    private companion object {
        /** The footer names the owner of the book. */
        const val MIN_Y = 45f
        const val MAX_Y = 800f
        const val EXPECTED = 400
        /** A gap as high as two lines ends the explanation. */
        const val END_GAP = 24f
        const val PROMPT_SECONDS = 120
        const val STATEMENTS = "6.4"
        const val SCALE_HINT = "Nilai tiap tindakan"
        /** The next line of the cover names the person for whom the book was written. */
        const val OWNER = "Disusun khusus untuk"
        val HEADING = Regex("^(\\d+\\.\\d+) ")
        val SUBHEADING = Regex("^\\d+\\.\\d+\\.\\d+ ")
        val READING = Regex("^Bacaan V\\d+$")
        val ITEM = Regex("^(Q\\d+|W\\d+|Blok P\\d+)\\.\\s+")
        private const val VALUE = "[1-5](?:/[1-5]){3}|True|False|Cannot Say|CS|[A-FT]"
        val KEY = Regex("(Q\\d+):?\\s+($VALUE)(?=\\s|$)")
        val EXPLAINED = Regex("^(Q\\d+) — (?:Jawaban )?($VALUE)\\.\\s*")
        val SHORT = mapOf("T" to "True", "F" to "False", "CS" to "Cannot Say")
        val SCENARIOS = setOf("5.2", "5.3", "5.4", "5.5", "5.6")
        val PROMPTS = setOf("7.5", "10.4")
        val SIGNS = setOf("4.2", "4.3", "4.4", "13.4")
        val SHARED = (2..8).map { "2.$it" }.toSet() + (2..13).map { "3.$it" }
        val QUESTIONS = SHARED + "2.9" + SIGNS + SCENARIOS + PROMPTS + (2..7).map { "8.$it" } + "13.2" + "13.3"
        val ENGLISH = SCENARIOS + PROMPTS + (2..13).map { "3.$it" } + (2..7).map { "8.$it" } + "13.3"
        val KEYS = setOf("2.10", "3.14", "4.5", "5.7", "8.8", "13.5")
        val EXPLANATIONS = setOf("2.11", "3.15", "4.6", "5.8", "8.9", "13.6")
    }
}
