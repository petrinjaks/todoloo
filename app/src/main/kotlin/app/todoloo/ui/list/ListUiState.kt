package app.todoloo.ui.list

import app.todoloo.domain.DayRules
import app.todoloo.domain.Formats
import app.todoloo.domain.ListSections
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRow
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.DragRow
import app.todoloo.ui.components.TaskRowModel
import app.todoloo.ui.components.toUi
import java.time.LocalDate

/** One row of a list screen: what it draws, and what swiping it to the right does. */
data class ListRowUi(
    val model: TaskRowModel,
    /** "Move to tomorrow"; null when the task is already on tomorrow or is finished. */
    val moveLabel: String?,
) : DragRow by model

/**
 * Everything a list screen draws, with every word and rule already applied. Built by
 * [build] from a list and its tasks, or by [buildAll] from every task.
 */
data class ListUiState(
    /** The list's name, or "All": the screen's title. */
    val name: String,
    /** The list's colour number; null on All. */
    val colour: Int?,
    /** Home's name, which says where the tasks of a deleted list go. */
    val homeName: String,
    /** Whether there is an "Edit" key: on every list, but not on All. */
    val canEdit: Boolean,
    /** Whether the list can be deleted: every list but Home. */
    val canDelete: Boolean,
    /** Whether "Clear done tasks" is offered: on a list, but not for all lists at once. */
    val canClearDone: Boolean,
    /** "4 open"; empty when nothing is open. */
    val openCount: String,
    /** Unfinished tasks without a day, in the order set by hand. */
    val noDay: List<ListRowUi>,
    /** Unfinished tasks with a day, earliest day first, each day in the order set by hand; each row shows its day. */
    val scheduled: List<ListRowUi>,
    /** Finished tasks, most recently finished first. */
    val done: List<ListRowUi>,
    /** "Done · 3" */
    val doneLabel: String,
    /** Whether the Done section is open. It starts closed. */
    val doneExpanded: Boolean,
    /** The one quiet line when nothing in the list is open. */
    val emptyLine: String,
    /** False until the repository has answered, so an empty list is never flashed. */
    val loaded: Boolean,
    /** True once the list no longer exists (deleted here, or replaced by a backup). */
    val missing: Boolean,
) {
    companion object {
        const val MOVE_LABEL = "Move to tomorrow"

        val Loading = ListUiState(
            name = "",
            colour = null,
            homeName = "",
            canEdit = false,
            canDelete = false,
            canClearDone = false,
            openCount = "",
            noDay = emptyList(),
            scheduled = emptyList(),
            done = emptyList(),
            doneLabel = "",
            doneExpanded = false,
            emptyLine = "",
            loaded = false,
            missing = false,
        )

        /** The screen of the list [listId] out of [lists]; [ListUiState.missing] when it is not there. */
        fun build(listId: Long, lists: List<TaskList>, rows: List<TaskRow>, today: LocalDate, doneExpanded: Boolean): ListUiState {
            val list = lists.firstOrNull { it.id == listId } ?: return Loading.copy(loaded = true, missing = true)
            return sections(rows, today, doneExpanded, showList = false).copy(
                name = list.name,
                colour = list.colour,
                homeName = lists.firstOrNull { it.isHome }?.name ?: TaskList.HOME_NAME,
                canEdit = true,
                canDelete = !list.isHome,
                canClearDone = true,
                emptyLine = if (rows.isEmpty()) "Nothing in this list yet." else "Nothing open in this list.",
            )
        }

        /** The All screen: every task, each row naming its list. */
        fun buildAll(rows: List<TaskRow>, today: LocalDate, doneExpanded: Boolean): ListUiState =
            sections(rows, today, doneExpanded, showList = true).copy(
                name = Words.ALL,
                emptyLine = if (rows.isEmpty()) "No tasks yet." else "Nothing open.",
            )

        private fun sections(rows: List<TaskRow>, today: LocalDate, doneExpanded: Boolean, showList: Boolean): ListUiState {
            val sections = ListSections.of(rows)
            val open = sections.noDay.size + sections.scheduled.size
            return Loading.copy(
                openCount = if (open == 0) "" else "$open open",
                noDay = sections.noDay.map { openRow(it, today, showDay = false, showList) },
                scheduled = sections.scheduled.map { openRow(it, today, showDay = true, showList) },
                done = sections.done.map { ListRowUi(rowModel(it, today, showDay = false, showList), moveLabel = null) },
                doneLabel = "Done · ${sections.done.size}",
                doneExpanded = doneExpanded,
                loaded = true,
            )
        }

        private fun openRow(row: TaskRow, today: LocalDate, showDay: Boolean, showList: Boolean) = ListRowUi(
            model = rowModel(row, today, showDay, showList),
            moveLabel = MOVE_LABEL.takeUnless { row.task.day == today.plusDays(1) },
        )

        /**
         * One row on a list screen: as on a day screen, but naming its list only on All,
         * with the task's day on scheduled rows, and with the reminder dot only while the
         * task's day has not passed (a carried-over reminder does not fire again).
         */
        fun rowModel(row: TaskRow, today: LocalDate, showDay: Boolean, showList: Boolean): TaskRowModel {
            val task = row.task
            val day = task.day
            return TaskRowModel(
                id = task.id,
                title = task.title,
                done = task.isDone,
                repeatLabel = task.repeatRule?.shortLabel,
                listName = row.listName.takeIf { showList },
                dayLabel = if (showDay && day != null) Formats.relativeDay(day, today) else null,
                time = task.reminderTime?.let(Formats::time),
                reminderLive = day != null && !day.isBefore(today) && DayRules.reminderIsLive(task, day),
                steps = row.steps.toUi(),
            )
        }

        /** "Clear 3 done tasks?" */
        fun clearQuestion(count: Int): String = "Clear ${Words.count(count, "done task")}?"
    }
}
