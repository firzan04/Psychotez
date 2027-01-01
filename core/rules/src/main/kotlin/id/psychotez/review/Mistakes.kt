package id.psychotez.review

import id.psychotez.ai.Cause
import id.psychotez.board.ChainBoard
import id.psychotez.board.HolesBoard
import id.psychotez.board.RoutingBoard
import id.psychotez.board.SheetsBoard
import id.psychotez.board.TilesBoard
import id.psychotez.content.imports.plainText
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Field
import id.psychotez.content.model.FieldKind
import id.psychotez.content.model.Response
import id.psychotez.content.model.numberOf
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.spatial.Fold
import id.psychotez.spatial.unfold
import java.math.BigDecimal
import java.math.RoundingMode

/** Kinds of mistakes. A name is saved with the answers, so it never changes. */
enum class Mistake {
    EARLY_DOMINO_CARRYOVER, WRONG_ROW_OR_YEAR, IGNORED_FIRST_MATCH_RULE, FALSE_VS_CANNOT_SAY, MIRROR_VS_ROTATION, PAPER_FOLD_AXIS_ERROR, DIARY_OVERLAP_MISS, REVERSE_ITEM_MISREAD, ARITHMETIC_SLIP, LOGIC_CONVERSE_FALLACY,
    TIMEOUT_PER_QUESTION, AON_BLIND_GUESS_PENALTY, OTHER;
    /** The clock says these. Nobody has to choose them. */
    val byClock get() = this == TIMEOUT_PER_QUESTION || this == AON_BLIND_GUESS_PENALTY
    companion object { fun of(cause: Cause): Mistake = valueOf(cause.name) }
}
/** Who says so. The first is trusted most. */
enum class TagSource { USER, RULE, GENERATOR, MODEL }

data class Tag(val code: Mistake, val source: TagSource) {
    /** Only a guess: the words of a model, or the word "not" in a question that somebody may have read well. */
    val suggested get() = source == TagSource.MODEL || (source == TagSource.RULE && code == Mistake.REVERSE_ITEM_MISREAD)
}

/** Finds kinds of mistakes in wrong answers. It only says what the question and the answer themselves show. */
object Mistakes {
    /** Goes up when the rules change, so that old answers are looked at again. */
    const val VERSION = 1
    /** An answer within this share of its time was not worked out. */
    private const val BLIND = 0.25

    /**
     * @param answer a wrong answer, or null when the clock closed the question without one
     * @param penalty a wrong answer costs points in this test
     */
    fun find(q: Question, answer: Answer?, timedOut: Boolean, millis: Long, target: Int?, penalty: Boolean): Set<Tag> = buildSet {
        fun rule(code: Mistake) = add(Tag(code, TagSource.RULE))
        if (timedOut) rule(Mistake.TIMEOUT_PER_QUESTION)
        if (answer == null) return@buildSet
        if (penalty && target != null && millis < BLIND * target * 1000) rule(Mistake.AON_BLIND_GUESS_PENALTY)
        built(q, answer)?.let { add(Tag(it, TagSource.GENERATOR)) }
        if (falseOrUnknown(q, answer)) rule(Mistake.FALSE_VS_CANNOT_SAY)
        if (slipped(q, answer)) rule(Mistake.ARITHMETIC_SLIP)
        // In a question with "not", any other kind of mistake is just as likely, so it is only a hint where nothing else is known.
        if (none { it.code != Mistake.TIMEOUT_PER_QUESTION } && REVERSED.containsMatchIn(q.body.stem.plainText())) rule(Mistake.REVERSE_ITEM_MISREAD)
    }

    private val REVERSED = Regex("\\b(not|except|bukan|kecuali)\\b", RegexOption.IGNORE_CASE)

