package com.assessforge.proedge.core.engine

import id.psychotez.content.db.EngineRow
import id.psychotez.content.model.ReviewMode
import id.psychotez.engine.*
import id.psychotez.engine.Target
import id.psychotez.progress.*
import java.time.LocalDate
import kotlinx.serialization.json.Json

// Rows of the database and values of the engine.

private val json = Json { ignoreUnknownKeys = true }

internal fun EngineRow.item() = EngineItem(
    id, bankId, skillId, level, levelConflict, stepCount, options, seconds, exact = reviewMode == ReviewMode.EXACT, template = cloneGroupId ?: id, stimulus = stimulusId, ordinal = stimulusOrdinal, explained = explained, active = active, badKey = badKey,
)

/** @param at where the answer itself is saved: the sitting and the place in it */
internal fun Attempt.row(at: Pair<String, Int>?, version: Int) = AttemptRow(
    id, seq, itemId, skillId, cardId, slotId, checkId, kind, cls, correct, guessed, drillRight, drillWrong, millis, seconds, this.at, day.toString(), credit, planFinished, before?.p, before?.rating, before?.difficulty, before?.variance, at?.first, at?.second, version,
)
internal fun AttemptRow.attempt(right: Boolean? = correct) = Attempt(
    attemptId, seq, kind, LocalDate.parse(dayKey), answeredAt, itemId, skillId, cardId, slotId, checkId, cls, right, guessedFlag, drillRight, drillWrong, activeMillis, targetSeconds, credit, planFinished,
    predictedP?.let { Prediction(it, ratingBefore, difficultyUsed ?: 0.0, varianceUsed ?: 0.0) },
)

internal fun LevelOffsets.row(scope: String) = LadderRow(scope, size, json.encodeToString(offset.toList()), json.encodeToString(cov.map { it.toList() }))
internal fun SkillState.row() = SkillStateRow(id, rating, ratingVar, pLearned, stage, evidence, evidenceDays, evidenceDay?.toString(), json.encodeToString(templates.sorted()), lastFour, speed, speedCount, lastDay?.toString())
internal fun AbilityState.row() = AbilityRow(domain, mean, variance, at, day.toString(), checkId)
internal fun Card.row() = CardRow(id, if (fact) CardKind.FACT else CardKind.METHOD, skillId, itemId, stability, difficulty, lastDay.toString(), due.toString(), reps, lapses, missSlot)
internal fun DayLog.row(day: LocalDate) = DayLogRow(day.toString(), credit, finished, lastAt, redated)

internal fun PlanSlot.row() = SlotRow(id, day.toString(), position, kind, ref, targetP, planned, state, itemId, extra, replaced, credited)
internal fun SlotRow.slot() = PlanSlot(slotId, LocalDate.parse(dayKey), position, kind, ref, targetP, plannedSeconds, state, itemId, extra, replaced, credited)
internal fun DayPlan.row(at: Long, finished: Tier?) = DayPlanRow(day.toString(), tier, seed, json.encodeToString(PlanInput.serializer(), input), at, finished)
internal fun DayPlanRow.plan(slots: List<SlotRow>) = DayPlan(LocalDate.parse(dayKey), tier, seed, json.decodeFromString(PlanInput.serializer(), inputSnapshot), slots.map { it.slot() })

fun TrainingRule.row(from: LocalDate) = RuleRow(from.toString(), tier, review, stretch, blocks, rest.sorted().joinToString(","), minTier, autoFreeze)
fun RuleRow.rule() = TrainingRule(defaultTier, reviewShare, stretchShare, useBlocks, restDays.split(',').mapNotNull { it.toIntOrNull() }.toSet(), minTier, autoFreeze)

internal fun Target.row(seq: Long) = TargetRow(seq, cluster, json.encodeToString(weights), layout?.write(), bar, timeScored, exam?.toString())
internal fun TargetRow.target() = Target(clusterCode, json.decodeFromString(weights), layout?.let(TestLayout::read), bar, timeScored, examDate?.let(LocalDate::parse))

internal fun CheckRow.start() = CheckStart(checkId, domain, kind == CheckKind.PLACEMENT, seed, LocalDate.parse(dayKey))
internal fun CheckRow.with(r: CheckResult) = copy(stopReason = r.reason, itemCount = r.answers.size, mean = r.mean, se = r.se, lowEffort = r.lowEffort, used = r.used)
internal fun CheckResult.rows() = answers.mapIndexed { i, a -> CheckItemRow(start.id, i, a.itemId, a.b, a.variance, a.guess, a.correct, a.mean, a.se) }
fun CheckRow.measured(): Measured? = if (used && mean != null && se != null) Measured(domain, LocalDate.parse(dayKey), mean!!, se!!) else null
