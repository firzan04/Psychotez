package com.assessforge.proedge.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.SwitchRow
import com.assessforge.proedge.ui.SystemPages
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.question.Keypad
import com.assessforge.proedge.ui.phoneIsCalm
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.access.Access
import java.text.NumberFormat
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class AccessModel @Inject constructor(private val settings: AppSettings) : ViewModel() {
    fun set(change: (Access) -> Access) { viewModelScope.launch { settings.access(change) } }
}

/** How the app looks and behaves for this person. Each change shows at once, on this page too. */
@Composable
fun AccessScreen(go: SettingsNavigation, model: AccessModel = hiltViewModel()) {
    val a = App.access; val context = LocalContext.current; var typed by rememberSaveable { mutableStateOf("") }
    ScreenFrame(tr(R.string.access_title), go::back) { modifier ->
        CardList(modifier) {
            item(key = "example") { InfoCard(border = App.colors.accent) {
                CardTitle(tr(R.string.access_example)); Words(tr(R.string.access_example_text)); Keypad(typed) { typed = it }; if (typed.isNotEmpty()) Muted(typed)
            } }
            item(key = "read") { InfoCard {
                CardTitle(tr(R.string.access_read)); Words(tr(R.string.access_size), weight = FontWeight.SemiBold); Muted(tr(R.string.access_size_text)); SideButton(tr(R.string.access_size_button), Modifier.fillMaxWidth()) { SystemPages.display(context) }
                SwitchRow(tr(R.string.access_easy), a.easyReading, text = tr(R.string.access_easy_text)) { model.set { a -> a.copy(easyReading = it) } }
                SwitchRow(tr(R.string.access_black), a.black, text = tr(R.string.access_black_text)) { model.set { a -> a.copy(black = it) } }
            } }
            item(key = "quiet") { InfoCard {
                CardTitle(tr(R.string.access_quiet))
                // As long as both agree, the phone decides, also later when its own setting changes.
                SwitchRow(tr(R.string.access_calm), App.calm, text = tr(R.string.access_calm_text)) { model.set { a -> a.copy(calm = it.takeIf { calm -> calm != phoneIsCalm() }) } }
                SwitchRow(tr(R.string.access_focus), a.focus == true, text = tr(R.string.access_focus_text)) { model.set { a -> a.copy(focus = if (it) true else null) } }
            } }
            item(key = "hands") { InfoCard {
                CardTitle(tr(R.string.access_hands))
                SwitchRow(tr(R.string.access_left), a.leftHanded, text = tr(R.string.access_left_text)) { model.set { a -> a.copy(leftHanded = it) } }
                SwitchRow(tr(R.string.access_vibration), a.vibration, text = tr(R.string.access_vibration_text)) { model.set { a -> a.copy(vibration = it) } }
                SwitchRow(tr(R.string.access_tones), a.tones, text = tr(R.string.access_tones_text)) { model.set { a -> a.copy(tones = it) } }
            } }
            item(key = "time") { InfoCard {
                CardTitle(tr(R.string.access_time)); Words(tr(R.string.access_time_text)); val format = NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (t in Access.TIMES) Chip("${format.format(t)}\u00D7", t == a.moreTime) { model.set { a -> a.copy(moreTime = t) } } }
                Muted(tr(R.string.access_time_note))
            } }
        }
    }
}
