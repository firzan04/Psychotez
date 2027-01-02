package com.assessforge.proedge.core.importer

import androidx.room3.withWriteTransaction
import id.psychotez.content.db.AnswerKeyEntity
import id.psychotez.content.db.AssetEntity
import id.psychotez.content.db.BankEntity
import id.psychotez.content.db.BankSectionEntity
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.DuplicatePairEntity
import id.psychotez.content.db.ExplanationEntity
import id.psychotez.content.db.ImportCandidateEntity
import id.psychotez.content.db.ImportIssueEntity
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.ItemAssetEntity
import id.psychotez.content.db.ItemBodyEntity
import id.psychotez.content.db.ItemEntity
import id.psychotez.content.db.ItemSourceRefEntity
import id.psychotez.content.db.ItemTagEntity
import id.psychotez.content.db.SkillEntity
import id.psychotez.content.db.StimulusBodyEntity
import id.psychotez.content.db.StimulusEntity
import id.psychotez.content.db.settlePairs
import id.psychotez.content.imports.BankReader
import id.psychotez.content.imports.CapturedFigure
import id.psychotez.content.imports.Catalogue
import id.psychotez.content.imports.CatalogueSection
import id.psychotez.content.imports.CheckedDraft
import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.CutPicture
import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.Identity
import id.psychotez.content.imports.IssueCode
import id.psychotez.content.imports.NearRepeats
import id.psychotez.content.imports.QuestionFile
import id.psychotez.content.imports.QuestionSheet
import id.psychotez.content.imports.SectionDrafts
import id.psychotez.content.imports.StoredFigure
import id.psychotez.content.imports.check
import id.psychotez.content.imports.corrected
import id.psychotez.content.imports.figureHash
import id.psychotez.content.imports.optionCount
import id.psychotez.content.imports.plainText
import id.psychotez.content.imports.reviewedExactly
import id.psychotez.content.imports.severity
import id.psychotez.content.imports.sha256
import id.psychotez.content.imports.template
import id.psychotez.content.imports.translationPolicy
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.AssetKind
import id.psychotez.content.model.Block
import id.psychotez.content.model.CandidateState
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Correction
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.content.model.PairDecision
import id.psychotez.content.model.ReviewMode
import id.psychotez.content.model.TextOrigin
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

private val BLOCKS = ListSerializer(Block.serializer())
private val LETTERS = Regex("\\p{L}{3}")
/** An explanation that names an option by its letter is wrong as soon as the options are shuffled. */
private val NAMES_OPTION = Regex("(?i)\\b(pilihan|opsi|option) [A-E]\\b")
const val TAG_FIXED_ORDER = "fixed-order"

/** What an import did, shown in its report. [again]: the file was already there, and nothing had to be done. */
@Serializable
data class SavedCounts(val added: Int = 0, val merged: Int = 0, val updated: Int = 0, val unchanged: Int = 0, val toReview: Int = 0, val withoutKey: Int = 0, val blocked: Int = 0, val pagesFailed: Int = 0, val again: Boolean = false) {
    val questions get() = added + merged + updated + unchanged
    fun toJson() = ContentJson.encodeToString(serializer(), this)

    companion object { fun of(json: String?): SavedCounts = json?.let { ContentJson.decodeFromString(serializer(), it) } ?: SavedCounts() }
}

/**
 * Puts the questions of one file into the database, one section per transaction. Saving the same section again
 * changes nothing, so an import that was cut off simply starts over.
 */
class BankSaver(private val db: ContentDatabase, private val catalogue: Catalogue, private val reader: BankReader, private val corrections: Corrections, private val job: ImportJobEntity, private val now: () -> Long) {
    private val dao = db.imports()
    private val bank = catalogue.bank(reader.bankId)
    private val sections: Map<String, CatalogueSection> = bank.sections.associateBy { it.code }
    private val sha get() = job.sourceSha256
    private val found = HashMap<String, Int>()
    /** Wording without the answer, to notice when a file gives two answers to one question. */
    private val wordings = HashMap<String, Pair<String, String>>()
    var counts = SavedCounts(); private set

