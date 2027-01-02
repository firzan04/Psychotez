package id.psychotez.content.db

import androidx.room3.withWriteTransaction
import id.psychotez.backup.DecisionKind
import id.psychotez.content.model.allows
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.ItemStatus
import id.psychotez.content.model.KeyOrigin
import id.psychotez.content.model.Lang
import id.psychotez.content.model.PairDecision
import id.psychotez.content.model.PairNote
import id.psychotez.content.model.Usage
import id.psychotez.pack.Question
import id.psychotez.pack.QuestionRef
import id.psychotez.progress.DecisionDao
import id.psychotez.progress.DecisionRow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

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
        return if (computed.allows(printed) || KeyOrigin.USER in keys) null else printed to computed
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
    internal val pair: DuplicatePairEntity? = null, internal val refs: List<ItemSourceRefEntity> = emptyList(), internal val decided: List<DecisionRow> = emptyList(),
)

/**
 * Decisions of the user about questions. They win over everything that an import brings later.
 * Each is also written into [decisions], which a backup holds, while the question bank itself is never backed up.
 */
class ReviewStore(private val db: ContentDatabase, private val decisions: DecisionDao, private val now: () -> Long = System::currentTimeMillis) {
    private val dao = db.library()
    private val mutableChanges = MutableSharedFlow<Set<String>>(extraBufferCapacity = 64)
    /** Questions whose right answer or status is another one now. Earlier answers have to be scored again. */
    val changes: SharedFlow<Set<String>> = mutableChanges.asSharedFlow()

    /** Stores [key] as the user's own. It decides from now on. */
    suspend fun useKey(itemId: String, key: AnswerKey): Undo = change(listOf(itemId)) { item ->
        db.items().confirmKey(AnswerKeyEntity(item.id, KeyOrigin.USER, ContentJson.encodeToString(AnswerKey.serializer(), key), null, now())); DecisionKind.KEY to ContentJson.encodeToString(AnswerKey.serializer(), key)
    }

    /** Confirms the key that each question already has, such as all highlighted ones of a file. */
    suspend fun confirmAll(itemIds: List<String>): Undo = change(itemIds) { item ->
        val best = db.items().allKeys(item.id).minByOrNull { it.origin } ?: return@change null
        db.items().confirmKey(best.copy(origin = KeyOrigin.USER, evidence = null, updatedAt = now())); DecisionKind.CONFIRM to best.keyJson
    }

    /** The text is right. The question gets the status that its key allows. */
    suspend fun acceptText(itemIds: List<String>): Undo = change(itemIds) { item -> accept(item); DecisionKind.CONFIRM to NOTHING }
    private suspend fun accept(item: ItemEntity) {
        val best = db.items().allKeys(item.id).minOfOrNull { it.origin }
        when {
            item.usage != Usage.PRACTICE -> db.items().setStatus(item.id, ItemStatus.ACTIVE, null, best, now())
            best == null -> db.items().setStatus(item.id, ItemStatus.UNKEYED, "KEY_MISSING", null, now())
            best > KeyOrigin.PRINTED -> db.items().setStatus(item.id, ItemStatus.NEEDS_REVIEW, "CONFIRM_KEY", best, now())
            else -> db.items().setStatus(item.id, ItemStatus.ACTIVE, null, best, now())
        }
    }

    suspend fun retire(itemId: String): Undo = change(listOf(itemId)) { db.items().setStatus(it.id, ItemStatus.RETIRED, NO_QUESTION, null, now()); DecisionKind.RETIRE to NOTHING }

    /** Something is wrong with this question. It leaves practice until somebody has looked at it. That is a note to come back, not a decision. */
    suspend fun report(itemId: String): Undo = change(listOf(itemId)) { db.items().setStatus(it.id, ItemStatus.NEEDS_REVIEW, "REPORTED", it.activeKeyOrigin, now()); null }

