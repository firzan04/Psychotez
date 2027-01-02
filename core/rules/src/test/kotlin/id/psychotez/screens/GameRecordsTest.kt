package id.psychotez.screens

import id.psychotez.games.Arrows
import id.psychotez.games.Dial
import id.psychotez.games.GameRecord
import id.psychotez.games.StopSigns
import id.psychotez.games.Tickets
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameRecordsTest {
    @Test fun `taps before GO and after STOP do not count as speed`() {
        val r = GameRecord.TapRound(2_000, listOf(-50, 0, 400, 1_999, 2_000, 2_100)); assertEquals(4, r.good); assertEquals(1, r.early); assertEquals(1, r.late); assertEquals(2.0, r.perSecond, 1e-9)
    }
    @Test fun `a tap on the sign to wait is wrong, and no tap on the sign to go is missed`() {
        val go = StopSigns.Sign(true, 500); val wait = StopSigns.Sign(false, 500)
        val g = GameRecord.Stop(listOf(go to 300L, go to 500L, go to null, wait to null, wait to 250L).map { GameRecord.StopRound(it.first, it.second) })
        assertEquals(1, g.wrongTaps); assertEquals(1, g.missed); assertEquals(2, g.waits); assertEquals(400.0, g.ms!!, 1e-9)
    }
    @Test fun `arrows are compared with and without a change of rule`() {
        fun round(changed: Boolean, right: Boolean, ms: Long) = GameRecord.ArrowRound(Arrows.Trial(true, left = true, sidesLeft = false, changed = changed), right, ms)
        val g = GameRecord.ArrowGame(listOf(round(false, true, 400), round(false, true, 500), round(true, true, 700), round(true, false, 300)))
        assertEquals(450.0, g.msSame!!, 1e-9); assertEquals("wrong answers do not count as speed", 700.0, g.msChanged!!, 1e-9); assertEquals(1, g.wrong(true)); assertEquals(0, g.wrong(false))
    }
    @Test fun `how long a new rule stays unnoticed`() {
        fun round(changed: Boolean, right: Boolean) = GameRecord.TicketRound(Tickets.Ticket(0, 1, byNumber = true, changed = changed), if (right) 0 else 1, 500)
        assertEquals(1.0, GameRecord.TicketGame(listOf(round(false, true), round(true, false), round(false, false), round(false, true), round(true, true))).untilFound!!, 1e-9)
        assertNull(GameRecord.TicketGame(listOf(round(false, true))).untilFound)
    }
    @Test fun `the best generator, by thirds of the game`() {
        val g = GameRecord.EnergyGame(listOf(20, 65, 35, 50), listOf(0, 1, 2, 3, 1, 1), listOf(20, 65, 35, 50, 60, 70)); assertEquals(1, g.best); assertEquals(listOf(.5, .0, 1.0), g.bestShare); assertEquals(4, g.allTried); assertEquals(300, g.total)
    }
    @Test fun `early and late on the dial, in milliseconds`() {
        val turn = Dial.Turn(gap = 350, width = 20, speed = 100); val g = GameRecord.DialGame(listOf(GameRecord.DialRound(turn, 5.0), GameRecord.DialRound(turn, 345.0)))
        assertEquals(15.0, g.rounds[0].off, 1e-9); assertEquals(1, g.hits); assertEquals(50.0, g.offMs!!, 1e-9)
    }
    @Test fun `a record comes back the same`() {
        val g: GameRecord = GameRecord.Sharing(5, 9); assertEquals(g, Json.decodeFromString(GameRecord.serializer(), Json.encodeToString(GameRecord.serializer(), g)))
    }
}
