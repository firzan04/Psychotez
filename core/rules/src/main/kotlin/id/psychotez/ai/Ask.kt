package id.psychotez.ai

import id.psychotez.content.model.Lang
import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One request to a model.
 * @property refId the question or the recording it is about, so that its texts can be found and deleted with it
 */
@Serializable sealed interface AiAsk {
    val refId: String; val lang: Lang; val task: AiTask
    fun prompt(small: Boolean): AiPrompt
    fun check(r: AiResult): Verdict
    /** What a model wrote, as a result. Null when it is not what was asked for. @param small the plain lines of the model on the phone */
    fun read(raw: String, small: Boolean): AiResult? = if (small) lines(raw) else AiAnswers.read(task, raw)
    fun lines(raw: String): AiResult? = null
    /** No other computer may see it, whatever the user has chosen for this kind of work. */
    val stays: Boolean get() = false

    @Serializable @SerialName("explain") data class Explain(override val refId: String, val exercise: Exercise, override val lang: Lang) : AiAsk {
        override val stays get() = exercise.stays
        override val task get() = AiTask.EXPLAIN; override fun prompt(small: Boolean) = Prompts.explain(exercise, lang, small); override fun check(r: AiResult) = if (r is AiResult.Explanation) AiChecks.explanation(r, exercise, lang) else WRONG
        override fun lines(raw: String) = Small.explanation(raw)
    }
    @Serializable @SerialName("simplify") data class Simplify(override val refId: String, val exercise: Exercise, override val lang: Lang) : AiAsk {
        override val stays get() = exercise.stays
        override val task get() = AiTask.SIMPLIFY; override fun prompt(small: Boolean) = Prompts.simplify(exercise, lang, small); override fun check(r: AiResult) = if (r is AiResult.Simple) AiChecks.simple(r, exercise, lang) else WRONG
        override fun lines(raw: String) = Small.simple(raw)
    }
    @Serializable @SerialName("follow") data class FollowUp(override val refId: String, val answer: SpokenAnswer, override val lang: Lang) : AiAsk {
        override val task get() = AiTask.FOLLOW_UP; override fun prompt(small: Boolean) = Prompts.followUp(answer, lang, small); override fun check(r: AiResult) = if (r is AiResult.FollowUp) AiChecks.followUp(r, lang) else WRONG
        override fun lines(raw: String) = Small.followUp(raw)
    }
    @Serializable @SerialName("rate") data class RateAnswer(override val refId: String, val answer: SpokenAnswer, override val lang: Lang) : AiAsk {
        override val task get() = AiTask.RATE_ANSWER; override fun prompt(small: Boolean) = Prompts.rate(answer, lang, small); override fun check(r: AiResult) = if (r is AiResult.Rating) AiChecks.rating(r, answer.transcript, lang) else WRONG
        override fun lines(raw: String) = Small.rating(raw, answer.transcript, Prompts.scale(answer), lang)
    }
    @Serializable @SerialName("essay") data class RateEssay(override val refId: String, val answer: WrittenAnswer, override val lang: Lang) : AiAsk {
        override val task get() = AiTask.RATE_ESSAY; override fun prompt(small: Boolean) = Prompts.rate(answer, lang, small); override fun check(r: AiResult) = if (r is AiResult.Rating) AiChecks.rating(r, answer.text, lang) else WRONG
        override fun lines(raw: String) = Small.rating(raw, answer.text, Prompts.WRITTEN, lang)
    }
    @Serializable @SerialName("check") data class CheckKey(override val refId: String, val exercise: Exercise, override val lang: Lang) : AiAsk {
        override val stays get() = exercise.stays
        override val task get() = AiTask.CHECK_KEY; override fun prompt(small: Boolean) = Prompts.solve(exercise, lang); override fun check(r: AiResult) = if (r is AiResult.Solution) AiChecks.solution(r, lang) else WRONG
    }
    @Serializable @SerialName("review") data class Review(override val refId: String, val program: Program, override val lang: Lang) : AiAsk {
        override val task get() = AiTask.REVIEW_CODE; override fun prompt(small: Boolean) = Prompts.review(program, lang); override fun check(r: AiResult) = if (r is AiResult.CodeReview) AiChecks.code(r, lang) else WRONG
    }

