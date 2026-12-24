package app.todoloo.ui.day

import app.todoloo.domain.Completion
import app.todoloo.domain.DayRules
import app.todoloo.domain.Formats
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRow
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.ListKeyModel
import app.todoloo.ui.components.TaskRowModel
import app.todoloo.ui.components.listMark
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
    /** The list being shown, or null for All. Only its tasks are in [open] and [done]. */
    val shownList: Long?,
    /** "Home" or "All"; empty until the repository has answered. */
    val listName: String,
    /** All, then Home, then the other lists: the keys that switch between them. */
    val listKeys: List<ListKeyModel>,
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

        /**
         * The screen for [day] showing [shownList] (null: All). [open] and [done] are the
         * day's tasks in every list, so the keys of the lists not shown can say what they hold.
         */
        fun build(
            today: LocalDate,
            day: LocalDate,
            open: List<TaskRow>,
            done: List<TaskRow>,
            lists: List<TaskList>,
            shownList: Long?,
        ): DayUiState {
            val base = skeleton(today, day)
            val all = shownList == null
            val listName = if (all) Words.ALL else lists.firstOrNull { it.id == shownList }?.name ?: TaskList.HOME_NAME
            val openHere = if (all) open else open.filter { it.task.listId == shownList }
            val doneHere = if (all) done else done.filter { it.task.listId == shownList }
            return base.copy(
                shownList = shownList,
                listName = listName,
                listKeys = listKeys(lists, shownList, open),
                // An empty day says so in its one quiet line; "0 open" would repeat it.
                openCount = if (openHere.isEmpty()) "" else "${openHere.size} open",
                open = openHere.map { rowModel(it, day, today, showList = all) },
                done = doneHere.map { rowModel(it, day, today, showList = all) },
                // With tasks waiting in other lists, "Nothing to do" would not be true.
                emptyLine = when {
                    open.isEmpty() -> base.emptyLine
                    base.isToday -> "Nothing to do in $listName today."
                    else -> "Nothing planned in $listName for this day."
                },
                loaded = true,
            )
        }

        /**
         * All, then [lists]. Each list not shown counts its own tasks in [open]; All counts
         * the ones without a list, which no other key leads to.
         */
        private fun listKeys(lists: List<TaskList>, shownList: Long?, open: List<TaskRow>): List<ListKeyModel> {
            val counts = open.groupingBy { it.task.listId }.eachCount()
            val noList = if (shownList == null) 0 else counts[null] ?: 0
            val all = ListKeyModel(
                listId = null,
                mark = Words.ALL,
                colour = null,
                selected = shownList == null,
                count = noList,
                spoken = if (noList > 0) "All, $noList open without a list" else Words.ALL,
            )
            return listOf(all) + lists.map { list ->
                val count = if (list.id == shownList) 0 else counts[list.id] ?: 0
                ListKeyModel(
                    listId = list.id,
                    mark = listMark(list.name),
                    colour = list.colour,
                    selected = list.id == shownList,
                    count = count,
                    spoken = if (count > 0) "${list.name}, $count open" else list.name,
                )
            }
        }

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
                shownList = TaskList.HOME_ID,
                listName = "",
                listKeys = emptyList(),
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

        /** One row as the screen draws it, using the rules in [DayRules]; it names its list only on All. */
        private fun rowModel(row: TaskRow, shownDay: LocalDate, today: LocalDate, showList: Boolean): TaskRowModel {
            val task = row.task
            return TaskRowModel(
                id = task.id,
                title = task.title,
                done = task.isDone,
                carriedTag = DayRules.carriedFrom(task, shownDay, today)?.let { DayRules.carriedLabel(it, today) },
                repeatLabel = task.repeatRule?.shortLabel,
                stepsLabel = if (row.stepsTotal > 0) "${row.stepsDone} of ${row.stepsTotal}" else null,
                listName = row.listName.takeIf { showList },
                time = task.reminderTime?.let(Formats::time),
                reminderLive = DayRules.reminderIsLive(task, shownDay),
            )
        }
    }
}

/** The undo bar's content: what it says and what it reverses. */
data class UndoUi(val message: String, val completion: Completion)