    private fun sectionId(code: String) = "${bank.id}:$code"

    suspend fun open() = db.withWriteTransaction {
        dao.putSkills(catalogue.skills.map { SkillEntity(it.id, it.domain, it.titleId, it.titleEn) })
        val (titleEn, titleId) = bank.titleEn?.let { it to (bank.titleId ?: it) } ?: BankTitles.of(bank.id)
        // Many of the interview prompts are odd, and all of them are general, so they wait until the user wants them.
        dao.addBank(BankEntity(bank.id, sha, titleId, titleEn, bank.numberLocale, bank.shuffle, bank.expected, enabled = bank.id !in BankTitles.OFF_AT_FIRST))
        if (!reader.partial) dao.setBankSource(bank.id, sha)
        dao.putSections(bank.sections.mapIndexed { i, s ->
            val title = catalogue.skills.find { it.id == s.skill }
            val before = db.items().section(sectionId(s.code)) // a second file of the same bank may not repeat the texts
            BankSectionEntity(sectionId(s.code), bank.id, i + 1, s.skill, s.titleId ?: title?.titleId, s.titleEn ?: title?.titleEn, before?.instructionId, before?.instructionEn, before?.hintId, before?.hintEn, s.seconds, s.secondsGuessed, s.expected)
        })
        dao.dropIssues(job.id); dao.dropCandidates(job.id)
    }

    /** One question on its way into the tables. */
    private class Row(val item: ItemEntity, val body: ItemBodyEntity, val keys: List<AnswerKeyEntity>, val explanation: ExplanationEntity?, val tags: List<ItemTagEntity>, val figures: Map<String, String>, val template: String)

    suspend fun save(section: SectionDrafts) {
        for ((code, drafts) in section.items.groupBy { it.item.sectionCode }) {
            val entry = checkNotNull(sections[code]) { "section $code is not in the catalogue" }
            val before = found[code] ?: 0
            found[code] = before + drafts.size
            db.withWriteTransaction {
                saveShared(section, drafts)
                saveQuestions(entry, drafts, before)
                val hint = section.hint.plain(); val instruction = section.instruction.plain()
                if (hint != null || instruction != null) dao.setSectionTexts(sectionId(code), hint, instruction.takeIf { section.instructionLang == "id" }, instruction.takeIf { section.instructionLang != "id" })
            }
        }
        val lost = List(section.repeated.size) { i -> issue(IssueCode.REPEATED_ID, null, section.repeated[i], null) } + if (section.orphans > 0) listOf(issue(IssueCode.ORPHAN_LINE, null, null, null, "${section.code}: ${section.orphans}")) else emptyList()
        if (lost.isNotEmpty()) dao.addIssues(lost)
    }

    private fun List<Block>.plain(): String? = filterIsInstance<Block.Text>().joinToString("\n") { b -> b.runs.joinToString("") { it.t } }.ifEmpty { null }

    /** Texts, tables and charts that several questions share. */
    private suspend fun saveShared(section: SectionDrafts, drafts: List<Draft>) {
        val used = drafts.mapNotNull { it.item.stimulusId }.toSet()
        val shared = section.stimuli.filter { it.id in used }
        if (shared.isEmpty()) return
        dao.putStimuli(shared.map { s -> StimulusEntity("${bank.id}:${s.id}", bank.id, sha256(json(corrections.shared(s.id, s.blocks)))) })
        dao.putStimulusBodies(shared.map { s -> StimulusBodyEntity("${bank.id}:${s.id}", Lang.valueOf(s.lang.uppercase()), TextOrigin.SOURCE, json(corrections.shared(s.id, s.blocks))) })
        saveFigures(shared.flatMap { it.figures.values })
        sharedFigures = shared.associate { it.id to it.figures.keys }
        sharedHashes = shared.associate { it.id to sha256(json(it.blocks)) }
    }
    private var sharedFigures: Map<String, Set<String>> = emptyMap()
    private var sharedHashes: Map<String, String> = emptyMap()

