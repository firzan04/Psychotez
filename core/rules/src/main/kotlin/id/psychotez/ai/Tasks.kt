package id.psychotez.ai

import id.psychotez.content.model.Lang
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a model may be asked for. None of it ever changes a grade, an ability or the streak. */
@Serializable enum class AiTask(
    /** A small model on the phone can do it. */
    val onPhone: Boolean,
    /** A phone or home model must first sort examples the right way round. */
    val needsRaterCheck: Boolean = false,
    /** Somebody's own words about their own life, and not a question from a book. */
    val personal: Boolean = false,
) {
    EXPLAIN(true), SIMPLIFY(true), FOLLOW_UP(true, personal = true), RATE_ANSWER(true, needsRaterCheck = true, personal = true), RATE_ESSAY(true, needsRaterCheck = true, personal = true), CHECK_KEY(false), REVIEW_CODE(false);

    val places: List<AiPlace> get() = AiPlace.entries.filter { it != AiPlace.PHONE || onPhone }
}

/** Where a model runs. Nothing ever moves from the phone to another place by itself. */
@Serializable enum class AiPlace { PHONE, HOME, CLAUDE, GEMINI; val cloud get() = this == CLAUDE || this == GEMINI }

/** Kinds of mistakes. Only a larger model names one. */
@Serializable enum class Cause {
    EARLY_DOMINO_CARRYOVER, WRONG_ROW_OR_YEAR, IGNORED_FIRST_MATCH_RULE, FALSE_VS_CANNOT_SAY, MIRROR_VS_ROTATION, PAPER_FOLD_AXIS_ERROR, DIARY_OVERLAP_MISS, REVERSE_ITEM_MISREAD, ARITHMETIC_SLIP, LOGIC_CONVERSE_FALLACY, OTHER;
    companion object { fun of(name: String): Cause? = entries.find { it.name == name } }
}

// ---------- what goes in ----------
/** An option with the name that the user sees. */
@Serializable data class Choice(val name: String, val text: String)

/**
 * One practice question as plain text.
 * @property key the key in the words of the user, such as "B" or "4.5"
 * @property learner the answer of the user, or null when nothing was chosen
 * @property stays the book forbids to pass its questions on, so this one never leaves the phone
 */
@Serializable data class Exercise(val question: String, val options: List<Choice> = emptyList(), val key: String, val learner: String? = null, val explanation: String? = null, val stays: Boolean = false)
/** @property followUp the second question about the same answer, or null */
@Serializable data class SpokenAnswer(val question: String, val transcript: String, val technical: Boolean = false, val followUp: String? = null)
@Serializable data class WrittenAnswer(val task: String, val text: String)
/** @property tests what the tests of the app said about the program, in one line each */
@Serializable data class Program(val task: String, val language: String, val code: String, val tests: List<String> = emptyList())

// ---------- what comes back ----------
@Serializable sealed interface AiResult {
    /**
     * @property steps empty when a number in them could not be followed
     * @property rule null from the small model, like [cause] and [drill]
     */
    @Serializable @SerialName("explain") data class Explanation(val rule: String? = null, val steps: List<String>, val right: String, val wrong: String, val cause: Cause? = null, val drill: String? = null, val doubtsKey: Boolean = false) : AiResult
    @Serializable @SerialName("simple") data class Simple(val text: String) : AiResult
    @Serializable @SerialName("follow") data class FollowUp(val question: String) : AiResult
    /**
     * @property marks in the order of the points. A mark is null when its quote is not in the answer
     * @property tip null from the small model. The app then has its own advice for the weakest point
     */
    @Serializable @SerialName("rating") data class Rating(val marks: List<Mark>, val tip: String?) : AiResult
    @Serializable @SerialName("solution") data class Solution(val steps: List<String>, val answer: String) : AiResult
    @Serializable @SerialName("code") data class CodeReview(val mistakes: List<String>, val speed: String, val better: String) : AiResult
}
@Serializable data class Mark(val quote: String, val mark: Int?)

/** Why there is no text. */
enum class AiFailure {
    /** No model is installed, or no key, or no address. */
    NO_MODEL, NO_KEY, NO_HOME,
    /** The first two notices were not accepted yet, or the line about an unpaid Gemini key. */
    NOT_ACCEPTED,
    /** The model did not pass the rater check. */
    NOT_CHECKED,
    KEY_REFUSED, NO_CREDIT, MODEL_UNKNOWN, BUSY, OFFLINE, REFUSED, LIMIT_REACHED, TOO_LONG, NOT_PRIVATE,
    /** Something answered, and it was not what was asked for. */
    BROKEN,
    /** The text claimed that another option is right, or spoke another language, twice. */
    FAILED_CHECKS,
    /** The easy version was the question itself, twice. */
    NOTHING_EASIER,
    STOPPED,
}

/** The language the text should have. */
val Lang.inEnglish: String get() = if (this == Lang.ID) "Indonesian" else "English"
