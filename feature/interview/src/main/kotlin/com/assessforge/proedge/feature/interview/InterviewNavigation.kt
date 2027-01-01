package com.assessforge.proedge.feature.interview

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.assessforge.proedge.ui.clockText
import com.assessforge.proedge.ui.langOf
import com.assessforge.proedge.ui.tr
import id.psychotez.interview.InterviewFormat
import id.psychotez.interview.MarkKind
import id.psychotez.interview.Point
import id.psychotez.interview.PromptKind
import id.psychotez.interview.TakeEnd
import id.psychotez.pack.Both
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Where this feature leads. The app knows the routes, a feature does not. */
interface InterviewNavigation {
    fun back()
    fun brief(formatId: String)
    fun voiceBrief()
    fun studio(runId: String)
    fun voice(runId: String)
    /** Opens what was recorded. [finished] closes the studio behind it. */
    fun run(runId: String, finished: Boolean)
    fun take(takeId: String)
    fun compare(first: String, second: String)
    fun mirror()
    fun ready()
    fun stories()
    fun story(id: String)
    fun video()
    fun recordings()
    fun packs()
    fun sounds()
}

@Composable internal fun Both.shown(): String = of(langOf())
@Composable internal fun date(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(LocalConfiguration.current.locales[0]))
internal fun clock(ms: Long) = clockText((ms + 500) / 1000)
@Composable internal fun InterviewFormat.label(): CharSequence = title.shown()
@Composable internal fun InterviewFormat.repeats(): CharSequence = when (newTakes) { null -> tr(R.string.iv_takes_any); 0 -> tr(R.string.iv_takes_none); else -> tr(R.string.iv_takes_one) }

internal val PromptKind.label: Int get() = when (this) { PromptKind.BEHAVIOUR -> R.string.iv_kind_behaviour; PromptKind.MOTIVATION -> R.string.iv_kind_motivation; PromptKind.SITUATION -> R.string.iv_kind_situation; PromptKind.TECHNICAL -> R.string.iv_kind_technical }
internal val TakeEnd.label: Int get() = when (this) {
    TakeEnd.GOOD -> R.string.iv_end_good; TakeEnd.INTERRUPTED -> R.string.iv_end_interrupted; TakeEnd.NO_SPACE -> R.string.iv_end_no_space
    TakeEnd.NO_PICTURE -> R.string.iv_end_no_picture; TakeEnd.NO_SOUND -> R.string.iv_end_no_sound; TakeEnd.BROKEN -> R.string.iv_end_broken
}
internal val Point.label: Int get() = when (this) {
    Point.SITUATION -> R.string.iv_point_situation; Point.OWN_ROLE -> R.string.iv_point_role; Point.ACTION -> R.string.iv_point_action; Point.RESULT -> R.string.iv_point_result; Point.FIT -> R.string.iv_point_fit
    Point.IDEA -> R.string.iv_point_idea; Point.REASON -> R.string.iv_point_reason; Point.LIMITS -> R.string.iv_point_limits; Point.EXAMPLE -> R.string.iv_point_example
}
/** What 1, 3 and 5 mean. */
internal val Point.scale: List<Int> get() = when (this) {
    Point.SITUATION -> listOf(R.string.iv_situation_1, R.string.iv_situation_3, R.string.iv_situation_5); Point.OWN_ROLE -> listOf(R.string.iv_role_1, R.string.iv_role_3, R.string.iv_role_5)
    Point.ACTION -> listOf(R.string.iv_action_1, R.string.iv_action_3, R.string.iv_action_5); Point.RESULT -> listOf(R.string.iv_result_1, R.string.iv_result_3, R.string.iv_result_5)
    Point.FIT -> listOf(R.string.iv_fit_1, R.string.iv_fit_3, R.string.iv_fit_5); Point.IDEA -> listOf(R.string.iv_idea_1, R.string.iv_idea_3, R.string.iv_idea_5)
    Point.REASON -> listOf(R.string.iv_reason_1, R.string.iv_reason_3, R.string.iv_reason_5); Point.LIMITS -> listOf(R.string.iv_limits_1, R.string.iv_limits_3, R.string.iv_limits_5)
    Point.EXAMPLE -> listOf(R.string.iv_example_1, R.string.iv_example_3, R.string.iv_example_5)
}
internal val MarkKind.label: Int get() = when (this) {
    MarkKind.PAUSE -> R.string.iv_mark_pause; MarkKind.FILLER -> R.string.iv_mark_filler; MarkKind.FACE_OUT -> R.string.iv_mark_face_out; MarkKind.MULTI_FACE -> R.string.iv_mark_multi_face
    MarkKind.APP_LEFT -> R.string.iv_mark_app_left; MarkKind.SCREEN_OFF -> R.string.iv_mark_screen_off; MarkKind.NOTE -> R.string.iv_mark_note
}
/** A supervised test could ask about these. */
internal val MarkKind.noticed get() = this == MarkKind.FACE_OUT || this == MarkKind.MULTI_FACE || this == MarkKind.APP_LEFT || this == MarkKind.SCREEN_OFF
