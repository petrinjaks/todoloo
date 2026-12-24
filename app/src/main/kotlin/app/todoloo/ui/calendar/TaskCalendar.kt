package app.todoloo.ui.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.todoloo.LocalAppContainer
import app.todoloo.ui.components.DialCalendar
import java.time.LocalDate

/**
 * The calendar of every screen: [DialCalendar] with the days marked that have unfinished
 * tasks. The marks are read only while a calendar is open.
 */
@Composable
fun TaskCalendar(
    today: LocalDate,
    selected: LocalDate?,
    onPick: (LocalDate) -> Unit,
    onCancel: () -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: CalendarViewModel = viewModel { CalendarViewModel(container) }
    val marks by viewModel.marks.collectAsStateWithLifecycle()
    DialCalendar(today, selected, marks, onPick, onCancel = onCancel)
}