    // ---- questions that the app built: it knows how each wrong answer came about ----
    private fun built(q: Question, answer: Answer): Mistake? {
        if ((q.ref as? QuestionRef.Own)?.made?.maker == "diary") return Mistake.DIARY_OVERLAP_MISS
        val play = q.body.response as? Response.Play ?: return null; val state = (answer as? Answer.Play)?.state ?: return null
        return when (play.kind) {
            TilesBoard.kind -> { val t = TilesBoard.readTask(play.task); val other = if (t.askMirror) TilesBoard.Slip.TURNED else TilesBoard.Slip.MIRRORED; Mistake.MIRROR_VS_ROTATION.takeIf { TilesBoard.read(state).tiles.any { TilesBoard.slip(t, it) == other } } }
            SheetsBoard.kind -> Mistake.PAPER_FOLD_AXIS_ERROR.takeIf { SheetsBoard.slip(SheetsBoard.readTask(play.task), SheetsBoard.read(state).at) == SheetsBoard.Slip.WRONG_LINE }
            HolesBoard.kind -> {
                val t = HolesBoard.readTask(play.task); val made = HolesBoard.read(state).cells; val right = unfold(t)
                val others = t.folds.indices.flatMap { i -> Fold.entries.filter { it != t.folds[i] }.map { f -> unfold(t.copy(folds = t.folds.toMutableList().also { it[i] = f })) } }
                Mistake.PAPER_FOLD_AXIS_ERROR.takeIf { made != right && made in others }
            }
            RoutingBoard.kind -> { val t = RoutingBoard.readTask(play.task); Mistake.IGNORED_FIRST_MATCH_RULE.takeIf { RoutingBoard.read(state).exit?.let { it > t.exit && t.fits(it) } == true } }
            ChainBoard.kind -> {
                val t = ChainBoard.readTask(play.task); val way = ChainBoard.read(state).at.map { t.nodes[it] }; val next = (1 until way.size).map { t.rule.after(way[it - 1], it - 1) }
                // After a wrong step the rule may run out of nodes. Going on somewhere else then is no second mistake.
                val broken = (1 until way.size).filter { next[it - 1] != way[it] && next[it - 1] in t.nodes && next[it - 1] !in way.take(it) }
                Mistake.EARLY_DOMINO_CARRYOVER.takeIf { broken.size == 1 && broken[0] <= way.size / 2 && next.getOrNull(broken[0]) == way.getOrNull(broken[0] + 1) }
            }
            else -> null
        }
    }

    // ---- true, false, cannot say ----
    private enum class Verdict { TRUE, FALSE, UNKNOWN }
    private val UNKNOWN = Regex("can\\s?not say|can['’]t (say|tell)|can\\s?not be (determined|said|concluded)|(not enough|insufficient) (information|data)|(tidak|belum) (dapat|bisa) (di\\w+)|(informasi|data) (tidak|belum|kurang) (cukup|memadai)|belum tentu|tidak diketahui", RegexOption.IGNORE_CASE)
    private fun verdict(text: String): Verdict? {
        val t = text.trim().trimEnd('.').lowercase().removeSurrounding("\"")
        return if (UNKNOWN.containsMatchIn(t) && t.length <= 60) Verdict.UNKNOWN else when (t) { "true", "benar", "yes", "ya" -> Verdict.TRUE; "false", "salah", "no", "tidak" -> Verdict.FALSE; else -> null }
    }
    private fun falseOrUnknown(q: Question, answer: Answer): Boolean {
        fun mixed(names: Map<String, String>, given: String?, right: String?): Boolean {
            val kinds = names.mapValues { verdict(it.value) }; if (kinds.values.filterNotNull().toSet().size < 3) return false
            return setOf(kinds[given], kinds[right]) == setOf(Verdict.FALSE, Verdict.UNKNOWN)
        }
        val r = q.body.response; val key = q.key
        return when {
            r is Response.Choice && answer is Answer.Choice && key is AnswerKey.Choice -> mixed(r.options.associate { it.id to it.blocks.plainText() }, answer.ids.singleOrNull(), key.ids.singleOrNull())
            r is Response.Matrix && answer is Answer.Matrix && key is AnswerKey.Matrix -> { val names = r.columns.associate { it.id to it.text }; key.columnByRow.any { (row, right) -> mixed(names, answer.columnByRow[row], right) } }
            else -> false
        }
    }

