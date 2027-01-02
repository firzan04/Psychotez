package com.assessforge.proedge.feature.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.EngineStore
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.DayMark
import com.assessforge.proedge.ui.IconAction
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MeasureRow
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.TextAtMost
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.dayWord
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.trCount
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.engine.DayState
import id.psychotez.engine.Streak
import id.psychotez.engine.Tier
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class CalendarModel @Inject constructor(engine: EngineStore) : ViewModel() {
    data class State(val today: LocalDate, val streak: Streak, val tiers: Map<LocalDate, Tier?>)
    val state = engine.today.map { t -> State(t.day, t.streak, t.tiers) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** One month with a sign for every day. */
@Composable
fun CalendarScreen(go: TodayNavigation, model: CalendarModel = hiltViewModel()) {
    val loaded by model.state.collectAsStateWithLifecycle(); var back by rememberSaveable { mutableIntStateOf(0) }; val locale = LocalConfiguration.current.locales[0]
    ScreenFrame(tr(R.string.calendar_title), go::back) { modifier ->
        val s = loaded ?: return@ScreenFrame Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        val month = YearMonth.from(s.today).minusMonths(back.toLong()); val first = s.streak.days.keys.minOrNull() ?: s.today; val most = ChronoUnit.MONTHS.between(YearMonth.from(first), YearMonth.from(s.today)).toInt()
        CardList(modifier) {
            item(key = "month") { InfoCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconAction(UiR.drawable.ic_back, tr(R.string.calendar_before), back < most) { back++ }
                    Words(month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)), Modifier.weight(1f), align = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                    IconAction(UiR.drawable.ic_next, tr(R.string.calendar_after), back > 0) { back-- }
                }
                Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) { for (d in DayOfWeek.entries) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Muted(d.getDisplayName(TextStyle.NARROW_STANDALONE, locale)) } }
                val lead = month.atDay(1).dayOfWeek.value - 1; val cells = List(lead) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
                for (week in cells.chunked(7)) Row(Modifier.fillMaxWidth()) { for (i in 0..6) { val day = week.getOrNull(i); if (day == null) Box(Modifier.weight(1f)) else Day(day, s, Modifier.weight(1f)) { go.history(day) } } }
            } }
            item(key = "facts") { InfoCard {
                MeasureRow(tr(R.string.calendar_now), trCount(R.plurals.days, s.streak.current)); MeasureRow(tr(R.string.calendar_best), trCount(R.plurals.days, s.streak.best)); MeasureRow(tr(R.string.calendar_freezes), halves(s.streak.freezeHalves)); Muted(tr(R.string.calendar_freeze_how))
            } }
            item(key = "signs") { InfoCard { for ((state, tier) in listOf(null to Tier.LIGHT, null to Tier.MEDIUM, null to Tier.BOLD, DayState.REST to null, DayState.FROZEN to null, DayState.MISSED to null)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clearAndSetSemantics { }) { DayMark(state, tier); Words(dayWord(state, tier)) } } }
        }
    }
}

@Composable
private fun Day(day: LocalDate, s: CalendarModel.State, modifier: Modifier, onOpen: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]; val state = s.streak.days[day]; val tier = s.tiers[day]; val name = "${day.format(DateTimeFormatter.ofPattern("d MMMM", locale))}: ${dayWord(state, tier)}"; val can = day <= s.today && s.tiers.containsKey(day)
    Column(
        modifier.clickable(can, onClick = onOpen).defaultMinSize(minHeight = 56.dp).padding(vertical = 4.dp).clearAndSetSemantics { contentDescription = name; if (can) onClick { onOpen(); true } },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) { TextAtMost(1.3f) { Words("${day.dayOfMonth}", style = MaterialTheme.typography.bodyMedium, color = if (day > s.today) App.colors.inkSoft else App.colors.ink, weight = if (day == s.today) FontWeight.Bold else null) }; DayMark(state, tier, size = 28.dp) }
}
