package id.psychotez.ai

import id.psychotez.content.model.Lang
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer

/** What plain code found in a text before anybody sees it. */
sealed interface Verdict {
    /** @property changed parts of it were taken out */
    data class Good(val result: AiResult, val changed: Boolean = false) : Verdict
    /** One new try is worth it. */
    data class Again(val reason: String) : Verdict
    /** The text argues for another option than the key. It is never shown. */
    data object Hidden : Verdict
}

object AiChecks {
    fun explanation(r: AiResult.Explanation, e: Exercise, lang: Lang): Verdict {
        val all = listOfNotNull(r.rule, r.right, r.wrong, r.drill) + r.steps
        if (!speaks(all.joinToString(" "), lang)) return Verdict.Again("language")
        if (Claims.others(all, e) || Claims.repeats(r.steps + r.right, e)) return Verdict.Hidden
        if (Numbers.wrongResult(r.right) || Numbers.wrongResult(r.wrong)) return Verdict.Again("calculation")
        if (!Numbers.reached(r.steps + r.right, e)) return Verdict.Again("key")
        return if (Numbers.followed(r.steps, e) && r.steps.none(Numbers::wrongResult)) Verdict.Good(r) else Verdict.Good(r.copy(steps = emptyList()), changed = true)
    }

    /** The reason when the model only repeated the question. */
    const val SAME = "the same words"
    /** Easy words may not bring new numbers, and may not lose one either. A table stays on the screen, so its numbers need not come again. */
    fun simple(r: AiResult.Simple, e: Exercise, lang: Lang): Verdict {
        if (!speaks(r.text, lang)) return Verdict.Again("language")
        if (e.options.isNotEmpty() && Claims.found(r.text).isNotEmpty()) return Verdict.Hidden
        val asked = with(Prompts) { e.question.withoutTables() }; if (Evidence.words(r.text) == Evidence.words(asked)) return Verdict.Again(SAME)
        val old = Numbers.tokens(e.question + " " + e.options.joinToString(" ") { it.text }); val new = Numbers.tokens(r.text)
        return if (new.all { n -> n.small || old.any { it.same(n) } } && Numbers.tokens(asked).all { n -> n.small || new.any { it.same(n) } }) Verdict.Good(r) else Verdict.Again("numbers")
    }

    /** What no interviewer may ask, whatever the answer was about. */
    private val PRIVATE = Regex("\\b(married|marriage|husband|wife|pregnan\\w*|religio\\w*|ethnic\\w*|political|your health|disabilit\\w*|menikah|nikah|suami|istri|hamil|agama\\w*|suku|politik|penyakit|kesehatan(mu| kamu| Anda))\\b", RegexOption.IGNORE_CASE)
    fun followUp(r: AiResult.FollowUp, lang: Lang): Verdict {
        val q = r.question.trim()
        return if (PRIVATE.containsMatchIn(q)) Verdict.Hidden else if (q.endsWith("?") && q.count { it == '?' } <= 2 && speaks(q, lang)) Verdict.Good(r) else Verdict.Again("question")
    }

    /** A mark without a quote that stands in the answer word for word is not shown. Only the lowest mark needs none. */
    fun rating(r: AiResult.Rating, answer: String, lang: Lang): Verdict {
        if (r.tip != null && !speaks(r.tip, lang)) return Verdict.Again("language")
        val marks = r.marks.map { m -> if (m.quote.isBlank() && m.mark == 1 || Evidence.holds(m.quote, answer)) m else Mark(m.quote, null) }
        return Verdict.Good(AiResult.Rating(marks, r.tip), changed = marks != r.marks)
    }

    fun solution(r: AiResult.Solution, lang: Lang): Verdict = if (r.steps.isEmpty() || speaks(r.steps.joinToString(" "), lang)) Verdict.Good(r) else Verdict.Again("language")
    fun code(r: AiResult.CodeReview, lang: Lang): Verdict = if (speaks((r.mistakes + r.speed).joinToString(" "), lang)) Verdict.Good(r) else Verdict.Again("language")

