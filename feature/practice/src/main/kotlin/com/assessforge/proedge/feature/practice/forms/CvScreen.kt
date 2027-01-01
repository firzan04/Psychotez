package com.assessforge.proedge.feature.practice.forms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.assessforge.proedge.core.session.PracticeContent
import com.assessforge.proedge.feature.practice.R
import com.assessforge.proedge.feature.practice.langOf
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardList
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.Muted
import com.assessforge.proedge.ui.ScreenFrame
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.StatusLine
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.question.Chip
import com.assessforge.proedge.ui.tr
import com.assessforge.proedge.ui.R as UiR
import dagger.hilt.android.lifecycle.HiltViewModel
import id.psychotez.forms.CvCheck
import id.psychotez.forms.CvChecker
import id.psychotez.forms.FormSystem
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@HiltViewModel
class CvModel @Inject constructor(saved: SavedStateHandle, private val content: PracticeContent) : ViewModel() {
    val first: String? = saved["form"]
    suspend fun systems(): List<FormSystem> = withContext(Dispatchers.IO) { content.forms }
}

/** Six checks on the text of a CV. Everything happens on the phone and nothing of it is kept. */
@Composable
fun CvScreen(onBack: () -> Unit, model: CvModel = hiltViewModel()) {
    val systems by produceState(emptyList<FormSystem>()) { value = model.systems() }; val lang = langOf(); var text by rememberSaveable { mutableStateOf("") }; var chosen by rememberSaveable { mutableStateOf(model.first) }; var check by remember { mutableStateOf<CvCheck?>(null) }
    val job = systems.find { it.id == chosen } ?: systems.firstOrNull()
    ScreenFrame(tr(R.string.cv_title), onBack) { modifier -> CardList(modifier) {
        item(key = "text") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Muted(tr(R.string.cv_note)); OutlinedTextField(text, { text = it; check = null }, Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp), label = { Words(tr(R.string.cv_paste)) })
            if (text.isBlank() && job != null) SideButton(tr(R.string.cv_example), Modifier.fillMaxWidth()) { text = job.cv.of(lang); check = null }
        } }
        item(key = "job") { InfoCard {
            CardTitle(tr(R.string.cv_job)); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (s in systems) Chip(s.job.title.of(lang), s == job) { chosen = s.id; check = null } }
            job?.let { Words(it.job.advert.of(lang)) }
        } }
        item(key = "go") { MainButton(tr(R.string.cv_check), Modifier.fillMaxWidth(), enabled = text.isNotBlank() && job != null) { check = CvChecker.check(text, job!!.job.words.map { it.of(lang) }) } }
        check?.let { c -> item(key = "result") { InfoCard { CardTitle(tr(R.string.cv_result)); Checks(c); Muted(tr(R.string.cv_honest)) } } }
    } }
}

@Composable
private fun Checks(c: CvCheck) {
    @Composable fun line(good: Boolean, yes: CharSequence, no: CharSequence, tip: CharSequence? = null) { StatusLine(if (good) UiR.drawable.ic_tick else UiR.drawable.ic_warning, if (good) yes else no, if (good) App.colors.good else App.colors.warn); if (!good && tip != null) Muted(tip) }
    line(c.contact, tr(R.string.cv_contact_ok), tr(R.string.cv_contact_no))
    line(c.datesWithoutMonth.isEmpty(), tr(R.string.cv_dates_ok), tr(R.string.cv_dates_no), c.datesWithoutMonth.take(3).joinToString("\n"))
    line(c.headings.size == 3, tr(R.string.cv_headings_ok), tr(R.string.cv_headings_no), tr(R.string.cv_headings_tip))
    line(!c.tableSigns, tr(R.string.cv_table_ok), tr(R.string.cv_table_no))
    line(c.rightLength, tr(R.string.cv_length_ok, c.words), tr(R.string.cv_length_no, c.words))
    line(c.missing.isEmpty(), tr(R.string.cv_words_ok), tr(R.string.cv_words_no, c.missing.joinToString(", ")), tr(R.string.cv_words_tip))
}
