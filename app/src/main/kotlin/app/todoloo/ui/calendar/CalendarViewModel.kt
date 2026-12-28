package app.todoloo.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.OpenDay
import app.todoloo.domain.TaskList
import app.todoloo.ui.components.DayMark
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/**
 * The marks of the calendar, shared by every screen that opens one. All months are read at
 * once, so changing the month reads nothing. Nothing is read while no calendar is open.
 */
class CalendarViewModel(
    container: AppContainer,
    /** Where the marks are built: off the main thread, since there can be thousands of tasks. */
    background: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    val marks: StateFlow<Map<LocalDate, DayMark>> =
        combine(container.tasks.observeOpenDays(), container.lists.observeListsOnly(), container.today.today, ::dayMarks)
            .flowOn(background)
            .stateIn(
                viewModelScope,
                // A little longer than the calendar is open, to ride out a rotation.
                SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
                emptyMap(),
            )
}

/**
 * The mark of each day that has unfinished tasks: dots in the order of [lists], then the one
 * for tasks without a list. As on the day screen, [today] also has what is unfinished from
 * earlier days. Every list is spoken, also those there is no dot for.
 */
fun dayMarks(open: Set<OpenDay>, lists: List<TaskList>, today: LocalDate): Map<LocalDate, DayMark> {
    val listsOn = HashMap<LocalDate, MutableSet<Long?>>()
    for ((day, listId) in open) {
        listsOn.getOrPut(day) { HashSet() } += listId
        if (day.isBefore(today)) listsOn.getOrPut(today) { HashSet() } += listId
    }
    val marks = HashMap<LocalDate, DayMark>()
    for ((day, ids) in listsOn) {
        val named = lists.filter { it.id in ids }
        val dots: List<Int?> = named.map { it.colour } + if (null in ids) listOf(null) else emptyList()
        // Empty only for a moment, while a new list is still missing from the lists.
        if (dots.isNotEmpty()) marks[day] = DayMark(dots.take(DayMark.MAX_DOTS), spoken(named, noList = null in ids))
    }
    return marks
}

/** "open tasks in Home, Work", "open tasks without a list", or both joined with "and". */
private fun spoken(lists: List<TaskList>, noList: Boolean): String {
    val places = listOfNotNull(
        if (lists.isEmpty()) null else "in " + lists.joinToString(", ") { it.name },
        if (noList) "without a list" else null,
    )
    return "open tasks " + places.joinToString(" and ")
}
