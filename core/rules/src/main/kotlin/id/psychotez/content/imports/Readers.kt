package id.psychotez.content.imports

import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.Lang

/** The pages of an open file. */
interface PageSource {
    val pageCount: Int
    /** @param number counts from 1. Null for a page that cannot be read. */
    fun page(number: Int): PdfPage?
    /** Cuts a picture out of a page, without the marks of an earlier reader, and keeps it. Null where that is not possible. */
    fun picture(page: PdfPage, area: Area): StoredFigure? = null
}

/** Fewer questions than the file is known to hold: its layout has changed, and nothing may be saved. */
class LayoutChanged(val found: Int, val expected: Int) : Exception("found $found of $expected questions")

/** Reads the questions out of one kind of file. A higher [version] reads files again that were imported before. */
interface BankReader {
    val profileId: String
    val version: Int
    val bankId: String
    /** How often every page is asked for. */
    val passes: Int
    val explanationLang: Lang get() = Lang.ID
    /** The file repeats a part of a bank whose main file tells more. Its questions only become a second place to find them. */
    val partial: Boolean get() = false
    /** The file brings tests that need all its questions. They stay in its own bank, also when a book has the same ones. */
    val complete: Boolean get() = false
    fun rules(section: String, drafts: List<Draft>): CheckRules

    /** Works section by section while the result is read, so that a thick book needs little memory. */
    fun sections(file: PageSource): Sequence<SectionDrafts>
}

private const val ENOUGH = 0.9

fun requireEnough(found: Int, expected: Int) { if (found < expected * ENOUGH) throw LayoutChanged(found, expected) }

/** A section of drawings holds a question without one only when a drawing was missed. */
internal fun List<Draft>.mostlyDrawn(): Boolean = count { it.item.body.figureHash() != null } >= size * ENOUGH

/** The four big banks. They were set with LaTeX and share one layout. */
class LatexBank(private val profile: BankProfile) : BankReader {
    override val profileId get() = profile.id
    override val version get() = profile.version
    override val bankId get() = profile.bankId
    override val passes get() = 2

    override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 3..5, figuresExpected = drafts.mostlyDrawn(), firstReview = section.startsWith("X"))

    override fun sections(file: PageSource) = sequence {
        // The first time through: which words does the file write with a hyphen, and is every question there?
        val hyphens = Hyphens(); var found = 0
        val counter = BankParser(profile) { found += it.items.size }
        for (n in 1..file.pageCount) for (line in file.page(n)?.let(profile::lines).orEmpty()) { hyphens.learn(line); counter.feed(line) }
        counter.finish()
        requireEnough(found, profile.expected)

        val pool = FigurePool(); val pages = HashMap<Int, PdfPage>(); val ready = ArrayDeque<ParsedSection>()
        val parser = BankParser(profile) { ready += it }
        fun drafts(section: ParsedSection): SectionDrafts = read(section, QuestionReader(section, hyphens, profile.minY, profile.maxY, profile.columns, pool) { pages.getValue(it) }, hyphens)
        for (n in 1..file.pageCount) {
            val page = file.page(n) ?: continue
            pages[n] = page
            for (line in profile.lines(page)) parser.feed(line)
            while (ready.isNotEmpty()) yield(drafts(ready.removeFirst()))
            if (parser.idle) pages.clear() else parser.firstPage?.let { first -> pages.keys.removeAll { it < first } }
        }
        parser.finish()
        while (ready.isNotEmpty()) yield(drafts(ready.removeFirst()))
    }

    private val families = FamilyDrafts(profile.bankId)
    private val levels = LevelDrafts()
    private val packages = PackageDrafts()

    private fun read(section: ParsedSection, reader: QuestionReader, hyphens: Hyphens): SectionDrafts {
        fun text(lines: List<TextLine>, head: Regex): List<Block> = head.replaceFirst(hyphens.join(lines.map { it.text }), "").let { if (it.isEmpty()) emptyList() else listOf(textBlock(it)) }
        val drafts = when (profile.id) {
            "latex-package" -> packages.draft(reader, section)
            "latex-level" -> SectionDrafts(section.code, section.items.values.map { levels.draft(reader, section, it) }, orphans = section.orphans.size)
            else -> SectionDrafts(section.code, section.items.values.map { families.draft(reader, section, it) }, orphans = section.orphans.size)
        }
        return SectionDrafts(drafts.code, drafts.items, drafts.stimuli, text(section.hint, HINT), text(section.intro, INSTRUCTION), drafts.orphans, section.repeated.map { it.printedId }, if (profile.id == "latex-level") "id" else "en")
    }

    private companion object {
        val HINT = Regex("^Petunjuk\\.\\s*")
        val INSTRUCTION = Regex("^(Instruction \\(as it[^)]*\\)|Perintah baku)\\.?\\s*")
    }
}

/** Why a file is turned away, and which reader takes the others. */
object FileKinds {
    sealed interface Kind
    data class Questions(val reader: BankReader) : Kind
    /** Holds results of a person. */
    data object Private : Kind
    /** Tells people what to answer in a personality test. */
    data object Coaching : Kind
    /** Can still become a book to search in. */
    data object Unknown : Kind

    private val PRIVATE = setOf("a00f2a75579422bb")
    /** The personality statements of the recruitment test once more, in a file of their own. */
    private val STATEMENTS = setOf("e30f99ac9f74e4fc")
    private val COACHING = setOf("1d400786f681269c", "1b6874e40b827418")

    /**
     * @param opening the first 40 lines of the file
     * @param instrumentKeys checked keys of the personality book
     */
    fun find(sha256: String, opening: String, instrumentKeys: Map<String, AnswerKey> = emptyMap()): Kind {
        val start = sha256.take(16)
        if (start in PRIVATE || "Quantitative Post-Hoc Analysis" in opening) return Private
        if (start in COACHING) return Coaching
        if (start in STATEMENTS) return Questions(RecruitmentBank(alone = true))
        fun has(vararg words: String) = words.all { it in opening }
        return when {
            has("BANK SOAL LATIHAN", "51 KELUARGA") -> Questions(LatexBank(FAMILY_51))
            has("UJIAN GENERASI BERIKUTNYA") -> Questions(LatexBank(NEXT_GEN))
            has("BANK SOAL ADU JUARA") -> Questions(LatexBank(ADU_JUARA))
            has("Mock-Up Tes IQ") -> Questions(LatexBank(MOCK_UP))
            has("SOVA ONLINE ASSESSMENT", "WORKBOOK") -> Questions(WorkbookBank())
            has("ODP BTN") -> Questions(RecruitmentBank())
            has("Syarat dan Ketentuan Tes") -> Questions(CognitiveBank())
            has("PERSONALITY ASSESSMENT MASTERY") -> Questions(InstrumentBook(instrumentKeys))
            has("Petroleum", "RED-HOT CAREER") -> Questions(PromptListBank())
            has("PERCEPTUAL SPEED TEST") -> Questions(PlainListBank())
            else -> Unknown
        }
    }
}
