package com.assessforge.proedge.core.backup

import androidx.room3.PooledConnection
import androidx.room3.deferredTransaction
import androidx.room3.immediateTransaction
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLITE_DATA_FLOAT
import androidx.sqlite.SQLITE_DATA_INTEGER
import androidx.sqlite.SQLITE_DATA_NULL
import androidx.sqlite.SQLITE_DATA_TEXT
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.importer.SheetImporter
import com.assessforge.proedge.core.session.SessionClock
import id.psychotez.backup.BACKUP_TABLES
import id.psychotez.backup.BackupRefusal
import id.psychotez.backup.BackupTable
import id.psychotez.backup.LogEntry
import id.psychotez.backup.Manifest
import id.psychotez.backup.Merged
import id.psychotez.backup.RestoreReport
import id.psychotez.backup.SETTINGS_PART
import id.psychotez.backup.mergeLogs
import id.psychotez.content.db.ReviewStore
import id.psychotez.progress.ProgressDatabase
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

sealed interface Restored { data class Refused(val why: BackupRefusal) : Restored; data class Done(val report: RestoreReport, val createdAt: String) : Restored }

/**
 * Writes everything that the user did into one zip file, and adds such a file to what is already on this phone. Rows travel as text, one table
 * after the other, so a file also fits a later form of the database.
 * @param folder for the unpacked parts of a file, empty again afterwards
 */
