package id.psychotez.screens

import id.psychotez.etray.Inbox
import id.psychotez.etray.Lane
import id.psychotez.etray.Mail
import id.psychotez.etray.score
import id.psychotez.pack.Both
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxTest {
    private val t = Both("x", "x")
    private val mails = (1..10).map { Mail(it, if (it <= 5) 0 else (it - 5) * 120, Lane.entries[(it - 1) % 4], "A", "D", t, t, t, listOf("A", "B", "C", "D").associateWith { t }, t) }
    private fun Inbox.done(mail: Int, at: Long, most: String = "A", least: String = "D", lane: Lane = mails[mail - 1].lane) = opened(mail).lane(mail, lane).most(mail, most).least(mail, least).send(mail, at)

    @Test fun `five are there, then one every two minutes`() {
        val start = Inbox().arrivals(mails, 0, 1.0); assertEquals((1..5).toSet(), start.arrived.keys)
        assertEquals(5, start.arrivals(mails, 119_999, 1.0).arrived.size); assertEquals(120_000L, start.arrivals(mails, 125_000, 1.0).arrived[6])
        // Extra time also moves the arrivals.
        assertEquals(5, start.arrivals(mails, 125_000, 1.5).arrived.size); assertEquals(180_000L, start.arrivals(mails, 181_000, 1.5).arrived[6])
        assertEquals(10, start.arrivals(mails, 899_000, 1.0).arrived.size)
    }
    @Test fun `an empty inbox gets the next one at once`() {
        var box = Inbox().arrivals(mails, 0, 1.0); for (m in 1..5) box = box.done(m, m * 10_000L)
        box = box.arrivals(mails, 50_000, 1.0); assertEquals(6, box.arrived.size); assertTrue(box.arrived.getValue(6) > 50_000)
        // The one after it keeps its planned time.
        assertEquals(6, box.arrivals(mails, 130_000, 1.0).arrived.size); assertEquals(240_000L, box.arrivals(mails, 250_000, 1.0).arrived[7])
    }
    @Test fun `without a limit one email follows each sent one`() {
        var box = Inbox().arrivals(mails, 0, null); assertEquals(5, box.arrived.size); box = box.arrivals(mails, 9_999_999, null); assertEquals(5, box.arrived.size)
        box = box.done(3, 1).arrivals(mails, 2, null); assertEquals(6, box.arrived.size)
    }
    @Test fun `a response is never both, and a sent email stays as it is`() {
        var box = Inbox().arrivals(mails, 0, 1.0).most(1, "B").least(1, "B"); assertNull(box.most[1]); assertEquals("B", box.least[1]); assertFalse(box.ready(1))
        box = box.least(1, "B"); assertNull(box.least[1]); box = box.done(1, 5); val sent = box
        assertEquals(sent, box.lane(1, Lane.OTHER).most(1, "C").least(1, "A").send(1, 99))
        assertEquals("nothing can be done with an email that has not come", box, box.lane(9, Lane.HARM).most(9, "A"))
    }
    @Test fun `six points for an email, two when best and worst are swapped`() {
        val start = Inbox().arrivals(mails, 0, 1.0)
        score(mails, start.done(1, 5)).let { assertEquals(6, it.points); assertEquals(60, it.max); assertEquals(1, it.sent) }
        assertEquals(2, score(mails, start.done(1, 5, most = "D", least = "A")).points)
        assertEquals("marked but never sent", 0, score(mails, start.lane(1, Lane.HARM).most(1, "A").least(1, "D")).points)
    }
    @Test fun `order counts only emails that were already there`() {
        val start = Inbox().arrivals(mails, 0, 1.0)   // lanes of 1 to 5: harm, legal, unblocks, other, harm
        assertEquals(0.0, score(mails, start.done(4, 10).done(1, 20)).order!!, 0.0); assertEquals(1.0, score(mails, start.done(1, 10).done(4, 20)).order!!, 0.0)
        // Email 9 is harm and comes at eight minutes. Number 4 was sent long before that.
        assertNull(score(mails, start.done(4, 10).arrivals(mails, 481_000, 1.0).done(9, 482_000)).order)
    }
}
