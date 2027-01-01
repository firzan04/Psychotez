package com.assessforge.proedge.core.importer

import id.psychotez.backup.DecisionKind
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.SourceFileEntity
import id.psychotez.content.imports.BankReader
import id.psychotez.content.imports.Catalogue
import id.psychotez.content.imports.CatalogueBank
import id.psychotez.content.imports.CatalogueSection
import id.psychotez.content.imports.CatalogueSkill
import id.psychotez.content.imports.CheckRules
import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.PageSource
import id.psychotez.content.imports.QuestionSheet
import id.psychotez.content.imports.SectionDrafts
import id.psychotez.content.imports.SheetRefused
import id.psychotez.content.imports.XlsxFile
import id.psychotez.content.imports.sha256
import id.psychotez.content.imports.XlsxWriter
import id.psychotez.content.imports.plainText
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.Domain
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.JobState
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.Rights
import id.psychotez.progress.DecisionDao
import id.psychotez.progress.DecisionRow
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer

/** @property problems rows that were left out, as "sheet|row|kind" */
class SheetResult(val added: Int, val refused: String?, val problems: List<String>)

/** Takes questions that the user wrote in a spreadsheet, and gives them back in one. */
class SheetImporter(private val db: ContentDatabase, private val catalogue: Catalogue, private val decisions: DecisionDao, private val now: () -> Long = System::currentTimeMillis) {
    private val dao = db.imports()

    suspend fun add(file: File, sha256: String, name: String): SheetResult {
        val skills = catalogue.skills.mapTo(HashSet()) { it.id } + QuestionSheet.MIXED
        val sheet = QuestionSheet(skills)
        try {
            XlsxFile(file).use { xlsx ->
                // Once without saving, so that a file refused near its end leaves nothing behind.
                QuestionSheet(skills).read(xlsx) { _, _ -> }
                val jobId = dao.begin(SourceFileEntity(sha256, name, file.length(), 0, PROFILE, null, Rights.OWN_WORK, now()), ImportJobEntity(0, sha256, PROFILE, VERSION, JobState.RUNNING, null, now(), null))
                val saver = BankSaver(db, own(), Reader, Corrections(emptyList(), sha256), dao.job(jobId)!!, now)
                try {
                    saver.open()
                    // The parser of the platform calls back and knows no coroutines.
                    sheet.read(xlsx) { skill, drafts -> runBlocking { saver.save(SectionDrafts(skill, drafts)) } }
                    saver.finish()
                    dao.setReport(jobId, saver.counts.toJson())
                } finally {
                    dao.closeJob(jobId, JobState.DONE, null, now())
                    dao.dropOtherJobs(sha256, jobId)
                }
                remember()
                return SheetResult(saver.counts.added + saver.counts.updated, null, sheet.problems.map { "${it.sheet}|${it.row}|${it.kind}" })
            }
        } catch (refused: SheetRefused) {
            return SheetResult(0, refused.reason.name, emptyList())
        }
    }

    /** Writes the user's own questions down a second time, where a backup finds them. */
    suspend fun remember() {
        val known = decisions.all(DecisionKind.OWN_QUESTION).associate { it.itemId to it.valueJson }
        val rows = db.library().ownQuestions(BANK).map { r ->
            val draft = ItemDraft(
                printedId = r.id.removePrefix("$BANK:"), sectionCode = r.skillId, level = r.level, lang = r.lang.name.lowercase(), body = ContentJson.decodeFromString(ItemBody.serializer(), r.bodyJson),
                key = r.keyJson?.let { ContentJson.decodeFromString(AnswerKey.serializer(), it) }, keyOrigin = "PRINTED", explanation = r.explanationJson?.let { ContentJson.decodeFromString(ListSerializer(Block.serializer()), it) }.orEmpty(),
                tags = listOf("${QuestionSheet.SECONDS}${r.seconds}"), page = 0,
            )
            DecisionRow(r.id, DecisionKind.OWN_QUESTION, ContentJson.encodeToString(ItemDraft.serializer(), draft), now())
        }
        rows.filter { known[it.itemId] != it.valueJson }.takeIf { it.isNotEmpty() }?.let { decisions.save(it) }
    }

