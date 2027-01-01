package id.psychotez.content.imports

import java.text.Normalizer
import kotlin.math.abs

// ---- what the native layer returns for one page (PDF points, origin bottom-left) ----
class PdfChar(val u: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val ox: Float, val oy: Float,
              val size: Float, val font: String, val generated: Boolean, val color: Int = 0) {
    val visible get() = !generated && u != 32
    val bold get() = "BX" in font || "Bold" in font
}
/** [types]: 0 line, 1 point of a curve, 2 move, plus 4 when the figure closes there. Colours are RRGGBB, or -1 for none. */
class PdfPath(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val fill: Int = -1, val stroke: Int = -1, val width: Float = 0f, val dash: Float = 0f, val gap: Float = 0f,
              val types: ByteArray = ByteArray(0), val points: FloatArray = FloatArray(0)) {
    val isRule get() = y1 - y0 <= 1.2f
}
class PdfImage(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val pixelWidth: Int, val pixelHeight: Int)
class PdfPage(val number: Int, val width: Float, val chars: List<PdfChar>, val paths: List<PdfPath>, val height: Float = 842f, val images: List<PdfImage> = emptyList())

/** @property blanks the lines on which the reader has to fill in a word */
class TextLine(val page: Int, val col: Int, val y: Float, val chars: List<PdfChar>, val text: String, val blanks: List<PdfPath> = emptyList()) {
    private val head = chars.first { it.visible }
    val bold = head.bold
    val size = head.size
    val x0 = chars.filter { it.visible }.minOf { it.x0 }
    val x1 = chars.filter { it.visible }.maxOf { it.x1 }
    /** Where the line begins, be it with a blank. */
    val from = minOf(x0, blanks.minOfOrNull { it.x0 } ?: x0)
    /** Baseline of the highest line, because a word cut at a line end joins two lines into one. */
    val top = chars.filter { it.visible }.maxOf { it.oy }
}

const val SOFT = '\u0002'                 // PDFium's mark for a hyphen at a line end
private val BLANK_WIDTH = 8f..60f
private val OPTION_ROW = Regex("^\\([A-I]\\)")

/** A square root sign hangs from its bar. Puts it on the line of the number below the bar and sets brackets around a longer term. */
private fun withRoots(page: PdfPage): Pair<List<PdfChar>, Set<PdfPath>> {
    val chars = ArrayList(page.chars); val bars = HashSet<PdfPath>()
    for (root in page.chars.filter { it.u == ROOT }) {
        val bar = page.paths.filter { it.isRule && abs(it.x0 - root.x1) < 1.5f && abs(it.y0 - root.y1) < 3 }.minByOrNull { abs(it.y0 - root.y1) } ?: continue
        bars += bar
        val under = chars.filter { it.visible && it !== root && it.x0 >= bar.x0 - 1 && it.x1 <= bar.x1 + 1 && it.y1 <= bar.y1 + 1 && it.y0 >= bar.y0 - 14 }
        if (under.isEmpty()) continue
        val line = under.minBy { it.x0 }
        chars[chars.indexOf(root)] = root.run { PdfChar(u, x0, y0, x1, y1, ox, line.oy, line.size, font, generated, color) }
        if (under.any { !Character.isLetterOrDigit(it.u) && it.u != '.'.code }) {
            fun bracket(u: Char, x: Float) = PdfChar(u.code, x, line.y0, x, line.y1, x, line.oy, line.size, line.font, false, line.color)
            chars.add(chars.indexOf(under.first { it === under.minBy { c -> chars.indexOf(c) } }), bracket('(', line.x0))
            chars.add(chars.indexOf(under.maxBy { c -> chars.indexOf(c) }) + 1, bracket(')', under.maxOf { it.x1 }))
        }
    }
    return chars to bars
}
private const val ROOT = 0x221A

