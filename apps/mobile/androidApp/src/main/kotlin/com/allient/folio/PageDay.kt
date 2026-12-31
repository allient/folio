package com.allient.folio

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private const val DAY_MILLIS = 86_400_000L

/** Puts the open page on a day of the calendar ([day], 0 while it is on none) or takes it off. The page stays in its notebook. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageDayDialog(day: Int, onDismiss: () -> Unit, onDay: (Int) -> Unit) {
    // The picker works in UTC midnights, so a day is a day whatever the time zone.
    val state = rememberDatePickerState(initialSelectedDateMillis = (if (day > 0) day else studyToday()) * DAY_MILLIS)
    DatePickerDialog(onDismiss, modifier = Modifier.testTag("page-day"), confirmButton = {
        TextButton({ state.selectedDateMillis?.let { onDay(CalendarDays.stored((it / DAY_MILLIS).toInt())) } }, Modifier.testTag("page-day-save"), enabled = state.selectedDateMillis != null) { Text(stringResource(R.string.calendar_page_save)) }
    }, dismissButton = {
        Row {
            if (day > 0) TextButton({ onDay(0) }, Modifier.testTag("page-day-remove")) { Text(stringResource(R.string.calendar_page_remove), color = FolioColors.Danger) }
            TextButton(onDismiss) { Text(stringResource(R.string.editor_cancel)) }
        }
    }) { DatePicker(state, title = { Text(stringResource(R.string.calendar_page_title), Modifier.padding(start = 24.dp, top = 20.dp), fontWeight = FontWeight.SemiBold) }) }
}
