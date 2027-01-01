package com.assessforge.proedge.feature.assistant

import id.psychotez.ai.AiFailure
import id.psychotez.ai.AiPlace
import id.psychotez.ai.AiTask
import id.psychotez.ai.Cause
import id.psychotez.ai.WrittenPart

internal val AiPlace.label: Int get() = when (this) { AiPlace.PHONE -> R.string.ai_place_phone; AiPlace.HOME -> R.string.ai_place_home; AiPlace.CLAUDE -> R.string.ai_place_claude; AiPlace.GEMINI -> R.string.ai_place_gemini }
/** Where the user manages keys and money. */
internal val AiPlace.console: String get() = if (this == AiPlace.GEMINI) "https://aistudio.google.com/api-keys" else "https://platform.claude.com/settings/billing"

internal val AiTask.button: Int get() = when (this) { AiTask.EXPLAIN -> R.string.ai_do_explain; AiTask.SIMPLIFY -> R.string.ai_do_simplify; AiTask.FOLLOW_UP -> R.string.ai_do_follow; AiTask.RATE_ANSWER -> R.string.ai_do_rate; AiTask.RATE_ESSAY -> R.string.ai_do_essay; AiTask.CHECK_KEY -> R.string.ai_do_check; AiTask.REVIEW_CODE -> R.string.ai_do_review }
/** The heading above a finished text. */
internal val AiTask.title: Int get() = when (this) { AiTask.EXPLAIN -> R.string.ai_is_explain; AiTask.SIMPLIFY -> R.string.ai_is_simplify; AiTask.FOLLOW_UP -> R.string.ai_is_follow; AiTask.RATE_ANSWER, AiTask.RATE_ESSAY -> R.string.ai_is_rate; AiTask.CHECK_KEY -> R.string.ai_is_check; AiTask.REVIEW_CODE -> R.string.ai_is_review }
/** The kind of work in the settings. */
internal val AiTask.label: Int get() = when (this) { AiTask.EXPLAIN -> R.string.ai_task_explain; AiTask.SIMPLIFY -> R.string.ai_task_simplify; AiTask.FOLLOW_UP -> R.string.ai_task_follow; AiTask.RATE_ANSWER -> R.string.ai_task_rate; AiTask.RATE_ESSAY -> R.string.ai_task_essay; AiTask.CHECK_KEY -> R.string.ai_task_check; AiTask.REVIEW_CODE -> R.string.ai_task_review }

/** What is missing or went wrong. One place for a value: the name of the place. */
internal val AiFailure.text: Int get() = when (this) {
    AiFailure.NO_MODEL -> R.string.ai_fail_no_model; AiFailure.NO_KEY -> R.string.ai_fail_no_key; AiFailure.NO_HOME -> R.string.ai_fail_no_home; AiFailure.NOT_ACCEPTED -> R.string.ai_fail_not_accepted; AiFailure.NOT_CHECKED -> R.string.ai_fail_not_checked
    AiFailure.KEY_REFUSED -> R.string.ai_fail_key; AiFailure.NO_CREDIT -> R.string.ai_fail_credit; AiFailure.MODEL_UNKNOWN -> R.string.ai_fail_model; AiFailure.BUSY -> R.string.ai_fail_busy; AiFailure.OFFLINE -> R.string.ai_fail_offline
    AiFailure.REFUSED -> R.string.ai_fail_refused; AiFailure.LIMIT_REACHED -> R.string.ai_fail_limit; AiFailure.TOO_LONG -> R.string.ai_fail_long; AiFailure.NOT_PRIVATE -> R.string.ai_fail_private; AiFailure.BROKEN -> R.string.ai_fail_broken
    AiFailure.FAILED_CHECKS -> R.string.ai_fail_checks; AiFailure.NOTHING_EASIER -> R.string.ai_fail_same; AiFailure.STOPPED -> R.string.ai_fail_stopped
}
internal val WrittenPart.label: Int get() = when (this) { WrittenPart.READING -> R.string.ai_part_reading; WrittenPart.STEPS -> R.string.ai_part_steps; WrittenPart.RIGHT -> R.string.ai_part_right; WrittenPart.WRONG -> R.string.ai_part_wrong; WrittenPart.POINT, WrittenPart.TEXT -> R.string.ai_part_text }
internal val Cause.label: Int get() = when (this) {
    Cause.EARLY_DOMINO_CARRYOVER -> R.string.ai_cause_domino; Cause.WRONG_ROW_OR_YEAR -> R.string.ai_cause_row; Cause.IGNORED_FIRST_MATCH_RULE -> R.string.ai_cause_first; Cause.FALSE_VS_CANNOT_SAY -> R.string.ai_cause_false; Cause.MIRROR_VS_ROTATION -> R.string.ai_cause_mirror; Cause.PAPER_FOLD_AXIS_ERROR -> R.string.ai_cause_fold
    Cause.DIARY_OVERLAP_MISS -> R.string.ai_cause_diary; Cause.REVERSE_ITEM_MISREAD -> R.string.ai_cause_reverse; Cause.ARITHMETIC_SLIP -> R.string.ai_cause_slip; Cause.LOGIC_CONVERSE_FALLACY -> R.string.ai_cause_converse; Cause.OTHER -> R.string.ai_cause_other
}
/** Advice for the weakest point, for a model that gives none of its own. */
internal fun pointTip(name: String): Int = when (name) {
    "situation" -> R.string.ai_tip_situation; "own_role" -> R.string.ai_tip_role; "action" -> R.string.ai_tip_action; "result" -> R.string.ai_tip_result; "correct_idea" -> R.string.ai_tip_idea; "reason" -> R.string.ai_tip_reason; "limits" -> R.string.ai_tip_limits; "example" -> R.string.ai_tip_example
    "task" -> R.string.ai_tip_task; "order" -> R.string.ai_tip_order; "reasons" -> R.string.ai_tip_reasons; else -> R.string.ai_tip_fit
}
/** The points of a rating, by the names in the instruction. */
internal fun pointLabel(name: String): Int = when (name) {
    "situation" -> R.string.ai_point_situation; "own_role" -> R.string.ai_point_role; "action" -> R.string.ai_point_action; "result" -> R.string.ai_point_result; "correct_idea" -> R.string.ai_point_idea; "reason" -> R.string.ai_point_reason; "limits" -> R.string.ai_point_limits; "example" -> R.string.ai_point_example
    "task" -> R.string.ai_point_task; "order" -> R.string.ai_point_order; "reasons" -> R.string.ai_point_reasons; else -> R.string.ai_point_fit
}
