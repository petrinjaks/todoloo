package app.todoloo.ui.quickadd

import app.todoloo.domain.DayRules
import app.todoloo.domain.Formats
import app.todoloo.domain.NewTask
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRepository
import app.todoloo.ui.common.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime

/** What is typed into the quick-add input and what its chips say, before it is added. */
data class QuickAddDraft(
    val text: String = "",
    /** The chosen day; null means no day (only offered where [QuickAddController.allowNoDay]). */
    val day: LocalDate? = null,
    /** The chosen reminder time; null means no reminder. Always null without a day. */
    val time: LocalTime? = null,
    /** The chosen list; null means no list. */
    val listId: Long? = TaskList.HOME_ID,
)

/** A choice in the day chip row. */
sealed interface DayOption {
    data class On(val day: LocalDate) : DayOption
    data object NoDay : DayOption

    /** Opens the calendar. */
    data object Pick : DayOption
}

/** A choice in the reminder chip row. */
sealed interface TimeOption {
    data class At(val time: LocalTime) : TimeOption
    data object None : TimeOption

    /** Opens the time picker. */
    data object Pick : TimeOption
}

/** One chip as drawn: its words, whether it is the current choice, and what it chooses. */
data class QuickAddChip<T>(val label: String, val selected: Boolean, val option: T)

/** Everything the quick-add bar draws. Built by [QuickAddUiState.build]; no rules in the composable. */
data class QuickAddUiState(
    val text: String,
    val dayChips: List<QuickAddChip<DayOption>>,
    /**
     * Empty on a day screen while no day is chosen, since a reminder needs a day. Where
     * "No day" is offered (list screens) they always show: choosing a time there also
     * sets the day to today.
     */
    val timeChips: List<QuickAddChip<TimeOption>>,
    /** One chip per list, then "No list" (null). */
    val listChips: List<QuickAddChip<Long?>>,
    /** The chosen day, for the calendar's selection. */
    val day: LocalDate?,
    /** The chosen time, for the time picker's starting value. */
    val time: LocalTime?,
    /** The muted line under the reminder chips while the chosen day and time have already passed. */
    val passedLine: String? = null,
) {
    val canAdd: Boolean get() = text.isNotBlank()

    /** Where a task added to [listId] is found: its list by name, or All when it is in none. */
    fun placeName(listId: Long?): String =
        if (listId == null) Words.ALL else listChips.firstOrNull { it.option == listId }?.label ?: TaskList.HOME_NAME

    companion object {
        /**
         * The chip rows for [draft]. Day: Today, Tomorrow, the day after by name
         * ("Mon 21"), then "No day" when [allowNoDay], then "Pick a day". Reminder: No
         * reminder, the three [presets], then "Pick a time". A day or time chosen with a
         * picker that is not one of the fixed chips is shown on the picker's chip, selected.
         * List: every one of [lists], then "No list".
         * [reminderPassed] (see [QuickAddController.reminderPassed]) adds [Words.REMINDER_PASSED].
         */
        fun build(
            draft: QuickAddDraft,
            today: LocalDate,
            presets: List<LocalTime>,
            lists: List<TaskList>,
            allowNoDay: Boolean,
            reminderPassed: Boolean = false,
        ): QuickAddUiState {
            val fixedDays = listOf(today, today.plusDays(1), today.plusDays(2))
            val fixedLabels = listOf("Today", "Tomorrow", Formats.weekdayAndDay(today.plusDays(2)))
            val dayChips = buildList<QuickAddChip<DayOption>> {
                fixedDays.forEachIndexed { i, d -> add(QuickAddChip(fixedLabels[i], draft.day == d, DayOption.On(d))) }
                if (allowNoDay) add(QuickAddChip("No day", draft.day == null, DayOption.NoDay))
                val custom = draft.day?.takeIf { it !in fixedDays }
                add(
                    QuickAddChip(
                        label = custom?.let { Formats.relativeDay(it, today) } ?: "Pick a day",
                        selected = custom != null,
                        option = DayOption.Pick,
                    ),
                )
            }
            val timeChips = if (draft.day == null && !allowNoDay) {
                emptyList()
            } else {
                buildList<QuickAddChip<TimeOption>> {
                    add(QuickAddChip("No reminder", draft.time == null, TimeOption.None))
                    presets.forEach { add(QuickAddChip(Formats.time(it), draft.time == it, TimeOption.At(it))) }
                    val custom = draft.time?.takeIf { it !in presets }
                    add(
                        QuickAddChip(
                            label = custom?.let(Formats::time) ?: "Pick a time",
                            selected = custom != null,
                            option = TimeOption.Pick,
                        ),
                    )
                }
            }
            return QuickAddUiState(
                text = draft.text,
                dayChips = dayChips,
                timeChips = timeChips,
                listChips = lists.map { QuickAddChip<Long?>(it.name, draft.listId == it.id, it.id) } +
                    QuickAddChip<Long?>("No list", draft.listId == null, null),
                day = draft.day,
                time = draft.time,
                passedLine = Words.REMINDER_PASSED.takeIf { reminderPassed },
            )
        }
    }
}