class BackupStore(
    private val db: ProgressDatabase, private val engine: EngineStore, private val review: ReviewStore, private val sheets: SheetImporter, private val clock: SessionClock, private val folder: File, private val app: String,
) {
    private class No(val why: BackupRefusal) : Exception()
    private fun no(why: BackupRefusal = BackupRefusal.DAMAGED): Nothing = throw No(why)

    // ---------- writing ----------
    /** All parts come from one moment, also while somebody practises. */
    suspend fun write(out: OutputStream, includes: Manifest.Includes): Manifest = withContext(Dispatchers.IO) {
        val parts = LinkedHashMap<String, Manifest.Part>(); val settings = engine.settings.forBackup()
        ZipOutputStream(out.buffered(BUFFER)).use { zip ->
            fun part(name: String, lines: (JsonObject.() -> Unit) -> Unit) {
                val digest = MessageDigest.getInstance("SHA-256"); var rows = 0; zip.putNextEntry(ZipEntry("$name.jsonl"))
                lines { val line = (toString() + "\n").toByteArray(); digest.update(line); zip.write(line); rows++ }; zip.closeEntry(); parts[name] = Manifest.Part(rows, digest.hex())
            }
            db.useReaderConnection { c -> c.deferredTransaction {
                for (t in BACKUP_TABLES) if (t.name != PERSONALITY || includes.personality) {
                    val order = if (columns(t.name).any { it.name == "seq" }) " ORDER BY seq" else ""
                    usePrepared("SELECT * FROM `${t.name}`${t.where?.let { " WHERE $it" }.orEmpty()}$order") { s -> part(t.name) { write -> val names = s.getColumnNames(); while (s.step()) write(s.row(names).forFile(t, includes)) } }
                }
            } }
            part(SETTINGS_PART) { write -> write(JsonObject(settings.first.mapValues { JsonPrimitive(it.value) } + (CHANGED to JsonPrimitive(settings.second)))) }
            val manifest = Manifest(Manifest.FORMAT, app, ProgressDatabase.VERSION, Instant.ofEpochMilli(clock.wall()).toString(), includes, parts)
            zip.putNextEntry(ZipEntry(Manifest.FILE)); zip.write(manifest.write().toByteArray()); zip.closeEntry(); manifest
        }
    }
    /** What was said in an interview only goes along when the user wants it. A recording never does, so nobody can write down its text later. */
    private fun JsonObject.forFile(t: BackupTable, includes: Manifest.Includes): JsonObject {
        if (t.private.isEmpty()) return this; val out = toMutableMap(); if (!includes.transcripts) for (c in t.private) out[c] = JsonNull
        val state = this["transcriptState"]?.jsonPrimitive?.content; val has = out["transcriptJson"] !is JsonNull
        if (state == "WAITING" || state == "RUNNING" || (state == "DONE" && !has)) out["transcriptState"] = JsonPrimitive(if (this["factsJson"] is JsonNull) "NONE" else "FACTS")
        return JsonObject(out)
    }
    private fun SQLiteStatement.row(names: List<String>) = JsonObject(LinkedHashMap<String, JsonElement>(names.size * 2).also { m ->
        for (i in names.indices) m[names[i]] = when (getColumnType(i)) { SQLITE_DATA_INTEGER -> JsonPrimitive(getLong(i)); SQLITE_DATA_FLOAT -> JsonPrimitive(getDouble(i)); SQLITE_DATA_TEXT -> JsonPrimitive(getText(i)); SQLITE_DATA_NULL -> JsonNull; else -> error("${names[i]} holds bytes") }
    })

    /** Reads a file that was just written, from beginning to end. Null when it is whole. */
    suspend fun check(input: InputStream): BackupRefusal? = withContext(Dispatchers.IO) { try { unpack(input); null } catch (no: No) { no.why } finally { folder.deleteRecursively() } }

    // ---------- reading ----------
    /**
     * Adds what the file holds. Nothing changes before the whole file is checked, and then everything is added or nothing.
     * @param renumbered a note for a run that has to take another number, with the number that it had
     */
    suspend fun read(input: InputStream, renumbered: (Int) -> String): Restored = withContext(Dispatchers.IO) {
        try {
            val (manifest, unknown) = unpack(input); val merging = Merging(manifest, renumbered)
            val report: Map<String, Merged> = try { engine.replaceLog { db.useWriterConnection { c -> c.immediateTransaction { merging.run(this) } } } } catch (_: SQLiteException) { no() } catch (_: SerializationException) { no() } catch (_: IllegalArgumentException) { no() }
            lines(SETTINGS_PART)?.use { all -> all.firstOrNull()?.let { s -> engine.settings.fromBackup(s.mapValues { it.value.jsonPrimitive.content } - CHANGED, s[CHANGED]?.jsonPrimitive?.longOrNull ?: 0) } }
            sheets.bringBack(); review.applyDecisions()
            Restored.Done(RestoreReport(report, unknown, merging.moved), manifest.createdAt)
        } catch (no: No) { Restored.Refused(no.why) } finally { folder.deleteRecursively() }
    }

    /** Takes the file apart and compares every part with the list. Returns the list, and names that mean nothing to this app. */
    private fun unpack(input: InputStream): Pair<Manifest, List<String>> {
        folder.deleteRecursively(); folder.mkdirs(); var size = 0L; val unknown = ArrayList<String>(); val buffer = ByteArray(BUFFER); var entries = 0
        try {
            ZipInputStream(input.buffered(BUFFER)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break; val name = entry.name; if (++entries > MOST_ENTRIES) no(BackupRefusal.TOO_LARGE)
                    // Only plain names become files here, so a name can never lead out of the folder.
                    if ('\\' in name || name.startsWith('/') || ".." in name.split('/')) no()
                    val file = folder.resolve(name).takeIf { PART.matches(name) || name == Manifest.FILE }; if (file == null) unknown += name; if (file?.exists() == true) no()
                    file?.outputStream().use { out -> while (true) {
                        val n = zip.read(buffer); if (n < 0) break; size += n; if (size > MOST_BYTES) no(BackupRefusal.TOO_LARGE); if (folder.usableSpace < SPARE_BYTES) no(BackupRefusal.NO_SPACE); out?.write(buffer, 0, n)
                    } }
                }
            }
        } catch (_: ZipException) { no(if (entries == 0) BackupRefusal.NO_BACKUP else BackupRefusal.DAMAGED) } catch (_: java.io.EOFException) { no() }
        val manifest = folder.resolve(Manifest.FILE).takeIf { it.exists() }?.let { Manifest.read(it.readText()) } ?: no(if (folder.list().isNullOrEmpty()) BackupRefusal.NO_BACKUP else BackupRefusal.DAMAGED)
        if (manifest.format > Manifest.FORMAT || manifest.schema > ProgressDatabase.VERSION) no(BackupRefusal.NEWER)
        for ((name, part) in manifest.tables) {
            val file = folder.resolve("$name.jsonl").takeIf { PART.matches("$name.jsonl") && it.exists() } ?: no(); val digest = MessageDigest.getInstance("SHA-256"); var rows = 0
            file.inputStream().use { s -> while (true) { val n = s.read(buffer); if (n < 0) break; digest.update(buffer, 0, n); for (i in 0 until n) if (buffer[i] == NEW_LINE) rows++ } }
            if (rows != part.rows || digest.hex() != part.sha256) no()
        }
        val known = BACKUP_TABLES.mapTo(hashSetOf(SETTINGS_PART)) { it.name }
        for (file in folder.listFiles().orEmpty()) if (file.name != Manifest.FILE && (file.nameWithoutExtension !in known || file.nameWithoutExtension !in manifest.tables)) { unknown += file.name; file.delete() }
        return manifest to unknown
    }

    private class Lines(private val reader: BufferedReader) : Sequence<JsonObject>, AutoCloseable by reader { override fun iterator() = reader.lineSequence().filter { it.isNotEmpty() }.map { Json.parseToJsonElement(it).jsonObject }.iterator() }
    private fun lines(name: String): Lines? = folder.resolve("$name.jsonl").takeIf { it.exists() }?.let { Lines(it.bufferedReader()) }

    private class Column(val name: String, val type: String)
    private suspend fun PooledConnection.columns(table: String): List<Column> = usePrepared("PRAGMA table_info(`$table`)") { s -> buildList { while (s.step()) add(Column(s.getText(1), s.getText(2).uppercase())) } }
    private suspend fun <T> PooledConnection.all(sql: String, row: (SQLiteStatement) -> T): List<T> = usePrepared(sql) { s -> buildList { while (s.step()) add(row(s)) } }

    /** Adds the rows of the unpacked file to the database, inside one transaction. */
    private inner class Merging(private val manifest: Manifest, private val renumbered: (Int) -> String) {
        private val counts = LinkedHashMap<String, Merged>(); var moved = 0; private set
        private var temporary = 0L

        suspend fun run(c: PooledConnection): Map<String, Merged> {
            val here = c.logHere(); val file = logInFile(); val known = here.mapTo(HashSet()) { it.first.id }; val new = file.mapNotNullTo(HashSet()) { it.first.id.takeIf { id -> id !in known } }
            val targets = HashMap<String, JsonObject>(); for ((e, row) in here + file) if (row != null) targets[e.id] = row
            val parents = BACKUP_TABLES.mapNotNull { it.parent }.associate { p -> p.table to c.others(p) }
            for (t in BACKUP_TABLES) if (t.name in manifest.tables) counts[t.name] = when (t.name) { EVENTS -> c.events(t); RUNS -> c.runs(t); COUNTERS -> c.counters(); TARGETS -> Merged(file.count { it.second != null && it.first.id in new }, file.count { it.second != null && it.first.id !in new }); else -> c.keyed(t, parents[t.parent?.table].orEmpty()) }
            if (new.isNotEmpty()) c.renumber(mergeLogs(here.map { it.first }, file.map { it.first }, new), targets)
            return counts
        }

        // ---- rows with a key ----
        /** Parents that both phones have and that are not the same. What belongs to them stays out. */
        private suspend fun PooledConnection.others(p: BackupTable.Parent): Set<String> {
            val mine = all("SELECT ${(listOf(p.column) + p.same).joinToString { "`$it`" }} FROM `${p.table}`") { s -> s.getText(0) to p.same.indices.map { s.getLong(it + 1) } }.toMap()
            return lines(p.table)?.use { all -> all.filter { r -> val id = r.text(p.column); id in mine && mine[id] != p.same.map { r[it]?.jsonPrimitive?.longOrNull } }.mapTo(HashSet()) { it.text(p.column) } }.orEmpty()
        }
        private suspend fun PooledConnection.keyed(t: BackupTable, without: Set<String>): Merged {
            val columns = columns(t.name); val extra = listOfNotNull(t.open?.first, t.newest)
            val mine = HashMap<List<String?>, List<String?>>(); usePrepared("SELECT ${(t.key + extra).joinToString { "`$it`" }} FROM `${t.name}`") { s -> while (s.step()) mine[t.key.indices.map { s.textOrNull(it) }] = extra.indices.map { s.textOrNull(t.key.size + it) } }
            var added = 0; var here = 0
            lines(t.name)?.use { all -> for (some in all.chunked(CHUNK)) {
                val insert = ArrayList<JsonObject>(); val replace = ArrayList<JsonObject>()
                for (row in some) {
                    row.check(t); if (t.parent != null && row.text(t.parent!!.column) in without) { here++; continue }
                    val key = t.key.map { row[it]?.jsonPrimitive?.contentOrNull }; val old = mine[key]
                    if (old == null) { insert += row; mine[key] = extra.map { row[it]?.jsonPrimitive?.contentOrNull }; added++; continue }
                    val open = t.open?.let { (column, value) -> old[0] == value && row[column]?.jsonPrimitive?.contentOrNull != value } == true
                    val newer = t.newest?.let { column -> (row[column]?.jsonPrimitive?.longOrNull ?: 0) > (old.last()?.toLongOrNull() ?: 0) } == true
                    if (open || newer) { replace += row; added++ } else here++
                }
                insert(t.name, columns, insert.map { it.unnumbered(t.name) }); update(t, columns, replace.map { it.unnumbered(t.name) })
            } }
            return Merged(added, here)
        }
        /** The place in the log comes at the end, when both logs are one. Until then every row has a place that nobody else has. */
        private fun JsonObject.unnumbered(table: String): JsonObject = when (table) {
            ANSWERS -> JsonObject(this + ("seq" to JsonPrimitive(--temporary)))
            CHECKS -> JsonObject(this + ("startSeq" to JsonPrimitive(--temporary)) + ("endSeq" to if (this["endSeq"] is JsonNull) JsonNull else JsonPrimitive(--temporary)))
            else -> this
        }
        private fun JsonObject.check(t: BackupTable) { for ((column, words) in t.words) { val w = this[column]?.jsonPrimitive?.contentOrNull; if (w != null && w !in words) no() } }

        private suspend fun PooledConnection.insert(table: String, columns: List<Column>, rows: List<JsonObject>) {
            // A column that the file does not know gets what the database gives to old rows.
            for ((names, some) in rows.groupBy { r -> columns.filter { it.name in r } }) usePrepared("INSERT INTO `$table` (${names.joinToString { "`${it.name}`" }}) VALUES (${names.joinToString { "?" }})") { s -> for (r in some) { s.reset(); names.forEachIndexed { i, c -> s.bind(i + 1, c, r.getValue(c.name)) }; s.step() } }
        }
        private suspend fun PooledConnection.update(t: BackupTable, columns: List<Column>, rows: List<JsonObject>) {
            for ((names, some) in rows.groupBy { r -> columns.filter { it.name in r && it.name !in t.key } }) usePrepared("UPDATE `${t.name}` SET ${names.joinToString { "`${it.name}` = ?" }} WHERE ${t.key.joinToString(" AND ") { "`$it` = ?" }}") { s ->
                for (r in some) { s.reset(); names.forEachIndexed { i, c -> s.bind(i + 1, c, r.getValue(c.name)) }; t.key.forEachIndexed { i, k -> s.bind(names.size + i + 1, columns.first { it.name == k }, r.getValue(k)) }; s.step() }
            }
        }
        private fun SQLiteStatement.bind(at: Int, c: Column, value: JsonElement) {
            val v = value as? JsonPrimitive ?: no()
            when { v is JsonNull -> bindNull(at); c.type == "TEXT" -> if (v.isString) bindText(at, v.content) else no(); v.isString -> no(); c.type == "REAL" -> bindDouble(at, v.doubleOrNull ?: no()); else -> bindLong(at, v.longOrNull ?: no()) }
        }

        // ---- tables with rules of their own ----
        /** An event has no name of its own. It is the same one when everything in it is. */
        private suspend fun PooledConnection.events(t: BackupTable): Merged {
            val columns = columns(t.name).filter { it.name != "seq" }; val mine = all("SELECT ${columns.joinToString { "`${it.name}`" }} FROM `${t.name}`") { s -> columns.indices.map { s.textOrNull(it) } }.toHashSet(); var added = 0; var here = 0
            lines(t.name)?.use { all -> for (some in all.chunked(CHUNK)) { val new = some.filter { r -> columns.map { r[it.name]?.jsonPrimitive?.contentOrNull } !in mine }; insert(t.name, columns, new); added += new.size; here += some.size - new.size } }
            return Merged(added, here)
        }
        /** "Test 3" of two phones are two tests. The one that comes gets the next free number, and a note with its old one. */
        private suspend fun PooledConnection.runs(t: BackupTable): Merged {
            val mine = all("SELECT runId, packId, runNo FROM `$RUNS`") { Triple(it.getText(0), it.getText(1), it.getLong(2)) }; val ids = mine.mapTo(HashSet()) { it.first }; val taken = mine.mapTo(HashSet()) { it.second to it.third }
            val last = HashMap<String, Long>(); fun seen(pack: String, n: Long) { last[pack] = maxOf(last[pack] ?: 0, n) }
            all("SELECT packId, last FROM `$COUNTERS`") { it.getText(0) to it.getLong(1) }.forEach { seen(it.first, it.second) }; taken.forEach { seen(it.first, it.second) }
            lines(COUNTERS)?.use { all -> all.forEach { seen(it.text("packId"), it.number("last")) } }; lines(RUNS)?.use { all -> all.forEach { seen(it.text("packId"), it.number("runNo")) } }
            val columns = columns(t.name); val new = ArrayList<JsonObject>(); var here = 0
            lines(t.name)?.use { all -> for (row in all) {
                row.check(t); if (row.text("runId") in ids) { here++; continue }; val pack = row.text("packId"); val no = row.number("runNo")
                new += if (taken.add(pack to no)) row else { val free = last.getValue(pack) + 1; seen(pack, free); taken += pack to free; moved++; JsonObject(row + ("runNo" to JsonPrimitive(free)) + ("note" to JsonPrimitive(listOfNotNull(row["note"]?.jsonPrimitive?.contentOrNull, renumbered(no.toInt())).joinToString("\n")))) }
            } }
            insert(t.name, columns, new); usePrepared("INSERT INTO `$COUNTERS`(packId, last) VALUES(?, ?) ON CONFLICT(packId) DO UPDATE SET last = MAX(last, excluded.last)") { s -> for ((pack, n) in last) { s.reset(); s.bindText(1, pack); s.bindLong(2, n); s.step() } }
            return Merged(new.size, here)
        }
        /** Written together with the runs, unless the file holds no run at all. */
        private suspend fun PooledConnection.counters(): Merged {
            val rows = lines(COUNTERS)?.use { it.toList() }.orEmpty(); usePrepared("INSERT INTO `$COUNTERS`(packId, last) VALUES(?, ?) ON CONFLICT(packId) DO UPDATE SET last = MAX(last, excluded.last)") { s -> for (r in rows) { s.reset(); s.bindText(1, r.text("packId")); s.bindLong(2, r.number("last")); s.step() } }
            return Merged(here = rows.size)
        }

        // ---- the log ----
        /** Every entry of the log, in its order. Aims of the training have no name, so their content and their place are one. Their row comes along. */
        private fun log(answers: List<Triple<LogEntry, Long, JsonObject?>>, aims: List<JsonObject>): List<Pair<LogEntry, JsonObject?>> {
            var clock: Long? = null
            return (answers + aims.map { Triple(LogEntry("", null), it.number("seq"), it) }).sortedBy { it.second }.map { (e, _, row) ->
                if (row != null) LogEntry("t:$clock:${JsonObject(row - "seq").entries.sortedBy { it.key }}", null) to row else { clock = maxOf(clock ?: Long.MIN_VALUE, e.time ?: Long.MIN_VALUE); e to null }
            }
        }
        private fun check(id: String, start: Long, end: Long?, from: Long, to: Long?) = listOfNotNull(Triple(LogEntry("b:$id", from, id), start, null), end?.let { Triple(LogEntry("e:$id", to ?: from, id), it, null) })
        private suspend fun PooledConnection.logHere(): List<Pair<LogEntry, JsonObject?>> {
            val answers = all("SELECT attemptId, answeredAt, checkId, seq FROM `$ANSWERS`") { s -> Triple(LogEntry("a:" + s.getText(0), s.getLong(1), s.textOrNull(2)), s.getLong(3), null) }
            val checks = all("SELECT checkId, startSeq, endSeq, startedAt, endedAt FROM `$CHECKS`") { s -> check(s.getText(0), s.getLong(1), s.longOrNull(2), s.getLong(3), s.longOrNull(4)) }.flatten()
            val aims = usePrepared("SELECT * FROM `$TARGETS`") { s -> val names = s.getColumnNames(); buildList { while (s.step()) add(s.row(names)) } }; return log(answers + checks, aims)
        }
        private fun logInFile(): List<Pair<LogEntry, JsonObject?>> {
            val answers = lines(ANSWERS)?.use { all -> all.map { r -> Triple(LogEntry("a:" + r.text("attemptId"), r.number("answeredAt"), r["checkId"]?.jsonPrimitive?.contentOrNull), r.number("seq"), null) }.toList() }.orEmpty()
            val checks = lines(CHECKS)?.use { all -> all.flatMap { r -> check(r.text("checkId"), r.number("startSeq"), r["endSeq"]?.jsonPrimitive?.longOrNull, r.number("startedAt"), r["endedAt"]?.jsonPrimitive?.longOrNull) }.toList() }.orEmpty()
            val aims = lines(TARGETS)?.use { all -> val t = BACKUP_TABLES.first { it.name == TARGETS }; all.onEach { it.check(t) }.toList() }.orEmpty(); return log(answers + checks, aims)
        }
        /** Numbers the whole log again. All rows step aside first, because no two may ever have the same number. */
        private suspend fun PooledConnection.renumber(log: List<LogEntry>, aims: Map<String, JsonObject>) {
            usePrepared("UPDATE `$ANSWERS` SET seq = seq - $ASIDE") { it.step() }; usePrepared("UPDATE `$CHECKS` SET startSeq = startSeq - $ASIDE, endSeq = endSeq - $ASIDE") { it.step() }; usePrepared("DELETE FROM `$TARGETS`") { it.step() }
            val places = log.withIndex().groupBy({ it.value.id.take(2) }) { it.value.id to it.index + 1L }
            suspend fun put(kind: String, sql: String) = usePrepared(sql) { s -> for ((id, at) in places[kind].orEmpty()) { s.reset(); s.bindLong(1, at); s.bindText(2, id.drop(2)); s.step() } }
            put("a:", "UPDATE `$ANSWERS` SET seq = ? WHERE attemptId = ?"); put("b:", "UPDATE `$CHECKS` SET startSeq = ? WHERE checkId = ?"); put("e:", "UPDATE `$CHECKS` SET endSeq = ? WHERE checkId = ?")
            insert(TARGETS, columns(TARGETS), places["t:"].orEmpty().map { (id, at) -> JsonObject(aims.getValue(id) + ("seq" to JsonPrimitive(at))) })
        }

        private fun JsonObject.text(name: String) = this[name]?.jsonPrimitive?.takeIf { it.isString }?.content ?: no()
        private fun JsonObject.number(name: String) = this[name]?.jsonPrimitive?.longOrNull ?: no()
    }
    private fun SQLiteStatement.textOrNull(at: Int) = if (isNull(at)) null else getText(at)
    private fun SQLiteStatement.longOrNull(at: Int) = if (isNull(at)) null else getLong(at)
    private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }

    private companion object {
        const val BUFFER = 1 shl 16; const val CHUNK = 1_000; const val MOST_BYTES = 500_000_000L; const val MOST_ENTRIES = 200; const val SPARE_BYTES = 50_000_000L; const val NEW_LINE = '\n'.code.toByte(); const val ASIDE = 1_000_000_000_000L
        const val PERSONALITY = "personality_attempt"; const val EVENTS = "event"; const val RUNS = "pack_run"; const val COUNTERS = "run_counter"; const val ANSWERS = "attempt"; const val CHECKS = "check_session"; const val TARGETS = "position_target"; const val CHANGED = "changed_at"
        val PART = Regex("[a-z_]{1,40}\\.jsonl")
    }
}
