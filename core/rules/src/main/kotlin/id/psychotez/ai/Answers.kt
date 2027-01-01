package id.psychotez.ai

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** Turns the JSON of a larger model into a result. Null when a field is missing or empty, whatever the reason. */
object AiAnswers {
    fun read(task: AiTask, raw: String): AiResult? {
        val o = json(raw) ?: return null
        return when (task) {
            AiTask.EXPLAIN -> AiResult.Explanation(
                rule = o.text(160, "key_rule_summary") ?: return null, steps = o.texts(4, 200, "step_by_step_derivation")?.takeIf { it.isNotEmpty() } ?: return null,
                right = o.text(280, "why_correct_simple") ?: return null, wrong = o.text(280, "why_distractor_wrong") ?: return null, cause = o.text(40, "error_root_cause_code")?.let(Cause::of) ?: return null,
                drill = o.text(160, "improvement_drill_suggestion") ?: return null, doubtsKey = (o["disagrees_with_key"] as? JsonPrimitive)?.booleanOrNull == true,
            )
            AiTask.SIMPLIFY -> AiResult.Simple(o.text(900, "t") ?: return null)
            AiTask.FOLLOW_UP -> AiResult.FollowUp(o.text(240, "q") ?: return null)
            AiTask.RATE_ANSWER, AiTask.RATE_ESSAY -> {
                val marks = (if (task == AiTask.RATE_ESSAY) listOf(Prompts.WRITTEN) else listOf(Prompts.STORY, Prompts.TECHNICAL)).map { scale -> scale.map { o[it.name] as? JsonObject } }.find { null !in it } ?: return null
                AiResult.Rating(marks.map { m -> Mark(m!!["quote"]?.string() ?: return null, (m["mark"] as? JsonPrimitive)?.intOrNull?.takeIf { it in 1..5 } ?: return null) }, o.text(280, "improvement") ?: return null)
            }
            AiTask.CHECK_KEY -> AiResult.Solution(o.texts(6, 240, "steps") ?: return null, o.text(80, "answer") ?: return null)
            AiTask.REVIEW_CODE -> AiResult.CodeReview(o.texts(5, 400, "mistakes") ?: return null, o.text(400, "speed") ?: return null, o.text(1_200, "improvement") ?: return null)
        }
    }

    /** Models at home often think aloud first, or put a fence around the JSON. */
    private fun json(raw: String): JsonObject? {
        val text = raw.substringAfterLast("</think>"); val from = text.indexOf('{'); val to = text.lastIndexOf('}'); if (from < 0 || to < from) return null
        return try { Json.parseToJsonElement(text.substring(from, to + 1)) as? JsonObject } catch (_: SerializationException) { null }
    }
    private fun Any.string(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
    private fun JsonObject.text(most: Int, vararg names: String): String? = names.firstNotNullOfOrNull { this[it] }?.string()?.takeIf { it.isNotEmpty() }?.let { shorten(it, most) }
    private fun JsonObject.texts(most: Int, each: Int, vararg names: String): List<String>? = (names.firstNotNullOfOrNull { this[it] } as? JsonArray)?.map { it.string() ?: return null }?.filter { it.isNotEmpty() }?.take(most)?.map { shorten(it, each) }

    /** Ends with the last whole sentence that fits, or with the last whole word. */
    internal fun shorten(text: String, most: Int): String {
        if (text.length <= most) return text
        val cut = text.take(most); val sentence = cut.lastIndexOfAny(charArrayOf('.', '!', '?')).takeIf { it > most / 2 }
        return if (sentence != null) cut.take(sentence + 1) else cut.substringBeforeLast(' ').trimEnd(',', ';', ':') + "…"
    }
}
