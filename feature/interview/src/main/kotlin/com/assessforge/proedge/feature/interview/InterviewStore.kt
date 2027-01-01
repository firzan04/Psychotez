package com.assessforge.proedge.feature.interview

import com.assessforge.proedge.core.ai.AiDesk
import com.assessforge.proedge.core.database.MediaFileRow
import com.assessforge.proedge.core.database.MediaKind
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.media.InterviewJson
import com.assessforge.proedge.core.media.MediaFiles
import com.assessforge.proedge.core.media.TakeCheck
import com.assessforge.proedge.core.media.Transcripts
import com.assessforge.proedge.core.session.SessionClock
import id.psychotez.content.db.ContentDatabase
import id.psychotez.content.db.QuestionStore
import id.psychotez.content.model.Block
import id.psychotez.content.model.Lang
import id.psychotez.interview.AnswerFacts
import id.psychotez.interview.GeneralFollowUps
import id.psychotez.interview.InterviewFormat
import id.psychotez.interview.InterviewFormats
import id.psychotez.interview.InterviewPrompt
import id.psychotez.interview.OwnPrompts
import id.psychotez.interview.Point
import id.psychotez.interview.PromptKind
import id.psychotez.interview.Said
import id.psychotez.interview.Story
import id.psychotez.interview.TakeEnd
import id.psychotez.interview.TimeMark
import id.psychotez.interview.Transcript
import id.psychotez.interview.answerFacts
import id.psychotez.interview.learned
import id.psychotez.interview.pickPrompts
import id.psychotez.pack.Both
import id.psychotez.progress.EndState
import id.psychotez.progress.InterviewDao
import id.psychotez.progress.InterviewFormatRow
import id.psychotez.progress.InterviewMode
import id.psychotez.progress.InterviewRatingRow
import id.psychotez.progress.InterviewRunRow
import id.psychotez.progress.InterviewTakeRow
import id.psychotez.progress.InterviewWordRow
import id.psychotez.progress.RatingSource
import id.psychotez.progress.TranscriptState
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/** Where the questions of a run come from. */
enum class Source { ALL, OWN, BOOK }
/** One interview with everything that was recorded for it. */
class Interview(val row: InterviewRunRow, val takes: List<InterviewTakeRow>) {
    val format: InterviewFormat = InterviewJson.decodeFromString(InterviewFormat.serializer(), row.formatJson)
    val promptIds: List<String> = InterviewJson.decodeFromString(ListSerializer(String.serializer()), row.promptIds)
    val lang = Lang.valueOf(row.language)
    val kept = takes.filter { it.end?.kept == true }
}
class Found(val takes: Int, val saved: Int)

