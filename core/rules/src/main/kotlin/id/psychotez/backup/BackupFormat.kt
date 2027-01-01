package id.psychotez.backup

import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.AnswerClass
import id.psychotez.engine.Band
import id.psychotez.engine.Bar
import id.psychotez.engine.Kind
import id.psychotez.engine.SlotState
import id.psychotez.engine.Stop
import id.psychotez.engine.Tier
import id.psychotez.interview.TakeEnd
import id.psychotez.review.Mistake
import id.psychotez.review.TagSource
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.enums.EnumEntries
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The list of what is in a backup file. Beside it lies one text file per table, with one JSON object in each line.
 * @property schema the version of progress.db that the rows come from
 */
@Serializable data class Manifest(val format: Int, val app: String, val schema: Int, val createdAt: String, val includes: Includes, val tables: Map<String, Part>) {
    @Serializable data class Includes(val personality: Boolean = false, val transcripts: Boolean = false)
    @Serializable data class Part(val rows: Int, val sha256: String)
    fun write() = json.encodeToString(serializer(), this)
    companion object {
        const val FORMAT = 1; const val FILE = "manifest.json"
        private val json = Json { ignoreUnknownKeys = true }
        fun read(text: String): Manifest? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}

/** Why a file is not taken. Nothing has changed then. */
enum class BackupRefusal { NO_BACKUP, DAMAGED, NEWER, TOO_LARGE, NO_SPACE }
data class Merged(val added: Int = 0, val here: Int = 0) { operator fun plus(other: Merged) = Merged(added + other.added, here + other.here) }
/**
 * @property unknown names of parts in the file that this app does not know
 * @property renumbered runs whose number was taken by another run of the same pack
 */
data class RestoreReport(val tables: Map<String, Merged>, val unknown: List<String>, val renumbered: Int) { fun of(vararg names: String) = names.fold(Merged()) { sum, n -> sum + (tables[n] ?: Merged()) } }

/**
 * How one table of progress.db travels.
 * @property key what makes two rows the same one. Empty: two rows are the same when everything in them is
 * @property where which rows go into the file, as SQL. Something that still runs stays out: it belongs to this phone
 * @property open a column and its value as long as something is not finished. A finished row from the file takes the place of an unfinished one here
 * @property newest the column that decides when both phones have the row. Without it the row of this phone stays
 * @property parent the row that a row belongs to. When both phones have another one, only that of this phone stays, with all that belongs to it
 * @property private columns that are left empty unless the user wants them in the file
 * @property words the columns that hold one of a few words. Another word would stop the app later, so the file is refused
 */
class BackupTable(
    val name: String, val key: List<String>, val where: String? = null, val open: Pair<String, String?>? = null, val newest: String? = null, val parent: Parent? = null,
    val private: Set<String> = emptySet(), val words: Map<String, Set<String>> = emptyMap(),
) {
    /** @property same columns that are equal only when both phones have the very same one */
    class Parent(val table: String, val column: String, val same: List<String>)
}

private fun <E : Enum<E>> EnumEntries<E>.names() = mapTo(LinkedHashSet()) { it.name }
private const val ENDED = "SELECT id FROM session WHERE endState IS NOT NULL AND id NOT IN (SELECT p.sessionId FROM pack_part p JOIN pack_run r ON r.runId = p.runId WHERE r.endState IS NULL)"
private val END = setOf("FINISHED", "INTERRUPTED")

/** In the order in which they are written: a row comes after the one that it belongs to. Tables that can be worked out again are missing on purpose. */
val BACKUP_TABLES: List<BackupTable> = listOf(
    BackupTable("engine_params", listOf("engineVersion")),
    BackupTable("training_rule", listOf("effectiveFrom"), words = mapOf("defaultTier" to Tier.entries.names(), "minTier" to Tier.entries.names())),
    BackupTable("session", listOf("id"), where = "id IN ($ENDED)", words = mapOf("endState" to END)),
    BackupTable("item", listOf("sessionId", "position"), where = "sessionId IN ($ENDED)"),
    BackupTable("event", emptyList(), where = "sessionId IN ($ENDED)"),
    BackupTable("mistake_tag", listOf("sessionId", "position", "code"), where = "sessionId IN ($ENDED)", words = mapOf("code" to Mistake.entries.names(), "source" to TagSource.entries.names())),
    BackupTable("pack_run", listOf("runId"), where = "endState IS NOT NULL", words = mapOf("endState" to END)),
    BackupTable("pack_part", listOf("runId", "position"), where = "runId IN (SELECT runId FROM pack_run WHERE endState IS NOT NULL)"),
    BackupTable("run_counter", listOf("packId")),
    BackupTable("own_pack", listOf("id"), newest = "updatedAt"),
    BackupTable("format_practice", listOf("runId"), where = "finishedAt IS NOT NULL", words = mapOf("format" to setOf("TALENTICS", "SOVA"))),
    BackupTable(
        "check_session", listOf("checkId"), open = "endSeq" to null,
        words = mapOf("domain" to AbilityDomain.entries.names(), "kind" to setOf("PLACEMENT", "REGULAR"), "stopReason" to Stop.entries.names()),
    ),
    BackupTable("attempt", listOf("attemptId"), words = mapOf("kind" to Kind.entries.names(), "class" to AnswerClass.entries.names(), "planFinished" to Tier.entries.names())),
    BackupTable("position_target", emptyList(), words = mapOf("bar" to Bar.entries.names())),
    BackupTable("day_plan", listOf("dayKey"), words = mapOf("tier" to Tier.entries.names(), "finishedTier" to Tier.entries.names())),
    BackupTable("plan_slot", listOf("slotId"), open = "state" to "OPEN", parent = BackupTable.Parent("day_plan", "dayKey", listOf("seed", "createdAt")), words = mapOf("kind" to Kind.entries.names(), "state" to SlotState.entries.names())),
    BackupTable("external_result", listOf("resultId"), words = mapOf("band" to Band.entries.names())),
    BackupTable("exam_plan", listOf("planId")),
    BackupTable("exam_part", listOf("planId", "position"), parent = BackupTable.Parent("exam_plan", "planId", listOf("updatedAt"))),
    BackupTable("user_decision", listOf("itemId", "kind"), newest = "updatedAt", words = mapOf("kind" to DecisionKind.entries.names())),
    BackupTable("skill_note", listOf("noteId"), newest = "updatedAt"),
    BackupTable("interview_run", listOf("runId"), where = "endState IS NOT NULL", words = mapOf("mode" to setOf("VIDEO", "VOICE"), "endState" to END)),
    BackupTable(
        "interview_take", listOf("takeId"), where = "`end` IS NOT NULL AND runId IN (SELECT runId FROM interview_run WHERE endState IS NOT NULL)", private = setOf("transcriptJson"),
        words = mapOf("end" to TakeEnd.entries.names(), "transcriptState" to setOf("NONE", "WAITING", "RUNNING", "FACTS", "DONE", "FAILED")),
    ),
    BackupTable("interview_rating", listOf("takeId", "source"), where = "takeId IN (SELECT t.takeId FROM interview_take t JOIN interview_run r ON r.runId = t.runId WHERE t.`end` IS NOT NULL AND r.endState IS NOT NULL)", words = mapOf("source" to setOf("SELF", "LOCAL", "CLOUD"))),
    BackupTable("interview_word", listOf("word")),
    BackupTable("interview_format", listOf("base")),
    BackupTable("personality_attempt", listOf("attemptId"), open = "finishedAt" to null),
)
/** Tables that stay on the phone, with the reason. A test makes sure that every table stands in one of the two lists. */
val NOT_IN_BACKUP: Map<String, String> = mapOf(
    "difficulty_ladder" to "worked out from the answers", "skill_state" to "worked out from the answers", "ability_state" to "worked out from the Checks", "check_item" to "worked out from the answers",
    "review_card" to "worked out from the answers", "day_log" to "worked out from the answers", "position_shift" to "worked out from the real results", "snapshot" to "only for the widgets",
)
/** The settings travel beside the tables. */
const val SETTINGS_PART = "settings"

/** assessforge-2027-01-04-0930.zip */
fun backupName(at: LocalDateTime) = "assessforge-${at.format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT))}.zip"

/** What the user has decided about questions. It is kept beside the answers, because the question bank is never backed up. */
enum class DecisionKind {
    /** The user's own key. Value: the key, as letters or numbers. */ KEY,
    /** The user says that the key or the text of the file is right. Value: the key, or null for the text. */ CONFIRM,
    /** Not a question, or the same as another one. Value: the id of the other one, or null. */ RETIRE,
    /** Looks like another question but is not the same. Value: the ids of the others. */ DIFFERENT,
    /** A question that the user wrote. Value: the whole question. */ OWN_QUESTION,
}

/**
 * One entry of the practice log while two logs become one.
 * @property time by the clock of its phone, or null when nobody wrote it down. Then it stays behind the entry before it
 * @property check the Check that it belongs to. All entries of a Check stay together
 */
data class LogEntry(val id: String, val time: Long?, val check: String? = null)

/**
 * Puts the [new] entries of another phone between those that are [here]. Both lists keep their own order, also when a clock was wrong for a while.
 * @param file the whole log of the file, with the entries that are here already
 */
fun mergeLogs(here: List<LogEntry>, file: List<LogEntry>, new: Set<String>): List<LogEntry> {
    class Block(val time: Long, val entries: MutableList<LogEntry>)
    fun blocks(log: List<LogEntry>, keep: (LogEntry) -> Boolean): Pair<List<Block>, Map<String, Block>> {
        val all = ArrayList<Block>(); val checks = HashMap<String, Block>(); var clock = Long.MIN_VALUE
        for (e in log) {
            clock = maxOf(clock, e.time ?: Long.MIN_VALUE); val open = e.check?.let(checks::get)
            val block = open ?: Block(clock, ArrayList()).also { b -> all += b; e.check?.let { checks[it] = b } }
            if (keep(e)) block.entries += e
        }
        return all to checks
    }
    val (mine, myChecks) = blocks(here) { true }; val (theirs, theirChecks) = blocks(file) { it.id in new }
    val shared = theirChecks.filterKeys { it in myChecks }; for ((check, block) in shared) myChecks.getValue(check).entries += block.entries
    val coming = theirs.filter { b -> b.entries.isNotEmpty() && shared.values.none { it === b } }
    val out = ArrayList<LogEntry>(); var at = 0
    for (b in mine) { while (at < coming.size && coming[at].time < b.time) out += coming[at++].entries; out += b.entries }
    while (at < coming.size) out += coming[at++].entries
    return out
}