    private val INDONESIAN = "yang dan di ke dari itu ini tidak nggak bukan adalah dengan untuk buat karena jadi jawaban kamu pada bisa harus lebih kalau jika atau sama salah benar soal juga akan ada apa kenapa bagaimana gimana saat kata".split(" ").toSet()
    private val ENGLISH = "the and of to is are not that this because you your it for with from answer so was were be by or if right wrong question what which why how when more than did does have has".split(" ").toSet()
    /** Counts small words that only one of the two languages has. Too few of them say nothing. */
    fun speaks(text: String, lang: Lang): Boolean {
        val words = Evidence.words(text); val id = words.count { it in INDONESIAN }; val en = words.count { it in ENGLISH }; val (own, other) = if (lang == Lang.ID) id to en else en to id
        return own + other < 4 || own > other
    }
}

object Evidence {
    private val notWord = Regex("[^\\p{L}\\p{N}]+")

    fun words(text: String): List<String> = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase().split(notWord).filter { it.isNotEmpty() }

    /** The sentences of an answer, each long enough to be a quote. Speech that was written down without full stops is cut every 18 words. */
    fun parts(text: String): List<String> {
        val out = mutableListOf<String>()
        for (sentence in text.trim().split(Regex("(?<=[.!?])\\s+|\\n+"))) { val w = sentence.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }; if (w.isNotEmpty()) for (piece in if (w.size <= 22) listOf(w) else w.chunked(18)) { val s = piece.joinToString(" "); if (words(s).size < 3 && out.isNotEmpty()) out[out.lastIndex] += " $s" else out += s } }
        return out
    }

    /** True when the quote has at least three words and stands in the transcript, word for word. */
    fun holds(quote: String, transcript: String): Boolean {
        val q = words(quote); if (q.size < 3) return false
        val t = words(transcript); return (0..t.size - q.size).any { i -> q.indices.all { t[i + it] == q[it] } }
    }
}

