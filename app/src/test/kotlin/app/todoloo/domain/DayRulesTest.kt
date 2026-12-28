package app.todoloo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

class DayRulesTest {

    private val today: LocalDate = LocalDate.parse("2026-12-19") // a Saturday
    private val t0: Instant = Instant.parse("2026-12-01T08:00:00Z")

    private fun task(
        id: Long,
        day: LocalDate?,
        time: LocalTime? = null,
        createdAt: Instant = t0.plusSeconds(id),
        completedAt: Instant? = null,
    ) = Task(id = id, title = "Task $id", day = day, reminderTime = time, createdAt = createdAt, completedAt = completedAt)

    @Test
    fun `quick days are the next three days, Saturday and Monday, each once and in order`() {
        fun offered(today: String): List<Int> =
            LocalDate.parse(today).let { day -> DayRules.quickDays(day).map { ChronoUnit.DAYS.between(day, it).toInt() } }
        assertEquals("Monday: the next one is a week away", listOf(0, 1, 2, 3, 5, 7), offered("2026-12-21"))
        assertEquals("Tuesday", listOf(0, 1, 2, 3, 4, 6), offered("2026-12-22"))
        assertEquals("Wednesday", listOf(0, 1, 2, 3, 5), offered("2026-12-23"))
        assertEquals("Thursday", listOf(0, 1, 2, 3, 4), offered("2026-12-24"))
        assertEquals("Friday", listOf(0, 1, 2, 3), offered("2026-12-25"))
        assertEquals("Saturday: the next one is a week away", listOf(0, 1, 2, 3, 7), offered("2026-12-26"))
        assertEquals("Sunday", listOf(0, 1, 2, 3, 6), offered("2026-12-27"))
    }

    @Test
    fun `quick add offers today, tomorrow and the next Monday`() {
        fun offered(today: String): List<Int> =
            LocalDate.parse(today).let { day -> DayRules.quickAddDays(day).map { ChronoUnit.DAYS.between(day, it).toInt() } }
        assertEquals("Monday: the next one is a week away", listOf(0, 1, 7), offered("2026-12-21"))
        assertEquals("Tuesday", listOf(0, 1, 6), offered("2026-12-22"))
        assertEquals("Saturday", listOf(0, 1, 2), offered("2026-12-26"))
        assertEquals("Sunday: tomorrow is the next Monday", listOf(0, 1), offered("2026-12-27"))
    }

    @Test
    fun `today shows tasks for today and for earlier days`() {
        assertTrue(DayRules.showsOn(task(1, today), today, today))
        assertTrue(DayRules.showsOn(task(2, today.minusDays(3)), today, today))
        assertFalse(DayRules.showsOn(task(3, today.plusDays(1)), today, today))
    }

    @Test
    fun `a future day shows only its own tasks`() {
        val tomorrow = today.plusDays(1)
        assertTrue(DayRules.showsOn(task(1, tomorrow), tomorrow, today))
        assertFalse(DayRules.showsOn(task(2, today), tomorrow, today))
        assertFalse(DayRules.showsOn(task(3, today.minusDays(1)), tomorrow, today))
    }

    @Test
    fun `finished tasks and tasks without a day are never listed as open`() {
        assertFalse(DayRules.showsOn(task(1, today, completedAt = t0), today, today))
        assertFalse(DayRules.showsOn(task(2, null), today, today))
    }

    @Test
    fun `a task from an earlier day is tagged with where it came from`() {
        val friday = today.minusDays(1)
        assertEquals(friday, DayRules.carriedFrom(task(1, friday), today, today))
        assertNull(DayRules.carriedFrom(task(2, today), today, today))
        assertEquals("from Fri", DayRules.carriedLabel(friday, today))
        assertEquals("from Sun", DayRules.carriedLabel(today.minusDays(6), today))
        assertEquals("from 12 Dec", DayRules.carriedLabel(today.minusDays(7), today))
    }

    @Test
    fun `only today tags carried-over tasks, and the label crosses the year`() {
        val tomorrow = today.plusDays(1)
        assertNull(DayRules.carriedFrom(task(1, today.minusDays(2)), tomorrow, today))
        assertNull(DayRules.carriedFrom(task(2, null), today, today))
        val newYear = LocalDate.parse("2027-01-04") // a Monday
        assertEquals("from Tue", DayRules.carriedLabel(LocalDate.parse("2026-12-29"), newYear))
        assertEquals("from 28 Dec", DayRules.carriedLabel(LocalDate.parse("2026-12-28"), newYear))
    }

    @Test
    fun `a carried-over reminder is not live`() {
        val timed = task(1, today.minusDays(1), LocalTime.of(9, 0))
        assertFalse(DayRules.reminderIsLive(timed, today))
        assertTrue(DayRules.reminderIsLive(timed, today.minusDays(1)))
        assertFalse(DayRules.reminderIsLive(task(2, today), today))
    }

    @Test
    fun `tasks have the order set by hand, after those from before there was one`() {
        val old = listOf(task(4, today, LocalTime.of(7, 0)), task(1, today))
        val placed = listOf(
            task(5, today).copy(position = -10),
            task(3, today).copy(position = 20),
            // At one place, the one added first is first, whatever their reminders.
            task(2, today, LocalTime.of(20, 0)).copy(position = 30),
            task(6, today, LocalTime.of(6, 0)).copy(position = 30),
        )
        assertEquals(old + placed, (placed + old).reversed().sortedWith(DayRules.dayOrder))
    }

    @Test
    fun `without an order set by hand, reminders come first by time and the rest follow in the order added`() {
        val plainEarly = task(1, today)
        val late = task(2, today, LocalTime.of(19, 0))
        val plainLate = task(3, today)
        val early = task(4, today, LocalTime.of(7, 0))
        val sorted = listOf(plainLate, late, plainEarly, early).sortedWith(DayRules.dayOrder)
        assertEquals(listOf(4L, 2L, 1L, 3L), sorted.map { it.id })
    }

    @Test
    fun `repeat rules survive being written as text`() {
        val rules = listOf(
            RepeatRule.Daily,
            RepeatRule.Weekdays,
            RepeatRule.Weekly(java.time.DayOfWeek.FRIDAY),
            RepeatRule.Monthly(31),
            RepeatRule.Yearly(2, 29),
            RepeatRule.EveryNDays(3),
        )
        rules.forEach { assertEquals(it, RepeatRule.decode(it.encode())) }
        assertNull(RepeatRule.decode(null))
        assertNull(RepeatRule.decode("SOMETIMES"))
        assertNull(RepeatRule.decode("MONTHLY:40"))
    }
}