/** TeX sets an accent as a letter of its own over the next one. */
private val ACCENTS = mapOf(0x60 to '\u0300', 0xB4 to '\u0301', 0x2C6 to '\u0302', 0x2DC to '\u0303', 0xA8 to '\u0308', 0x2C7 to '\u030C')
private fun withAccents(chars: List<PdfChar>): List<PdfChar> {
    if (chars.none { it.u in ACCENTS }) return chars
    val out = ArrayList<PdfChar>(chars.size); var i = 0
    while (i < chars.size) {
        val c = chars[i]; val accent = ACCENTS[c.u]; val letter = chars.getOrNull(i + 1)
        val whole = if (accent == null || letter == null || !Character.isLetter(letter.u) || c.x0 < letter.x0 - 1 || c.x1 > letter.x1 + 1) "" else Normalizer.normalize(String(Character.toChars(letter.u)) + accent, Normalizer.Form.NFC)
        if (whole.length == 1) { out += letter!!.run { PdfChar(whole[0].code, x0, y0, x1, y1, ox, oy, size, font, generated, color) }; i += 2 } else { out += c; i++ }
    }
    return out
}

/** Whether the letter [c] stands behind this blank. In a word cut at the line end one line of text goes over two printed ones. */
internal fun PdfPath.before(c: PdfChar) = c.visible && c.oy < y0 + ROW && (c.ox > x0 || c.oy < y0 - ROW)
/** Two letters this far apart in height stand on two lines. */
private const val ROW = 6f

/**
 * Rule 1: keep PDFium's order, its generated spaces and its line breaks. Never re-sort by x.
 * @param joinBroken puts pieces together again that stand side by side, where PDFium breaks a line at a raised number
 */
fun buildLines(page: PdfPage, minY: Float, maxY: Float, columns: Int, joinBroken: Boolean = false): List<TextLine> {
    val (pageChars, bars) = withRoots(page)
    val upright = page.paths.filter { it.x1 - it.x0 <= 1.2f && it.y1 - it.y0 > 4 }
    // A line that ends at an upright one is the edge of a box.
    val blanks = page.paths.filter { b -> b.isRule && (b.x1 - b.x0) in BLANK_WIDTH && b !in bars && upright.none { (abs(it.x0 - b.x0) < 2 || abs(it.x1 - b.x1) < 2) && it.y0 < b.y1 + 1 && it.y1 > b.y0 - 1 } }
    val parts = ArrayList<MutableList<PdfChar>>(); var cur = ArrayList<PdfChar>()
    fun end() {
        if (cur.isEmpty()) return
        val before = parts.lastOrNull()?.lastOrNull { it.visible }; val first = cur.firstOrNull { it.visible }
        if (joinBroken && before != null && first != null && abs(before.oy - first.oy) <= 6 && first.x0 - before.x1 in -1f..20f) {
            if (first.x0 - before.x1 > first.size * 0.2f) parts.last() += PdfChar(' '.code, before.x1, first.y0, first.x0, first.y1, before.x1, first.oy, first.size, first.font, generated = true)
            parts.last() += cur
        } else parts += cur
        cur = ArrayList()
    }
    for (c in withAccents(pageChars)) {
        if (c.u == 13 || c.u == 10) { end(); continue }
        // A word cut at the end of a page runs on into the page number, because PDFium ends no line there.
        if (c.visible && (c.oy < minY || c.oy > maxY)) continue
        // PDFium also forgets to break a line now and then. Only a word cut at the line end may go on lower down.
        if (joinBroken && c.visible) cur.lastOrNull { it.visible || it.u == SOFT.code }?.let { if (it.u != SOFT.code && abs(it.oy - c.oy) > 8) { parts += cur; cur = ArrayList() } }
        cur.add(c)
    }
    end()
    return parts.mapNotNull { cs ->
        val vis = cs.filter { it.visible }
        if (vis.isEmpty()) return@mapNotNull null
        val size = vis.maxOf { it.size }
        val y = vis.filter { it.size > size * 0.8f }.map { it.oy }.sorted().let { it[it.size / 2] }
        if (y > maxY || y < minY) return@mapNotNull null
        val x0 = vis.minOf { it.x0 }; val x1 = vis.maxOf { it.x1 }
        val optionRow = OPTION_ROW.containsMatchIn(String(vis.take(3).map { it.u.toChar() }.toCharArray()))   // figure grids sit on option rows
        // A word cut at the line end joins two printed lines, and a blank can stand in each of them.
        val rows = if (cs.none { it.u == SOFT.code }) listOf(y) else vis.filter { it.size > size * 0.8f }.map { it.oy }.fold(ArrayList()) { all, oy -> if (all.none { abs(it - oy) < ROW }) all += oy; all }
        val own = if (optionRow || vis.size < 3) emptyList() else blanks.filter { b -> rows.any { abs(b.y0 - it) <= 3f } && b.x0 <= x1 + 12 && b.x1 >= x0 - 12 }.sortedWith(compareBy({ b -> -rows.minBy { abs(it - b.y0) } }, { it.x0 }))
        val sb = StringBuilder(); var next = 0
        for (c in cs) {
            while (next < own.size && own[next].before(c)) { sb.append(" ____ "); next++ }
            sb.appendCodePoint(if (c.u == 0x02C6) '^'.code else c.u)
        }
        repeat(own.size - next) { sb.append(" ____ ") }
        TextLine(page.number, if (columns == 1 || (x0 + x1) / 2 < page.width / 2) 0 else 1, y, cs, sb.toString(), own)
    }
}