/** Finds sentences such as "the correct answer is C", so that a text can never teach another option than the key. */
internal object Claims {
    private const val RIGHT = "(?:the\\s+)?(?:correct|right|best|benar|betul|tepat)"
    private const val NAME = "[\"'“(*]{0,2}([A-K])[\"'”)*]{0,2}(?![\\p{L}\\p{N}'’-])"
    private val patterns = listOf(
        "\\b(?:$RIGHT\\s+)?(?:answer|option|choice|key)\\s+(?:is|must be|should be|has to be)\\s*:?\\s*(?:option\\s+|answer\\s+)?$NAME", "\\b(?:correct|right)\\s+(?:answer|option|choice)\\s*[:=]\\s*$NAME",
        "\\b(?:jawaban|kunci|opsi|pilihan)(?:nya)?(?:\\s+yang)?(?:\\s+(?:paling\\s+)?(?:benar|betul|tepat))?(?:nya)?\\s+(?:adalah|ialah|yaitu|itu|harusnya|seharusnya|memang)\\s*:?\\s*(?:opsi\\s+|pilihan\\s+)?$NAME",
        "\\b(?:jawabannya|kuncinya|jawaban\\s+(?:yang\\s+)?(?:benar|betul|tepat)(?:nya)?)\\s*[:=]?\\s*$NAME",
        "(?<![\\p{L}\\p{N}])([A-K])[\"'”)*]{0,2}\\s+(?:is|must be|itu|adalah|memang)\\s+(?:jawaban\\s+)?(?:yang\\s+)?(?:paling\\s+)?$RIGHT(?![\\p{L}])", "\\b(?:opsi|pilihan|option|jawaban|answer)\\s+$NAME\\s+(?:paling\\s+)?(?:benar|betul|tepat)(?![\\p{L}])",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    /** The options that a text calls right. The letters must be capitals, because "a" is a word. */
    fun found(text: String): Set<String> = patterns.flatMap { p -> p.findAll(text).mapNotNull { m -> m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.takeIf { it[0].isUpperCase() } } }.toSet()

    private val NOT = setOf("tidak", "nggak", "bukan", "belum", "salah", "keliru", "jangan", "tanpa", "kurang", "not", "no", "never", "cannot", "can't", "isn't", "doesn't", "don't", "wrong", "without", "false", "less", "apakah", "whether", "if", "kalau", "jika")
    private val sentence = Regex("(?<=[.!?;])\\s+|\n")
    /** True when a sentence says the same as a wrong option, word for word, and nothing in it denies that. What the question itself says is no claim, and an option needs three words. */
    fun repeats(texts: List<String>, e: Exercise): Boolean {
        val key = e.key.split(Regex("[^A-Za-z0-9]+")).toSet(); val right = e.options.filter { it.name in key }.map { Evidence.words(it.text) }; val told = e.question.split(sentence).filter { !it.trim().endsWith("?") }.map(Evidence::words)
        val wrong = e.options.filter { it.name !in key }.map { o -> Evidence.words(o.text).let { w -> if (w.size > 3 && w.first() in listOf("ya", "yes")) w.drop(1) else w } }.filter { w -> w.size >= 3 && w.none { it in NOT } && told.none { it.holds(w) } && right.none { it.holds(w) } }
        return texts.flatMap { it.split(sentence) }.any { s -> val said = Evidence.words(s); said.none { it in NOT } && wrong.any { said.holds(it) } }
    }
    /** The words in this order, with at most one other word between two of them. */
    private fun List<String>.holds(w: List<String>): Boolean = indices.any { from ->
        var at = from; if (this[from] != w[0]) return@any false
        w.drop(1).all { x -> val next = (at + 1..at + 2).firstOrNull { getOrNull(it) == x }; if (next != null) at = next; next != null }
    }

    fun others(texts: List<String>, e: Exercise): Boolean {
        val names = e.options.map { it.name }.toSet(); if (names.isEmpty()) return false
        val key = e.key.split(Regex("[^A-Za-z0-9]+")).toSet(); return texts.flatMap(::found).any { it in names && it !in key }
    }
}

/** Follows the numbers in the steps of an explanation. */
object Numbers {
    /** A number as it is written. "1.250" can be twelve hundred and fifty or one and a quarter, so both are kept. */
    class Token(val text: String, val values: List<BigDecimal>, val decimals: Int) {
        /** Numbers that everybody uses without having read them: counting to three, and a hundred per cent. */
        val small get() = values.any { it.compareTo(BigDecimal.ONE) == 0 || it.compareTo(BigDecimal.ZERO) == 0 || it.compareTo(BigDecimal(2)) == 0 || it.compareTo(BigDecimal(3)) == 0 || it.compareTo(BigDecimal(100)) == 0 }
        fun same(o: Token) = values.any { v -> o.values.any { it.compareTo(v) == 0 } }
    }
    private val written = Regex("(?<![\\p{L}\\d.,])\\d+(?:[.,\u00A0\u202F]\\d+)*|(?<=Rp\\.?\\s?|\\$|€|x|=)\\d+(?:[.,]\\d+)*")
    /** 40% is the same number as 0.4. */
    fun tokens(text: String): List<Token> = written.findAll(text).map { m -> val t = token(m.value); if (text.substring(m.range.last + 1).trimStart(' ').startsWith("%")) Token(t.text, t.values + t.values.map { it.movePointLeft(2) }, t.decimals) else t }.toList()

