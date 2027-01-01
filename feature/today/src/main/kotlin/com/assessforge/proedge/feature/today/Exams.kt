package com.assessforge.proedge.feature.today

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.core.session.RunStore
import com.assessforge.proedge.core.session.SessionClock
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import id.psychotez.engine.ExamAdvice
import id.psychotez.engine.ExamDates
import id.psychotez.engine.ExamPart
import id.psychotez.engine.ExamPlans
import id.psychotez.pack.Pack
import id.psychotez.pack.PackJson
import id.psychotez.progress.ExamPlanRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** The test to come, with what the app suggests for today. @property days until it opens */
class ExamNow(val row: ExamPlanRow, val parts: List<Part>, val days: Int, val advice: ExamAdvice?) {
    class Part(val pack: Pack, val minutes: Int, val exam: ExamPart)
    fun part(p: ExamPart) = parts.first { it.exam.position == p.position }
}

class Exams @Inject constructor(private val engine: EngineStore, private val runs: RunStore, private val clock: SessionClock) {
    /** Null without a plan, and once the last test is over and its result was asked for. */
    suspend fun now(): ExamNow? {
        val at = clock.wall(); val all = engine.exams.first()
        val row = all.firstOrNull { it.closesAt > at } ?: all.lastOrNull { !it.resultAsked } ?: return null
        val parts = parts(row.planId); val dates = ExamDates(Instant.ofEpochMilli(row.opensAt), Instant.ofEpochMilli(row.closesAt), ZoneId.of(row.zone)); val now = Instant.ofEpochMilli(at)
        return ExamNow(row, parts, ExamPlans.daysLeft(dates, now), ExamPlans.advice(dates, parts.map { it.exam }, row.oneSitting, row.resultAsked, now))
    }
    suspend fun parts(planId: String): List<ExamNow.Part> = engine.examParts(planId).mapNotNull { p ->
        val pack = p.packJson?.let { PackJson.decodeFromString(Pack.serializer(), it) } ?: runs.pack(p.packId) ?: return@mapNotNull null
        ExamNow.Part(pack, p.minutes, ExamPart(p.position, p.packId, p.minutes, engine.shares(p.packId)))
    }
}

@Composable
internal fun Instant.shown(zone: ZoneId): String = atZone(zone).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))

/** The latest safe start, in the zone of the test and, where it differs, in the zone of the phone. */
@Composable
internal fun LatestStart(row: ExamPlanRow, at: Instant) {
    val zone = ZoneId.of(row.zone); val here = ZoneId.systemDefault()
    Words(tr(R.string.exam_latest, at.shown(zone), zone.id), weight = FontWeight.Bold)
    if (zone.rules.getOffset(at) != here.rules.getOffset(at)) Words(tr(R.string.exam_latest_here, at.shown(here), here.id), weight = FontWeight.Bold)
    Muted(tr(R.string.exam_latest_note))
}