@Singleton
class InterviewStore @Inject constructor(
    private val dao: InterviewDao, private val content: ContentDatabase, private val books: QuestionStore, private val engine: EngineStore,
    val media: MediaFiles, private val check: TakeCheck, private val transcripts: Transcripts, private val clock: SessionClock, private val desk: AiDesk,
) {
    fun now() = clock.wall()
    fun elapsed() = clock.elapsed()

    // ---------- questions ----------
    val bookPrompts: Flow<Int> = content.library().interview().map { it.size }.distinctUntilChanged()
    private suspend fun fromBooks(lang: Lang): List<InterviewPrompt> = withContext(Dispatchers.Default) { content.library().interview().first().mapNotNull { bookPrompt(it, lang) } }
    private suspend fun bookPrompt(id: String, lang: Lang): InterviewPrompt? {
        val q = books.load(id, lang) ?: return null; val text = q.body.stem.filterIsInstance<Block.Text>().joinToString("\n") { b -> b.runs.joinToString("") { it.t } }; if (text.isBlank()) return null
        val first = Math.floorMod(id.hashCode(), GeneralFollowUps.all.size); val more = List(2) { GeneralFollowUps.all[(first + it * 2) % GeneralFollowUps.all.size] }
        return InterviewPrompt(id, if (q.item.skillId == "int.technical") PromptKind.TECHNICAL else PromptKind.BEHAVIOUR, prompt = Both(text, text), followUps = more)
    }
    /** Null when the book of this question was taken out of the library since. */
    suspend fun prompt(id: String, lang: Lang): InterviewPrompt? = OwnPrompts.all.find { it.id == id } ?: Story.all.find { it.id == id }?.prompt ?: bookPrompt(id, lang)
    fun isBook(id: String) = OwnPrompts.all.none { it.id == id } && Story.all.none { it.id == id }

    // ---------- formats ----------
    /** The user's own version stands in for the one that came with the app. */
    val formats: Flow<List<Pair<InterviewFormat, InterviewFormat?>>> = dao.formats().map { rows -> val own = rows.associate { it.base to InterviewJson.decodeFromString(InterviewFormat.serializer(), it.formatJson) }; InterviewFormats.all.map { it to own[it.id] } }
    suspend fun ownFormat(id: String): InterviewFormat? = dao.formats().first().find { it.base == id }?.let { InterviewJson.decodeFromString(InterviewFormat.serializer(), it.formatJson) }
    suspend fun keepFormat(f: InterviewFormat) = dao.save(InterviewFormatRow(f.id, InterviewJson.encodeToString(InterviewFormat.serializer(), f)))
    suspend fun dropFormat(id: String) = dao.dropFormat(id)

    // ---------- runs ----------
    val runs: Flow<List<Interview>> = combine(dao.runs(), dao.takes()) { runs, takes -> val of = takes.groupBy { it.runId }; runs.map { Interview(it, of[it.runId].orEmpty()) } }
    fun run(id: String): Flow<Interview?> = runs.map { all -> all.find { it.row.runId == id } }.distinctUntilChanged { a, b -> a?.row == b?.row && a?.takes == b?.takes }

    suspend fun begin(format: InterviewFormat, mode: InterviewMode, lang: Lang, source: Source, kinds: Set<PromptKind>): String {
        val all = (if (source == Source.BOOK) emptyList() else OwnPrompts.all) + (if (source == Source.OWN) emptyList() else fromBooks(lang))
        val used = dao.lastUsed().associate { it.promptId to it.at }
        return begin(format, mode, lang, pickPrompts(all.filter { it.kind in kinds }, format.questions, used, now(), Random(now())).map { it.id })
    }
    suspend fun begin(format: InterviewFormat, mode: InterviewMode, lang: Lang, prompts: List<String>): String {
        val id = UUID.randomUUID().toString(); check(prompts.isNotEmpty()) { "no questions" }
        dao.save(InterviewRunRow(id, mode, format.id, InterviewJson.encodeToString(InterviewFormat.serializer(), format), InterviewJson.encodeToString(ListSerializer(String.serializer()), prompts), lang.name, now(), null, null)); return id
    }
    suspend fun end(runId: String, state: EndState) {
        val run = dao.run(runId) ?: return
        // Nothing was recorded, so there is nothing to look at later.
        if (dao.takesOf(runId).first().none { it.end?.kept == true }) return deleteRun(runId)
        if (run.endedAt == null) dao.save(run.copy(endedAt = now(), endState = state)); transcripts.start()
    }
    suspend fun deleteRun(id: String) { for (t in dao.takesOf(id).first()) { t.mediaId?.let { media.delete(it) }; desk.drop(t.takeId) }; dao.dropRun(id) }

    // ---------- takes ----------
    fun take(id: String): Flow<InterviewTakeRow?> = dao.take(id).distinctUntilChanged()
    suspend fun takesOf(promptId: String) = dao.takesOfPrompt(promptId).filter { it.end?.kept == true }
    fun newTake(run: Interview, place: Int, followUp: Int, takeNo: Int, prepareMs: Long, limitMs: Long, notes: String): InterviewTakeRow {
        val id = UUID.randomUUID().toString()
        return InterviewTakeRow(id, run.row.runId, run.promptIds[place], place, followUp, takeNo, id, prepareMs, 0, limitMs, null, TranscriptState.NONE, null, null, "[]", notes, now())
    }
    /** Takes that are being recorded or closed right now. Empty again after the app was closed, and that is how a lost one is told from a running one. */
    private val running = ConcurrentHashMap.newKeySet<String>()
    /** Saved before the recording starts, so that a film is found again after a crash. */
    suspend fun opened(take: InterviewTakeRow) { running += take.takeId; dao.save(take) }
    fun file(take: InterviewTakeRow, kind: MediaKind) = media.file(take.takeId, kind)
    suspend fun closed(take: InterviewTakeRow, kind: MediaKind, end: TakeEnd, durationMs: Long, events: List<TimeMark>) {
        val file = file(take, kind)
        if (end.kept) media.keep(take.takeId, kind, file, durationMs, take.createdAt) else withContext(Dispatchers.IO) { file.delete() }
        dao.save(take.copy(end = end, answerMs = durationMs, mediaId = take.takeId.takeIf { end.kept }, eventsJson = InterviewJson.encodeToString(MARKS, events), transcriptState = if (end.kept) TranscriptState.WAITING else TranscriptState.NONE))
        running -= take.takeId
        if (end.kept) engine.worked("int:${take.takeId}", ((take.prepareMs + durationMs) / 1000).toInt())
    }
    suspend fun deleteTake(take: InterviewTakeRow) { take.mediaId?.let { media.delete(it) }; desk.drop(take.takeId); dao.dropTake(take.takeId); if (dao.takesOf(take.runId).first().isEmpty()) dao.dropRun(take.runId) }
    /** A take in which nobody said anything. It leaves no trace. */
    suspend fun deleteEmpty(take: InterviewTakeRow) { dao.dropTake(take.takeId); running -= take.takeId }
    /** Time spent watching counts as practice once a day for each answer. */
    fun watched(takeId: String, seconds: Int) { later.launch { engine.worked("intrev:$takeId:${now() / 86_400_000}", seconds) } }
    /** For what must be saved although the screen is already gone. */
    private val later = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // ---------- after the app was closed in the middle ----------
    private val tidying = Mutex(); private val mutableFound = MutableStateFlow<Found?>(null)
    /** What a closed app left behind, until the user has read it. */
    val found: StateFlow<Found?> = mutableFound.asStateFlow()
    fun foundSeen() { mutableFound.value = null }
    /** Looks at recordings that never ended properly. */
    suspend fun tidy() = tidying.withLock {
        var all = 0; var saved = 0
        for (take in dao.unfinished()) {
            if (take.takeId in running) continue; val run = dao.run(take.runId) ?: continue; all++
            val kind = if (run.mode == InterviewMode.VIDEO) MediaKind.INTERVIEW_VIDEO else MediaKind.INTERVIEW_VOICE; val look = check.look(file(take, kind))
            val plays = look.durationMs > 0 && look.sound && (look.picture || run.mode == InterviewMode.VOICE); if (plays) saved++
            closed(take, kind, if (plays) TakeEnd.INTERRUPTED else TakeEnd.BROKEN, look.durationMs, emptyList())
        }
        // Interviews that were opened and left before the first recording.
        val begun = dao.takes().first().mapTo(HashSet()) { it.runId }; for (r in dao.runs().first()) if (r.endedAt == null && r.runId !in begun && r.startedAt < now() - 86_400_000) dao.dropRun(r.runId)
        if (all > 0) { mutableFound.value = Found(all, saved); transcripts.start() }
    }

    // ---------- what the person adds ----------
    suspend fun note(takeId: String, text: String) { dao.take(takeId).first()?.let { dao.save(it.copy(notes = text)) } }
    suspend fun mark(takeId: String, mark: TimeMark) { dao.take(takeId).first()?.let { t -> dao.save(t.copy(eventsJson = InterviewJson.encodeToString(MARKS, (t.events + mark).sortedBy { it.start }))) } }
    suspend fun unmark(takeId: String, mark: TimeMark) { dao.take(takeId).first()?.let { t -> dao.save(t.copy(eventsJson = InterviewJson.encodeToString(MARKS, t.events - mark))) } }
    val ratings: (String) -> Flow<Map<Point, Int>> = { id -> dao.ratings(id).map { rows -> rows.find { it.source == RatingSource.SELF }?.let { InterviewJson.decodeFromString(POINTS, it.ratingsJson) }.orEmpty() } }
    /** The user's own ratings of some answers, all together by point. */
    suspend fun ownRatings(takes: List<String>): Map<Point, List<Int>> = dao.ratingsOf(takes).first().filter { it.source == RatingSource.SELF }.flatMap { InterviewJson.decodeFromString(POINTS, it.ratingsJson).entries }.groupBy({ it.key }, { it.value })
    suspend fun rate(takeId: String, points: Map<Point, Int>) = dao.save(InterviewRatingRow(takeId, RatingSource.SELF, null, InterviewJson.encodeToString(POINTS, points), "", now()))

    /** Writes a better sentence. When it was a clear swap of a word, the app does the same swap in later texts. @return the swap */
    suspend fun correct(takeId: String, place: Int, text: String): Pair<String, String>? {
        val take = dao.take(takeId).first() ?: return null; val t = take.transcript ?: return null; val old = t.said.getOrNull(place) ?: return null
        val new = t.copy(said = t.said.toMutableList().also { it[place] = Said(old.start, old.end, text.trim()) })
        val facts = take.facts?.let { answerFacts(it.lengthMs, it.limitMs, new, new.speech, it.good) }
        dao.save(take.copy(transcriptJson = InterviewJson.encodeToString(Transcript.serializer(), new), factsJson = facts?.let { InterviewJson.encodeToString(AnswerFacts.serializer(), it) }))
        val swap = learned(old.text, text) ?: return null; if (dao.words().first().size >= MOST_WORDS) return null
        dao.save(InterviewWordRow(swap.first, swap.second, now())); return swap
    }
    val words: Flow<List<InterviewWordRow>> = dao.words()
    suspend fun dropWord(word: String) = dao.dropWord(word)
    suspend fun readAgain(takeId: String) = transcripts.ask(takeId)
    fun startReading() = transcripts.start()

    companion object {
        private val MARKS = ListSerializer(TimeMark.serializer()); private val POINTS = MapSerializer(Point.serializer(), Int.serializer())
        const val MOST_WORDS = 200
        val InterviewTakeRow.events: List<TimeMark> get() = InterviewJson.decodeFromString(MARKS, eventsJson)
        /** Also there when no recogniser was installed. It then holds the pauses and no words. */
        val InterviewTakeRow.transcript: Transcript? get() = transcriptJson?.let { InterviewJson.decodeFromString(Transcript.serializer(), it) }
        val InterviewTakeRow.facts: AnswerFacts? get() = factsJson?.let { InterviewJson.decodeFromString(AnswerFacts.serializer(), it) }
    }
}

/** Recordings that are old enough to ask about. The app never deletes one by itself. */
fun List<MediaFileRow>.old(now: Long) = filter { it.createdAt < now - 30 * 86_400_000L }
