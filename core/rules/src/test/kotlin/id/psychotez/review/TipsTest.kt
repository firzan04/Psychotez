package id.psychotez.review

import id.psychotez.etray.Inbox
import id.psychotez.etray.Lane
import id.psychotez.etray.Mail
import id.psychotez.etray.MailEvent
import id.psychotez.etray.MailTip
import id.psychotez.etray.counts
import id.psychotez.etray.mailTips
import id.psychotez.etray.openTimes
import id.psychotez.games.Arrows
import id.psychotez.games.GameRecord
import id.psychotez.games.GameTip
import id.psychotez.games.StopSigns
import id.psychotez.games.gameTip
import id.psychotez.games.measure
import id.psychotez.games.reactions
import id.psychotez.pack.Both
import id.psychotez.sheet.SheetTip
import id.psychotez.sheet.Sum
import id.psychotez.sheet.scoreSheet
import id.psychotez.sheet.sheetTips
import id.psychotez.sheet.wrongByCarry
import id.psychotez.tapgrid.COLS
import id.psychotez.tapgrid.GridTip
import id.psychotez.tapgrid.SheetResult
import id.psychotez.tapgrid.TARGETS
import id.psychotez.tapgrid.generateSheet
import id.psychotez.tapgrid.gridTips
import id.psychotez.tapgrid.isTarget
import id.psychotez.tapgrid.missedByRows
import id.psychotez.tapgrid.scoreSession
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a grid, a sheet, a game and an inbox say about the next time. */
class TipsTest {
    private fun sheets(hits: (Int) -> Int, extra: (Int) -> Int, ms: (Int) -> Long): List<SheetResult> { var at = 0L; return List(9) { i -> val from = at; at += ms(i); SheetResult(i, hits(i), TARGETS - hits(i), extra(i), from, at, true) } }
    @Test fun aGrid() {
        fun tips(all: List<SheetResult>) = gridTips(scoreSession(all, all.last().closedAtMs))
        assertEquals(emptyList<GridTip>(), tips(sheets({ TARGETS }, { 0 }, { 10_000 })))
        assertEquals(listOf(GridTip.EXTRA, GridTip.MISSED), tips(sheets({ TARGETS / 2 }, { 2 }, { 10_000 })))
        assertEquals(listOf(GridTip.SLOWER), tips(sheets({ TARGETS }, { 0 }, { 10_000L + 2_000 * it })))
        val sheet = generateSheet(0, 7); val targets = sheet.numbers.indices.filter { isTarget(sheet.numbers[it]) }; val rows = missedByRows(listOf(sheet to targets.filter { it / COLS < 7 }.toSet()))
        assertEquals(listOf(0, 0), rows.take(2).map { it.first }); assertEquals("all in the last three rows", rows[2].second, rows[2].first); assertEquals(TARGETS, rows.sumOf { it.second })
    }

    @Test fun aNumberSheet() {
        fun sum(a: Int, b: Int, right: Boolean) = Sum(a, b, if (right) (a + b) % 10 else (a + b + 1) % 10, 0)
        val carry = List(40) { sum(2, 3, true) } + List(20) { sum(7, 8, it > 3) }; assertEquals((4 to 20) to (0 to 40), wrongByCarry(carry))
        assertEquals(listOf(SheetTip.CARRY), sheetTips(scoreSheet(List(6) { 10 }, 56), carry))
        assertEquals(listOf(SheetTip.WRONG), sheetTips(scoreSheet(List(6) { 10 }, 52), List(52) { sum(2, 3, true) } + List(8) { sum(3, 3, false) }))
        assertEquals(listOf(SheetTip.SLOWER), sheetTips(scoreSheet(listOf(20, 19, 18, 17, 16, 15)), emptyList())); assertEquals(listOf(SheetTip.UNEVEN), sheetTips(scoreSheet(listOf(10, 20, 10, 10, 20, 10)), emptyList()))
        assertEquals("nothing was typed", emptyList<SheetTip>(), sheetTips(scoreSheet(emptyList()), emptyList()))
    }

    private fun mail(n: Int, lane: Lane) = Both("$n", "$n").let { Mail(n, 0, lane, "A", "C", it, it, it, mapOf("A" to it, "B" to it, "C" to it), it) }
    @Test fun anInbox() {
        val mails = listOf(mail(1, Lane.HARM), mail(2, Lane.HARM), mail(3, Lane.LEGAL_TODAY), mail(4, Lane.OTHER)); val there = mails.associate { it.number to 0L }; fun all(s: String) = mails.associate { it.number to s }
        val good = Inbox(there, emptySet(), mails.associate { it.number to it.lane }, all("A"), all("C"), mapOf(1 to 1L, 2 to 2L, 3 to 3L, 4 to 4L)); assertEquals(emptyList<MailTip>(), mailTips(mails, good))
        val late = good.copy(lanes = all("").mapValues { Lane.OTHER }, most = all("B"), sent = good.sent - 4); assertEquals(3, counts(mails, late).later); assertEquals(listOf(MailTip.UNSENT, MailTip.TOO_LATE, MailTip.BEST), mailTips(mails, late))
        assertEquals(listOf(MailTip.ORDER), mailTips(mails, good.copy(sent = mapOf(4 to 1L, 3 to 2L, 2 to 3L, 1 to 4L))))
    }

    @Test fun theTimeOfAnEmailEndsWhenItIsSent() {
        fun e(at: Long, name: String, mail: Int = 0) = MailEvent(at, name, mail)
        val all = listOf(e(0, "tab_opened"), e(10, "mail_opened", 1), e(30, "mail_closed", 1), e(40, "mail_opened", 2), e(50, "session_paused"), e(90, "session_resumed"), e(100, "mail_sent", 2), e(160, "mail_closed", 2), e(170, "mail_opened", 1), e(175, "mail_sent", 1), e(180, "mail_opened", 3), e(200, "time_up"))
        assertEquals(mapOf(1 to 25L, 2 to 20L, 3 to 20L), openTimes(all))
    }

    @Test fun aGame() {
        fun stop(go: Boolean, ms: Long?) = GameRecord.StopRound(StopSigns.Sign(go, 600), ms)
        val hasty = GameRecord.Stop(List(20) { stop(true, 300) } + List(5) { stop(false, 200) }); assertEquals(GameTip.HOLD_BACK, gameTip(hasty)); assertEquals(0.8, hasty.measure!!.value, 1e-9); assertEquals(5, hasty.reactions.count { !it.right })
        val calm = GameRecord.Stop(List(20) { stop(true, 300) } + List(5) { stop(false, null) }); assertEquals(GameTip.STEADY, gameTip(calm)); assertEquals(0, calm.reactions.count { !it.right })
        val all = Arrows.make(3); val slow = GameRecord.ArrowGame(all.map { GameRecord.ArrowRound(it, it.answerLeft, if (it.changed) 900 else 500) }); assertEquals(GameTip.NEW_RULE, gameTip(slow)); assertEquals(1.0, slow.measure!!.value, 1e-9)
        assertEquals("nothing is better or worse here", null, gameTip(GameRecord.Sharing(5, 3))); assertEquals(null, GameRecord.Sharing(5, 3).measure); assertEquals(emptyList<Any>(), GameRecord.Sharing(5, 3).reactions)
    }
}