    private suspend fun saveFigures(figures: Collection<StoredFigure>) {
        dao.putAssets(figures.distinctBy { it.sha256 }.map { f ->
            when (f) {
                is CapturedFigure -> AssetEntity(f.sha256, AssetKind.VECTOR, f.figure.w, f.figure.h, f.json, null, f.json.length)
                is CutPicture -> AssetEntity(f.sha256, AssetKind.RASTER, f.width, f.height, null, f.file, f.bytes)
            }
        })
    }

    private suspend fun saveQuestions(section: CatalogueSection, drafts: List<Draft>, before: Int) {
        val time = now()
        val rules = reader.rules(section.code, drafts)
        val issues = ArrayList<ImportIssueEntity>(); val blocked = ArrayList<ImportCandidateEntity>(); val refs = ArrayList<ItemSourceRefEntity>()
        val fresh = LinkedHashMap<String, Row>()                 // by item id
        val freshHashes = HashMap<String, String>()              // content hash to item id
        val lowered = HashMap<String, ItemEntity>()              // stored items whose level changes
        for ((position, original) in drafts.withIndex()) {
            if (reader.partial && dao.item("${bank.id}:${original.item.printedId}").let { it != null && it.status != ItemStatus.RETIRED }) {
                refs += ItemSourceRefEntity(sha, original.item.printedId, "${bank.id}:${original.item.printedId}", original.item.page, original.item.keyPage, original.item.level, job.profileVersion)
                counts = counts.copy(merged = counts.merged + 1)
                continue
            }
            val correction = corrections[original.item.printedId]
            val checked = check(corrections.mend(original).corrected(correction), section.usage, rules, correction?.status, correction?.why)
            val draft = checked.draft.item
            val id = "${bank.id}:${draft.printedId}"
            // A question tells its faults only once, however often it is printed.
            fun report(itemId: String?) { for (code in checked.issues) issues += issue(code, itemId, draft.printedId, draft.page) }
            if (checked.status == null) {
                blocked += ImportCandidateEntity(0, job.id, draft.printedId, section.code, draft.page, CandidateState.BLOCKED, ContentJson.encodeToString(ItemDraft.serializer(), draft), null)
                report(null)
                counts = counts.copy(blocked = counts.blocked + 1)
                continue
            }
            // The printed key counts here, so that a correction does not change which questions are the same.
            val identity = Identity(original.item.body, original.item.key, draft.stimulusId?.let { sharedHashes[it] })
            val content = if (reader.complete) sha256("$id ${identity.content}") else identity.content
            var row = row(section, before + position + 1, id, checked, content, correction?.why, time)
            val other = wordings.putIfAbsent(identity.withoutKey, id to identity.content)
            if (other != null && other.second != identity.content) {
                issues += issue(IssueCode.SAME_TEXT_DIFFERENT_KEY, null, draft.printedId, draft.page, other.first)
                if (correction?.status != Correction.CHECKED) row = row.doubted()
                if (corrections[other.first.substringAfter(':')]?.status != Correction.CHECKED) fresh[other.first]?.let { fresh[other.first] = it.doubted() } ?: dao.item(other.first)?.let { dao.updateItems(listOf(it.copy(status = ItemStatus.NEEDS_REVIEW, statusReason = IssueCode.SAME_TEXT_DIFFERENT_KEY.name))) }
            }
            val home: String
            val stored = dao.item(id)
            val twin = freshHashes[content] ?: dao.itemByContent(content)
            if (twin != null && twin != id) {
                home = twin
                if (stored != null && stored.status != ItemStatus.RETIRED) {
                    // This question was a different one before and now equals an older one.
                    dao.moveRefs(id, twin)
                    dao.updateItems(listOf(stored.copy(status = ItemStatus.RETIRED, statusReason = "MERGED_INTO:$twin", updatedAt = time)))
                }
                val level = draft.level
                val pending = fresh[twin]
                if (pending != null) fresh[twin] = Row(pending.item.withLevel(level), pending.body, pending.keys, pending.explanation, pending.tags, pending.figures, pending.template)
                else {
                    val target = lowered[twin] ?: dao.item(twin)!!
                    if (target.status == ItemStatus.RETIRED && target.statusReason == REMOVED) {
                        // Its bank was removed. This file brings the same question back.
                        write(Row(row.item.copy(id = twin, bankId = target.bankId, sectionId = target.sectionId, ordinal = target.ordinal), row.body.copy(itemId = twin), row.keys.map { it.copy(itemId = twin) }, row.explanation?.copy(itemId = twin), row.tags.map { it.copy(itemId = twin) }, row.figures, row.template), checked.draft.figures, target)
                    } else target.withLevel(level).let { if (it != target) lowered[twin] = it }
                }
                counts = counts.copy(merged = counts.merged + 1)
            } else {
                home = id
                if (stored == null) {
                    fresh[id] = row
                    freshHashes[content] = id
                    pendingFigures += checked.draft.figures
                    counts = counts.copy(added = counts.added + 1)
                } else if (write(row, checked.draft.figures, stored)) counts = counts.copy(updated = counts.updated + 1) else counts = counts.copy(unchanged = counts.unchanged + 1)
                if (row.item.status == ItemStatus.NEEDS_REVIEW) counts = counts.copy(toReview = counts.toReview + 1)
                if (row.item.status == ItemStatus.UNKEYED) counts = counts.copy(withoutKey = counts.withoutKey + 1)
                report(id)
            }
            refs += ItemSourceRefEntity(sha, draft.printedId, home, draft.page, draft.keyPage, draft.level, job.profileVersion)
        }
        insert(section, fresh.values)
        if (lowered.isNotEmpty()) dao.updateItems(lowered.values.toList())
        dao.putSourceRefs(refs)
        dao.addIssues(issues)
        if (blocked.isNotEmpty()) dao.putCandidates(blocked)
    }