    suspend fun decide(pair: DuplicatePairEntity, same: Boolean): Undo {
        val before = decisions.of(listOf(pair.itemA, pair.itemB))
        val undo = db.withWriteTransaction {
            val second = db.items().item(pair.itemB)!!; val refs = dao.refsOf(pair.itemB); dao.decide(pair.itemA, pair.itemB, if (same) PairDecision.SAME else PairDecision.DIFFERENT)
            if (same) merge(second, pair.itemA)
            Undo(items = if (same) listOf(second) else emptyList(), pair = pair, refs = if (same) refs else emptyList(), decided = before)
        }
        if (same) write(listOf(DecisionRow(pair.itemB, DecisionKind.RETIRE, ContentJson.encodeToString(String.serializer(), pair.itemA), now())))
        else { val others = before.find { it.itemId == pair.itemB && it.kind == DecisionKind.DIFFERENT }?.others().orEmpty() + pair.itemA; write(listOf(DecisionRow(pair.itemB, DecisionKind.DIFFERENT, ContentJson.encodeToString(IDS, others.distinct()), now()))) }
        mutableChanges.tryEmit(setOf(pair.itemA, pair.itemB)); return undo
    }
    private suspend fun merge(second: ItemEntity, into: String) = db.merge(second, into, now())

    suspend fun undo(undo: Undo) {
        db.withWriteTransaction {
            if (undo.items.isNotEmpty()) db.imports().updateItems(undo.items)
            for ((itemId, key) in undo.keys) if (key == null) dao.dropUserKey(itemId) else db.items().upsertKeys(listOf(key))
            if (undo.issues.isNotEmpty()) dao.setResolved(undo.issues, null)
            undo.pair?.let { dao.decide(it.itemA, it.itemB, it.decision) }
            if (undo.refs.isNotEmpty()) db.imports().putSourceRefs(undo.refs)
        }
        val items = undo.items.map { it.id } + listOfNotNull(undo.pair?.itemA, undo.pair?.itemB)
        items.distinct().chunked(MANY).forEach { decisions.drop(it, ABOUT_FILES) }; write(undo.decided.filter { it.kind in ABOUT_FILES })
        mutableChanges.tryEmit(undo.items.mapTo(HashSet()) { it.id })
    }

    /** @param act does it, and says what to remember. A new decision takes the place of older ones about the same question */
    private suspend fun change(itemIds: List<String>, act: suspend (ItemEntity) -> Pair<DecisionKind, String>?): Undo {
        val before = itemIds.chunked(MANY).flatMap { decisions.of(it) }; val made = ArrayList<DecisionRow>()
        val undo = db.withWriteTransaction {
            val items = itemIds.mapNotNull { db.items().item(it) }
            val keys = items.associate { i -> i.id to db.items().allKeys(i.id).find { it.origin == KeyOrigin.USER } }
            val issues = items.flatMap { dao.openIssues(it.id) }.map { it.id }
            for (item in items) act(item)?.let { (kind, value) -> made += DecisionRow(item.id, kind, value, now()) }
            issues.chunked(MANY).forEach { dao.setResolved(it, now()) }
            Undo(items, keys, issues, decided = before)
        }
        // A key stays when the text is accepted or the question is thrown out: it may be needed again.
        for ((kind, rows) in made.groupBy { it.kind }) { val over = when (kind) { DecisionKind.KEY -> listOf(DecisionKind.CONFIRM, DecisionKind.RETIRE); DecisionKind.CONFIRM -> listOf(DecisionKind.RETIRE); else -> emptyList() }; if (over.isNotEmpty()) rows.map { it.itemId }.chunked(MANY).forEach { decisions.drop(it, over) } }
        write(made)
        mutableChanges.tryEmit(itemIds.toSet())
        return undo
    }
    private suspend fun write(rows: List<DecisionRow>) { if (rows.isNotEmpty()) decisions.save(rows) }

