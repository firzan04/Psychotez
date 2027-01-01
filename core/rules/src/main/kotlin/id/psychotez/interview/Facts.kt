package id.psychotez.interview

import id.psychotez.content.model.Lang
import kotlinx.serialization.Serializable

/** Words with their place in the recording, in milliseconds. */
@Serializable data class Said(val start: Long, val end: Long, val text: String)
@Serializable data class Span(val start: Long, val end: Long) { val length get() = end - start }
/**
 * @property model which recogniser wrote it
 * @property speech where somebody speaks. Pauses are counted from it, not from the words
 * @property asked the question, when it is not one of the prepared ones
 */
@Serializable data class Transcript(val lang: Lang, val model: String, val said: List<Said>, val speech: List<Span> = emptyList(), val asked: String? = null) {
    val text get() = said.joinToString(" ") { it.text }
    /** The words came from the server of a spoken conversation, and not from a recogniser of the app. */
    val live get() = model == LIVE && said.isNotEmpty()
    /** Gives the sentences their places in the recording, as far as that can be told without times. */
    fun over(speech: List<Span>, lengthMs: Long) = copy(said = sentences(Said(speech.firstOrNull()?.start ?: 0, speech.lastOrNull()?.end ?: lengthMs, text)), speech = speech)
    companion object { const val LIVE = "live" }
}

/** One piece of text as sentences. The recogniser gives no time for each word, so the time is shared out by length. */
fun sentences(piece: Said): List<Said> {
    val text = piece.text.trim(); if (text.isEmpty()) return emptyList()
    val parts = Regex("""[^.!?…]+[.!?…]*(?:["')\]]+)?\s*""").findAll(text).map { it.value }.toList().ifEmpty { listOf(text) }; val joined = ArrayList<String>()
    // "Yes." alone, or the 3 of "3.5", stays with its neighbour.
    for (p in parts) if (joined.isNotEmpty() && (joined.last().trim().length < 12 || joined.last().last().let { it == '.' } && p.first().isDigit())) joined[joined.lastIndex] += p else joined += p
    if (joined.size > 1 && joined.last().trim().length < 12) { val end = joined.removeAt(joined.lastIndex); joined[joined.lastIndex] += end }
    val total = joined.sumOf { it.length }; var at = 0; val length = piece.end - piece.start
    return joined.map { s -> val from = piece.start + length * at / total; at += s.length; Said(from, piece.start + length * at / total, s.trim()) }
}
/** Takes out what recognisers write for sounds that are no words, such as [MUSIC] or (laughs). */
fun cleanHeard(text: String) = text.replace(Regex("""\[[^\]]*\]|\([^)]*\)|\*[^*]*\*|♪"""), " ").replace(Regex("""\s+"""), " ").trim()

/** Joins windows with speech to spans. Gaps under 300 ms lie inside a sentence. */
fun spans(flags: List<Boolean>, windowMs: Int = WINDOW_MS, join: Int = 300): List<Span> {
    val all = ArrayList<Span>(); flags.forEachIndexed { i, on -> if (on) { val s = i.toLong() * windowMs; val last = all.lastOrNull(); if (last != null && s - last.end < join) all[all.lastIndex] = Span(last.start, s + windowMs) else all += Span(s, s + windowMs) } }
    return all.filter { it.length >= 100 }
}

const val PAUSE_MS = 1_500L
fun pauses(speech: List<Span>): List<Span> = speech.zipWithNext { a, b -> Span(a.end, b.start) }.filter { it.length >= PAUSE_MS }

/**
 * What can be counted about an answer. None of it is a score, and no number is called ideal.
 * @property startMs silence before the first word. Null when nothing was said
 * @property pace words a minute, without pauses of 1.5 seconds or more
 * @property fillers found at least this often, because recognisers leave many of them out
 * @property good share of the speech with a good loudness, in percent
 */
@Serializable data class AnswerFacts(val lengthMs: Long, val limitMs: Long, val startMs: Long?, val words: Int?, val pace: Int?, val pauses: Int, val longestPauseMs: Long, val fillers: Map<String, Int>?, val repeats: Int?, val good: Int?) {
    val used get() = if (limitMs <= 0) 0 else ((lengthMs * 100 + limitMs / 2) / limitMs).toInt().coerceAtMost(100)
    val fillerCount get() = fillers?.values?.sum()
}
fun answerFacts(lengthMs: Long, limitMs: Long, transcript: Transcript?, speech: List<Span>, good: Int?): AnswerFacts {
    val between = pauses(speech); val edges = if (speech.isEmpty()) emptyList() else listOf(Span(0, speech.first().start), Span(speech.last().end, lengthMs)).filter { it.length >= PAUSE_MS }
    val talking = lengthMs - (between + edges).sumOf { it.length }; val words = transcript?.let { wordsOf(it.text).size }; val found = transcript?.let { t -> t.said.flatMap { s -> fillers(s, t.lang) } }
    return AnswerFacts(lengthMs, limitMs, speech.firstOrNull()?.start, words, if (words == null || talking < 1_000) null else ((words * 60_000L + talking / 2) / talking).toInt(), between.size, between.maxOfOrNull { it.length } ?: 0, found?.groupingBy { it.text }?.eachCount(), transcript?.let { repeats(it.text) }, good)
}

private val WORD = Regex("""[\p{L}\p{N}]+(?:['’\-][\p{L}\p{N}]+)*""")
fun wordsOf(text: String): List<String> = WORD.findAll(text).map { it.value.lowercase() }.toList()

