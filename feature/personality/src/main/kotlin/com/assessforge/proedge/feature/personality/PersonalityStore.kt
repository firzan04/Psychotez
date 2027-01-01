package com.assessforge.proedge.feature.personality

import com.assessforge.proedge.core.session.SessionClock
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.model.Block
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.Run
import id.psychotez.personality.Career
import id.psychotez.personality.CareerMap
import id.psychotez.personality.Instrument
import id.psychotez.personality.OwnStatements
import id.psychotez.personality.Score
import id.psychotez.personality.Scorer
import id.psychotez.personality.ScoringData
import id.psychotez.personality.Sheet
import id.psychotez.progress.FormatRow
import id.psychotez.progress.PersonalityDao
import id.psychotez.progress.PersonalityRow
import id.psychotez.progress.PracticeFormat
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** One attempt with its sheets. [score] is null while something is missing. */
class Attempt(val row: PersonalityRow, val instrument: Instrument, val sheets: List<Sheet>, val score: Score?) {
    val finished get() = row.finishedAt != null
    val millis: List<Long> get() = Json.decodeFromString(row.itemMillis)
}

/** One item of an instrument, as the person's own book has it. */
class InstrumentItem(val stem: List<Block>, val options: List<Option>, val why: List<Block>) { class Option(val id: String, val blocks: List<Block>) }

/** What the library has for the ten instruments. */
enum class Book { MISSING, OTHER, READY }

