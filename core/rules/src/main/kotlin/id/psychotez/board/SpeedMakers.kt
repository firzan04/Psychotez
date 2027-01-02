package id.psychotez.board

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemType
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import kotlin.random.Random
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Codes to compare. Signs that look alike in the font never appear: 0 and O, 1 and l and I, 5 and S, 8 and B, 2 and Z, 6 and G, U and V. */
internal object Codes {
    const val LETTERS = "ACEFHJKLMNPRTVWXY"; const val DIGITS = "234679"; private const val SIGNS = "#%&@+*=?/<>$"
    fun code(rng: Random, level: Int): String {
        val length = LENGTH[level - 1].random(rng); val pool = when (rng.nextInt(if (level <= 1) 2 else 4)) { 0 -> LETTERS + DIGITS; 1 -> LETTERS; 2 -> LETTERS + DIGITS + SIGNS; else -> DIGITS + LETTERS.take(6) }
        return String(CharArray(length) { pool.random(rng) })
    }
    /** One sign changed, two neighbours swapped, or one sign missing. */
    fun spoiled(rng: Random, code: String): String {
        while (true) {
            val at = rng.nextInt(code.length)
            val other = when (rng.nextInt(5)) {
                0 -> code.removeRange(at, at + 1)
                1, 2 -> if (at + 1 < code.length) StringBuilder(code).also { it[at] = code[at + 1]; it[at + 1] = code[at] }.toString() else code
                else -> StringBuilder(code).also { b -> b[at] = (if (code[at].isDigit()) DIGITS else if (code[at].isLetter()) LETTERS else SIGNS).random(rng) }.toString()
            }
            if (other != code) return other
        }
    }
    private val LENGTH = listOf(4..5, 6..7, 8..8, 9..10, 11..12)
}

private fun codes(vararg codes: String) = drawn("codes", codes.joinToString("; ") { it.toList().joinToString(" ") }) { putJsonArray("codes") { codes.forEach { add(JsonPrimitive(it)) } } }

/** Same or different. */
object CompareMaker : Maker("compare", "spd.compare", ItemType.SINGLE_CHOICE) {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val code = Codes.code(rng, level); val same = rng.nextBoolean(); val other = if (same) code else Codes.spoiled(rng, code)
        val place = code.indices.firstOrNull { code[it] != other.getOrNull(it) } ?: 0
        return choice(
            level, lang.say("Apakah kedua kode ini sama persis?", "Are these two codes exactly the same?"), listOf(codes(code, other)),
            listOf("same" to texts(lang.say("Sama", "Same")), "diff" to texts(lang.say("Berbeda", "Different"))), if (same) "same" else "diff", seconds = 3 + level,
            why = texts(if (same) lang.say("Semua tanda sama.", "All signs are the same.") else lang.say("Perbedaan pertama ada di tanda ke-${place + 1}.", "The first difference is at sign ${place + 1}.")),
        )
    }
}

/** Which of three codes equals the example. */
object ScanMaker : Maker("scan", "spd.scan", ItemType.SINGLE_CHOICE) {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val code = Codes.code(rng, level); val wrong = LinkedHashSet<String>()
        while (wrong.size < 2) Codes.spoiled(rng, code).let { if (it != code) wrong += it }
        val all = (wrong + code).shuffled(rng); val right = "ABC"[all.indexOf(code)].toString()
        return choice(level, lang.say("Kode mana yang sama persis dengan contoh di atas?", "Which code is exactly the same as the one at the top?"), listOf(codes(code)), all.mapIndexed { i, c -> "ABC"[i].toString() to listOf(codes(c)) }, right, seconds = 4 + level, why = texts(lang.say("Jawabannya $right. Dua kode lain berbeda satu tanda.", "The answer is $right. The other two differ in one place.")))
    }
}

/** Two copies of a table. Every cell of the second that differs has to be marked, and there may be none. */
object TableCheckMaker : Maker("table_check", "spd.compare", ItemType.CELL_SELECT) {
    private val NAMES = listOf("Raka", "Sari", "Tio", "Dewi", "Bagus", "Yuni", "Hendra", "Nanda", "Lia", "Arif", "Mira", "Dodi")
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val rng = Random(seed); val rows = if (level <= 2) 5 else 6
        val table = NAMES.shuffled(rng).take(rows).map { listOf(it, Codes.code(rng, if (level <= 3) 1 else 2), "${10 + rng.nextInt(89)}.${100 + rng.nextInt(899)}", "%02d/%02d".format(1 + rng.nextInt(28), 1 + rng.nextInt(12))) }
        val places = (0 until rows * COLUMNS).shuffled(rng).take(rng.nextInt(4)).sorted()
        val copy = table.flatten().toMutableList()
        for (p in places) copy[p] = if (p % COLUMNS == 0) (NAMES - table.map { it[0] }.toSet() - copy.toSet()).random(rng) else spoil(rng, copy[p])
        val header = if (lang == Lang.ID) listOf("Nama", "Kode", "Jumlah", "Tanggal") else listOf("Name", "Code", "Amount", "Date")
        val ids = places.map { "r${it / COLUMNS + 1}c${it % COLUMNS + 1}" }
        return Made(
            id, level, skill, type,
            ItemBody(stem = texts(lang.say("Salinan:", "Copy:")), response = Response.Cells(rows, COLUMNS, copy, orNone = true)), AnswerKey.Cells(ids),
            shared = listOf(text(lang.say("Asli:", "Original:")), Block.Table(header, table)),
            why = texts(if (ids.isEmpty()) lang.say("Kedua tabel sama. Tidak ada yang perlu ditandai.", "Both tables are the same. There is nothing to mark.") else places.joinToString("; ") { "${header[it % COLUMNS]} ${it / COLUMNS + 1}: ${table.flatten()[it]} → ${copy[it]}" }),
            task = lang.say("Ketuk setiap kotak di salinan yang berbeda dari tabel asli. Bisa jadi tidak ada.", "Tap every cell of the copy that differs from the original. There may be none."), seconds = 25 + 3 * level,
        )
    }
    /** Only digits and letters change, so that the shape of the cell stays. */
    private fun spoil(rng: Random, cell: String): String {
        while (true) {
            val at = rng.nextInt(cell.length); val c = cell[at]
            if (!c.isLetterOrDigit()) continue
            val next = cell.getOrNull(at + 1)
            val other = if (next != null && next.isLetterOrDigit() && next != c && rng.nextBoolean()) StringBuilder(cell).also { it[at] = next; it[at + 1] = c }.toString()
            else StringBuilder(cell).also { it[at] = (if (c.isDigit()) "123456789" else Codes.LETTERS).random(rng) }.toString()
            if (other != cell) return other
        }
    }
    private const val COLUMNS = 4
}

/** Nine signs stand for the digits 1 to 9. */
object SymbolCodeMaker : Maker("symbol_code", "spd.symbol_code") {
    override fun make(level: Int, seed: Long, lang: Lang, group: Long): Made {
        val key = Sign.entries.shuffled(Random(group)); val rng = Random(seed); val row = ArrayList<Sign>()
        while (row.size < 4 + level) Sign.entries.random(rng).let { if (it != row.lastOrNull()) row += it }
        return board(level, lang.say("Ketik angka untuk setiap tanda, sesuai kunci di atas.", "Type the digit for each sign, as the key at the top says."), SymbolsBoard.play(SymbolsTask(key, row)), seconds = 2 * row.size)
    }
}
