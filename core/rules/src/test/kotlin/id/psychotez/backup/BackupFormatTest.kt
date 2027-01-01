package id.psychotez.backup

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFormatTest {
    private fun log(vararg entries: Pair<String, Long?>) = entries.map { (id, time) -> LogEntry(id, time) }
    private fun merge(here: List<LogEntry>, file: List<LogEntry>): List<String> { val known = here.mapTo(HashSet()) { it.id }; return mergeLogs(here, file, file.map { it.id }.toSet() - known).map { it.id } }

    @Test fun anEmptyPhoneTakesTheLogAsItIs() = assertEquals(listOf("a", "b", "c"), merge(emptyList(), log("a" to 5, "b" to 3, "c" to 9)))
    @Test fun twoPhonesOnOneDay() = assertEquals(listOf("a", "x", "b", "y", "z"), merge(log("a" to 1, "b" to 5), log("x" to 2, "y" to 6, "z" to 7)))
    @Test fun theSameFileAgainChangesNothing() { val here = log("a" to 1, "x" to 2, "b" to 5); assertEquals(listOf("a", "x", "b"), merge(here, log("x" to 2))) }
    /** The clock of the other phone was set back for a while. Its own order is still right. */
    @Test fun aWrongClockDoesNotMixTheOrder() = assertEquals(listOf("a", "x", "y", "z", "b"), merge(log("a" to 1, "b" to 30), log("x" to 20, "y" to 4, "z" to 21)))
    /** The aim of the training has no time of its own. */
    @Test fun anEntryWithoutATimeStaysBehindTheOneBeforeIt() = assertEquals(listOf("x", "aim", "a", "y"), merge(log("a" to 5), log("x" to 2, "aim" to null, "y" to 8)))

    @Test fun aCheckStaysInOnePiece() {
        val here = listOf(LogEntry("b:1", 10, "1"), LogEntry("q1", 12, "1"), LogEntry("q2", 14, "1"), LogEntry("e:1", 15, "1"), LogEntry("z", 16))
        assertEquals(listOf("b:1", "q1", "q2", "e:1", "x", "z"), merge(here, log("x" to 13)))
        val open = listOf(LogEntry("b:1", 10, "1"), LogEntry("q1", 12, "1"), LogEntry("z", 20)); val done = listOf(LogEntry("b:1", 10, "1"), LogEntry("q1", 12, "1"), LogEntry("q2", 30, "1"), LogEntry("e:1", 31, "1"), LogEntry("w", 32))
        assertEquals(listOf("b:1", "q1", "q2", "e:1", "z", "w"), merge(open, done))
    }

    @Test fun theList() {
        val m = Manifest(Manifest.FORMAT, "1.0.0", 7, "2027-01-01T12:00:00Z", Manifest.Includes(personality = true), mapOf("attempt" to Manifest.Part(2, "ab"))); assertEquals(m, Manifest.read(m.write())); assertNull(Manifest.read("{")); assertNull(Manifest.read("[]"))
        assertEquals("assessforge-2027-01-04-0930.zip", backupName(LocalDateTime.of(2027, 1, 4, 9, 30, 59)))
    }
    @Test fun everyRowComesAfterTheOneItBelongsTo() {
        val order = BACKUP_TABLES.map { it.name }; assertEquals(order, order.distinct())
        for ((child, parent) in listOf("item" to "session", "event" to "session", "mistake_tag" to "item", "pack_part" to "pack_run", "pack_part" to "session", "plan_slot" to "day_plan", "exam_part" to "exam_plan", "interview_take" to "interview_run", "interview_rating" to "interview_take")) assertTrue("$child $parent", order.indexOf(child) > order.indexOf(parent))
    }
}