/** A list of statements for practising a format. */
class Statements(val own: Boolean, val blocks: List<List<String>>)

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class PersonalityStore @Inject constructor(private val dao: PersonalityDao, private val content: ContentDatabase, private val books: QuestionStore, private val clock: SessionClock) {
    private val scorer = Scorer(); private val map = CareerMap()
    /** Answers are written one after the other, and also when the screen is already gone. */
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1)); private val turn = Mutex()
    private fun later(save: suspend () -> Unit) { writer.launch { turn.withLock { save() } } }
    private suspend fun now(save: suspend () -> Unit) = withContext(writer.coroutineContext) { turn.withLock { save() } }

    val attempts: Flow<List<Attempt>> = dao.attempts().map { rows -> rows.mapNotNull(::read) }.flowOn(Dispatchers.Default)
    suspend fun attempt(id: String): Attempt? = dao.attempt(id)?.let(::read)
    val book: Flow<Map<Instrument, Book>> = content.library().instruments().map { all -> val n = all.associate { it.ref to it.n }; Instrument.entries.associateWith { i -> when (n[section(i)] ?: 0) { 0 -> Book.MISSING; Instrument.ITEMS -> Book.READY; else -> Book.OTHER } } }
    val formats: Flow<Map<PracticeFormat, Boolean>> = content.library().instruments().map { all -> PracticeFormat.entries.associateWith { f -> all.any { it.ref == SECTIONS.getValue(f) && it.n == ITEMS.getValue(f) } } }

    private fun read(row: PersonalityRow): Attempt? {
        val i = Instrument.entries.find { it.code == row.instrument } ?: return null; val sheets = listOfNotNull(row.answers, row.answers2).map { Sheet.read(i, it) ?: return null }
        return Attempt(row, i, sheets, if (row.finishedAt == null) null else scorer.score(sheets[0], sheets.getOrNull(1)))
    }

    /** The attempt that is still open, or a new one. A new one is saved with its first answer. */
    suspend fun begin(i: Instrument, lang: Lang): Attempt {
        dao.open(i.code)?.let(::read)?.let { return it }
        val sheets = List(if (i == Instrument.P4) 2 else 1) { Sheet.empty(i) }; val items = if (i == Instrument.P10) 1 else Instrument.ITEMS * sheets.size
        return Attempt(PersonalityRow(UUID.randomUUID().toString(), i.code, sheets[0].toString(), sheets.getOrNull(1)?.toString(), Json.encodeToString(List(items) { 0L }), lang.name.lowercase(), ScoringData.current.keyVersion, clock.wall(), null), i, sheets, null)
    }
    private fun row(a: Attempt, sheets: List<Sheet>, millis: List<Long>) = a.row.copy(answers = sheets[0].toString(), answers2 = sheets.getOrNull(1)?.toString(), itemMillis = Json.encodeToString(millis))
    fun keep(a: Attempt, sheets: List<Sheet>, millis: List<Long>) = later { dao.save(row(a, sheets, millis)) }
    suspend fun finish(a: Attempt, sheets: List<Sheet>, millis: List<Long>) = now { dao.save(row(a, sheets, millis).copy(finishedAt = clock.wall())) }
    suspend fun delete(id: String) = now { dao.drop(id) }
    suspend fun deleteAll() = now { dao.dropAll(); dao.dropFormats() }

    suspend fun items(i: Instrument, lang: Lang): List<InstrumentItem> = withContext(Dispatchers.Default) {
        content.library().instrument(section(i)).mapNotNull { books.load(it, lang) }.map { q ->
            fun of(all: List<Pair<String, String>>) = all.map { (id, text) -> InstrumentItem.Option(id, listOf(Block.Text(listOf(Run(text))))) }
            InstrumentItem(q.body.stem, when (val r = q.body.response) {
                is Response.Choice -> r.options.map { InstrumentItem.Option(it.id, it.blocks) }
                is Response.Order -> of(r.members.map { it.id to it.text })
                is Response.Matrix -> of(r.columns.map { it.id to it.text })
                is Response.QSort -> of(r.cards.map { it.id to it.text })
                else -> emptyList()
            }, q.explanation)
        }
    }

    /** The latest complete attempt of each instrument counts. Attempts are never averaged. */
    fun latest(all: List<Attempt>): Map<Instrument, Attempt> = all.filter { it.score != null }.sortedBy { it.row.finishedAt }.associateBy { it.instrument }
    fun career(all: List<Attempt>): Career = map.career(latest(all).values.mapNotNull { it.score })
    suspend fun hasTypeBook() = content.library().hasBook("%gifts%differing%")

    // ---------- practising a format ----------
    suspend fun statements(f: PracticeFormat, lang: Lang): Statements = withContext(Dispatchers.Default) {
        val ids = content.library().instrument(SECTIONS.getValue(f)); val own = OwnStatements.current
        if (ids.size == ITEMS.getValue(f)) Statements(false, ids.mapNotNull { books.load(it, lang) }.map { q -> if (f == PracticeFormat.SOVA) (q.body.response as Response.Matrix).rows.map { plain(it.blocks) } else listOf(plain(q.body.stem)) })
        else Statements(true, if (f == PracticeFormat.SOVA) own.blocks.map { b -> b.map { it.of(lang) } } else own.statements.map { listOf(it.of(lang)) })
    }
    suspend fun openFormat(f: PracticeFormat): FormatRow? = dao.openFormat(f)
    fun newFormat(f: PracticeFormat, mode: String, limitMs: Long?, own: Boolean) = FormatRow(UUID.randomUUID().toString(), f, mode, List(ITEMS.getValue(f)) { if (f == PracticeFormat.SOVA) "----" else "-" }.joinToString(" "), limitMs, clock.wall(), null, own)
    fun keep(row: FormatRow) = later { dao.save(row) }
    fun now() = clock.wall()
    fun elapsed() = clock.elapsed()

    private fun plain(blocks: List<Block>) = blocks.filterIsInstance<Block.Text>().joinToString("\n") { b -> b.runs.joinToString("") { it.t } }
    private companion object {
        fun section(i: Instrument) = "ppm:${i.ordinal + 1}"
        val SECTIONS = mapOf(PracticeFormat.TALENTICS to "tal:TPT", PracticeFormat.SOVA to "sova:6"); val ITEMS = mapOf(PracticeFormat.TALENTICS to 104, PracticeFormat.SOVA to 30)
    }
}