    /**
     * Does again what the user decided about questions that came, or came back, with an import or a backup. What is done already stays as it is.
     * Decisions about questions that are not there wait.
     */
    suspend fun applyDecisions(): Int {
        val changed = HashSet<String>()
        db.withWriteTransaction {
            for (d in decisions.all()) {
                val item = db.items().item(d.itemId) ?: continue; if (item.statusReason == BANK_REMOVED) continue
                val mine = suspend { db.items().allKeys(item.id).find { it.origin == KeyOrigin.USER } }
                val did = when (d.kind) {
                    DecisionKind.KEY -> (mine()?.keyJson != d.valueJson).also { if (it) db.items().confirmKey(AnswerKeyEntity(item.id, KeyOrigin.USER, d.valueJson, null, now())) }
                    DecisionKind.CONFIRM -> when {
                        d.valueJson != NOTHING -> (mine() == null).also { if (it) db.items().confirmKey(AnswerKeyEntity(item.id, KeyOrigin.USER, d.valueJson, null, now())) }
                        item.status != ItemStatus.NEEDS_REVIEW || item.statusReason in STAYS -> false
                        else -> { accept(item); dao.openIssues(item.id).map { it.id }.takeIf { it.isNotEmpty() }?.let { dao.setResolved(it, now()) }; true }
                    }
                    DecisionKind.RETIRE -> if (item.status == ItemStatus.RETIRED) false else {
                        val into = ContentJson.decodeFromString<String?>(d.valueJson)
                        if (into == null) { db.items().setStatus(item.id, ItemStatus.RETIRED, NO_QUESTION, null, now()); true }
                        else if (db.items().item(into)?.let { it.status != ItemStatus.RETIRED } != true) false
                        else { dao.decide(into, item.id, PairDecision.SAME); merge(item, into); true }
                    }
                    DecisionKind.DIFFERENT -> { for (other in d.others()) { dao.decide(other, item.id, PairDecision.DIFFERENT); dao.decide(item.id, other, PairDecision.DIFFERENT) }; false }
                    DecisionKind.OWN_QUESTION -> false // the importer of sheets knows how to do that
                }
                if (did) changed += item.id
            }
        }
        if (changed.isNotEmpty()) mutableChanges.tryEmit(changed)
        return changed.size
    }

    /** Decisions from before this app kept them twice. Does nothing when there is at least one. */
    suspend fun rememberOldDecisions() {
        if (decisions.all().any { it.kind in ABOUT_FILES }) return
        write(dao.userKeys().map { DecisionRow(it.itemId, DecisionKind.KEY, it.keyJson, it.updatedAt) })
        write(dao.retiredFor(NO_QUESTION).map { DecisionRow(it.id, DecisionKind.RETIRE, NOTHING, it.updatedAt) })
        write(dao.decidedPairs(PairDecision.SAME).map { DecisionRow(it.itemB, DecisionKind.RETIRE, ContentJson.encodeToString(String.serializer(), it.itemA), now()) })
        write(dao.decidedPairs(PairDecision.DIFFERENT).groupBy { it.itemB }.map { (item, pairs) -> DecisionRow(item, DecisionKind.DIFFERENT, ContentJson.encodeToString(IDS, pairs.map { it.itemA }), now()) })
    }

    private fun DecisionRow.others(): List<String> = ContentJson.decodeFromString(IDS, valueJson)

    private companion object {
        const val NO_QUESTION = "NOT_A_QUESTION"; const val BANK_REMOVED = "BANK_REMOVED"; const val NOTHING = "null"; const val MANY = 500
        /** A key that waits for a yes, and a question that the user has reported, are not about the text. */
        val STAYS = setOf("CONFIRM_KEY", "REPORTED")
        val IDS = ListSerializer(String.serializer()); val ABOUT_FILES = DecisionKind.entries - DecisionKind.OWN_QUESTION
    }
}

private const val MERGED = "MERGED_INTO:"
private suspend fun ContentDatabase.merge(second: ItemEntity, into: String, now: Long) { imports().moveRefs(second.id, into); items().setStatus(second.id, ItemStatus.RETIRED, "$MERGED$into", null, now) }

/** Likenesses that a pack of corrections has judged, so that nobody is asked about them. Where the user has said something else, that stays. */
suspend fun ContentDatabase.settlePairs(notes: List<PairNote>, now: Long) = withWriteTransaction {
    for (n in notes) {
        val (a, b) = if (n.a < n.b) n.a to n.b else n.b to n.a
        val first = items().item(a) ?: continue; val second = items().item(b) ?: continue
        val said = if (n.same) PairDecision.SAME else PairDecision.DIFFERENT
        val known = library().pairOf(a, b)
        if (known == null) imports().putPairs(listOf(DuplicatePairEntity(a, b, 1f, said))) else if (known.decision == PairDecision.PENDING) library().decide(a, b, said) else if (known.decision != said) continue
        if (n.same && second.status != ItemStatus.RETIRED && first.status == ItemStatus.ACTIVE) merge(second, a, now)
    }
}
