package app.todoloo.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** When the next occurrence of a recurring task falls. Pure; no clock, no storage. */
object Recurrence {

    /**
     * The day of the occurrence that follows [task] when it is finished on [today]: see
     * [next]. Null when there is none: the task has no rule or no day, or the next day
     * would be after the last one of its [Task.repeatLimit].
     */
    fun nextDay(task: Task, today: LocalDate): LocalDate? {
        val rule = task.repeatRule ?: return null
        val day = task.day ?: return null
        val lastDay = task.repeatLimit?.lastDay
        return next(rule, day, today).takeIf { lastDay == null || !it.isAfter(lastDay) }
    }

    /**
     * The day of the next occurrence after one is finished, for a rule without an end.
     *
     * [occurrenceDay] is the day of the occurrence being finished and [today] is the date
     * it is finished on. The result is the first day matching [rule] that is strictly
     * after both. Using today means occurrences missed while a task was overdue do not
     * pile up; using the occurrence's own day means a task finished early does not come
     * straight back on the day it was already due.
     */
    fun next(rule: RepeatRule, occurrenceDay: LocalDate, today: LocalDate): LocalDate {
        val after = maxOf(occurrenceDay, today)
        return when (rule) {
            RepeatRule.Daily -> after.plusDays(1)

            RepeatRule.Weekdays -> {
                var day = after.plusDays(1)
                while (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) {
                    day = day.plusDays(1)
                }
                day
            }

            is RepeatRule.Weekly -> after.with(TemporalAdjusters.next(rule.dayOfWeek))

            is RepeatRule.Monthly -> {
                var month = YearMonth.from(after)
                var day = month.atClampedDay(rule.dayOfMonth)
                while (!day.isAfter(after)) {
                    month = month.plusMonths(1)
                    day = month.atClampedDay(rule.dayOfMonth)
                }
                day
            }

            is RepeatRule.Yearly -> {
                var year = after.year
                var day = YearMonth.of(year, rule.month).atClampedDay(rule.dayOfMonth)
                while (!day.isAfter(after)) {
                    year += 1
                    day = YearMonth.of(year, rule.month).atClampedDay(rule.dayOfMonth)
                }
                day
            }

            is RepeatRule.EveryNDays -> {
                val elapsed = ChronoUnit.DAYS.between(occurrenceDay, after)
                val steps = elapsed / rule.days + 1
                occurrenceDay.plusDays(steps * rule.days)
            }
        }
    }

    /** The given day of the month, or the month's last day when it is shorter. */
    private fun YearMonth.atClampedDay(dayOfMonth: Int): LocalDate =
        atDay(minOf(dayOfMonth, lengthOfMonth()))
}
