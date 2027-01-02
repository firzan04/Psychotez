package com.assessforge.proedge.core.backup

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.assessforge.proedge.core.session.QuestionResult
import com.assessforge.proedge.core.session.RunResult
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.ui.label
import id.psychotez.content.model.Answer
import id.psychotez.content.model.AnswerKey
import id.psychotez.content.model.Block
import id.psychotez.content.model.ContentJson
import id.psychotez.content.model.ItemBody
import id.psychotez.content.model.Lang
import id.psychotez.content.model.Response
import id.psychotez.content.model.bare
import id.psychotez.export.Csv
import id.psychotez.export.FileNames
import id.psychotez.pack.Pack
import id.psychotez.pack.PackJson
import id.psychotez.pack.QuestionRef
import id.psychotez.pack.Runner
import id.psychotez.pack.Score
import id.psychotez.progress.EndState
import id.psychotez.progress.EventRow
import id.psychotez.progress.ItemRow
import id.psychotez.progress.MistakeRow
import id.psychotez.progress.PackRunRow
import id.psychotez.progress.ProgressDatabase
import id.psychotez.progress.SessionRow
import id.psychotez.review.target
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A folder that the user chose. */
interface OutFolder {
    suspend fun names(): List<String>
    suspend fun create(name: String, type: String): OutputStream
}

/** A folder from Android's own folder page. */
class TreeFolder(private val resolver: ContentResolver, private val tree: Uri) : OutFolder {
    private val id = DocumentsContract.getTreeDocumentId(tree)
    override suspend fun names(): List<String> = resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { c -> buildList { while (c.moveToNext()) c.getString(0)?.let(::add) } } ?: throw FileNotFoundException("the folder does not answer")
    override suspend fun create(name: String, type: String): OutputStream {
        val file = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id), type, name) ?: throw FileNotFoundException("no file was made")
        return resolver.openOutputStream(file, "w") ?: throw FileNotFoundException("the file does not open")
    }
}

/**
 * The words that stand in the files.
 * @property context with the language of the app
 * @property comma whether the region of the phone writes decimals with a comma
 */
class FileWords(val context: Context, val lang: Lang, val comma: Boolean, val skill: (String) -> String) {
    fun text(id: Int, vararg with: Any): String = context.getString(id, *with)
}

/** Saves one run of a pack as files that other programs can read. A question from a book appears with its id and letters only. */
class RunFiles(private val db: ProgressDatabase, private val runs: RunStore, private val app: String) {
    private class Found(val row: PackRunRow, val pack: Pack, val sessions: List<SessionRow>, val items: List<List<ItemRow>>, val events: List<List<EventRow>>, val tags: Map<Pair<String, Int>, List<MistakeRow>>, val result: RunResult?)

    /** What the files of this run are called, without the ending. */
    suspend fun name(runId: String, words: FileWords): String? = db.progress().run(runId)?.let { FileNames.clean(words.text(R.string.file_name, PackJson.decodeFromString(Pack.serializer(), it.packJson).title.of(words.lang), it.runNo)) }

    /**
     * Makes the files and returns their names, or null when there is no such run. No file is ever replaced.
     * @param page also as a page to read or print
     * @throws IOException when the folder does not take them
     */
    suspend fun save(runId: String, folder: OutFolder, words: FileWords, page: Boolean): List<String>? = withContext(Dispatchers.IO) {
        val f = find(runId) ?: return@withContext null; val lines = lines(f, words)
        val files = buildList<Triple<String, String, (OutputStream) -> Unit>> {
            add(Triple("json", "application/json") { it.write(pretty.encodeToString(JsonObject.serializer(), json(f, words.lang)).toByteArray()) })
            add(Triple("csv", "text/csv") { it.write(table(lines, words).toByteArray()) })
            if (page) add(Triple("pdf", "application/pdf") { RunPage(words).write(facts(f, lines, words), it) })
        }
        val name = FileNames.free(name(runId, words)!!, files.map { it.first }, folder.names())
        files.map { (ending, type, write) -> folder.create("$name.$ending", type).buffered().use(write); "$name.$ending" }
    }

