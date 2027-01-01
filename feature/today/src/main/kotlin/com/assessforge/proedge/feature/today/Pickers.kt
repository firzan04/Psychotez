@file:OptIn(ExperimentalMaterial3Api::class)

package com.assessforge.proedge.feature.today

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import com.assessforge.proedge.ui.R as UiR
import com.assessforge.proedge.ui.Words
import com.assessforge.proedge.ui.tr
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** 24 hours everywhere, because a test invitation writes them so too. */
@Composable
internal fun PickTime(minutes: Int, onDismiss: () -> Unit, onTime: (Int) -> Unit) {
    val state = rememberTimePickerState(minutes / 60, minutes % 60, true)
    AlertDialog(onDismissRequest = onDismiss, confirmButton = { TextButton({ onTime(state.hour * 60 + state.minute) }) { Words(tr(UiR.string.got_it)) } }, dismissButton = { TextButton(onDismiss) { Words(tr(UiR.string.not_now)) } }, text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimeInput(state) } })
}

@Composable
internal fun PickDate(day: LocalDate, onDismiss: () -> Unit, onDay: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(onDismissRequest = onDismiss, confirmButton = { TextButton({ state.selectedDateMillis?.let { onDay(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } }) { Words(tr(UiR.string.got_it)) } }, dismissButton = { TextButton(onDismiss) { Words(tr(UiR.string.not_now)) } }) { DatePicker(state, Modifier.verticalScroll(rememberScrollState())) }
}

@Composable
internal fun timeText(minutes: Int): String = LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern("HH:mm", LocalConfiguration.current.locales[0]))
@Composable
internal fun dateText(day: LocalDate): String = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(LocalConfiguration.current.locales[0]))