/** Rule 2: a hyphen at a line end is dropped unless the file itself writes the word with one. */
class Hyphens(private val keep: Set<String> = KEEP) {
    private val joined = HashSet<String>(); private val hyphened = HashSet<String>()
    /** Every line of the file passes here once, before the first word is joined. */
    fun learn(l: TextLine) {
        for (m in WORD.findAll(l.text)) {
            val end = m.range.last + 1
            if (end < l.text.length && l.text[end] == SOFT) continue
            (if ('-' in m.value) hyphened else joined) += m.value.lowercase()
        }
    }
    /** In a row of short answers a word can be cut in the middle of a line. */
    private fun atSoftHyphens(line: String): List<String> = line.split(SOFT).let { parts -> parts.mapIndexed { i, s -> if (i < parts.lastIndex) s + SOFT else s }.filter { it.isNotBlank() } }

    fun join(lines: List<String>): String {
        val sb = StringBuilder()
        for (raw in lines.flatMap(::atSoftHyphens)) {
            val s = raw.trim()
            if (sb.isNotEmpty() && sb.last() == SOFT) {
                sb.setLength(sb.length - 1)
                val a = sb.takeLastWhile { it.isLetter() || it == '-' }.toString().lowercase()
                val b = s.takeWhile { it.isLetter() || it == '-' }.lowercase()
                if (needsHyphen(a, b)) sb.append('-')
            } else if (sb.isNotEmpty()) sb.append(' ')
            sb.append(s)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }
    fun needsHyphen(a: String, b: String): Boolean = when {
        a.isEmpty() || b.isEmpty() -> false
        "$a-$b" in hyphened || "$a-$b" in keep -> true
        a + b in joined -> false
        else -> a.length >= 3 && (a.endsWith(b) || b.startsWith(a))     // reduplication: benar-benar
    }
    private companion object {
        val WORD = Regex("[A-Za-z]+(?:-[A-Za-z]+)*")
        val KEEP = setOf("bolak-balik", "odd-numbered", "kiri-kanannya", "lower-right", "timur-barat")
    }
}

// ---- Rule 3: one state machine for all four LaTeX banks ----
enum class Mode { SKIP, INTRO, HINT, INSTRUCTION, ITEMS, GRID, KEYS }
class Marker(val regex: Regex, val minSize: Float = 0f, val section: Boolean = false, val level: Boolean = false, val next: (Mode) -> Mode)
class BankProfile(
    val id: String, val version: Int, val bankId: String, val columns: Int, val minY: Float, val maxY: Float,
    val markers: List<Marker>, val itemId: Regex, val idHasSection: Boolean, val expected: Int,
    val fixedSection: Map<String, String> = emptyMap(), val firstPage: Int = 1, val joinBroken: Boolean = false,
)
fun BankProfile.lines(page: PdfPage) = buildLines(page, minY, maxY, columns, joinBroken)
class RawQuestion(val printedId: String, val section: String, val level: Int?, val lines: MutableList<TextLine>)

/** Questions, keys and texts under one heading. [lines] holds every line in reading order and the headings between them, for finding the edges of a question. */
class ParsedSection(val code: String) {
    val items = LinkedHashMap<String, RawQuestion>(); val keys = LinkedHashMap<String, RawQuestion>()
    val repeated = ArrayList<RawQuestion>(); val orphans = ArrayList<TextLine>()
    val intro = ArrayList<TextLine>(); val hint = ArrayList<TextLine>(); val grid = ArrayList<String>(); val lines = ArrayList<TextLine>()
}

/** Takes the lines of a file one by one and hands over each section when the next one begins, so that a thick book needs little memory. */
class BankParser(private val p: BankProfile, private val onSection: (ParsedSection) -> Unit) {
    private var mode = Mode.SKIP; private var section: ParsedSection? = null; private var level: Int? = null; private var cur: RawQuestion? = null

