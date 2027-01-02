package com.assessforge.proedge.core.importer

import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.SourceFileEntity
import id.psychotez.content.imports.BankReader
import id.psychotez.content.imports.Catalogue
import id.psychotez.content.imports.CheckRules
import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.CutPicture
import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.PageSource
import id.psychotez.content.imports.QuestionFile
import id.psychotez.content.imports.SectionDrafts
import id.psychotez.content.imports.sha256
import id.psychotez.content.model.JobState
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Rights
import id.psychotez.pack.Pack
import id.psychotez.pack.PackJson
import id.psychotez.progress.OwnPackRow
import id.psychotez.progress.ProgressDao
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/** Takes a file with ready-made questions and tests, and its pictures. */
class QuestionFiles(
    private val db: ContentDatabase,
    private val catalogue: Catalogue,
    private val folders: ImportFolders,
    private val packs: ProgressDao,
    /** What the user decided about these questions before is done again. */
    private val decided: suspend () -> Unit = {},
    /** Gives the questions of a bank their second language. */
    private val translate: suspend (String) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.imports()

    class Result(val questions: Int, val tests: Int)

    /**
     * Saves everything, or nothing when the file is refused.
     * @param picture opens the picture with this SHA-256, or null when it did not come along
     * @throws id.psychotez.content.imports.QuestionFileRefused
     */
    suspend fun add(text: String, name: String, picture: (String) -> InputStream?): Result {
        val file = QuestionFile.read(text, catalogue.skills.mapTo(HashSet()) { it.id }); val sha = sha256(text)
        if (file.items.isNotEmpty()) {
            val jobId = dao.begin(SourceFileEntity(sha, name, text.length.toLong(), 0, PROFILE, null, Rights.PRIVATE_COPYRIGHT, now()), ImportJobEntity(0, sha, PROFILE, QuestionFile.VERSION, JobState.RUNNING, null, now(), null))
            val saver = BankSaver(db, catalogue.copy(banks = catalogue.banks + file.bank()), Reader(file), Corrections(emptyList(), sha), dao.job(jobId)!!, now)
            try {
                saver.open()
                for (section in file.drafts { hash, size -> keep(hash, picture)?.let { CutPicture(hash, size.w, size.h, it.name, it.length().toInt()) } }) saver.save(section)
                dao.retireOthers(file.bankId, sha, now())
                saver.finish(); decided(); translate(file.bankId)
                dao.setReport(jobId, saver.counts.toJson())
            } finally {
                dao.closeJob(jobId, JobState.DONE, null, now())
                dao.dropOlderJobs(file.bankId, jobId); dao.dropOtherJobs(sha, jobId)
            }
        }
        // The first test of the file gets the newest time, because the newest stands first.
        val tests = file.packs(); val time = now()
        packs.replaceOwnPacks("${file.bankId}-", tests.mapIndexed { i, t -> OwnPackRow(t.id, PackJson.encodeToString(Pack.serializer(), t), time - i) })
        return Result(file.items.size, tests.size)
    }

    /** The tests go with their questions. */
    suspend fun forget(bankId: String) = packs.deleteOwnPacks("$bankId-")

    private fun keep(hash: String, open: (String) -> InputStream?): File? {
        val file = folders.pictures.resolve("$hash.webp")
        if (file.exists()) return file
        val input = open(hash) ?: return null
        folders.pictures.mkdirs(); val part = folders.pictures.resolve("$hash.part"); val digest = MessageDigest.getInstance("SHA-256"); var size = 0L
        try {
            input.use { from -> part.outputStream().use { to ->
                val buffer = ByteArray(1 shl 16)
                while (true) { val n = from.read(buffer); if (n < 0) break; size += n; if (size > MOST_PICTURE_BYTES) return null; to.write(buffer, 0, n); digest.update(buffer, 0, n) }
            } }
            if (digest.digest().joinToString("") { "%02x".format(it) } != hash) return null
            if (!part.renameTo(file)) throw IOException("cannot keep a picture")
            return file
        } finally { part.delete() }
    }

    private class Reader(file: QuestionFile) : BankReader {
        override val profileId = PROFILE
        override val version = QuestionFile.VERSION
        override val bankId = file.bankId
        override val passes = 1
        override val complete = true
        override val explanationLang = Lang.valueOf(file.lang.uppercase())
        override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 2..9)
        override fun sections(file: PageSource) = emptySequence<SectionDrafts>()
    }

    private companion object { const val PROFILE = "questions"; const val MOST_PICTURE_BYTES = 8_000_000L }
}
