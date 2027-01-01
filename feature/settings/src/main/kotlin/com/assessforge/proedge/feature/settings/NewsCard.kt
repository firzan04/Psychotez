package com.assessforge.proedge.feature.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.assessforge.proedge.core.backup.Arrivals
import com.assessforge.proedge.core.backup.News
import com.assessforge.proedge.core.engine.AppSettings
import com.assessforge.proedge.ui.App
import com.assessforge.proedge.ui.CardTitle
import com.assessforge.proedge.ui.InfoCard
import com.assessforge.proedge.ui.MainButton
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.SideButton
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Something about the data of the app that the first page says once. */
@HiltViewModel
class NewsModel @Inject constructor(private val arrivals: Arrivals, settings: AppSettings) : ViewModel() {
    private val looks = MutableStateFlow(0)
    val news = combine(settings.values, looks) { _, _ -> arrivals.news() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun look() { looks.value++ }
    fun seen(news: News, then: () -> Unit = {}) { viewModelScope.launch { arrivals.seen(news); look(); then() } }
}

@Composable
fun NewsCard(news: News, go: SettingsNavigation, model: NewsModel) = InfoCard(border = if (news == News.BACK) App.colors.accent else App.colors.warn) {
    val (title, text) = when (news) { News.CRASH -> R.string.news_crash to R.string.news_crash_text; News.BACK -> R.string.news_back to R.string.news_back_text; News.GROWING -> R.string.news_growing to R.string.news_growing_text }
    CardTitle(tr(title)); Words(tr(text))
    val (button, leads) = when (news) { News.CRASH -> R.string.news_crash_open to go::privacy; News.BACK -> R.string.news_back_open to go::library; News.GROWING -> R.string.backup_save_button to go::backup }
    MainButton(tr(button), Modifier.fillMaxWidth()) { model.seen(news, leads) }; SideButton(tr(UiR.string.not_now), Modifier.fillMaxWidth()) { model.seen(news) }
}