    /** Brings back own questions that a backup or the copy of Android holds and the question bank does not. Returns their number. */
    suspend fun bringBack(): Int {
        val rows = decisions.all(DecisionKind.OWN_QUESTION).filter { db.items().item(it.itemId).let { item -> item == null || item.statusReason == "BANK_REMOVED" } }; if (rows.isEmpty()) return 0
        val drafts = rows.mapNotNull { runCatching { ContentJson.decodeFromString(ItemDraft.serializer(), it.valueJson) }.getOrNull() }.map { if (it.lang == "zxx") it.copy(lang = "id") else it }
        val source = sha256("own questions, brought back"); val jobId = dao.begin(SourceFileEntity(source, "", 0, 0, PROFILE, null, Rights.OWN_WORK, now()), ImportJobEntity(0, source, PROFILE, VERSION, JobState.RUNNING, null, now(), null))
        val saver = BankSaver(db, own(), Reader, Corrections(emptyList(), source), dao.job(jobId)!!, now)
        try { saver.open(); for ((skill, some) in drafts.groupBy { it.sectionCode }) saver.save(SectionDrafts(skill, some.map { Draft(it, emptyMap()) })); saver.finish() } finally { dao.closeJob(jobId, JobState.DONE, null, now()); dao.dropJob(jobId) }
        return saver.counts.added + saver.counts.updated
    }

    /** The user has removed the bank. Then its questions do not come back either. */
    suspend fun forget() = decisions.dropAll(DecisionKind.OWN_QUESTION)

    /** Every skill is a section of the user's own bank. */
    private fun own(): Catalogue {
        val skills = catalogue.skills + CatalogueSkill(QuestionSheet.MIXED, Domain.TECHNICAL, "My own questions", "Soal buatan sendiri")
        val bank = CatalogueBank(BANK, numberLocale = "id", shuffle = true, sections = skills.map { CatalogueSection(it.id, it.id, seconds = SECONDS, secondsGuessed = true) })
        return catalogue.copy(skills = skills, banks = catalogue.banks + bank)
    }

    /** Only questions of the user's own bank. Text from books never leaves the phone this way. */
    suspend fun export(output: OutputStream): Int {
        val rows = db.library().ownQuestions(BANK)
        XlsxWriter(output).use { writer ->
            writer.row(QuestionSheet.COLUMNS)
            for (r in rows) {
                val body = ContentJson.decodeFromString(ItemBody.serializer(), r.bodyJson)
                val options = (body.response as? Response.Choice)?.options.orEmpty()
                val key = r.keyJson?.let { ContentJson.decodeFromString(AnswerKey.serializer(), it) } as? AnswerKey.Choice
                val texts = options.map { it.blocks.plainText() }
                writer.row(
                    listOf(body.stem.plainText()) + List(5) { texts.getOrElse(it) { "" } } +
                        listOf(key?.ids?.firstOrNull().orEmpty(), r.explanationJson?.let { ContentJson.decodeFromString(ListSerializer(Block.serializer()), it).plainText() }.orEmpty(),
                            r.skillId.takeIf { it != QuestionSheet.MIXED }.orEmpty(), r.level?.toString().orEmpty(), r.seconds.toString(), if (r.lang == Lang.EN) "en" else "id"),
                )
            }
        }
        return rows.size
    }

    private object Reader : BankReader {
        override val profileId = PROFILE
        override val version = VERSION
        override val bankId = BANK
        override val passes = 1
        override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 2..5)
        override fun sections(file: PageSource) = emptySequence<SectionDrafts>()
    }

    companion object {
        const val BANK = "own"
        private const val PROFILE = "sheet"
        private const val VERSION = 1
        private const val SECONDS = 60
    }
}