    private val pendingFigures = HashMap<String, StoredFigure>()

    private suspend fun insert(section: CatalogueSection, rows: Collection<Row>) {
        val groups = rows.groupBy { it.template }.filter { it.value.size > 1 }.mapValues { (template, _) -> "${sectionId(section.code)}~${sha256(template).take(12)}" }
        saveFigures(pendingFigures.values); pendingFigures.clear()
        dao.insertItems(rows.map { it.item.copy(cloneGroupId = groups[it.template]) })
        dao.insertBodies(rows.map { it.body })
        dao.putKeys(rows.flatMap { it.keys })
        dao.putExplanations(rows.mapNotNull { it.explanation })
        dao.putTags(rows.flatMap { it.tags })
        dao.putItemAssets(rows.flatMap { r -> r.figures.map { (slot, hash) -> ItemAssetEntity(r.item.id, slot, hash) } })
    }

    /** Replaces what came from the file and keeps what the user wrote. Returns false when nothing has changed. */
    private suspend fun write(row: Row, figures: Map<String, StoredFigure>, stored: ItemEntity): Boolean {
        val id = stored.id
        val body = dao.sourceBody(id); val keys = dao.keys(id); val mine = keys.filter { it.origin == KeyOrigin.USER }
        val completed = stored.statusReason == IssueCode.FIGURE_MISSING.name && row.item.statusReason != stored.statusReason // now its picture came along
        // Somebody has looked at it since.
        val settled = stored.status == ItemStatus.NEEDS_REVIEW && stored.statusReason != REPORTED && row.item.status != ItemStatus.NEEDS_REVIEW
        val same = !completed && !settled && stored.status != ItemStatus.RETIRED && body?.bodyJson == row.body.bodyJson && dao.sourceExplanation(id)?.blocksJson == row.explanation?.blocksJson &&
            (keys - mine.toSet()).associate { it.origin to it.keyJson } == row.keys.associate { it.origin to it.keyJson } && stored.contentHash == row.item.contentHash
        if (same) return false
        dao.dropBody(id); dao.dropKeys(id); dao.dropExplanation(id); dao.dropItemAssets(id); dao.dropTags(id)
        saveFigures(figures.values)
        val item = row.item.copy(cloneGroupId = stored.cloneGroupId, revision = stored.revision + 1)
        dao.updateItems(listOf(if (mine.isEmpty()) item else item.copy(status = ItemStatus.ACTIVE, statusReason = null, activeKeyOrigin = KeyOrigin.USER)))
        dao.insertBodies(listOf(row.body)); dao.putKeys(row.keys); row.explanation?.let { dao.putExplanations(listOf(it)) }
        dao.putTags(row.tags); dao.putItemAssets(row.figures.map { (slot, hash) -> ItemAssetEntity(id, slot, hash) })
        return true
    }

