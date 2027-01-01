package com.assessforge.proedge.core.importer

import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ExplanationEntity
import id.psychotez.content.db.ImportJobEntity
import id.psychotez.content.db.ItemBodyEntity
import id.psychotez.content.db.SourceFileEntity
import id.psychotez.content.db.StimulusBodyEntity
import id.psychotez.content.imports.BankReader
import id.psychotez.content.imports.Catalogue
import id.psychotez.content.imports.CatalogueBank
import id.psychotez.content.imports.CatalogueSection
import id.psychotez.content.imports.CheckRules
import id.psychotez.content.imports.Corrections
import id.psychotez.content.imports.Draft
import id.psychotez.content.imports.PageSource
import id.psychotez.content.imports.SectionDrafts
import id.psychotez.content.imports.StimulusDraft
import id.psychotez.content.imports.plainText
import id.psychotez.content.imports.sha256
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemDraft
import id.psychotez.content.model.JobState
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.Rights
import id.psychotez.content.model.TextOrigin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** The 40 questions that come with the app, written for it in both languages. See scripts/make_demo.py. */
class DemoSet(private val db: ContentDatabase, private val catalogue: Catalogue, private val asset: () -> String, private val now: () -> Long = System::currentTimeMillis, private val bank: String = BANK) {
    @Serializable private class Pack(val v: Int, val shared: List<Shared>, val items: List<Item>)
    @Serializable private class Shared(val id: String, val en: List<Block>, val idn: List<Block>)
    @Serializable private class Text(val stem: List<Block>, val response: Response, val why: List<Block>)
    @Serializable private class Item(val id: String, val skill: String, val level: Int, val seconds: Int, val key: AnswerKey, val shared: String? = null, val en: Text? = null, val idn: Text? = null)

    private val dao = db.imports()
    private val once = Mutex()

    /** Puts them in at the first start, and again after an update has changed them. Not after the user has removed them. */
    suspend fun atStart() { dao.renameSource(sha256(asset()), NAME); if (db.library().bankRow(bank)?.let { db.library().liveItems(bank) == 0 } != true) install() }

    suspend fun install() = once.withLock {
        val json = asset(); val hash = sha256(json)
        dao.renameSource(hash, NAME) // the app had another name once
        if (dao.source(hash) != null && db.library().liveItems(bank) > 0) return@withLock
        val pack = ContentJson.decodeFromString(Pack.serializer(), json)
        val jobId = dao.begin(SourceFileEntity(hash, NAME, json.length.toLong(), 0, bank, null, Rights.OWN_WORK, now()), ImportJobEntity(0, hash, bank, pack.v, JobState.RUNNING, null, now(), null))
        val saver = BankSaver(db, withDemo(pack), Reader(), Corrections(emptyList(), hash), dao.job(jobId)!!, now)
        saver.open()
        for ((skill, items) in pack.items.groupBy { it.skill }) saver.save(SectionDrafts(
            skill, items.map { i -> val first = i.idn ?: i.en!!; Draft(ItemDraft(i.id, skill, i.level, if (i.idn != null) "id" else "en", ItemBody(stem = first.stem, response = first.response), i.key, explanation = first.why, stimulusId = i.shared, page = 0, tags = listOf("seconds:${i.seconds}")), emptyMap()) },
            pack.shared.map { StimulusDraft(it.id, "id", it.idn, 0) },
        ))
        saver.finish()
        addEnglish(pack)
        dao.dropJob(jobId)
    }

    /** The importer writes one language, the one of the source. Here both are the source. */
    private suspend fun addEnglish(pack: Pack) {
        val blocks = ListSerializer(Block.serializer())
        dao.putStimulusBodies(pack.shared.map { StimulusBodyEntity("$bank:${it.id}", Lang.EN, TextOrigin.USER, ContentJson.encodeToString(blocks, it.en)) })
        val both = pack.items.filter { it.en != null && it.idn != null }
        db.items().upsertBodies(both.map { i ->
            val id = "$bank:${i.id}"; val body = ItemBody(stem = i.en!!.stem, response = i.en.response)
            ItemBodyEntity(db.items().body(id, Lang.EN)?.takeIf { it.lang == Lang.EN }?.rowId ?: 0, id, Lang.EN, TextOrigin.USER, ContentJson.encodeToString(ItemBody.serializer(), body), body.plainText)
        })
        db.items().upsertExplanations(both.map { ExplanationEntity("$bank:${it.id}", Lang.EN, TextOrigin.USER, ContentJson.encodeToString(blocks, it.en!!.why)) })
    }

    private fun withDemo(pack: Pack): Catalogue {
        val sections = pack.items.map { it.skill }.distinct().map { CatalogueSection(it, it, seconds = SECONDS) }
        return catalogue.copy(banks = catalogue.banks + CatalogueBank(bank, numberLocale = "id", shuffle = true, expected = pack.items.size, sections = sections))
    }

    private inner class Reader : BankReader {
        override val profileId = bank
        override val version = 1
        override val bankId = bank
        override val passes = 1
        override fun rules(section: String, drafts: List<Draft>) = CheckRules(options = 2..5)
        override fun sections(file: PageSource) = emptySequence<SectionDrafts>()
    }

    companion object {
        const val BANK = "demo"
        private const val NAME = "Psychotez"
        private const val SECONDS = 60
    }
}
