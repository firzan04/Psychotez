package id.psychotez.review

import id.psychotez.engine.AbilityDomain
import id.psychotez.engine.DayLog
import id.psychotez.engine.SkillState
import id.psychotez.engine.Stage
import id.psychotez.engine.Tier
import id.psychotez.widget.WidgetState
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendsTest {
    private val friday = LocalDate.of(2027, 1, 1)
    private fun at(text: String) = Instant.parse(text)

    @Test fun minutesByDayAndByWeek() {
        val days = mapOf(friday to DayLog(630), friday.minusDays(2) to DayLog(1500), friday.minusDays(40) to DayLog(3600)); val reached = { d: LocalDate -> if (d == friday.minusDays(2)) Tier.MEDIUM else null }
        val week = Trends.minutes(days, reached, friday, Span.WEEK); assertEquals(7, week.size); assertEquals(listOf(0, 0, 0, 0, 25, 0, 10), week.map { it.minutes }); assertEquals(Tier.MEDIUM, week[4].tier); assertEquals(friday, week.last().from)
        assertEquals(30, Trends.minutes(days, reached, friday, Span.MONTH).size)
        val quarter = Trends.minutes(days, reached, friday, Span.QUARTER); assertEquals(14, quarter.size); assertEquals(95, quarter.sumOf { it.minutes }); assertEquals(5, quarter.last().days); assertEquals(LocalDate.of(2026, 12, 28), quarter.last().from)
    }
    @Test fun successByWeek() {
        val s = Trends.success(listOf(Triple(friday, 7, 10), Triple(friday.minusDays(3), 8, 10), Triple(friday.minusDays(10), 0, 0), Triple(friday.minusDays(20), 3, 5)))
        assertEquals(listOf(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 28)), s.map { it.monday }); assertEquals(Share(15, 20), s.last().share)
    }
    @Test fun speedOfAField() {
        fun k(id: String, speed: Double, n: Int) = SkillState(id, 0.0, 1.0, 0.5, Stage.PRACTISE, speed = speed, speedCount = n)
        val s = Trends.speed(listOf(k("num.a", -0.2, 20), k("num.b", 0.4, 10), k("num.c", 2.0, 2), k("ver.a", 0.1, 40)), { if (it.startsWith("num")) AbilityDomain.NUM else AbilityDomain.VER }, 5)
        assertEquals(listOf(AbilityDomain.NUM, AbilityDomain.VER), s.map { it.domain }); assertEquals(0.0, s[0].index, 1e-9); assertEquals(0.1, s[1].index, 1e-9); assertEquals(30, s[0].answers)
    }
    @Test fun smallMovesAreNoNews() { assertEquals(listOf(0, 1, -1, 0), listOf(listOf(0.0, 9.0), listOf(0.0, 0.1, 0.3), listOf(0.5, 0.1, 0.1), listOf(0.0, 0.3, 0.1)).map(Trends::direction)) }

    // ---- the widget ----
    private val state = WidgetState(dayKey = "2027-01-01", language = "en", streak = 4, creditSeconds = 660, goalSeconds = 1800, lastSeven = List(6) { "DONE" } + "PENDING", minutes = List(7) { 10 })

    @Test fun oldNumbersAreNeverTodays() {
        // The day ends at midnight in Jakarta, which is 17:00 in London.
        assertEquals(WidgetState.Line.OPEN, state.line(at("2027-01-01T16:59:00Z"))); assertEquals(WidgetState.Line.OLD, state.copy(lastSeven = List(7) { "DONE" }).line(at("2027-01-01T17:05:00Z")))
        assertEquals(WidgetState.Line.DONE, state.copy(lastSeven = List(7) { "DONE" }).line(at("2027-01-01T05:00:00Z"))); assertEquals(WidgetState.Line.REST, state.copy(lastSeven = List(6) { "DONE" } + "REST").line(at("2027-01-01T05:00:00Z")))
        assertEquals(WidgetState.Line.START, state.copy(streak = 0).line(at("2027-01-01T05:00:00Z")))
    }
    @Test fun theRingIsFullOnlyWhenTheTierIsReached() {
        assertEquals(3, state.tenths); assertEquals(36, state.percent); assertEquals(9, state.copy(creditSeconds = 2000).tenths); assertEquals(99, state.copy(creditSeconds = 1800).percent); assertEquals(10, state.copy(creditSeconds = 1750, done = true).tenths); assertEquals(0, state.copy(goalSeconds = 0).tenths)
    }
    @Test fun daysUntilTheTest() {
        val now = at("2027-01-01T05:00:00Z"); fun days(opens: String?) = state.copy(examOpensAt = opens?.let { at(it).toEpochMilli() }).daysToExam(now)
        assertEquals(3, days("2027-01-04T02:00:00Z")); assertEquals(0, days("2027-01-01T10:00:00Z")); assertEquals("tomorrow in Jakarta", 1, days("2027-01-01T18:00:00Z")); assertNull(days("2027-01-01T04:00:00Z")); assertNull(days(null))
    }
    @Test fun theFileSurvivesAndBadOnesAreDropped() {
        assertEquals(state, WidgetState.read(state.write())); assertNull(WidgetState.read("")); assertNull(WidgetState.read(null)); assertNull(WidgetState.read("{\"dayKey\":4")); assertTrue(WidgetState.read(state.write().replaceFirst("{", "{\"later\":1,")) == state)
        assertFalse(listOf("title", "company", "score").any { it in state.write() }); assertEquals(listOf("2026-12-26", "2027-01-01"), state.days.let { listOf(it.first(), it.last()).map(LocalDate::toString) })
    }
}