    // ---- numbers ----
    private fun slipped(q: Question, answer: Answer): Boolean {
        val r = q.body.response; val key = q.key
        return when {
            r is Response.Fields && answer is Answer.Fields && key is AnswerKey.Fields -> r.fields.filter(Field::isNumber).any { f -> val keys = key.values[f.id].orEmpty().mapNotNull(::numberOf); val x = numberOf(answer.values[f.id]); x != null && keys.isNotEmpty() && keys.all { isSlip(x, it) } }
            r is Response.Choice && answer is Answer.Choice && key is AnswerKey.Choice -> {
                val numbers = r.options.associate { it.id to single(it.blocks) }; if (numbers.values.any { it == null }) false
                else { val x = numbers[answer.ids.singleOrNull()]; val k = numbers[key.ids.singleOrNull()]; x != null && k != null && isSlip(x, k) }
            }
            else -> false
        }
    }
    /** The one number of an option such as "Rp 1.250" or "12,5%". Null when it holds more than a number and its unit. */
    private fun single(blocks: List<Block>): BigDecimal? {
        val text = blocks.plainText().trim(); val m = NUMBER.findAll(text).toList().singleOrNull() ?: return null; if (text.length - m.value.length > 12) return null
        return printed(m.value)
    }
    private val NUMBER = Regex("[-−]?\\d+(?:[.,]\\d+)*")
    /** Reads a printed number, with points or commas between thousands. */
    private fun printed(text: String): BigDecimal? {
        val t = text.replace('−', '-'); val last = t.lastIndexOfAny(charArrayOf('.', ',')); if (last < 0) return t.toBigDecimalOrNull()
        val marks = t.count { it == '.' || it == ',' }; val sign = t[last]; val tail = t.length - last - 1; val whole = t.take(last).filter { it != '.' && it != ',' }
        val grouped = tail == 3 && t.take(last).let { head -> head.trimStart('-') != "0" && (marks == 1 || t.count { it == sign } == marks) }
        return (if (grouped) whole + t.substring(last + 1) else whole + "." + t.substring(last + 1)).toBigDecimalOrNull()
    }

    /** Two digits changed places, a zero or a comma too many or too few, or nearly the right number that is not just a rounding of it. */
    fun isSlip(given: BigDecimal, key: BigDecimal): Boolean {
        if (given.compareTo(key) == 0 || given.signum() * key.signum() <= 0) return false
        val a = given.abs(); val b = key.abs()
        for (k in 1..3) if (a.compareTo(b.movePointRight(k)) == 0 || a.compareTo(b.movePointLeft(k)) == 0) return true
        val scale = maxOf(a.stripTrailingZeros().scale(), b.stripTrailingZeros().scale(), 0); val x = digits(a, scale); val y = digits(b, scale)
        if (x.length == y.length) { val off = x.indices.filter { x[it] != y[it] }; if (off.size == 2 && x[off[0]] == y[off[1]] && x[off[1]] == y[off[0]]) return true }
        val rounded = a.compareTo(b.setScale(a.stripTrailingZeros().scale().coerceAtMost(b.stripTrailingZeros().scale()), RoundingMode.HALF_UP)) == 0
        return !rounded && (a - b).abs() <= b.multiply(NEAR)
    }
    private fun digits(x: BigDecimal, scale: Int) = x.setScale(scale).unscaledValue().toString()
    private val NEAR = BigDecimal("0.02")
}
private val Field.isNumber get() = kind == FieldKind.INTEGER || kind == FieldKind.DECIMAL
