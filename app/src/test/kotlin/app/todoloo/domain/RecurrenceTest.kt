package app.todoloo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate

class RecurrenceTest {

    private fun d(text: String): LocalDate = LocalDate.parse(text)

    @Test
    fun `daily finished on its day comes back tomorrow`() {
        assertEquals(d("2026-12-20"), Recurrence.next(RepeatRule.Daily, d("2026-12-19"), d("2026-12-19")))
    }

    @Test
    fun `daily finished late does not pile up`() {
        assertEquals(d("2026-12-20"), Recurrence.next(RepeatRule.Daily, d("2026-12-10"), d("2026-12-19")))
    }

    @Test
    fun `weekly finished early skips the day it was due`() {
        // Due Friday 25th, finished on Wednesday 23rd: next is Friday 1 January, not the 25th.
        val rule = RepeatRule.Weekly(DayOfWeek.FRIDAY)
        assertEquals(d("2027-01-01"), Recurrence.next(rule, d("2026-12-25"), d("2026-12-23")))
    }

    @Test
    fun `weekdays skips the weekend`() {
        // Friday 18 December 2026 -> Monday 21.
        assertEquals(d("2026-12-21"), Recurrence.next(RepeatRule.Weekdays, d("2026-12-18"), d("2026-12-18")))
    }

    @Test
    fun `monthly on the 31st uses the last day of a short month and returns to the 31st`() {
        val rule = RepeatRule.Monthly(31)
        assertEquals(d("2027-02-28"), Recurrence.next(rule, d("2027-01-31"), d("2027-01-31")))
        assertEquals(d("2027-03-31"), Recurrence.next(rule, d("2027-02-28"), d("2027-02-28")))
    }

    @Test
    fun `yearly on 29 February falls on the 28th in other years`() {
        val rule = RepeatRule.Yearly(2, 29)
        assertEquals(d("2029-02-28"), Recurrence.next(rule, d("2028-02-29"), d("2028-02-29")))
    }

    @Test
    fun `every three days keeps its rhythm when finished late`() {
        // Occurrences fall on the 1st, 4th, 7th, 10th... Finished on the 8th: next is the 10th.
        val rule = RepeatRule.EveryNDays(3)
        assertEquals(d("2026-12-10"), Recurrence.next(rule, d("2026-12-01"), d("2026-12-08")))
    }

    /** Asserts next([rule], [occurrence], [finished]) is [expected]; all dates as ISO text. */
    private fun check(rule: RepeatRule, occurrence: String, finished: String, expected: String) {
        assertEquals(
            "$rule, occurrence $occurrence finished $finished",
            d(expected),
            Recurrence.next(rule, d(occurrence), d(finished)),
        )
    }

    // 19 December 2026 is a Saturday.

    @Test
    fun `daily on time, late and early`() {
        check(RepeatRule.Daily, "2026-12-19", "2026-12-19", "2026-12-20")
        check(RepeatRule.Daily, "2026-11-30", "2026-12-19", "2026-12-20")
        check(RepeatRule.Daily, "2026-12-25", "2026-12-19", "2026-12-26")
        check(RepeatRule.Daily, "2026-12-31", "2026-12-31", "2027-01-01")
        check(RepeatRule.Daily, "2028-02-28", "2028-02-28", "2028-02-29")
    }

    @Test
    fun `weekdays on time, late and early`() {
        check(RepeatRule.Weekdays, "2026-12-14", "2026-12-14", "2026-12-15") // Mon -> Tue
        check(RepeatRule.Weekdays, "2026-12-07", "2026-12-19", "2026-12-21") // late, finished Sat -> Mon
        check(RepeatRule.Weekdays, "2026-12-01", "2026-12-16", "2026-12-17") // late, finished Wed -> Thu
        check(RepeatRule.Weekdays, "2026-12-23", "2026-12-19", "2026-12-24") // early: after Wed 23rd
        check(RepeatRule.Weekdays, "2026-12-31", "2026-12-31", "2027-01-01") // Thu -> Fri, new year
        check(RepeatRule.Weekdays, "2027-01-01", "2027-01-01", "2027-01-04") // Fri -> Mon
    }