    private fun ItemEntity.withLevel(level: Int?): ItemEntity = if (level == null || level == levelKey) this else copy(levelKey = minOf(level, levelKey ?: level), levelConflict = levelConflict || levelKey != null)

    private fun Row.doubted() = Row(item.copy(status = ItemStatus.NEEDS_REVIEW, statusReason = IssueCode.SAME_TEXT_DIFFERENT_KEY.name), body, keys, explanation, tags, figures, template)

    private fun row(section: CatalogueSection, ordinal: Int, id: String, checked: CheckedDraft, hash: String, why: String?, time: Long): Row {
        val draft = checked.draft.item; val body = draft.body
        val skill = checkNotNull(catalogue.skillOf(bank.id, section, draft.printedId, draft.tags)) { "no skill for ${draft.printedId}" }
        val plain = body.plainText
        val lang = if (LETTERS.containsMatchIn(plain)) Lang.valueOf(draft.lang.uppercase()) else Lang.ZXX
        val item = ItemEntity(
            id = id, bankId = bank.id, sectionId = sectionId(section.code), ordinal = ordinal, skillId = skill, domain = catalogue.skills.first { it.id == skill }.domain,
            type = checked.type, usage = section.usage, status = checked.status!!, statusReason = checked.reason, levelKey = draft.level, levelConflict = false, stepCount = draft.stepCount,
            optionCount = body.response.optionCount, targetSeconds = draft.tags.firstNotNullOfOrNull { t -> if (t.startsWith(QuestionSheet.SECONDS)) t.substring(QuestionSheet.SECONDS.length).toInt() else null } ?: section.seconds, reviewMode = if (reviewedExactly(skill)) ReviewMode.EXACT else ReviewMode.SIBLING,
            sourceLang = lang, translationPolicy = translationPolicy(skill), stimulusId = draft.stimulusId?.let { "${bank.id}:$it" }, stimulusOrdinal = draft.stimulusOrdinal,
            cloneGroupId = null, contentHash = hash, figureHash = body.figureHash(), activeKeyOrigin = checked.activeKey, revision = 1, updatedAt = time,
        )
        val fixed = if (bank.shuffle && draft.explanation.any { it is Block.Text && NAMES_OPTION.containsMatchIn(it.runs.joinToString("") { r -> r.t }) }) listOf(TAG_FIXED_ORDER) else emptyList()
        return Row(
            item,
            ItemBodyEntity(itemId = id, lang = lang, origin = TextOrigin.SOURCE, bodyJson = ContentJson.encodeToString(ItemBody.serializer(), body), plainText = plain),
            checked.keys.map { (origin, key) -> AnswerKeyEntity(id, origin, ContentJson.encodeToString(AnswerKey.serializer(), key), if (origin == KeyOrigin.COMPUTED) why else null, time) },
            if (draft.explanation.isEmpty()) null else ExplanationEntity(id, reader.explanationLang, TextOrigin.SOURCE, json(draft.explanation)),
            (draft.tags + fixed).distinct().map { ItemTagEntity(it, id) },
            checked.draft.figures.keys.withIndex().associate { (i, hash) -> "f$i" to hash } + draft.stimulusId?.let { sharedFigures[it] }.orEmpty().withIndex().associate { (i, hash) -> "s$i" to hash },
            body.template(),
        )
    }

