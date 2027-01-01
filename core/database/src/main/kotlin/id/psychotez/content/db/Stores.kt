package id.psychotez.content.db

import androidx.room3.withWriteTransaction
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.content.model.PairDecision
import id.psychotez.content.model.Usage
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.builtins.ListSerializer

private val BLOCKS = ListSerializer(Block.serializer())

/**
 * A question with everything that belongs to it.
 * @property shared the text, table or chart it stands under
 * @property task what to do in all questions of the section
 * @property hint how to go about questions of this kind. It gives help, so it is only shown after the answer
 */
class StoredQuestion(val item: ItemEntity, val body: ItemBody, val lang: Lang, val shared: List<Block>, val keys: Map<KeyOrigin, AnswerKey>, val explanation: List<Block>, val task: String? = null, val hint: String? = null) {
    val id get() = item.id
    /** The one that counts. */
    val key: AnswerKey? get() = item.activeKeyOrigin?.let(keys::get)
    /** In the form in which a run shows it. */
    fun asQuestion() = Question(QuestionRef.Book(item.id, item.skillId, bank = item.bankId), body, item.type, shared, key, explanation, task, hint)
    /** What the source says and what the app works out, when they differ. */
    val conflict: Pair<AnswerKey, AnswerKey>? get() {
        val printed = keys[KeyOrigin.PRINTED] ?: return null; val computed = keys[KeyOrigin.COMPUTED] ?: return null
        return if (printed == computed || KeyOrigin.USER in keys) null else printed to computed
    }
}

class QuestionStore(private val db: ContentDatabase) {
    suspend fun load(itemId: String, lang: Lang): StoredQuestion? {
        val dao = db.items()
        val item = dao.item(itemId) ?: return null
        val body = dao.body(itemId, lang) ?: return null
        val shared = item.stimulusId?.let { dao.stimulus(it, body.lang) }?.let { ContentJson.decodeFromString(BLOCKS, it.blocksJson) }.orEmpty()
        val keys = dao.allKeys(itemId).associate { it.origin to ContentJson.decodeFromString(AnswerKey.serializer(), it.keyJson) }
        val why = dao.explanation(itemId, lang)?.let { ContentJson.decodeFromString(BLOCKS, it.blocksJson) }.orEmpty()
        val section = dao.section(item.sectionId)
        fun best(id: String?, en: String?) = if (lang == Lang.ID) id ?: en else en ?: id
        return StoredQuestion(item, ContentJson.decodeFromString(ItemBody.serializer(), body.bodyJson), body.lang, shared, keys, why, best(section?.instructionId, section?.instructionEn), best(section?.hintId, section?.hintEn))
    }
}

/** What a decision has changed, so that it can be taken back. */
class Undo internal constructor(
    internal val items: List<ItemEntity> = emptyList(), internal val keys: Map<String, AnswerKeyEntity?> = emptyMap(), internal val issues: List<Long> = emptyList(),
    internal val pair: DuplicatePairEntity? = null, internal val refs: List<ItemSourceRefEntity> = emptyList(),
)

/** Decisions of the user about questions. They win over everything that an import brings later. */
class ReviewStore(private val db: ContentDatabase, private val now: () -> Long = System::currentTimeMillis) {
    private val dao = db.library()
    private val mutableChanges = MutableSharedFlow<Set<String>>(extraBufferCapacity = 64)
    /** Questions whose right answer or status is another one now. Earlier answers have to be scored again. */
    val changes: SharedFlow<Set<String>> = mutableChanges.asSharedFlow()

    /** Stores [key] as the user's own. It decides from now on. */
    suspend fun useKey(itemId: String, key: AnswerKey): Undo = change(listOf(itemId)) { item ->
        db.items().confirmKey(AnswerKeyEntity(item.id, KeyOrigin.USER, ContentJson.encodeToString(AnswerKey.serializer(), key), null, now()))
    }

    /** Confirms the key that each question already has, such as all highlighted ones of a file. */
    suspend fun confirmAll(itemIds: List<String>): Undo = change(itemIds) { item ->
        val best = db.items().allKeys(item.id).minByOrNull { it.origin } ?: return@change
        db.items().confirmKey(best.copy(origin = KeyOrigin.USER, evidence = null, updatedAt = now()))
    }

    /** The text is right. The question gets the status that its key allows. */
    suspend fun acceptText(itemIds: List<String>): Undo = change(itemIds) { item ->
        val best = db.items().allKeys(item.id).minOfOrNull { it.origin }
        when {
            item.usage != Usage.PRACTICE -> db.items().setStatus(item.id, ItemStatus.ACTIVE, null, best, now())
            best == null -> db.items().setStatus(item.id, ItemStatus.UNKEYED, "KEY_MISSING", null, now())
            best > KeyOrigin.PRINTED -> db.items().setStatus(item.id, ItemStatus.NEEDS_REVIEW, "CONFIRM_KEY", best, now())
            else -> db.items().setStatus(item.id, ItemStatus.ACTIVE, null, best, now())
        }
    }

    suspend fun retire(itemId: String): Undo = change(listOf(itemId)) { db.items().setStatus(it.id, ItemStatus.RETIRED, "NOT_A_QUESTION", null, now()) }

    /** Something is wrong with this question. It leaves practice until somebody has looked at it. */
    suspend fun report(itemId: String): Undo = change(listOf(itemId)) { db.items().setStatus(it.id, ItemStatus.NEEDS_REVIEW, "REPORTED", it.activeKeyOrigin, now()) }

    suspend fun decide(pair: DuplicatePairEntity, same: Boolean): Undo = db.withWriteTransaction {
        val second = db.items().item(pair.itemB)!!; val refs = dao.refsOf(pair.itemB)
        dao.decide(pair.itemA, pair.itemB, if (same) PairDecision.SAME else PairDecision.DIFFERENT)
        if (same) {
            db.imports().moveRefs(pair.itemB, pair.itemA)
            db.items().setStatus(second.id, ItemStatus.RETIRED, "MERGED_INTO:${pair.itemA}", null, now())
        }
        Undo(items = if (same) listOf(second) else emptyList(), pair = pair, refs = if (same) refs else emptyList())
    }.also { mutableChanges.tryEmit(setOf(pair.itemA, pair.itemB)) }

    suspend fun undo(undo: Undo) {
        db.withWriteTransaction {
            if (undo.items.isNotEmpty()) db.imports().updateItems(undo.items)
            for ((itemId, key) in undo.keys) if (key == null) dao.dropUserKey(itemId) else db.items().upsertKeys(listOf(key))
            if (undo.issues.isNotEmpty()) dao.setResolved(undo.issues, null)
            undo.pair?.let { dao.decide(it.itemA, it.itemB, it.decision) }
            if (undo.refs.isNotEmpty()) db.imports().putSourceRefs(undo.refs)
        }
        mutableChanges.tryEmit(undo.items.mapTo(HashSet()) { it.id })
    }

    private suspend fun change(itemIds: List<String>, act: suspend (ItemEntity) -> Unit): Undo {
        val undo = db.withWriteTransaction {
            val items = itemIds.mapNotNull { db.items().item(it) }
            val keys = items.associate { i -> i.id to db.items().allKeys(i.id).find { it.origin == KeyOrigin.USER } }
            val issues = items.flatMap { dao.openIssues(it.id) }.map { it.id }
            for (item in items) act(item)
            issues.chunked(500).forEach { dao.setResolved(it, now()) }
            Undo(items, keys, issues)
        }
        mutableChanges.tryEmit(itemIds.toSet())
        return undo
    }
}