    internal fun token(s: String): Token {
        val text = s.replace("\u00A0", "").replace("\u202F", ""); val out = LinkedHashSet<BigDecimal>(); var decimals = 0
        fun add(t: String) { t.toBigDecimalOrNull()?.let { out += it; decimals = maxOf(decimals, it.scale()) } }
        val marks = text.filter { it == '.' || it == ',' }
        if (marks.isEmpty()) add(text)
        else {
            val last = marks.last(); val thousands = text.split('.', ',').drop(1).all { it.length == 3 } && !text.startsWith("0")
            if (marks.toSet().size == 1 && thousands) add(text.replace(".", "").replace(",", ""))
            if (marks.count { it == last } == 1) add(text.filter { it.isDigit() || it == last }.replace(last, '.'))
        }
        return Token(text, out.toList(), decimals)
    }

    /** True when every number in the steps was in the question, the key or an earlier step, or is the result of its own step. */
    fun followed(steps: List<String>, e: Exercise): Boolean {
        val known = tokens(listOfNotNull(e.question, e.options.joinToString("\n") { it.text }, e.key, e.learner, e.explanation).joinToString("\n")).toMutableList()
        for (step in steps) {
            val parts = step.split('=')
            for ((i, part) in parts.withIndex()) {
                // In a chain such as 40 / 5 × 12 = 8 × 12, the middle part is right when it has the same value.
                val numbers = tokens(part); val before = if (i > 0) Calc.value(parts[i - 1]) else null; val chained = numbers.size > 1 && before != null && Calc.value(part)?.let { near(it, before) } == true
                for ((n, t) in numbers.withIndex()) {
                    val fits = t.small || known.any { it.same(t) } || chained || n == 0 && before != null && t.values.any { near(it, before) }
                    if (!fits) return false
                    known += t
                }
            }
        }
        return true
    }
    private val signs = listOf("(?<=\\d)\\s*(?:%|percent|persen)\\s*(?:of|dari)\\s+(?=\\d)" to "%*", "(?<=[\\d)%])\\s*[xX]\\s*(?=[\\d(])" to "*", "\\b(?:dibagi|divided by)(?:\\s+dengan)?\\b" to "/", "\\b(?:dikali|dikalikan|times|multiplied by)(?:\\s+dengan)?\\b" to "*", "\\b(?:ditambah|plus)(?:\\s+dengan)?\\b" to "+", "\\b(?:dikurangi|minus)(?:\\s+dengan)?\\b" to "-", "\\b(?:sama dengan|equals|hasilnya(?: adalah)?|is equal to)\\b" to "=", "(?<=\\d)\\s+(?:adalah|is)\\s+(?=\\d)" to "=").map { (a, b) -> Regex(a, RegexOption.IGNORE_CASE) to b }
    private val unit = Regex("(?<=[\\d%])\\s+\\p{L}+(?:/\\p{L}+)?(?=\\s*(?:[-+*/×÷=]|$))")
    /** A calculation with a wrong result, such as "3 x 4 = 13", also in words. Only what is certainly a calculation counts. */
    fun wrongResult(text: String): Boolean {
        val t = signs.fold(text) { s, (r, by) -> r.replace(s, by) }
        for (clause in t.split(Regex("[,.;:!?](?=\\s|$)"))) { val parts = clause.split('=').map { unit.replace(it.trim(), "") }
            // "40 is 20% of 120" has the calculation behind the result.
            if (parts.size == 2 && parts[1].any { it in "+*/×÷" } && parts[0].let { a -> tokens(a).size == 1 && a.last().isDigit() && a.none { it in "+*/×÷" } }) Calc.value(parts[1])?.let { real -> if (tokens(parts[0])[0].values.none { near(it, real) }) return true }
            for (i in 1 until parts.size) { val left = parts[i - 1]; if (left.none { it in "+*/×÷" } && !Regex("\\d\\s*[-−–]\\s*\\d").containsMatchIn(left)) continue
                // All of the left has to belong to the calculation. "3 hours 20 minutes x 2" and "then x 5" begin somewhere else.
                val sum = Regex("[(\\d][\\d\\s.,+*/()%×÷−–-]*$").find(left)?.value ?: continue; if (left.removeSuffix(sum).any { it.isDigit() || it in "+*/×÷-−–" }) continue
                val real = Calc.value(sum) ?: continue; val shown = tokens(parts[i]).takeIf { it.size == 1 } ?: continue; if (shown[0].values.none { near(it, real) }) return true
            }
        }
        return false
    }
    /** True when the explanation arrives at the number of the key, or when the key has none. */
    fun reached(texts: List<String>, e: Exercise): Boolean {
        val key = e.options.filter { it.name in e.key.split(Regex("[^A-Za-z0-9]+")) }.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.text } ?: e.key; val numbers = tokens(key); if (numbers.size != 1 || Evidence.words(key).size > 4) return true
        return tokens(texts.joinToString("\n")).any { t -> t.same(numbers[0]) || t.decimals > numbers[0].decimals && numbers[0].values.any { k -> t.values.any { near(k, it) } } }
    }

