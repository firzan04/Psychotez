package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.Response
import id.psychotez.content.model.Usage
import id.psychotez.content.model.VectorFigure
import id.psychotez.pack.Both
import id.psychotez.pack.Pack
import id.psychotez.pack.PackGroup
import kotlinx.serialization.Serializable

/**
 * A file with questions that are ready to use, and the tests made of them. It becomes a bank of its own.
 * docs/question-file.md describes it.
 *
 * @property numbers the language that decides between 1.5 and 1,5 in the questions
 * @property shuffle whether the app may mix the options
 * @property stays the questions may not be passed on, so that no model outside the phone ever sees them
 * @property drawings line drawings by the SHA-256 of their JSON. A question names a drawing or picture by this number
 * @property pictures sizes of the pictures that lie beside this file in a ZIP, by the SHA-256 of each file
 */
@Serializable data class QuestionFile(
    val v: Int, val kind: String, val id: String, val title: Both, val lang: String = "id", val numbers: String = "id", val shuffle: Boolean = false, val stays: Boolean = false,
    val sections: List<Section> = emptyList(), val shared: List<Shared> = emptyList(),
    val drawings: Map<String, VectorFigure> = emptyMap(), val pictures: Map<String, Size> = emptyMap(),
    val items: List<ItemDraft> = emptyList(), val tests: List<Pack> = emptyList(),
) {
    /** @property skill of all its questions. Without it each question has a tag such as "skill:num.series" */
    @Serializable data class Section(val code: String, val title: Both, val skill: String? = null, val seconds: Int = 60, val usage: Usage = Usage.PRACTICE, val instruction: String? = null)
    @Serializable data class Shared(val id: String, val blocks: List<Block>, val lang: String? = null)
    /** In points, 72 to an inch. */
    @Serializable data class Size(val w: Float, val h: Float)
    @Serializable private class Kind(val kind: String? = null)

    val bankId get() = (if (stays) STAYS else PREFIX) + id

    /** The bank as the catalogue of the app would describe it. */
    fun bank() = CatalogueBank(bankId, numbers, shuffle, items.size, sections.map { s ->
        CatalogueSection(s.code, s.skill, items.count { it.sectionCode == s.code }, s.seconds, usage = s.usage, titleEn = s.title.en, titleId = s.title.id)
    }, title.en, title.id)

    /**
     * The questions, section by section.
     * @param picture the stored picture with this SHA-256, or null when the file does not bring it
     */
    fun drafts(picture: (String, Size) -> StoredFigure?): Sequence<SectionDrafts> = sequence {
        val drawn = drawings.values.map(::CapturedFigure).associateBy { it.sha256 }; val stored = HashMap<String, StoredFigure?>()
        fun figure(hash: String) = drawn[hash] ?: stored.getOrPut(hash) { pictures[hash]?.let { picture(hash, it) } }
        fun figures(blocks: List<Block>) = blocks.allFigures().distinct()
        val texts = shared.associateBy { it.id }
        for (s in sections) {
            val own = items.filter { it.sectionCode == s.code }
            val drafts = own.map { i ->
                val names = (figures(i.body.stem + i.explanation) + i.body.response.figures()).distinct(); val found = names.mapNotNull { n -> figure(n)?.let { n to it } }.toMap()
                Draft(i, found, if (found.size < names.size) setOf(IssueCode.FIGURE_MISSING) else emptySet())
            }
            val used = own.mapNotNull { it.stimulusId }.distinct().mapNotNull { texts[it] }
            yield(SectionDrafts(
                s.code, drafts, used.map { t -> StimulusDraft(t.id, t.lang ?: lang, t.blocks, 0, figures(t.blocks).mapNotNull { n -> figure(n)?.let { n to it } }.toMap()) },
                instruction = s.instruction?.let { listOf(textOf(it)) }.orEmpty(), instructionLang = lang,
            ))
        }
    }

    /** Its tests, as packs of the user. "@" stands for the bank of this file, and "@code" for one of its sections. */
    fun packs(): List<Pack> = tests.map { t ->
        t.copy(id = "$bankId-${t.id}", group = PackGroup.OWN, from = title, copyOf = null, sections = t.sections.map { s ->
            s.copy(source = s.source.map { src -> src.copy(banks = src.banks.map { if (it == "@") bankId else it }, sections = src.sections.map { if (it.startsWith("@")) "$bankId:${it.drop(1)}" else it }) })
        })
    }

    /** What makes this file unusable, for the log. It never quotes a question. */
    private fun fault(skills: Set<String>): String? {
        val codes = sections.map { it.code }; val ids = items.map { it.printedId }; val texts = shared.map { it.id }
        fun known(i: ItemDraft) = sections.first { it.code == i.sectionCode }.skill ?: skillTag(i.tags)
        return when {
            !ID.matches(id) -> "id"
            items.isEmpty() && tests.isEmpty() -> "empty"
            codes.toSet().size < codes.size || codes.any { !CODE.matches(it) } -> "section codes"
            ids.toSet().size < ids.size || ids.any { it.isBlank() || it.length > 40 } -> "question ids"
            items.any { it.sectionCode !in codes } -> "section of a question"
            items.any { known(it) !in skills } -> "skill"
            items.any { i -> i.stimulusId != null && i.stimulusId !in texts } -> "shared text"
            items.any { i -> i.level != null && i.level !in 1..5 } -> "level"
            (items.map { it.lang } + lang + shared.mapNotNull { it.lang }).any { it != "id" && it != "en" } -> "language"
            sections.any { it.seconds !in 1..7200 } -> "seconds"
            drawings.any { (hash, drawing) -> CapturedFigure(drawing).sha256 != hash } -> "drawing"
            pictures.any { (hash, size) -> !HASH.matches(hash) || size.w <= 0 || size.h <= 0 } -> "picture"
            items.any { i -> i.key?.let { it !is AnswerKey.Scales && !it.fits(i.body) } == true } -> "key"
            tests.any { t -> !CODE.matches(t.id) || t.sections.any { s -> s.source.isEmpty() || s.source.any { src -> src.sections.any { it.startsWith("@") && it.drop(1) !in codes } } } } || tests.map { it.id }.toSet().size < tests.size -> "test"
            else -> null
        }
    }

    companion object {
        const val KIND = "questions"
        const val VERSION = 1
        /** Banks that came with such a file. Their ids never meet those of the app's own catalogue. */
        const val PREFIX = "f-"
        const val STAYS = "fs-"
        private val ID = Regex("[a-z0-9]{1,16}"); private val CODE = Regex("[A-Za-z0-9_.-]{1,40}"); private val HASH = Regex("[0-9a-f]{64}")

        fun isKind(text: String) = runCatching { ContentJson.decodeFromString(Kind.serializer(), text).kind == KIND }.getOrDefault(false)
        fun brought(bankId: String) = bankId.startsWith(PREFIX) || bankId.startsWith(STAYS)

        /** @throws QuestionFileRefused when nothing of it can be used */
        fun read(text: String, skills: Set<String>): QuestionFile {
            val file = try { ContentJson.decodeFromString(serializer(), text) } catch (error: IllegalArgumentException) { throw QuestionFileRefused(newer(text), error::class.simpleName.orEmpty()) }
            if (file.v > VERSION) throw QuestionFileRefused(true, "version ${file.v}")
            file.fault(skills)?.let { throw QuestionFileRefused(false, it) }
            return file
        }

        @Serializable private class Version(val v: Int = 0)
        private fun newer(text: String) = runCatching { ContentJson.decodeFromString(Version.serializer(), text).v > VERSION }.getOrDefault(false)
        private fun textOf(text: String) = Block.Text(listOf(id.psychotez.content.model.Run(text)))
    }
}

/** @property newer the file was made for a later version of the app */
class QuestionFileRefused(val newer: Boolean, val why: String) : Exception(why)

/** The skill that a question names itself, in a section with several. */
fun skillTag(tags: List<String>): String? = tags.firstOrNull { it.startsWith("skill:") }?.substringAfter(':')

private fun List<Block>.allFigures(): List<String> = flatMap { b ->
    when (b) {
        is Block.Figure -> listOf(b.asset)
        is Block.Hold -> b.blocks.allFigures()
        is Block.Tabs -> b.pages.flatMap { it.blocks.allFigures() }
        else -> emptyList()
    }
}

private fun Response.figures(): List<String> = when (this) {
    is Response.Choice -> options.flatMap { it.blocks.allFigures() }
    is Response.Cells -> assets
    is Response.Matrix -> rows.flatMap { it.blocks.allFigures() }
    else -> emptyList()
}