    private suspend fun find(runId: String): Found? {
        val dao = db.progress(); val row = dao.run(runId) ?: return null; val pack = PackJson.decodeFromString(Pack.serializer(), row.packJson)
        val sessions = dao.parts(runId).mapNotNull { dao.session(it.sessionId) }; val items = sessions.map { dao.items(it.id) }; val result = if (pack.runner == Runner.QUESTIONS) runs.result(runId) else null
        val tags = items.flatten().associate { i -> (i.sessionId to i.position) to db.review().tags(i.sessionId, i.position) }.filterValues { it.isNotEmpty() }
        return Found(row, pack, sessions, items, sessions.map { dao.events(it.id) }, tags, result)
    }

    // ---------- JSON ----------
    private fun json(f: Found, lang: Lang): JsonObject {
        val results = f.result?.questions.orEmpty().associateBy { it.part to it.position }
        return obj(
            "format" to 1, "app" to app, "pack" to PackJson.encodeToJsonElement(Pack.serializer(), f.pack),
            "run" to obj("number" to f.row.runNo, "startedAt" to f.row.startedAt.iso(), "endedAt" to f.row.endedAt?.iso(), "end" to f.row.endState?.name, "mode" to f.sessions.firstOrNull()?.mode, "language" to f.sessions.firstOrNull()?.language, "timeFactor" to f.sessions.firstOrNull()?.timeFactor, "note" to f.row.note),
            "parts" to JsonArray(f.sessions.mapIndexed { p, s ->
                obj(
                    "title" to f.pack.sections.getOrNull(p)?.title?.of(lang), "limitMs" to s.limitMs, "rules" to s.rulesVersion,
                    "questions" to JsonArray(f.items[p].map { question(it, results[p to it.position], f) }),
                    "events" to JsonArray(f.events[p].map { e -> obj("atMs" to e.atMs, "position" to e.position, "name" to e.name, "data" to e.dataJson?.let(::parsed)) }),
                )
            }),
        )
    }
    private fun question(i: ItemRow, q: QuestionResult?, f: Found): JsonObject {
        val made = q?.question?.takeIf { q.ref is QuestionRef.Own }
        return obj(
            "position" to i.position, "id" to i.ref, "skill" to i.skillId, "level" to i.level, "source" to if (q?.ref is QuestionRef.Book) "book" else "app", "content" to parsed(i.contentJson),
            "shared" to made?.shared?.takeIf { it.isNotEmpty() }?.let { ContentJson.encodeToJsonElement(ListSerializer(Block.serializer()), it) }, "question" to made?.let { ContentJson.encodeToJsonElement(ItemBody.serializer(), it.body) },
            "key" to (if (made != null) made.key?.let { ContentJson.encodeToJsonElement(AnswerKey.serializer(), it) } else q?.question?.key?.bare()?.let(::JsonPrimitive)), "answer" to i.answerJson?.let(::parsed),
            "points" to if (q != null) q.mark.fraction else i.points, "maxPoints" to i.maxPoints, "openedMs" to i.openedMs.takeIf { it >= 0 }, "closedMs" to i.closedMs.takeIf { it >= 0 }, "activeMs" to i.activeMs,
            "submitted" to i.submitted, "timedOut" to i.timedOut, "flagged" to i.flagged, "tags" to f.tags[i.sessionId to i.position]?.let { t -> JsonArray(t.map { JsonPrimitive(it.code.name) }) },
        )
    }
    private fun parsed(json: String): JsonElement = runCatching { ContentJson.parseToJsonElement(json) }.getOrDefault(JsonPrimitive(json))
    /** What is not known is left out. */
    private fun obj(vararg all: Pair<String, Any?>) = JsonObject(all.mapNotNull { (k, v) -> when (v) { null, JsonNull -> null; is JsonElement -> k to v; is Number -> k to JsonPrimitive(v); is Boolean -> k to JsonPrimitive(v); else -> k to JsonPrimitive(v.toString()) } }.toMap())
    private fun Long.iso() = Instant.ofEpochMilli(this).toString()

