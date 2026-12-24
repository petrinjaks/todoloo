package app.todoloo.ui.common

import app.todoloo.domain.Formats
import java.time.LocalDate

/** Small pieces of wording shared by several screens. */
object Words {

    /** Under the reminder chips when the chosen day and time are already past. */
    const val REMINDER_PASSED = "That time has already passed, so no reminder will ring."

    /** "Today", "Tomorrow", "Sat 26": the chip of one of [app.todoloo.domain.DayRules.quickDays]. */
    fun quickDay(day: LocalDate, today: LocalDate): String =
        if (day.isAfter(today.plusDays(1))) Formats.weekdayAndDay(day) else Formats.relativeDay(day, today)

    /** "today", "tomorrow", "Sun 20", "12 Dec": a day in the middle of a sentence. */
    fun dayInSentence(day: LocalDate, today: LocalDate): String {
        val label = Formats.relativeDay(day, today)
        return when (label) {
            "Today", "Tomorrow", "Yesterday" -> label.lowercase()
            else -> label
        }
    }

    /**
     * "Added to Sun 20", "Added to Work" or "Added to Work, tomorrow": the quiet notice after
     * a task is added somewhere not in view. [list] and [day] are null where the task is in
     * view as far as they go; with both null there is nothing to say.
     */
    fun addedTo(list: String?, day: LocalDate?, today: LocalDate): String? {
        val places = listOfNotNull(list, day?.let { dayInSentence(it, today) })
        return if (places.isEmpty()) null else "Added to " + places.joinToString(", ")
    }

    /** The name of the view of every task, with and without a list. */
    const val ALL = "All"

    /** "1 task", "3 tasks". */
    fun count(n: Int, one: String, many: String = one + "s"): String = "$n ${if (n == 1) one else many}"
}