/**
 * The state and behaviour of a quick-add bar, shared by the day screen and the list
 * screens: [defaultList] and [defaultDay] decide the list and the day a new draft starts
 * with (a null day is no day, which is how list screens use it).
 *
 * [today] is read when a reminder is chosen without a day: the day becomes today, since
 * a reminder needs a day. [onAdded] is called with each task once it is stored, so the
 * screen can say where it went.
 *
 * After a task is added the input is emptied and the draft goes back to the defaults: the
 * default day and list and no reminder, so the next task never lands on a day or in a list
 * chosen for the last one. [reset] (called when the input loses focus) does the same but
 * keeps the text.
 *
 * [clock] says whether a chosen reminder has already passed ([reminderPassed]): such a
 * reminder never rings, which the bar says in a muted line.
 */
class QuickAddController(
    private val scope: CoroutineScope,
    private val tasks: TaskRepository,
    defaultList: Long,
    defaultDay: LocalDate?,
    /** Whether "No day" is offered as a chip. */
    val allowNoDay: Boolean = defaultDay == null,
    private val today: () -> LocalDate,
    private val clock: Clock,
    private val onAdded: (NewTask) -> Unit = {},
) {
    private var defaultDay: LocalDate? = defaultDay
    private var defaultList: Long = defaultList
    private val _draft = MutableStateFlow(QuickAddDraft(day = defaultDay, listId = defaultList))
    val draft: StateFlow<QuickAddDraft> = _draft.asStateFlow()

    fun setText(text: String) = _draft.update { it.copy(text = text) }

    /** Chooses a day; choosing no day also clears the reminder. */
    fun chooseDay(day: LocalDate?) = _draft.update { it.copy(day = day, time = if (day == null) null else it.time) }

    /**
     * Chooses a reminder time. Without a day, a time also sets the day to today; "No
     * reminder" then changes nothing.
     */
    fun chooseTime(time: LocalTime?) = _draft.update {
        when {
            it.day != null -> it.copy(time = time)
            time != null -> it.copy(day = today(), time = time)
            else -> it
        }
    }

    /** Chooses a list, or no list with null. */
    fun chooseList(listId: Long?) = _draft.update { it.copy(listId = listId) }

    /** The list being viewed changed: new drafts start in [listId], and the current one moves there. */
    fun setDefaultList(listId: Long) {
        defaultList = listId
        chooseList(listId)
    }

    /** The day being viewed changed: new drafts start on [day], and the current one moves there. */
    fun setDefaultDay(day: LocalDate?) {
        defaultDay = day
        _draft.update { it.copy(day = day, time = null) }
    }

    /** Back to the default day and list and no reminder; the typed text stays. */
    fun reset() = _draft.update { it.copy(day = defaultDay, time = null, listId = defaultList) }

    /** Whether [draft] has a reminder whose day and time have already passed. */
    fun reminderPassed(draft: QuickAddDraft = _draft.value): Boolean {
        val day = draft.day ?: return false
        val time = draft.time ?: return false
        return DayRules.reminderHasPassed(day, time, clock)
    }

    /** Whether the draft has a reminder that will ring: one is chosen and it is still ahead. */
    fun reminderCanRing(): Boolean {
        val draft = _draft.value
        return draft.day != null && draft.time != null && !reminderPassed(draft)
    }

    /**
     * Adds the draft as a task, unless the text is blank. The draft goes back to empty
     * text, the default day and list and no reminder at once (so a second tap cannot add it twice).
     * Returns whether a task is being added.
     */
    fun submit(): Boolean {
        val current = _draft.value
        if (current.text.isBlank()) return false
        _draft.value = QuickAddDraft(day = defaultDay, listId = defaultList)
        val task = NewTask(
            title = current.text,
            listId = current.listId,
            day = current.day,
            reminderTime = current.time.takeIf { current.day != null },
        )
        scope.launch {
            tasks.add(task)
            onAdded(task)
        }
        return true
    }
}