    fun feed(l: TextLine) {
        if (l.page < p.firstPage) return
        val t = l.text.trim()
        if (l.bold) {
            val hit = p.markers.firstOrNull { l.size >= it.minSize && it.regex.containsMatchIn(t) }
            if (hit != null && (section != null || hit.section)) {
                val g = hit.regex.find(t)!!.groupValues.getOrNull(1).orEmpty()
                if (hit.section) {
                    val code = p.fixedSection[t.substringBefore(' ')] ?: g
                    if (code != section?.code) { section?.let { it.lines += l; onSection(it) }; section = ParsedSection(code) }
                    level = null
                }
                if (hit.level) level = g.toInt()
                mode = hit.next(mode); cur = null
                section!!.lines += l
                if (mode == Mode.HINT) section!!.hint += l
                if (mode == Mode.INSTRUCTION) section!!.intro += l
                return
            }
        }
        val sec = section ?: return
        if (mode != Mode.SKIP) sec.lines += l
        when (mode) {
            Mode.SKIP, Mode.INTRO -> return
            Mode.HINT -> { sec.hint += l; return }
            Mode.INSTRUCTION -> { sec.intro += l; return }
            Mode.GRID -> { sec.grid += t; return }
            else -> Unit
        }
        val m = if (l.bold) p.itemId.find(l.text) else null
        val now = cur
        if (m != null) {
            val printed = m.groupValues[1]
            val id = when {
                printed.startsWith(OPEN) -> "${sec.code}.${printed.substring(OPEN.length)}"
                p.idHasSection -> printed
                else -> "${sec.code}.${printed[0]}${printed.drop(1).padStart(2, '0')}"
            }
            val q = RawQuestion(id, sec.code, level, arrayListOf(l))
            cur = q
            val target = if (mode == Mode.ITEMS) sec.items else sec.keys
            if (target.putIfAbsent(id, q) != null) sec.repeated += q
        } else if (now != null) now.lines += l else sec.orphans += l
    }

    fun finish() { section?.let(onSection); section = null }

