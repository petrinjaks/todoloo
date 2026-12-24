package app.todoloo.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A task as an event for the phone's calendar app. It is a copy: nothing links it to the
 * task afterwards. The repeat is not part of it.
 */
data class CalendarEvent(
    val title: String,
    /** The notes, a blank line, and the steps, one to a line. Empty without both. */
    val description: String,
    /** The day of an all-day event is the one [begin] and [end] fall on, in UTC and on the phone. */
    val allDay: Boolean,
    val begin: Instant,
    val end: Instant,
) {
    companion object {
        private val DURATION: Duration = Duration.ofMinutes(30)

        /** Keeps the end of an all-day event on its day. */
        private val ALL_DAY_DURATION: Duration = Duration.ofHours(1)

        /**
         * The event for [detail] on a phone in [zone], or null when the task has no day. It
         * starts at the reminder time, or takes the whole day without one.
         */
        fun of(detail: TaskDetail, zone: ZoneId): CalendarEvent? {
            val task = detail.task
            val day = task.day ?: return null
            val time = task.reminderTime
            val begin = if (time == null) {
                // Some calendar apps read the day in UTC and others in the phone's zone, so
                // this is the first moment that is on the day in both.
                maxOf(day.atStartOfDay(ZoneOffset.UTC).toInstant(), day.atStartOfDay(zone).toInstant())
            } else {
                LocalDateTime.of(day, time).atZone(zone).toInstant()
            }
            return CalendarEvent(
                title = task.title,
                description = listOf(task.notes.trim(), stepLines(detail.steps))
                    .filter { it.isNotEmpty() }
                    .joinToString("\n\n"),
                allDay = time == null,
                begin = begin,
                end = begin + if (time == null) ALL_DAY_DURATION else DURATION,
            )
        }

        /**
         * The two levels have different marks as well as an indent, since some calendar apps
         * drop spaces at the start of a line.
         */
        private fun stepLines(steps: List<Step>): String =
            steps.outline().joinToString("\n") { (if (it.parentId == null) "• " else "    – ") + it.words() }

        private fun Step.words(): String = if (done) "$title (done)" else title
    }
}
