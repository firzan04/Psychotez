package com.assessforge.proedge.core.session

import id.psychotez.progress.ProgressDao
import id.psychotez.progress.SessionCount
import id.psychotez.review.Basis
import id.psychotez.review.Insight
import id.psychotez.review.SessionPoint
import id.psychotez.review.Share
import id.psychotez.review.Timed
import id.psychotez.review.course
import id.psychotez.review.findings
import id.psychotez.review.kinds
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Puts one session next to those before it. It reads what is saved, so a session from last month gets the same answer as one of today. */
class PastWork(private val dao: ProgressDao) {
    /** A run of a test. Runs of the same test are compared with each other, and runs without a test with others of the same kinds. */
    suspend fun of(r: RunResult): Insight = insight(r.timed, Basis.FIXED, r.run.startedAt, r.pack.wrongPoints < 0, !r.loose) { if (r.loose) alike(r.timed, r.run.startedAt) else dao.sessionsOf(r.pack.id, r.run.startedAt, MOST).points() }
    /** Questions that were answered outside of a test. @param at when they began */
    suspend fun of(timed: List<Timed>, basis: Basis, at: Long): Insight = insight(timed, basis, at, costs = false, same = false) { if (basis == Basis.PLANNED) days(at) else if (basis == Basis.MEASURED) emptyList() else alike(timed, at) }

    private suspend fun insight(timed: List<Timed>, basis: Basis, at: Long, costs: Boolean, same: Boolean, sessions: suspend () -> List<SessionPoint>): Insight {
        val skills = timed.map { it.skill }.filter { it.isNotEmpty() }.distinct(); val measured = basis == Basis.MEASURED
        val before = if (measured) emptyMap() else skills.chunked(CHUNK).flatMap { dao.skillsBefore(it, at - SPAN, at) }.associate { it.skillId to Share(it.right, it.n) }
        return Insight(basis, findings(timed, basis, costs), timed.count { it.right != null }, if (measured) emptyList() else kinds(timed, before), if (basis == Basis.FIXED) course(timed) else emptyList(), sessions(), same)
    }

    private suspend fun alike(timed: List<Timed>, at: Long): List<SessionPoint> = timed.filter { it.right != null && it.skill.isNotEmpty() }.map { it.skill }.distinct().take(CHUNK).ifEmpty { return emptyList() }.let { dao.sessionsWith(it, at, MOST).points() }
    /** All sittings of one day make one point. */
    private suspend fun days(at: Long): List<SessionPoint> = dao.dailySessions(at, MOST * 5).groupBy { day(it.at) }.values.map { all -> SessionCount(all.last().id, all.minOf { it.at }, all.sumOf { it.right }, all.sumOf { it.n }, all.sumOf { it.asked }, all.sumOf { it.activeMs }) }.take(MOST).points()
    private fun day(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    private fun List<SessionCount>.points() = filter { it.n > 0 && it.asked > 0 }.map { SessionPoint(it.id, it.at, Share(it.right, it.n), it.activeMs / 1000.0 / it.asked) }.sortedBy { it.at }

    private companion object { const val MOST = 12; const val CHUNK = 400; const val SPAN = 90 * 86_400_000L }
}
