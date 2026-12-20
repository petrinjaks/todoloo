package app.todoloo.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Every date and time the app shows goes through here, so the conventions are the same
 * everywhere: English, 24-hour time, day before month, weeks starting on Monday. The
 * phone's own locale is deliberately ignored.
 */
object Formats {
    private val locale: Locale = Locale.ENGLISH

    private val weekdayLongFormat = DateTimeFormatter.ofPattern("EEEE", locale)
    private val weekdayShortFormat = DateTimeFormatter.ofPattern("EEE", locale)
    private val dayMonthLongFormat = DateTimeFormatter.ofPattern("d MMMM", locale)
    private val dayMonthShortFormat = DateTimeFormatter.ofPattern("d MMM", locale)
    private val dayMonthYearFormat = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
    private val monthYearFormat = DateTimeFormatter.ofPattern("MMMM yyyy", locale)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", locale)

    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY

    /** "Saturday" */
    fun weekdayLong(day: LocalDate): String = weekdayLongFormat.format(day)

    /** "Sat" */
    fun weekdayShort(day: LocalDate): String = weekdayShortFormat.format(day)

    /** "19 December" */
    fun dayMonthLong(day: LocalDate): String = dayMonthLongFormat.format(day)

    /** "12 Dec" */
    fun dayMonthShort(day: LocalDate): String = dayMonthShortFormat.format(day)

    /** "December 2026", the calendar's heading. */
    fun monthYear(day: LocalDate): String = monthYearFormat.format(day)

    /** "Mon 21", the label of a day chip. */
    fun weekdayAndDay(day: LocalDate): String = "${weekdayShort(day)} ${day.dayOfMonth}"

    /** "14:55" */
    fun time(time: LocalTime): String = timeFormat.format(time)

    /**
     * A day as the reader would say it, relative to [today]: "Today", "Tomorrow",
     * "Yesterday", "Mon 21" within the coming week, "12 Dec" otherwise, with the year
     * added when it is not this year.
     */
    fun relativeDay(day: LocalDate, today: LocalDate): String {
        val distance = ChronoUnit.DAYS.between(today, day)
        return when {
            distance == 0L -> "Today"
            distance == 1L -> "Tomorrow"
            distance == -1L -> "Yesterday"
            distance in 2..6 -> weekdayAndDay(day)
            day.year == today.year -> dayMonthShort(day)
            else -> dayMonthYearFormat.format(day)
        }
    }
}