    private fun json(blocks: List<Block>) = ContentJson.encodeToString(BLOCKS, blocks)
    private fun issue(code: IssueCode, itemId: String?, printedId: String?, page: Int?, detail: String? = null) = ImportIssueEntity(0, job.id, itemId, printedId, page, code.severity, code.name, detail, null)

    suspend fun pageFailed(page: Int) = dao.addIssues(listOf(issue(IssueCode.PAGE_FAILED, null, null, page)))

    /** After the last section: are all there, and does any question nearly equal one from another file? */
    suspend fun finish() {
        dao.addIssues(bank.sections.filter { s -> s.expected != null && found[s.code] != s.expected && (!reader.partial || s.code in found) }.map { s -> issue(IssueCode.SECTION_COUNT, null, null, null, "${s.code}: ${found[s.code] ?: 0}/${s.expected}") })
        val pairs = if (reader.complete) emptyList() else dao.skillsOf(bank.id).flatMap { skill ->
            // The questions of a big bank are made from templates and resemble each other on purpose.
            val texts = dao.comparable(skill).filter { !QuestionFile.brought(it.bankId) }.map { NearRepeats.Text(it.itemId, it.text, it.bankId.takeIf { id -> id in BankTitles.GENERATED }) }
            NearRepeats().find(texts)
        }.filter { it.a.startsWith("${bank.id}:") || it.b.startsWith("${bank.id}:") }
        dao.putPairs(pairs.map { DuplicatePairEntity(it.a, it.b, it.score, PairDecision.PENDING) })
        db.settlePairs(corrections.pairs, now())
        val unused = dao.orphanAssets()
        if (unused.isNotEmpty()) unused.map { it.sha256 }.chunked(500).forEach { dao.dropAssets(it) }
    }

    private companion object { const val REMOVED = "BANK_REMOVED"; const val REPORTED = "REPORTED" }
}

/** Names that the app gives to the files it knows, in English and Indonesian. */
object BankTitles {
    val GENERATED = setOf("b51", "ugb", "adu", "iqs", SheetImporter.BANK, DemoSet.BANK)
    val OFF_AT_FIRST = setOf("pet")
    private val TITLES = mapOf(
        "b51" to ("Reasoning: 51 families" to "Penalaran: 51 keluarga"),
        "ugb" to ("New-generation tests" to "Tes generasi baru"),
        "adu" to ("Puzzles in 18 types and 5 levels" to "Teka-teki 18 jenis, 5 taraf"),
        "iqs" to ("Mock-up tests: 15 packages" to "Tes tiruan: 15 paket"),
        "sova" to ("Online assessment workbook" to "Buku kerja asesmen online"),
        "tal" to ("Recruitment test, seven parts" to "Tes rekrutmen, tujuh bagian"),
        "cog" to ("Cognitive test, 45 questions" to "Tes kognitif, 45 soal"),
        "pst" to ("Perceptual speed" to "Kecepatan persepsi"),
        "ppm" to ("Personality: ten instruments" to "Kepribadian: sepuluh instrumen"),
        SheetImporter.BANK to ("My own questions" to "Soal buatan sendiri"),
        DemoSet.BANK to ("40 demo questions" to "40 soal contoh"),
        "pet" to ("Interview questions from your book" to "Pertanyaan wawancara dari bukumu"),
    )
    fun of(bankId: String): Pair<String, String> = TITLES[bankId] ?: (bankId to bankId)
}
