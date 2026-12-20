package app.todoloo.ui.common

import app.todoloo.domain.Formats
import java.time.LocalDate

/** Small pieces of wording shared by several screens. */
object Words {

    /** Under the reminder chips when the chosen day and time are already past. */
    const val REMINDER_PASSED = "That time has already passed, so no reminder will ring."

    /** "today", "tomorrow", "Sun 20", "12 Dec": a day in the middle of a sentence. */
    fun dayInSentence(day: LocalDate, today: LocalDate): String {
        val label = Formats.relativeDay(day, today)
        return when (label) {
            "Today", "Tomorrow", "Yesterday" -> label.lowercase()
            else -> label
        }
    }

    /** "Added to Sun 20": the quiet notice after a task is added somewhere not in view. */
    fun addedTo(day: LocalDate, today: LocalDate): String = "Added to ${dayInSentence(day, today)}"

    /** "1 task", "3 tasks". */
    fun count(n: Int, one: String, many: String = one + "s"): String = "$n ${if (n == 1) one else many}"
}
