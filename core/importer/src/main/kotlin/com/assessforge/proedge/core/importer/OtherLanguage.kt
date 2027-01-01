package com.assessforge.proedge.core.importer

import androidx.room3.withWriteTransaction
import id.psychotez.content.model.ContentJson
import id.psychotez.content.db.BankSectionEntity
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.ExplanationEntity
import id.psychotez.content.db.ItemBodyEntity
import id.psychotez.content.db.StimulusBodyEntity
import id.psychotez.content.imports.TextPack
import id.psychotez.content.imports.Translations
import id.psychotez.content.imports.plainText
import id.psychotez.content.imports.sha256
import id.psychotez.content.model.Block
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.Lang
import id.psychotez.content.model.TextOrigin
import id.psychotez.content.model.TranslationPolicy
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer

/**
 * Gives the questions of a file their second language. The files hold one language each. The other one comes from text packs,
 * see [TextPack], which stay on the phone, so that a book that is read later or again gets it too.
 */
class OtherLanguage(private val db: ContentDatabase, private val folder: File) {
    private val dao = db.imports()
    private val lock = Mutex()
    private var held: Pair<List<String>, Translations>? = null

    private fun files() = folder.listFiles { f -> f.extension == "json" }.orEmpty().sortedBy { it.name }
    private fun packs(): Translations {
        val files = files(); val names = files.map { it.name }
        held?.takeIf { it.first == names }?.let { return it.second }
        return Translations(files.mapNotNull { TextPack.read(it.readText()) }).also { held = names to it }
    }

    /** Keeps the pack and reads all questions with it. Returns how many of them have both languages now, or null when the pack is damaged. */
    suspend fun add(text: String): Int? {
        if (TextPack.read(text) == null) return null
        lock.withLock {
            folder.mkdirs(); val hash = sha256(text).take(16)
            // The number in front keeps the order in which they came: the last one counts.
            if (files().none { it.name.endsWith("-$hash.json") }) folder.resolve("%013d-%s.json".format(System.currentTimeMillis(), hash)).writeText(text)
        }
        return dao.bankIds().sumOf { apply(it) }
    }

    /** Reads every question of [bankId] in its other language. What the user or the file itself has written in it stays. */
    suspend fun apply(bankId: String): Int = lock.withLock {
        val packs = packs(); if (packs.isEmpty) return 0
        var both = 0; val shared = shared(bankId, packs); var after = ""
        while (true) {
            val rows = dao.textRows(bankId, after, PART); if (rows.isEmpty()) break; after = rows.last().id
            val ids = rows.map { it.id }; val others = dao.otherBodies(ids).groupBy { it.itemId }; val whys = dao.explanationsOf(ids).groupBy { it.itemId }
            val bodies = ArrayList<ItemBodyEntity>(); val explained = ArrayList<ExplanationEntity>(); val gone = ArrayList<String>(); val silent = ArrayList<String>()
            for (row in rows) {
                val other = others[row.id].orEmpty(); val to = row.lang.other()
                if (to == null) both++ // a question without words
                else if (other.any { it.lang == to && it.origin != TextOrigin.MACHINE }) both++
                else {
                    val now = if (row.stimulusId in shared.missing && row.policy != TranslationPolicy.STEM_ONLY) null else packs.body(ContentJson.decodeFromString(ItemBody.serializer(), row.bodyJson), to, row.id, row.skillId, row.policy)
                    val old = other.find { it.origin == TextOrigin.MACHINE }
                    if (now == null) { if (old != null) gone += row.id } else {
                        both++; val json = ContentJson.encodeToString(ItemBody.serializer(), now)
                        if (old?.bodyJson != json || old.lang != to) bodies += ItemBodyEntity(old?.rowId ?: 0, row.id, to, TextOrigin.MACHINE, json, now.plainText)
                    }
                }
                val why = whys[row.id].orEmpty(); val from = why.find { it.origin != TextOrigin.MACHINE } ?: continue; val also = from.lang.other() ?: continue
                if (why.any { it.lang == also && it.origin != TextOrigin.MACHINE }) continue
                val said = packs.blocks(ContentJson.decodeFromString(BLOCKS, from.blocksJson), also, row.id); val before = why.find { it.origin == TextOrigin.MACHINE }
                if (said == null) { if (before != null) silent += row.id } else ContentJson.encodeToString(BLOCKS, said).let { if (before?.blocksJson != it) explained += ExplanationEntity(row.id, also, TextOrigin.MACHINE, it) }
            }
            if (bodies.isNotEmpty() || explained.isNotEmpty() || gone.isNotEmpty() || silent.isNotEmpty()) db.withWriteTransaction {
                if (gone.isNotEmpty()) dao.dropMachineBodies(gone); if (silent.isNotEmpty()) dao.dropMachineExplanations(silent)
                db.items().upsertBodies(bodies); db.items().upsertExplanations(explained)
            }
        }
        sections(bankId, packs)
        both
    }

    private class Shared(val missing: Set<String>)
    /** The texts that several questions share. */
    private suspend fun shared(bankId: String, packs: Translations): Shared {
        val missing = HashSet<String>(); val now = ArrayList<StimulusBodyEntity>(); val gone = ArrayList<String>()
        for ((id, rows) in dao.stimulusBodies(bankId).groupBy { it.stimulusId }) {
            val from = rows.find { it.origin == TextOrigin.SOURCE } ?: continue; val to = from.lang.other() ?: continue
            if (rows.any { it.lang == to && it.origin != TextOrigin.MACHINE }) continue
            val read = packs.blocks(ContentJson.decodeFromString(BLOCKS, from.blocksJson), to, id); val old = rows.find { it.origin == TextOrigin.MACHINE }
            if (read == null) { missing += id; if (old != null) gone += id } else ContentJson.encodeToString(BLOCKS, read).let { if (old?.blocksJson != it) now += StimulusBodyEntity(id, to, TextOrigin.MACHINE, it) }
        }
        if (now.isNotEmpty() || gone.isNotEmpty()) db.withWriteTransaction { if (gone.isNotEmpty()) dao.dropMachineStimuli(gone); dao.putStimulusBodies(now) }
        return Shared(missing)
    }

    /** What to do in all questions of a part, and how to go about them. */
    private suspend fun sections(bankId: String, packs: Translations) {
        val changed = dao.sectionsOf(bankId).mapNotNull { s ->
            fun both(id: String?, en: String?): Pair<String?, String?> = if (id != null && en == null) id to packs.text(id, Lang.EN) else if (en != null && id == null) packs.text(en, Lang.ID) to en else id to en
            val (taskId, taskEn) = both(s.instructionId, s.instructionEn); val (hintId, hintEn) = both(s.hintId, s.hintEn)
            s.copy(instructionId = taskId, instructionEn = taskEn, hintId = hintId, hintEn = hintEn).takeIf { it != s }
        }
        if (changed.isNotEmpty()) dao.putSections(changed)
    }

    private fun Lang.other() = when (this) { Lang.ID -> Lang.EN; Lang.EN -> Lang.ID; Lang.ZXX -> null }
    private companion object { const val PART = 400; val BLOCKS = ListSerializer(Block.serializer()) }
}