/** Words that fill a gap. Some of them also have a real meaning, so those count only where a comma or the edge of the sentence sets them apart. */
private val FILLERS = mapOf(Lang.EN to listOf("um", "umm", "uh", "uhm", "er", "erm", "hmm"), Lang.ID to listOf("eee", "ee", "eh", "em", "emm", "anu", "hmm", "apa ya"))
private val APART = mapOf(Lang.EN to listOf("like", "you know"), Lang.ID to listOf("gitu", "kayak"))
/** The fillers in one piece. Their time is a guess from their place in the text. */
fun fillers(s: Said, lang: Lang): List<Said> {
    fun at(i: Int) = s.start + (s.end - s.start) * i / s.text.length.coerceAtLeast(1)
    fun find(w: String, apart: Boolean) = Regex("""(?<![\p{L}\p{N}'’\-])${Regex.escape(w)}(?![\p{L}\p{N}'’\-])""", RegexOption.IGNORE_CASE).findAll(s.text).filter { m ->
        if (!apart) true else { val before = s.text.substring(0, m.range.first).trimEnd(); val after = s.text.substring(m.range.last + 1).trimStart(); val b = before.isEmpty() || before.last() in ",.…-–;"; val a = after.isEmpty() || after.first() in ",.…-–;"; a && (b || w == "gitu") }
    }.map { Said(at(it.range.first), at(it.range.last + 1), w) }
    val long = { w: String -> if (w.startsWith("um") || w == "uhm") "um" else if (w.startsWith("er")) "er" else if (w.startsWith("ee")) "eee" else if (w.startsWith("em")) "em" else w }
    return (FILLERS.getValue(lang).flatMap { find(it, false) } + APART.getValue(lang).flatMap { find(it, true) }).map { it.copy(text = long(it.text)) }.sortedBy { it.start }
}

/** Starts that were said twice in a row, one to three words long, as in "we went we went". Words that are doubled for weight do not count. */
fun repeats(text: String): Int {
    val w = wordsOf(text); var n = 0; var i = 0
    while (i < w.size) { val len = (3 downTo 1).firstOrNull { l -> i + 2 * l <= w.size && (0 until l).all { w[i + it] == w[i + l + it] } && !(l == 1 && w[i] in DOUBLED) }; if (len == null) i++ else { n++; i += len } }
    return n
}
private val DOUBLED = setOf("very", "really", "so", "no", "yes", "that", "had", "sangat", "banget", "sama", "pelan", "satu", "hati", "orang", "macam", "masing", "kadang", "pagi", "malam", "teman", "anak", "benar")

// ---------- marks on the time line ----------
@Serializable enum class MarkKind { PAUSE, FILLER, FACE_OUT, MULTI_FACE, APP_LEFT, SCREEN_OFF, NOTE }
@Serializable data class TimeMark(val kind: MarkKind, val start: Long, val end: Long = start, val text: String = "")
fun marks(transcript: Transcript?, speech: List<Span>, events: List<TimeMark>): List<TimeMark> =
    (pauses(speech).map { TimeMark(MarkKind.PAUSE, it.start, it.end) } + transcript?.said.orEmpty().flatMap { s -> fillers(s, transcript!!.lang).map { TimeMark(MarkKind.FILLER, it.start, it.end, it.text) } } + events).sortedBy { it.start }

/** Words that the recogniser gets wrong, as the person once corrected them. Longer ones first, whole words only. */
fun correct(text: String, rules: Map<String, String>): String = rules.entries.sortedByDescending { it.key.length }.fold(text) { t, (wrong, right) -> Regex("""(?<![\p{L}\p{N}])${Regex.escape(wrong)}(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE).replace(t) { m -> if (m.value.first().isUpperCase()) right.replaceFirstChar(Char::uppercaseChar) else right } }
/** The words that changed between what was heard and what the person wrote, when it is a clear swap of one to three words. */
fun learned(old: String, new: String): Pair<String, String>? {
    val a = WORD.findAll(old).map { it.value }.toList(); val b = WORD.findAll(new).map { it.value }.toList(); var s = 0; while (s < a.size && s < b.size && a[s].equals(b[s], true)) s++
    var e = 0; while (e < a.size - s && e < b.size - s && a[a.size - 1 - e].equals(b[b.size - 1 - e], true)) e++
    val x = a.subList(s, a.size - e); val y = b.subList(s, b.size - e); return if (x.size in 1..3 && y.size in 1..3) x.joinToString(" ").lowercase() to y.joinToString(" ") else null
}

// ---------- the picture ----------
/** Notes when nobody, or more than one person, is in the picture. The phone's own camera reports faces; the app does not look at the picture. */
class FaceWatch {
    private var none: Long? = null; private var many: Long? = null; private val done = ArrayList<TimeMark>()
    fun push(at: Long, faces: Int) {
        if (faces == 0) { if (none == null) none = at } else { none?.let { if (at - it >= 2_000) done += TimeMark(MarkKind.FACE_OUT, it, at) }; none = null }
        if (faces > 1) { if (many == null) many = at } else { many?.let { if (at - it >= 1_000) done += TimeMark(MarkKind.MULTI_FACE, it, at) }; many = null }
    }
    fun end(at: Long): List<TimeMark> { push(at, 1); return done.sortedBy { it.start } }
}