    /** The same for the same material, answer, language, instruction, place and model. Then a saved text is used again. */
    fun id(place: AiPlace, model: String): String {
        val digest = MessageDigest.getInstance("SHA-256"); for (part in listOf("${Prompts.VERSION}", place.name, model, format.encodeToString(serializer(), this))) { digest.update(part.encodeToByteArray()); digest.update(0) }
        return digest.digest().joinToString("") { "%02x".format(it) }.take(32)
    }

    companion object { private val format = Json { encodeDefaults = true }; private val WRONG = Verdict.Again("kind") }
}

/** Which part of the answer a small model is writing, so that waiting has something to show. The text itself waits for the checks. */
enum class WrittenPart { READING, STEPS, RIGHT, WRONG, POINT, TEXT }
data class WrittenSoFar(val part: WrittenPart, val number: Int = 0, val of: Int = 0)

object Progress {
    private val reasons = Regex("^(Kenapa|Why|Yang sering|What often) ", RegexOption.MULTILINE)
    fun of(task: AiTask, raw: String, lines: Int = 5): WrittenSoFar = when {
        raw.isBlank() -> WrittenSoFar(WrittenPart.READING)
        task == AiTask.EXPLAIN -> WrittenSoFar(when (reasons.findAll(raw).count()) { 0 -> WrittenPart.STEPS; 1 -> WrittenPart.RIGHT; else -> WrittenPart.WRONG })
        task == AiTask.RATE_ANSWER || task == AiTask.RATE_ESSAY -> WrittenSoFar(WrittenPart.POINT, (raw.count { it == '\n' } + 1).coerceAtMost(lines), lines)
        else -> WrittenSoFar(WrittenPart.TEXT)
    }
}

/** What comes out of comparing a second solution with the key that counts. */
enum class KeyOpinion {
    SAME,
    /** The app worked out the key itself, and trusts its own calculation. */
    COMPUTED_WINS,
    /** The user decides, and the key stays until then. */
    ASK,
    /** The answer cannot be read as one of the options. */
    UNCLEAR;

    companion object {
        /** @param theirs and [ours] as the names of the options, or as a plain result */
        fun of(theirs: String, ours: String, options: List<Choice>, computed: Boolean): KeyOpinion {
            val same = if (options.isEmpty()) plain(theirs) == plain(ours) || numbers(theirs)?.let { a -> numbers(ours)?.let { b -> a.compareTo(b) == 0 } } == true
            else (names(theirs, options) ?: return UNCLEAR) == (names(ours, options) ?: return UNCLEAR)
            return if (same) SAME else if (computed) COMPUTED_WINS else ASK
        }
        private fun plain(s: String) = s.trim().trimEnd('.', '%').replace(Regex("\\s+"), " ").lowercase()
        private fun numbers(s: String) = Numbers.tokens(s).singleOrNull()?.values?.firstOrNull()
        /** "B", "B.", "b) 12", "A, C": the names of the options, or null. */
        fun names(text: String, options: List<Choice>): Set<String>? {
            val known = options.associateBy { it.name.uppercase() }; val whole = text.trim()
            options.find { it.text.trim().equals(whole, ignoreCase = true) }?.let { return setOf(it.name) }
            val parts = whole.split(Regex("\\s*(,|;|&|\\band\\b|\\bdan\\b)\\s*")).filter { it.isNotBlank() }
            val found = parts.map { p -> known[p.trim().trimStart('(').takeWhile { it.isLetterOrDigit() }.uppercase()]?.name ?: return null }
            return found.toSet().ifEmpty { null }
        }
    }
}
