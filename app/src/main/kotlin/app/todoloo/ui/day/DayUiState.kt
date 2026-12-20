package app.todoloo.ui.day

import app.todoloo.domain.Completion
import app.todoloo.domain.DayRules
import app.todoloo.domain.Formats
import app.todoloo.domain.TaskRow
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.TaskRowModel
import java.time.LocalDate

/**
 * Everything the day screen draws, with every word and rule already applied, so the
 * composables only lay it out. Built by [build] from what the repository returns.
 */
data class DayUiState(
    val today: LocalDate,
    /** The day being shown. */
    val day: LocalDate,
    /** "Saturday" */
    val weekday: String,
    /** "19 December" */
    val date: String,
    /** "5 open"; empty when nothing is open. */
    val openCount: String,
    val open: List<TaskRowModel>,
    val done: List<TaskRowModel>,
    /** "Done today" on Today, "Done" on other days. */
    val doneLabel: String,
    /** The one quiet line of an empty day. */
    val emptyLine: String,
    /** What swiping a row does here: "Move to tomorrow" on Today and past days, "Move to Wed 23" on a future day. */
    val moveLaterLabel: String,
    /** The days that get a key, in order. Always includes today and the shown day. */
    val dayKeys: List<LocalDate>,
    /** False until the repository has answered, so an empty day is never flashed. */
    val loaded: Boolean,
) {
    val isToday: Boolean get() = day == today

    companion object {
        /** How many day keys follow today: two months, enough to reach by scrolling. */
        const val DAY_KEY_COUNT = 60

        fun build(today: LocalDate, day: LocalDate, open: List<TaskRow>, done: List<TaskRow>): DayUiState =
            skeleton(today, day).copy(
                // An empty day says so in its one quiet line; "0 open" would repeat it.
                openCount = if (open.isEmpty()) "" else "${open.size} open",
                open = open.map { rowModel(it, day, today) },
                done = done.map { rowModel(it, day, today) },
                loaded = true,
            )

        /** The screen before the tasks have arrived: header and keys, no rows, no empty line. */
        fun loading(today: LocalDate, day: LocalDate): DayUiState = skeleton(today, day)

        private fun skeleton(today: LocalDate, day: LocalDate): DayUiState {
            val isToday = day == today
            val target = DayRules.moveLaterTarget(day, today)
            val first = minOf(today, day)
            val last = maxOf(today.plusDays(DAY_KEY_COUNT - 1L), day.plusDays(6))
            return DayUiState(
                today = today,
                day = day,
                weekday = Formats.weekdayLong(day),
                date = Formats.dayMonthLong(day),
                openCount = "",
                open = emptyList(),
                done = emptyList(),
                doneLabel = if (isToday) "Done today" else "Done",
                emptyLine = if (isToday) "Nothing to do today." else "Nothing planned for this day.",
                moveLaterLabel = "Move to " + Words.dayInSentence(target, today),
                dayKeys = generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.toList(),
                loaded = false,
            )
        }

        /** One row as the screen draws it, using the rules in [DayRules]. */
        fun rowModel(row: TaskRow, shownDay: LocalDate, today: LocalDate): TaskRowModel {
            val task = row.task
            return TaskRowModel(
                id = task.id,
                title = task.title,
                done = task.isDone,
                carriedTag = DayRules.carriedFrom(task, shownDay, today)?.let { DayRules.carriedLabel(it, today) },
                repeatLabel = task.repeatRule?.shortLabel,
                stepsLabel = if (row.stepsTotal > 0) "${row.stepsDone} of ${row.stepsTotal}" else null,
                listName = row.listName.takeUnless { row.listIsInbox },
                time = task.reminderTime?.let(Formats::time),
                reminderLive = DayRules.reminderIsLive(task, shownDay),
            )
        }
    }
}

/** The undo bar's content: what it says and what it reverses. */
data class UndoUi(val message: String, val completion: Completion)
