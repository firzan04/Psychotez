package com.assessforge.proedge

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import id.psychotez.content.model.Lang
import id.psychotez.personality.CareerState
import id.psychotez.personality.Instrument
import id.psychotez.personality.OwnStatements
import id.psychotez.personality.Scorer
import id.psychotez.personality.ScoringData
import id.psychotez.personality.Sheet
import id.psychotez.personality.tickCell
import id.psychotez.progress.FormatRow
import id.psychotez.progress.PersonalityRow
import id.psychotez.progress.PracticeFormat
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Answers for the questionnaires, drawn by chance, and ways to put them where a person would have left them. */
private class Answers(private val parts: TestParts) {
    private val r = Random(11); private val dao get() = parts.progress().personality(); private val scorer = Scorer()
    fun cell(i: Instrument): String = when (i) {
        Instrument.P1, Instrument.P7 -> "ABCD".toList().shuffled(r).take(2).joinToString(""); Instrument.P2 -> "${r.nextInt(1, 6)}"; Instrument.P3 -> "1234".toList().shuffled(r).joinToString(""); Instrument.P4 -> "0123456789ABCDEF".random(r).toString()
        Instrument.P5 -> "TF".random(r).toString(); Instrument.P6 -> "ab".random(r).toString(); Instrument.P8 -> "ABC".random(r).toString(); Instrument.P9 -> "abc".random(r).toString(); Instrument.P10 -> error("the cards depend on each other")
    }
    fun sheet(i: Instrument, done: Int = Instrument.ITEMS): Sheet {
        val all = if (i == Instrument.P10) Sheet.COLUMNS.flatMapIndexed { c, n -> List(n) { "${c + 1}" } }.shuffled(r) else List(Instrument.ITEMS) { cell(i) }
        return Sheet(i, all.mapIndexed { n, c -> if (n < done) c else "-".repeat(i.width) })
    }
    /** One person who always means the same, so that no result has to be repeated. */
    suspend fun putSteady(i: Instrument) {
        fun one(): Sheet { if (i == Instrument.P10) return sheet(i); val will = HashMap<String, Double>(); val w = { code: String -> will.getOrPut(code) { r.nextDouble(-1.0, 1.0) } }; return Sheet(i, ScoringData.current.key(i).map { k -> val p = k.split(' '); val letters = k.map { "$it" }; when (i) {
            Instrument.P1, Instrument.P7 -> if (i == Instrument.P7) "${k.first()}${k.last()}" else "${'A' + p.indices.maxBy { w(p[it]) }}${'A' + p.indices.minBy { w(p[it]) }}"
            Instrument.P2 -> "${(3 + (if (k[1] == '+') 1 else -1) * 2 * w(k.take(1)) + r.nextDouble(-0.9, 0.9)).roundToInt().coerceIn(1, 5)}"; Instrument.P3 -> letters.map { l -> letters.sortedByDescending(w).indexOf(l) + 1 }.joinToString("")
            Instrument.P4 -> tickCell(p.indices.filter { (p[it][1] == '+') == (w(p[it].take(1)) > 0) }.toSet()); Instrument.P5 -> if (w(p[0]) > r.nextDouble(-0.5, 0.5)) p[1] else if (p[1] == "T") "F" else "T"
            Instrument.P6, Instrument.P8 -> "${(if (i == Instrument.P6) 'a' else 'A') + letters.indices.maxBy { w(letters[it]) }}"; else -> if (w(p[0]) > r.nextDouble(-0.4, 0.4)) p[1] else if (p[1] == "a") "c" else "a"
        } }) }
        val good = generateSequence { one() }.take(3_000).firstOrNull { scorer.score(it, if (i == Instrument.P4) one() else null)?.flags?.isEmpty() == true } ?: error("$i: " + List(300) { scorer.score(one(), if (i == Instrument.P4) one() else null)!!.flags }.groupingBy { it }.eachCount()); put(i, sheet = good)
    }
    suspend fun put(i: Instrument, done: Int = Instrument.ITEMS, at: Long = 1_800_000_000_000, sheet: Sheet = sheet(i, done)) {
        val finished = done == Instrument.ITEMS; val times = if (i == Instrument.P10) listOf(600_000L) else List(if (i == Instrument.P4) 100 else 50) { if (it < done) 7_000L else 0L }
        dao.save(PersonalityRow("$i-$at", i.code, sheet.toString(), if (i != Instrument.P4) null else if (finished) sheet(i).toString() else Sheet.empty(i).toString(), times.toString(), "en", ScoringData.current.keyVersion, at, if (finished) at + 900_000 else null))
    }
}