    @Test
    fun `weekly on time, late and early`() {
        val saturday = RepeatRule.Weekly(DayOfWeek.SATURDAY)
        check(saturday, "2026-12-19", "2026-12-19", "2026-12-26")
        check(saturday, "2026-11-28", "2026-12-16", "2026-12-19") // three weeks late, finished midweek
        check(saturday, "2026-11-28", "2026-12-19", "2026-12-26") // late, finished on a Saturday
        check(saturday, "2026-12-26", "2026-12-23", "2027-01-02") // early
        check(RepeatRule.Weekly(DayOfWeek.THURSDAY), "2026-12-31", "2026-12-31", "2027-01-07")
    }

    @Test
    fun `monthly on time, late and early`() {
        val fifteenth = RepeatRule.Monthly(15)
        check(fifteenth, "2026-12-15", "2026-12-15", "2027-01-15") // across the year end
        check(fifteenth, "2026-09-15", "2026-12-19", "2027-01-15") // three months late, after the 15th
        check(fifteenth, "2026-09-15", "2026-12-10", "2026-12-15") // late, before the 15th
        check(fifteenth, "2027-01-15", "2026-12-19", "2027-02-15") // early
    }

    @Test
    fun `monthly at the end of the month uses the last day and returns`() {
        val last = RepeatRule.Monthly(31)
        check(last, "2027-01-31", "2027-01-31", "2027-02-28") // non-leap February
        check(last, "2028-01-31", "2028-01-31", "2028-02-29") // leap February
        check(last, "2028-02-29", "2028-02-29", "2028-03-31")
        check(last, "2027-03-31", "2027-03-31", "2027-04-30")
        check(last, "2027-04-30", "2027-04-30", "2027-05-31")
        check(last, "2026-12-31", "2026-12-31", "2027-01-31")
        check(RepeatRule.Monthly(30), "2027-01-30", "2027-01-30", "2027-02-28")
        check(RepeatRule.Monthly(30), "2027-02-28", "2027-02-28", "2027-03-30")
        check(RepeatRule.Monthly(29), "2027-01-29", "2027-01-29", "2027-02-28")
        check(RepeatRule.Monthly(29), "2028-01-29", "2028-01-29", "2028-02-29")
        check(last, "2027-01-31", "2027-03-05", "2027-03-31") // late across a short month
    }

    @Test
    fun `yearly on time, late and early`() {
        val anniversary = RepeatRule.Yearly(12, 19)
        check(anniversary, "2026-12-19", "2026-12-19", "2027-12-19")
        check(anniversary, "2024-12-19", "2026-12-19", "2027-12-19") // two years late, on the day
        check(anniversary, "2024-12-19", "2026-06-01", "2026-12-19") // late, before this year's date
        check(anniversary, "2026-12-19", "2026-12-01", "2027-12-19") // early
        check(RepeatRule.Yearly(1, 1), "2026-01-01", "2026-12-31", "2027-01-01")
        check(RepeatRule.Yearly(12, 31), "2026-12-31", "2026-12-31", "2027-12-31")
    }

    @Test
    fun `yearly on 29 February returns to the 29th in leap years`() {
        val leapDay = RepeatRule.Yearly(2, 29)
        check(leapDay, "2029-02-28", "2029-02-28", "2030-02-28")
        check(leapDay, "2031-02-28", "2031-02-28", "2032-02-29")
        check(leapDay, "2028-02-29", "2030-03-01", "2031-02-28") // late by two years
    }

    @Test
    fun `every N days on time, late and early`() {
        check(RepeatRule.EveryNDays(3), "2026-12-19", "2026-12-19", "2026-12-22")
        check(RepeatRule.EveryNDays(3), "2026-12-01", "2026-12-07", "2026-12-10") // late, finished on an occurrence day
        check(RepeatRule.EveryNDays(3), "2026-12-01", "2026-12-19", "2026-12-22") // six periods late
        check(RepeatRule.EveryNDays(3), "2026-12-25", "2026-12-19", "2026-12-28") // early
        check(RepeatRule.EveryNDays(10), "2026-12-25", "2026-12-25", "2027-01-04") // across the year end
        check(RepeatRule.EveryNDays(1), "2026-12-19", "2026-12-19", "2026-12-20")
        check(RepeatRule.EveryNDays(365), "2027-02-28", "2027-02-28", "2028-02-28")
    }