    /** Equal after rounding to the digits that are shown. A share may be written as a percentage. */
    private fun near(shown: BigDecimal, real: BigDecimal): Boolean = listOf(real, real.movePointRight(2), real.movePointLeft(2)).any { (it.setScale(shown.scale().coerceAtLeast(0), RoundingMode.HALF_UP) - shown).abs() <= BigDecimal.ONE.movePointLeft(shown.scale().coerceAtLeast(0) + 1) }
}

/** Works out the last calculation in a piece of text, such as "so 12 × 4 + 2". */
internal object Calc {
    fun value(text: String): BigDecimal? {
        val t = text.replace("Rp", " ").replace('×', '*').replace('·', '*').replace('÷', '/').replace(Regex("(?<=[\\d)%])\\s*:\\s*(?=[\\d(])"), "/").replace('−', '-').replace('–', '-').replace(Regex("(?<=[\\d)%])\\s*[xX]\\s*(?=[\\d(])"), "*").trimEnd()
        // From the end back as far as it is still a calculation.
        var from = t.length; while (from > 0 && (t[from - 1].isDigit() || t[from - 1] in " .,+-*/()%$€")) from--
        for (start in starts(t, from)) { val p = Reader(t.substring(start)); val v = p.all(); if (v != null) return v }
        return null
    }
    private fun starts(t: String, from: Int): List<Int> = (from until t.length).filter { i -> (t[i].isDigit() || t[i] == '(') && (i == 0 || !t[i - 1].isDigit() && t[i - 1] !in ".,") && (t.substring(from, i).all { it in " +-*/$€" } || t.substring(from, i).trimEnd().last() !in "+-*/(") }

    /** Sums, products, brackets and percentages. */
    private class Reader(private val s: String) {
        private var i = 0
        private fun skip() { while (i < s.length && s[i] in " $€") i++ }
        fun all(): BigDecimal? { val v = sum() ?: return null; skip(); return v.takeIf { i == s.length } }
        private fun sum(): BigDecimal? { var v = product() ?: return null; while (true) { skip(); val c = s.getOrNull(i); if (c != '+' && c != '-') return v; i++; val w = product() ?: return null; v = if (c == '+') v + w else v - w } }
        private fun product(): BigDecimal? { var v = one() ?: return null; while (true) { skip(); val c = s.getOrNull(i); if (c != '*' && c != '/') return v; i++; val w = one() ?: return null; v = if (c == '*') v * w else if (w.signum() == 0) return null else v.divide(w, MathContext.DECIMAL64) } }
        private fun one(): BigDecimal? {
            skip(); val v = if (s.getOrNull(i) == '(') { i++; val inner = sum() ?: return null; skip(); if (s.getOrNull(i) != ')') return null; i++; inner }
            else { val from = i; while (i < s.length && (s[i].isDigit() || s[i] in ".,")) i++; if (from == i) return null; Numbers.token(s.substring(from, i).trimEnd('.', ',')).values.firstOrNull() ?: return null }
            skip(); if (s.getOrNull(i) == '%') { i++; return v.movePointLeft(2) }; return v
        }
    }
}