    /** No section is open. */
    val idle get() = section == null
    /** The page on which the open section begins. */
    val firstPage: Int? get() = section?.lines?.firstOrNull()?.page
}

/** A stretch of characters of one line. */
class Piece(val line: TextLine, val from: Int = 0, val to: Int = line.chars.size) {
    val chars get() = line.chars.subList(from, to)
}

/** Rule 4: options start at a bold "(A)". Returns stem and options; labels must run A, B, C… */
class SplitQuestion(val stem: List<Piece>, val options: LinkedHashMap<Char, MutableList<Piece>>)
fun splitOptions(lines: List<TextLine>): SplitQuestion {
    fun run(needBold: Boolean): SplitQuestion {
        val stem = ArrayList<Piece>(); val opts = LinkedHashMap<Char, MutableList<Piece>>(); var cur: MutableList<Piece> = stem
        for (l in lines) {
            if (l.blanks.isNotEmpty()) { cur += Piece(l); continue }
            var start = 0; var i = 0; val cs = l.chars
            fun end(at: Int) { if (cs.subList(start, at).any { it.visible }) cur += Piece(l, start, at) }
            while (i < cs.size) {
                val label = if (i + 2 < cs.size && cs[i].u == '('.code && cs[i + 2].u == ')'.code) cs[i + 1].u.toChar() else ' '
                if (label == 'A' + opts.size && label <= 'I' && (!needBold || cs[i + 1].bold)) {
                    end(i); cur = ArrayList(); opts[label] = cur; i += 3; start = i
                } else i++
            }
            end(cs.size)
        }
        return SplitQuestion(stem, opts)
    }
    val bold = run(true)
    return if (bold.options.size >= 2) bold else run(false)
}

/** A table cell is plain text, so a power is written with the small numbers of Unicode. */
private val RAISED = "0123456789+-\u2212()nxkab".zip("\u2070\u00B9\u00B2\u00B3\u2074\u2075\u2076\u2077\u2078\u2079\u207A\u207B\u207B\u207D\u207E\u207F\u02E3\u1D4F\u1D43\u1D47").toMap()

/** Rule 5: a table hangs on the single rule under its header. Columns are x-ranges separated by 6 pt or more. */
class ParsedTable(val header: List<String>, val rows: List<List<String>>, val lines: Set<TextLine>, val rule: PdfPath) {
    val top = lines.maxOf { it.y }
    val bottom = lines.minOf { it.y }
}
/** [lines] and [rules] belong to one column of one page. */
fun findTables(lines: List<TextLine>, rules: List<PdfPath>): List<ParsedTable> {
    val out = ArrayList<ParsedTable>(); val sorted = rules.filter { it.x1 - it.x0 >= 30 }.sortedByDescending { it.y0 }
    for ((n, r) in sorted.withIndex()) {
        fun inside(l: TextLine) = l.x0 >= r.x0 - 1.5f && l.x1 <= r.x1 + 1.5f
        val head = lines.filter { it.y - r.y0 > 0 && it.y - r.y0 <= 13 && inside(it) }
        // The next rule belongs to the next table, unless it closes the box around this one.
        val floor = sorted.getOrNull(n + 1)?.let { if (abs(it.x0 - r.x0) < 1 && abs(it.x1 - r.x1) < 1 && r.y0 - it.y0 < 14) it.y0 else it.y0 + 13 } ?: -1f
        val body = ArrayList<MutableList<TextLine>>()
        for (l in lines.filter { it.y < r.y0 }.sortedByDescending { it.y }) {
            if (l.chars.take(3).any { it.u == '('.code && it.bold } || !inside(l) || l.y <= floor) break
            val prev = body.lastOrNull()
            if (prev != null && abs(prev[0].y - l.y) < 2.5f) { prev += l; continue }
            if (prev != null && prev[0].y - l.y > 14) break
            body += arrayListOf(l)
        }
        if (head.isEmpty() || body.isEmpty()) continue
        val all = listOf(head) + body
        val cols = ArrayList<FloatArray>()
        for (c in all.flatten().flatMap { it.chars }.filter { it.visible }.sortedBy { it.x0 }) {
            val last = cols.lastOrNull()
            if (last != null && c.x0 - last[1] < 6f) last[1] = maxOf(last[1], c.x1) else cols += floatArrayOf(c.x0, c.x1)
        }
        fun cells(ls: List<TextLine>): List<String> {
            val size = ls.maxOf { it.size }
            fun raised(c: PdfChar) = c.visible && c.size <= size * 0.8f && c.oy >= ls[0].y + 1.5f
            return cols.map { (a, b) ->
                ls.flatMap { it.chars }.filter { it.ox >= a - 1.5f && it.ox <= b + 1.5f && it.u >= 32 }.sortedBy { it.ox }
                    .joinToString("") { if (raised(it)) RAISED[it.u.toChar()]?.toString() ?: "^${it.u.toChar()}" else String(Character.toChars(it.u)) }.replace(Regex("\\s+"), " ").trim()
            }
        }
        val rows = ArrayList<List<String>>()
        for (b in body) {
            val c = cells(b)
            if (rows.isNotEmpty() && c[0].isEmpty()) rows[rows.size - 1] = rows.last().zip(c) { x, y -> "$x $y".trim() } else rows += c
        }
        out += ParsedTable(cells(head), rows, all.flatten().toSet(), r)
    }
    return out
}

/** Rule 6: group drawings into horizontal bands; a band level with option labels belongs to the options. [lines] share a column. */
fun assignFigures(lines: List<TextLine>, drawings: List<PdfPath>): Map<Char?, List<PdfPath>> {
    val labels = lines.flatMap { l -> l.chars.windowed(3).filter { (a, b, c) -> a.u == '('.code && c.u == ')'.code && b.bold && b.u in 'A'.code..'E'.code }.map { Triple(it[1].u.toChar(), it[0].x0, l.y) } }
    class Band(var lo: Float, val hi: Float, val items: MutableList<PdfPath>)
    val bands = ArrayList<Band>()
    for (d in drawings.sortedByDescending { it.y1 }) {
        val b = bands.lastOrNull()
        if (b != null && d.y1 >= b.lo - 0.5f) { b.lo = minOf(b.lo, d.y0); b.items += d } else bands += Band(d.y0, d.y1, arrayListOf(d))
    }
    val out = LinkedHashMap<Char?, MutableList<PdfPath>>()
    for (b in bands) {
        val row = labels.filter { it.third in (b.lo - 6)..(b.hi + 1) }
        for (d in b.items) out.getOrPut(row.filter { it.second <= (d.x0 + d.x1) / 2 }.maxByOrNull { it.second }?.first) { ArrayList() } += d
    }
    return out
}

/** Identity of a question: wording, options in any order, the right option, and every figure. */
fun contentHash(stem: String, options: Map<String, String>, correct: List<String>, figures: Map<String, String>): String {
    fun n(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC).replace(Regex("\\s+"), " ").trim()
    fun opt(id: String) = n(options[id].orEmpty()) + "\u001F" + figures["opt:$id"].orEmpty()
    val parts = listOf(n(stem), figures["stem"].orEmpty()) + options.keys.map(::opt).sorted() + "=" + correct.map { if (it in options) opt(it) else n(it) }.sorted()
    return sha256(parts.joinToString("\u001E"))
}

// ---- profiles ----
private val CHAPTER = Marker(Regex("^(CHAPTER|BAB) \\d")) { Mode.SKIP }
private val KEYS = Marker(Regex("^Kunci dan pembahasan")) { Mode.KEYS }
val FAMILY_51 = BankProfile(
    id = "latex-family", version = 1, bankId = "b51", columns = 2, minY = 0f, maxY = 800f,
    markers = listOf(
        Marker(Regex("^\\d\\.\\d{1,2} Keluarga (\\d+) — "), minSize = 9.5f, section = true) { Mode.INTRO }, CHAPTER,
        Marker(Regex("^Petunjuk\\.")) { Mode.HINT }, Marker(Regex("^Instruction \\(as it")) { Mode.INSTRUCTION },
        Marker(Regex("^Soal$")) { Mode.ITEMS }, KEYS,
    ), itemId = Regex("^(\\d{1,2}\\.\\d{3})\\s"), idHasSection = true, expected = 7250,
)
/** Heads one of the exercises without options in the last chapter: "Latihan T1 — …". */
private const val OPEN = "Latihan "
val NEXT_GEN = BankProfile(
    "latex-family", 1, "ugb", 2, 0f, 800f,
    listOf(Marker(Regex("^Latihan Terbuka"), minSize = 9.5f, section = true) { Mode.ITEMS }) + FAMILY_51.markers,
    Regex("^(\\d{1,2}\\.\\d{3}|Latihan T\\d)\\s"), true, 2145, fixedSection = mapOf("Latihan" to "C7"),
)
val ADU_JUARA = BankProfile(
    "latex-level", 1, "adu", 2, 0f, 800f,
    listOf(Marker(Regex("^\\d\\.\\d{1,2} Jenis (\\d+) — "), 9.5f, section = true) { Mode.INTRO }, CHAPTER,
        Marker(Regex("^Perintah baku\\.")) { Mode.INSTRUCTION }, Marker(Regex("^Petunjuk\\.")) { Mode.HINT }, Marker(Regex("^Taraf kesukaran\\.")) { Mode.INTRO },
        Marker(Regex("^Taraf (\\d) — "), level = true) { Mode.ITEMS }, KEYS),
    Regex("^(\\d{1,2}\\.\\d\\.\\d{3})\\s"), true, 1980,
)
val MOCK_UP = BankProfile(
    "latex-package", 2, "iqs", 2, 0f, 800f,
    listOf(Marker(Regex("^\\d\\.\\d Paket (\\d[ABC])\\b"), section = true) { Mode.INTRO },
        Marker(Regex("^8\\.4 Latihan GRE"), section = true) { Mode.ITEMS }, Marker(Regex("^8\\.8 Kunci")) { Mode.KEYS },
        Marker(Regex("^8\\.9 ")) { Mode.SKIP }, CHAPTER,
        Marker(Regex("^8\\.[567] Latihan")) { Mode.ITEMS }, Marker(Regex("^(GRE|GMAT) (Verbal|Quantitative|Data) ")) { it },
        Marker(Regex("^Kunci dan pembahasan Paket")) { Mode.GRID },
        Marker(Regex("^Bagian [ABCD] — ")) { if (it == Mode.INTRO || it == Mode.ITEMS) Mode.ITEMS else Mode.KEYS }),
    Regex("^([ABCDGM]\\d{1,2})\\s"), false, 1264, fixedSection = mapOf("8.4" to "X"), firstPage = 5, joinBroken = true,
)