/** The ten questionnaires with an invented book of the same form. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class PersonalityScreensTest {
    @get:Rule(order = 0) val first = Prepared { Invented.instruments(it) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "c-") { test.methodName } }; private val answers by lazy { Answers(first.parts) }; private val store get() = first.parts.personality()
    private fun all() = runBlocking { store.attempts.first() }
    private fun Walker<MainActivity>.hub() { tapButton("Practise"); tap("Personality and career fields"); waitFor(name(Instrument.P1)) }
    private fun name(i: Instrument) = ScoringData.current.name(i).of(Lang.EN)

    /** Every questionnaire stops at item 27 and goes on there, with the answers it had. */
    @Test fun eachOneGoesOnWhereItStopped() = walk.through {
        tapButton("Practise"); picture("practise"); tap("Personality and career fields"); waitFor(name(Instrument.P1)); picture("hub")
        for (i in Instrument.entries) {
            val sheet = answers.sheet(i, 26); runBlocking { answers.put(i, 26, sheet = sheet) }; tap(name(i)); waitFor("Continue, 26 of"); picture("$i-intro"); tap("Continue, 26 of")
            waitFor(if (i == Instrument.P10) "26" else "27 of"); picture("$i-item"); assertEquals("$i", sheet, all().single { it.instrument == i }.sheets[0])
            if (i != Instrument.P10) { app.activityRule.scenario.recreate(); waitFor("27 of") }; back(); waitFor("Continue, 26 of"); back(); waitFor(name(Instrument.P1))
        }
    }

    @Test fun theLastAnswerLeadsToTheResult() = walk.through {
        hub()
        val last = mapOf(Instrument.P1 to listOf("Most", "Least"), Instrument.P2 to listOf("Agree"), Instrument.P5 to listOf("True"), Instrument.P6 to listOf("jars"), Instrument.P7 to listOf("Best", "Worst"), Instrument.P8 to listOf("way A"), Instrument.P9 to listOf("jars"))
        for (i in Instrument.entries.filter { it != Instrument.P10 }) {
            runBlocking { answers.put(i, 49) }; tap(name(i)); tap("Continue, 49 of"); waitFor("50 of"); picture("$i-last")
            fun pick(text: String, n: Int = 0) { val what = hasText(text, substring = true) and hasClickAction(); waitFor(what); app.onAllNodes(what)[n].also { n -> runCatching { n.performScrollTo() } }.performClick(); app.waitForIdle() }
            when (i) {
                Instrument.P3 -> for (c in "BADC") pick(" $c")
                Instrument.P4 -> { pick(" A"); tapButton("Next"); waitFor("Sheet 1 is finished"); picture("$i-turn"); tapButton("Next"); repeat(50) { waitFor("${51 + it} of"); if (it % 2 == 0) pick(" B"); tapButton("Next") } }
                Instrument.P1, Instrument.P7 -> { pick(last.getValue(i)[0], 0); pick(last.getValue(i)[1], 1) }
                else -> pick(last.getValue(i)[0])
            }
            if (i !in setOf(Instrument.P2, Instrument.P5, Instrument.P6, Instrument.P4)) tapButton("Next")
            waitFor("Everything is answered"); if (i == Instrument.P1) picture("end"); tapButton("See the result"); waitFor("compare you with other"); picture("$i-result"); assertTrue("$i", all().single { it.instrument == i }.score != null)
            waitFor("Delete this result"); picture("$i-result-2"); back(); waitFor("Your results"); back()
        }
        waitFor("Done "); picture("hub-done")
    }

    @Test fun cardsOnTheBoard() = walk.through {
        hub(); tap(name(Instrument.P10)); picture("P10-new"); tapButton("Start"); waitFor("1 of 50"); picture("P10-piles"); tap("Like me"); tap("Not like me"); picture("P10-piles-2"); back(); val kept = all().single().sheets[0]; assertEquals(0, kept.answered); assertEquals(2, kept.cells.count { it != "-" })
        runBlocking { store.deleteAll(); answers.put(Instrument.P10) }; waitFor("Your results"); tap("2027"); waitFor("Your top five"); picture("P10-result"); tap("Show all"); picture("P10-result-all")
    }

    @Test fun situationsTypesAndComparison() = walk.through {
        runBlocking { for (i in listOf(Instrument.P2, Instrument.P6, Instrument.P7)) { answers.put(i, at = 1_790_000_000_000); answers.put(i) } }
        hub(); tap(name(Instrument.P7)); tap("2027"); waitFor("points"); tapButton("Show all 50"); waitFor("Ask first, then act."); picture("P7-situation"); back(); back()
        tap(name(Instrument.P6)); tap("2027"); tap("Type theory"); waitFor("Leading"); picture("P6-theory"); back(); back()
        tap(name(Instrument.P2)); tap("2027"); waitFor("Compared with"); picture("P2-compare"); tapButton("Delete this result"); picture("delete"); tapButton("Delete"); waitFor("Your results"); assertEquals(1, all().count { it.instrument == Instrument.P2 })
    }

    /** Four are too few, and then no field is named. */
    @Test fun careerFields() = walk.through {
        runBlocking { for (i in listOf(Instrument.P2, Instrument.P5, Instrument.P6, Instrument.P7)) answers.put(i) }; hub(); waitFor("You have finished 3"); picture("career-few"); val names = ScoringData.current.targets.keys
        assertEquals(CareerState.TOO_FEW, store.career(all()).state); assertTrue(store.career(all()).ranking.isEmpty()); assertTrue(names.size == 30)
        runBlocking { for (i in Instrument.entries) answers.putSteady(i) }
        val career = store.career(all()); assertTrue("${career.repeat}", career.ranking.isNotEmpty()); tapButton("See the career fields"); picture("career"); assertTrue("the notice and the state are both in sight", sees("rule of thumb") && sees("Closest three"))
        waitFor("rule of thumb"); waitFor("Closest three"); picture("career-2"); tap("Use this field"); waitFor("This is your target field"); assertEquals(career.top[0].cluster, runBlocking { first.parts.engine().standing() }.target?.cluster); waitFor("Show all 30"); picture("career-3"); tap("Show all 30"); waitFor("your target"); picture("career-all")
    }

    @Test fun deleteEverything() = walk.through { runBlocking { answers.put(Instrument.P2) }; hub(); tapButton("Delete all personality answers"); tapButton("Delete"); app.waitUntil(20_000) { all().isEmpty() }; waitFor(name(Instrument.P1)); assertFalse(sees("Done ")) }
}

