package app.todoloo.ui.detail

import app.todoloo.domain.DayRules
import app.todoloo.domain.Formats
import app.todoloo.domain.RepeatKind
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.TaskDetail
import app.todoloo.domain.TaskList
import app.todoloo.ui.common.Words
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.TimeOption
import java.time.LocalDate
import java.time.LocalTime

/** One chip of the detail sheet: its words, whether it is the current choice, what it chooses. */
data class SheetChip<T>(
    val label: String,
    val selected: Boolean,
    val option: T,
    /** The yellow reminder dot: only on the chosen reminder, and only while it is still ahead. */
    val dot: Boolean = false,
)

/** A step as the sheet draws it. */
data class StepUi(val id: Long, val title: String, val done: Boolean)

/**
 * Everything the task detail sheet draws, with every rule already applied. Built by
 * [build] from the task, the lists, the preset times and today's date.
 */
data class TaskDetailUiState(
    val taskId: Long,
    /** False until the repository has answered. */
    val loaded: Boolean,
    /** True once the task no longer exists: the sheet closes. */
    val missing: Boolean,
    val title: String,
    val notes: String,
    /** Today, Tomorrow, the day after by name, Pick a day (or the picked day), No day. */
    val dayChips: List<SheetChip<DayOption>>,
    /** No reminder, the three presets, Pick a time (or the picked time). */
    val timeChips: List<SheetChip<TimeOption>>,
    /** Never, Daily, Weekdays, Weekly, Monthly, Yearly, Every N days. */
    val repeatChips: List<SheetChip<RepeatKind>>,
    /** "Every 3 days" with its stepper, while that choice is made; otherwise null. */
    val everyDays: Int?,
    /** One chip per list, then "No list" (null). */
    val listChips: List<SheetChip<Long?>>,
    val steps: List<StepUi>,
    /** The task's day, for the calendar's selection. */
    val day: LocalDate?,
    /** The task's reminder time, for the time picker's starting value. */
    val time: LocalTime?,
    val today: LocalDate,
    /** The muted line under the reminder chips when the owner's last pick left the reminder in the past. */
    val passedLine: String? = null,
) {
    /** "Every 3 days" */
    val everyDaysLabel: String? get() = everyDays?.let { if (it == 1) "Every day" else "Every $it days" }

    companion object {
        fun loading(taskId: Long, today: LocalDate) = TaskDetailUiState(
            taskId = taskId, loaded = false, missing = false, title = "", notes = "",
            dayChips = emptyList(), timeChips = emptyList(), repeatChips = emptyList(), everyDays = null,
            listChips = emptyList(), steps = emptyList(), day = null, time = null, today = today,
        )

        fun build(
            taskId: Long,
            detail: TaskDetail?,
            lists: List<TaskList>,
            presets: List<LocalTime>,
            today: LocalDate,
            pickPassed: Boolean = false,
        ): TaskDetailUiState {
            if (detail == null) return loading(taskId, today).copy(loaded = true, missing = true)
            val task = detail.task
            val day = task.day
            val time = task.reminderTime

            val fixedDays = listOf(today, today.plusDays(1), today.plusDays(2))
            val fixedLabels = listOf("Today", "Tomorrow", Formats.weekdayAndDay(today.plusDays(2)))
            val customDay = day?.takeIf { it !in fixedDays }
            val dayChips = buildList<SheetChip<DayOption>> {
                fixedDays.forEachIndexed { i, d -> add(SheetChip(fixedLabels[i], day == d, DayOption.On(d))) }
                add(SheetChip(customDay?.let { Formats.relativeDay(it, today) } ?: "Pick a day", customDay != null, DayOption.Pick))
                add(SheetChip("No day", day == null, DayOption.NoDay))
            }

            // The dot means the reminder is still to come: the task's day has not passed.
            val live = day != null && !day.isBefore(today) && DayRules.reminderIsLive(task, day)
            val customTime = time?.takeIf { it !in presets }
            val timeChips = buildList<SheetChip<TimeOption>> {
                add(SheetChip("No reminder", time == null, TimeOption.None))
                presets.forEach { add(SheetChip(Formats.time(it), time == it, TimeOption.At(it), dot = live && time == it)) }
                add(
                    SheetChip(
                        customTime?.let(Formats::time) ?: "Pick a time",
                        customTime != null,
                        TimeOption.Pick,
                        dot = live && customTime != null,
                    ),
                )
            }

            val kind = task.repeatRule?.kind ?: RepeatKind.NEVER
            val repeatChips = RepeatKind.entries.map { SheetChip(it.label, it == kind, it) }

            return TaskDetailUiState(
                taskId = task.id,
                loaded = true,
                missing = false,
                title = task.title,
                notes = task.notes,
                dayChips = dayChips,
                timeChips = timeChips,
                repeatChips = repeatChips,
                everyDays = (task.repeatRule as? RepeatRule.EveryNDays)?.days,
                listChips = lists.map { SheetChip<Long?>(it.name, it.id == task.listId, it.id) } +
                    SheetChip<Long?>("No list", task.listId == null, null),
                steps = detail.steps.map { StepUi(it.id, it.title, it.done) },
                day = day,
                time = time,
                today = today,
                passedLine = Words.REMINDER_PASSED.takeIf { pickPassed && time != null },
            )
        }
    }
}