    // ---------- table ----------
    internal class Line(val part: Int, val position: Int, val id: String, val skill: String, val type: String, val answer: String, val key: String, val result: String, val seconds: Double, val target: Int?, val tags: List<String>, val right: Boolean?)
    private fun lines(f: Found, w: FileWords): List<Line> {
        val results = f.result?.questions.orEmpty().associateBy { it.part to it.position }
        return f.items.flatMapIndexed { p, items -> items.mapNotNull { i ->
            val q = results[p to i.position]; if (f.result != null && q == null) return@mapNotNull null
            val points = if (q != null) q.mark.fraction else i.points?.let { if (i.maxPoints > 0) it / i.maxPoints else null }; val empty = q?.mark?.empty ?: (i.answerJson == null)
            val result = when { empty -> R.string.file_empty; points == null -> R.string.file_answered; q?.mark?.right ?: (points == 1.0) -> R.string.file_right; points > 0 -> R.string.file_partly; else -> R.string.file_wrong }
            Line(
                p + 1, i.position + 1, i.ref, i.skillId, q?.question?.type?.name.orEmpty(), if (q != null) q.answer?.bare().orEmpty() else "", q?.question?.key?.bare().orEmpty(), w.text(result), i.activeMs / 1000.0,
                if (q != null) f.pack.target(q.part, q.position, q.question?.seconds) else null, f.tags[i.sessionId to i.position].orEmpty().map { w.text(it.code.label) }, points?.let { q?.mark?.right ?: (it == 1.0) },
            )
        } }
    }
    private fun table(lines: List<Line>, w: FileWords): String {
        val head = listOf(R.string.file_part, R.string.file_no, R.string.file_id, R.string.file_skill, R.string.file_type, R.string.file_answer, R.string.file_key, R.string.file_result, R.string.file_seconds, R.string.file_target, R.string.file_tags).map { w.text(it) }
        return Csv.write(listOf(head) + lines.map { listOf(it.part, it.position, it.id, it.skill, it.type, it.answer, it.key, it.result, it.seconds, it.target, it.tags.joinToString(" | ")) }, w.comma)
    }

    // ---------- page ----------
    private fun facts(f: Found, lines: List<Line>, w: FileWords): PageFacts {
        val locale = w.context.resources.configuration.locales[0]; val number = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }; val s = f.sessions.firstOrNull()
        fun counts(s: Score) = w.text(R.string.file_counts, s.right, s.wrong, s.empty)
        return PageFacts(
            title = f.pack.title.of(w.lang), number = w.text(R.string.file_test, f.row.runNo),
            facts = buildList {
                add(w.text(R.string.file_date) to Instant.ofEpochMilli(f.row.startedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withLocale(locale)))
                add(w.text(R.string.file_mode) to w.text(if (s?.mode == "TRAINING") R.string.file_training else R.string.file_simulation)); if (f.row.endState == EndState.INTERRUPTED) add(w.text(R.string.file_end) to w.text(R.string.file_interrupted))
                s?.let { add(w.text(R.string.file_time) to if (it.timeFactor == null) w.text(R.string.file_no_limit) else if (it.timeFactor == 1.0) w.text(R.string.file_normal) else w.text(R.string.file_factor, number.format(it.timeFactor))) }
                f.result?.let { r -> if (r.total.all > 0) { add(w.text(R.string.file_score) to counts(r.total)); if (r.total.points != r.total.right.toDouble()) add(w.text(R.string.file_points) to number.format(r.total.points)) }; r.pace?.let { add(w.text(R.string.file_pace) to w.text(R.string.file_pace_text, number.format(it))) } }
                val away = f.result?.away?.map { it.ms }.orEmpty(); if (away.isNotEmpty()) add(w.text(R.string.file_away) to w.text(R.string.file_away_text, away.size, number.format(away.sum() / 1000.0)))
                f.row.note?.let { add(w.text(R.string.file_note) to it) }
            },
            parts = if (f.pack.sections.size > 1) f.result?.let { r -> f.pack.sections.mapIndexed { i, x -> x.title.of(w.lang) to counts(r.score(i)) } }.orEmpty() else emptyList(),
            head = listOf(R.string.file_no, R.string.file_skill, R.string.file_answer, R.string.file_key, R.string.file_result, R.string.file_seconds).map { w.text(it) },
            rows = lines.map { l -> PageRow(listOf(if (f.sessions.size > 1) "${l.part}.${l.position}" else "${l.position}", w.skill(l.skill), l.answer, l.key, l.result, number.format(l.seconds)), l.right) },
        )
    }

    private companion object { @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class) val pretty = Json { prettyPrint = true; prettyPrintIndent = " " } }
}
