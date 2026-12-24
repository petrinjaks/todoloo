package app.todoloo.ui.list

import app.todoloo.domain.DayRules
import app.todoloo.domain.Formats
import app.todoloo.domain.ListSections
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRow
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.TaskRowModel
import java.time.LocalDate

/** One row of a list screen: what it draws, and whether (and where) a swipe moves it. */
data class ListRowUi(
    val model: TaskRowModel,
    /** "Move to tomorrow"; null when the task is already on tomorrow or is finished. */
    val swipeLabel: String?,
)

/**
 * Everything a list screen draws, with every word and rule already applied. Built by
 * [build] from the list and its tasks.
 */
data class ListUiState(
    val listId: Long,
    /** The list's name, the screen's title. */
    val name: String,
    /** The Inbox cannot be deleted, so its "Edit" sheet does not offer it. */
    val isInbox: Boolean,
    /** "4 open"; empty when nothing is open. */
    val openCount: String,
    /** Unfinished tasks without a day, in the order they were added. */
    val noDay: List<ListRowUi>,
    /** Unfinished tasks with a day, earliest day first; each row shows its day. */
    val scheduled: List<ListRowUi>,
    /** Finished tasks, most recently finished first. */
    val done: List<ListRowUi>,
    /** "Done · 3" */
    val doneLabel: String,
    /** Whether the Done section is open. It starts closed. */
    val doneExpanded: Boolean,
    /** The one quiet line when nothing in the list is open. */
    val emptyLine: String,
    /** Where the tasks go when this list is deleted, naming the Inbox as it is called now. */
    val deleteMessage: String,
    /** False until the repository has answered, so an empty list is never flashed. */
    val loaded: Boolean,
    /** True once the list no longer exists (deleted here, or replaced by a backup). */
    val missing: Boolean,
) {
    companion object {
        const val MOVE_LABEL = "Move to tomorrow"

        fun loading(listId: Long): ListUiState = ListUiState(
            listId = listId,
            name = "",
            isInbox = listId == TaskList.INBOX_ID,
            openCount = "",
            noDay = emptyList(),
            scheduled = emptyList(),
            done = emptyList(),
            doneLabel = "",
            doneExpanded = false,
            emptyLine = "",
            deleteMessage = "",
            loaded = false,
            missing = false,
        )

        /** The state of the list with [listId], which is missing when it is not among [lists]. */
        fun build(lists: List<TaskList>, rows: List<TaskRow>, today: LocalDate, doneExpanded: Boolean, listId: Long): ListUiState {
            val list = lists.firstOrNull { it.id == listId } ?: return loading(listId).copy(loaded = true, missing = true)
            val inboxName = lists.firstOrNull { it.isInbox }?.name ?: TaskList.INBOX_NAME
            val sections = ListSections.of(rows)
            val open = sections.noDay.size + sections.scheduled.size
            return ListUiState(
                listId = list.id,
                name = list.name,
                isInbox = list.isInbox,
                openCount = if (open == 0) "" else "$open open",
                noDay = sections.noDay.map { openRow(it, today, showDay = false) },
                scheduled = sections.scheduled.map { openRow(it, today, showDay = true) },
                done = sections.done.map { ListRowUi(rowModel(it, today, showDay = false), swipeLabel = null) },
                doneLabel = "Done · ${sections.done.size}",
                doneExpanded = doneExpanded,
                emptyLine = if (sections.done.isEmpty()) "Nothing in this list yet." else "Nothing open in this list.",
                deleteMessage = "Its tasks move to “$inboxName”.",
                loaded = true,
                missing = false,
            )
        }

        private fun openRow(row: TaskRow, today: LocalDate, showDay: Boolean) = ListRowUi(
            model = rowModel(row, today, showDay),
            swipeLabel = MOVE_LABEL.takeUnless { row.task.day == today.plusDays(1) },
        )

        /**
         * One row on a list screen: as on a day screen, but without the list's own name,
         * with the task's day on scheduled rows, and with the reminder dot only while the
         * task's day has not passed (a carried-over reminder does not fire again).
         */
        fun rowModel(row: TaskRow, today: LocalDate, showDay: Boolean): TaskRowModel {
            val task = row.task
            val day = task.day
            return TaskRowModel(
                id = task.id,
                title = task.title,
                done = task.isDone,
                repeatLabel = task.repeatRule?.shortLabel,
                stepsLabel = if (row.stepsTotal > 0) "${row.stepsDone} of ${row.stepsTotal}" else null,
                dayLabel = if (showDay && day != null) Formats.relativeDay(day, today) else null,
                time = task.reminderTime?.let(Formats::time),
                reminderLive = day != null && !day.isBefore(today) && DayRules.reminderIsLive(task, day),
            )
        }

        /** "Clear 3 done tasks?" */
        fun clearQuestion(count: Int): String = "Clear ${Words.count(count, "done task")}?"
    }
}