/** The two formats, with the statements of the app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-w393dp-h873dp-440dpi")
class FormatScreensTest {
    @get:Rule(order = 0) val first = Prepared()
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    @get:Rule val test = TestName()
    private val walk by lazy { Walker(app, "c-") { test.methodName } }; private val dao get() = first.parts.progress().personality()
    private fun Walker<MainActivity>.open(what: String) { tapButton("Practise"); tap("Personality and career fields"); waitFor("use the questions of the practice book"); picture("hub-empty"); tap(what) }
    private fun row(f: PracticeFormat, mode: String, cells: List<String>, limit: Long?, ago: Long) = FormatRow("$f", f, mode, cells.joinToString(" "), limit, System.currentTimeMillis() - ago, null, true, 600_000)

    @Test fun sixOptionsHaveNoMiddle() = walk.through {
        open("104 statements"); waitFor("Six, as on"); picture("format-intro"); tapButton("Start"); waitFor("1 of 104"); picture("format-item"); tap("describes me very well"); waitFor("2 of 104"); back(); picture("format-leave"); tapButton("Leave and come back later"); waitFor("use the questions of the practice book")
        runBlocking { val old = dao.openFormat(PracticeFormat.TALENTICS)!!; assertEquals("SIX", old.inputMode); assertEquals(1, old.answers.split(' ').count { it != "-" }); dao.dropFormats(); dao.save(row(PracticeFormat.TALENTICS, "SIX", List(104) { if (it < 103) "${it % 6 + 1}" else "-" }, 2_100_000, 600_000)) }
        tap("104 statements"); tap("Continue, 103 of 104"); waitFor("104 of 104"); tap("describes me very well"); tapButton("Finish"); waitFor("At the two ends"); waitFor("Time left"); assertFalse(sees("In the middle")); picture("format-over"); assertNull(runBlocking { dao.openFormat(PracticeFormat.TALENTICS) })
    }

    @Test fun theClockRanOutWhileAway() = walk.through {
        runBlocking { dao.save(row(PracticeFormat.TALENTICS, "FIVE", List(104) { if (it < 50) "3" else "-" }, 2_100_000, 3_000_000)) }; open("104 statements"); waitFor("The time is over"); waitFor("In the middle"); waitFor("100%"); assertTrue(sees("50 of 104")); picture("format-time")
    }

    @Test fun ranksThatContradict() = walk.through {
        open("30 blocks"); waitFor("Rank the four"); picture("blocks-intro"); tapButton("Start"); waitFor("Block 1 of 30"); picture("blocks-rank"); back(); tapButton("End it and see the result"); waitFor("Finished"); back()
        // The third statements of block 1 and block 19 say nearly the same, and here one is first and the other last.
        val cells = List(30) { when (it) { 0 -> "2314"; 18 -> "1243"; 29 -> "----"; else -> "1234" } }
        runBlocking { dao.dropFormats(); dao.save(row(PracticeFormat.SOVA, "RANK", cells, null, 900_000)) }
        tap("30 blocks"); tap("Continue, 29 of 30"); waitFor("Block 30 of 30"); for (t in OwnStatements.current.blocks[29]) tap(t.en); picture("blocks-last"); tapButton("Finish"); waitFor("Disagreeing openly"); waitFor("What made the difference?"); picture("blocks-over")
    }
}

/** Small phone, Indonesian, the largest text, at night. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "in-w360dp-h740dp-night-xhdpi", fontScale = 2f)
class LargePersonalityTest {
    @get:Rule(order = 0) val first = Prepared { parts -> Invented.instruments(parts); val a = Answers(parts); for (i in Instrument.entries) a.put(i); a.put(Instrument.P1, 26, at = 1_801_000_000_000); a.put(Instrument.P3, 26, at = 1_801_000_000_000) }
    @get:Rule(order = 1) val app = createAndroidComposeRule<MainActivity>()
    private val walk by lazy { Walker(app, "cl-") { "large" } }

    @Test fun through() = walk.through {
        tapButton("Latihan"); tap("Kepribadian dan bidang karier"); waitFor("Lanjut"); picture("hub")
        for (i in listOf(Instrument.P1, Instrument.P3)) { tap(ScoringData.current.name(i).of(Lang.ID)); waitFor("Lanjut"); picture("$i-intro"); tap("Lanjut"); waitFor("27"); picture("$i-item"); back(); back() }
        for (i in listOf(Instrument.P4, Instrument.P5, Instrument.P6, Instrument.P7, Instrument.P8)) { tap(ScoringData.current.name(i).of(Lang.ID)); tap("2027"); waitFor("Hapus hasil ini"); picture("$i-end"); back(); back() }
    }
}
