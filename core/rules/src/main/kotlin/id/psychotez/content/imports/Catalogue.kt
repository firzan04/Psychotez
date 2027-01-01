package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Correction
import id.psychotez.content.model.CorrectionPack
import id.psychotez.content.model.Domain
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run
import id.psychotez.content.model.TranslationPolicy
import id.psychotez.content.model.Usage
import kotlinx.serialization.Serializable

/** catalogue.json: which skills exist, and which section of which file trains them. It holds no question text. */
@Serializable data class Catalogue(val v: Int, val skills: List<CatalogueSkill>, val banks: List<CatalogueBank>, val skillByPattern: Map<String, String>, val skillByNumber: Map<String, Map<String, String>>) {
    fun bank(id: String) = banks.first { it.id == id }

    /** The skill of a question: that of its section, or the one that it names itself, or that of its printed pattern code or its number. */
    fun skillOf(bankId: String, section: CatalogueSection, printedId: String, tags: List<String>): String? =
        section.skill
            ?: skillTag(tags)
            ?: tags.firstNotNullOfOrNull { tag -> if (tag.startsWith("pattern:")) skillByPattern[tag.substring(8)] else null }
            ?: printedId.takeLastWhile { it.isDigit() }.toIntOrNull()?.let { number ->
                skillByNumber["$bankId.${section.code}"]?.entries?.firstOrNull { (_, ranges) ->
                    ranges.split(',').any { r -> val ends = r.split('-').map { it.trim().toInt() }; number in ends.first()..ends.last() }
                }?.key
            }
}
@Serializable data class CatalogueSkill(val id: String, val domain: Domain, val titleEn: String, val titleId: String)
@Serializable data class CatalogueBank(val id: String, val numberLocale: String, val shuffle: Boolean, val expected: Int? = null, val sections: List<CatalogueSection>, val titleEn: String? = null, val titleId: String? = null)
@Serializable data class CatalogueSection(val code: String, val skill: String? = null, val expected: Int? = null, val seconds: Int, val secondsGuessed: Boolean = false, val usage: Usage = Usage.PRACTICE, val titleEn: String? = null, val titleId: String? = null)

fun translationPolicy(skill: String): TranslationPolicy = when {
    skill == "log.language" || skill.substringBefore('.') in setOf("ver", "eng", "per") -> TranslationPolicy.LOCKED
    skill in setOf("log.letter_pattern", "num.numeral_system", "log.password") || skill.substringBefore('.') in setOf("spd", "mem") -> TranslationPolicy.STEM_ONLY
    else -> TranslationPolicy.FREE
}

private val WORD_LISTS = setOf("ver.analogy", "ver.completion", "ver.vocabulary_id", "eng.vocabulary")
/** True for questions that ask for a word to be known. Only the same question can repeat them. */
fun reviewedExactly(skill: String) = skill in WORD_LISTS

/** Corrections of one file, by printed number. */
class Corrections(packs: List<CorrectionPack>, sha256: String) {
    private val byId: Map<String, Correction> = packs.flatMap { it.corrections }.filter { sha256.startsWith(it.source) }.associateBy { it.id }
    val size get() = byId.size
    /** Changes when a new pack corrects this file differently. The file is then read again. */
    val fingerprint: String = sha256(byId.entries.sortedBy { it.key }.joinToString("\n") { it.value.toString() }).take(16)
    operator fun get(printedId: String): Correction? = byId[printedId]
}

private val HOW_MANY = Regex("\\s*Sebutkan \\d+ nomornya\\.?\\s*$")

/** Puts a corrected answer beside the printed one. A sentence that asks for the wrong number of tiles goes. */
fun Draft.corrected(correction: Correction?): Draft {
    if (correction == null) return this
    var body = item.body
    val key = correction.key
    val cells = body.response
    if (key is AnswerKey.Cells && cells is Response.Cells && cells.exactly != null && cells.exactly != key.ids.size) {
        body = body.copy(response = cells.copy(exactly = key.ids.size), stem = body.stem.mapNotNull { block ->
            if (block !is Block.Text) return@mapNotNull block
            val rest = HOW_MANY.replace(block.plain, "")
            if (rest.length == block.plain.length) block else if (rest.isEmpty()) null else Block.Text(listOf(Run(rest)))
        })
    }
    return Draft(
        item.copy(body = body, tags = item.tags + correction.tags, explanation = if (correction.hideExplanation) emptyList() else item.explanation),
        figures, issues, key ?: computed, retired,
    )
}
