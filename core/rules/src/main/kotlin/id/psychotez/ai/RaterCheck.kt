package id.psychotez.ai

import id.psychotez.content.model.Lang
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Two invented answers to one question. Nobody has to argue about which one is better. */
@Serializable data class RaterPair(val lang: Lang, val technical: Boolean, val question: String, val weak: String, val strong: String) {
    fun ask(strong: Boolean) = AiAsk.RateAnswer(REF, SpokenAnswer(question, if (strong) this.strong else weak, technical), lang)
    companion object { const val REF = "rater-check" }
}

/** Before a small model may rate the user, it has to sort five pairs the right way round. */
object RaterCheck {
    val pairs: List<RaterPair> by lazy { Json.decodeFromString(ListSerializer(RaterPair.serializer()), checkNotNull(RaterCheck::class.java.getResourceAsStream("/ai/rater_pairs.json")).bufferedReader().use { it.readText() }) }
    /** A mark without proof counts as the lowest one. */
    fun sum(r: AiResult.Rating) = r.marks.sumOf { it.mark ?: 1 }
    /** Equal marks are not enough. */
    fun sorts(weak: AiResult.Rating, strong: AiResult.Rating) = sum(strong) > sum(weak)
}
