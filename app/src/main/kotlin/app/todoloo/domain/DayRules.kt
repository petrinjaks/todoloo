package app.todoloo.domain

import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Which tasks a day shows, in what order, and how a carried-over task is tagged.
 * Pure functions: carry-over is worked out when a screen is drawn, and nothing ever
 * rewrites tasks at midnight.
 */
object DayRules {

    /**
     * Whether an unfinished [task] is listed on the screen for [day].
     * Today lists everything assigned to today or earlier; any other day lists only the
     * tasks assigned to exactly that day. Finished tasks and tasks without a day never match.
     */
    fun showsOn(task: Task, day: LocalDate, today: LocalDate): Boolean {
        val assigned = task.day ?: return false
        if (task.isDone) return false
        return if (day == today) !assigned.isAfter(today) else assigned == day
    }

    /**
     * The day [task] was carried over from, when it is being shown on Today but belongs
     * to an earlier day; otherwise null.
     */
    fun carriedFrom(task: Task, shownDay: LocalDate, today: LocalDate): LocalDate? {
        val assigned = task.day ?: return null
        return if (shownDay == today && assigned.isBefore(today)) assigned else null
    }

    /** "from Fri", or "from 12 Dec" once the task is more than six days old. */
    fun carriedLabel(from: LocalDate, today: LocalDate): String {
        val age = ChronoUnit.DAYS.between(from, today)
        return if (age > 6) "from ${Formats.dayMonthShort(from)}" else "from ${Formats.weekdayShort(from)}"
    }

    /**
     * Whether the reminder of [task] is still ahead of it on the screen for [shownDay]:
     * true only when the task has a reminder and is shown on its own day. A carried-over
     * task keeps its time but will not fire again, so it gets no reminder dot.
     */
    fun reminderIsLive(task: Task, shownDay: LocalDate): Boolean =
        task.reminderTime != null && task.day == shownDay

    /**
     * Whether a reminder at [time] on [day] is already due or past by [clock]. A reminder
     * set like that never rings, since only reminders still ahead get an alarm, so the
     * screens say so instead of letting it look set.
     */
    fun reminderHasPassed(day: LocalDate, time: LocalTime, clock: Clock): Boolean =
        !LocalDateTime.of(day, time).atZone(clock.zone).toInstant().isAfter(clock.instant())

    /**
     * The day a swipe moves a task to from the screen for [shownDay]: the day after the
     * later of today and the shown day. Tomorrow on Today and on any past day; the next
     * day on a future day.
     */
    fun moveLaterTarget(shownDay: LocalDate, today: LocalDate): LocalDate = maxOf(shownDay, today).plusDays(1)

    /**
     * The days offered as one tap, earliest first: today, tomorrow, in 2 days, in 3 days,
     * the next Saturday and the next Monday, both after today. Days that coincide are one.
     */
    fun quickDays(today: LocalDate): List<LocalDate> =
        ((0L..3L).map(today::plusDays) + QUICK_WEEKDAYS.map { today.with(TemporalAdjusters.next(it)) }).distinct().sorted()

    private val QUICK_WEEKDAYS = listOf(DayOfWeek.SATURDAY, DayOfWeek.MONDAY)

    /**
     * Order within a day: tasks with a reminder time first, earliest first, then the rest
     * in the order they were added.
     */
    val dayOrder: Comparator<Task> = Comparator { a, b ->
        val ta = a.reminderTime
        val tb = b.reminderTime
        when {
            ta != null && tb == null -> -1
            ta == null && tb != null -> 1
            ta != null && tb != null && ta != tb -> ta.compareTo(tb)
            a.createdAt != b.createdAt -> a.createdAt.compareTo(b.createdAt)
            else -> a.id.compareTo(b.id)
        }
    }
}

/** The three sections of a list screen. */
data class ListSections(
    /** Unfinished tasks without a day, in the order they were added. */
    val noDay: List<TaskRow>,
    /** Unfinished tasks with a day: earliest day first, then [DayRules.dayOrder]. */
    val scheduled: List<TaskRow>,
    /** Finished tasks, most recently finished first. */
    val done: List<TaskRow>,
) {
    companion object {
        fun of(rows: List<TaskRow>): ListSections {
            val (finished, open) = rows.partition { it.task.isDone }
            val (withDay, withoutDay) = open.partition { it.task.day != null }
            return ListSections(
                noDay = withoutDay.sortedWith(compareBy<TaskRow> { it.task.createdAt }.thenBy { it.task.id }),
                scheduled = withDay.sortedWith(
                    compareBy<TaskRow> { it.task.day }.thenComparing({ it.task }, DayRules.dayOrder),
                ),
                done = finished.sortedWith(
                    compareByDescending<TaskRow> { it.task.completedAt }.thenByDescending { it.task.id },
                ),
            )
        }
    }
}