    /** A daily task on [day] whose run of [days] days begins on [firstDay]. */
    private fun limited(day: String, firstDay: String, days: Int) = Task(
        title = "Stretch",
        day = d(day),
        repeatRule = RepeatRule.Daily,
        repeatLimit = RepeatLimit(d(firstDay), days),
        createdAt = Instant.EPOCH,
    )

    @Test
    fun `a limited repeat ends with its last day, whenever its occurrences are finished`() {
        fun next(day: String, today: String) = Recurrence.nextDay(limited(day, firstDay = "2026-12-19", days = 3), d(today))
        assertEquals(d("2026-12-20"), next("2026-12-19", today = "2026-12-19"))
        assertEquals(d("2026-12-21"), next("2026-12-19", today = "2026-12-20")) // late
        assertEquals(d("2026-12-21"), next("2026-12-20", today = "2026-12-19")) // early
        assertNull(next("2026-12-21", today = "2026-12-21"))
        assertNull(next("2026-12-19", today = "2026-12-21"))
        assertNull(next("2026-12-21", today = "2026-12-19"))
        assertNull(next("2026-12-19", today = "2027-02-01"))
    }

    @Test
    fun `moving an occurrence of a limited repeat never gives it more days than were chosen`() {
        fun run(day: String, firstDay: String, to: String): RepeatLimit =
            limited(day, firstDay, days = 3).movedTo(d(to), today = d("2026-12-19")).repeatLimit!!
        val from = { first: String -> RepeatLimit(d(first), days = 3) }
        // Not begun: the whole run moves, but never to before today.
        assertEquals(from("2026-12-20"), run("2026-12-29", firstDay = "2026-12-29", to = "2026-12-20"))
        assertEquals(from("2026-12-20"), run("2026-12-19", firstDay = "2026-12-19", to = "2026-12-20"))
        assertEquals(from("2026-12-19"), run("2026-12-29", firstDay = "2026-12-29", to = "2026-12-10"))
        // Begun: the last day stays.
        assertEquals(from("2026-12-18"), run("2026-12-18", firstDay = "2026-12-18", to = "2026-12-20"))
        assertEquals(from("2026-12-19"), run("2026-12-20", firstDay = "2026-12-19", to = "2026-12-21"))
        // The first one was finished early, and the second is moved to before the first.
        assertEquals(from("2026-12-19"), run("2026-12-30", firstDay = "2026-12-29", to = "2026-12-20"))
    }

    @Test
    fun `an occurrence moved back to the first day and on again leaves the run no longer than before`() {
        val today = d("2026-12-19")
        // Today's is finished, and the second is moved to today, then away again.
        val second = limited("2026-12-20", firstDay = "2026-12-19", days = 3)
        val back = second.movedTo(today, today)
        assertEquals("two on one day, so one day less", d("2026-12-20"), back.repeatLimit!!.lastDay)
        assertEquals(back.repeatLimit, back.movedTo(d("2026-12-20"), today).repeatLimit)
        assertEquals(back.repeatLimit, back.movedTo(d("2026-12-29"), today).repeatLimit)
    }

    @Test
    fun `the next occurrence is always after both the occurrence and today`() {
        val rules = listOf(
            RepeatRule.Daily,
            RepeatRule.Weekdays,
            RepeatRule.Weekly(DayOfWeek.MONDAY),
            RepeatRule.Monthly(31),
            RepeatRule.Yearly(2, 29),
            RepeatRule.EveryNDays(7),
        )
        val start = d("2026-12-01")
        for (rule in rules) {
            for (occurrenceOffset in 0L..60L step 7) {
                for (todayOffset in 0L..60L step 5) {
                    val occurrence = start.plusDays(occurrenceOffset)
                    val today = start.plusDays(todayOffset)
                    val next = Recurrence.next(rule, occurrence, today)
                    assertTrue("$rule $occurrence $today -> $next", next.isAfter(occurrence) && next.isAfter(today))
                }
            }
        }
    }
}
