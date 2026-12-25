package app.todoloo.fake

import app.todoloo.domain.HandOrder
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Sample tasks for the previews and the tests. */
object SampleData {

    /** The Saturday the sample data is set on. */
    val REFERENCE_DAY: LocalDate = LocalDate.of(2026, 12, 19)

    const val HOME = TaskList.HOME_ID
    const val WORK = 2L
    const val ADMIN = 3L

    /** Id of "Renew passport", the task the detail sheet preview shows. */
    const val RENEW_PASSPORT = 14L

    fun seed(today: LocalDate, zone: ZoneId): MemoryState {
        // Created on the two days before, a minute apart, so "order added" is stable.
        val base: Instant = today.minusDays(2).atTime(9, 0).atZone(zone).toInstant()
        fun created(n: Long): Instant = base.plusSeconds(60 * n)

        val lists = listOf(
            TaskList(HOME, TaskList.HOME_NAME, position = 0, colour = 0),
            TaskList(WORK, "Work", position = 1, colour = 1),
            TaskList(ADMIN, "Admin", position = 2, colour = 2),
        )

        val tasks = listOf(
            Task(10, "Call the supplier", listId = WORK, day = today, reminderTime = LocalTime.of(14, 0), createdAt = created(1)),
            Task(11, "Send the revised offer", listId = WORK, day = today, createdAt = created(2)),
            Task(12, "Pick up parcel", listId = HOME, day = today.minusDays(1), createdAt = created(3)),
            Task(13, "Water the plants", listId = HOME, day = today, repeatRule = RepeatRule.Weekly(today.dayOfWeek), createdAt = created(4)),
            Task(
                RENEW_PASSPORT, "Renew passport", notes = "Old passport expires in March.", listId = ADMIN,
                day = today, createdAt = created(5),
            ),
            Task(
                15, "Book car service", listId = HOME, day = today, createdAt = created(6),
                completedAt = today.atTime(9, 30).atZone(zone).toInstant(),
            ),
            Task(16, "Order printer paper", listId = WORK, day = today.plusDays(1), reminderTime = LocalTime.of(7, 0), createdAt = created(7)),
            Task(17, "Take the bins out", listId = HOME, day = today.plusDays(1), createdAt = created(8)),
            Task(18, "Dentist check-up", listId = HOME, day = today.plusDays(3), reminderTime = LocalTime.of(14, 55), createdAt = created(9)),
            Task(19, "Plan the spring trip", listId = HOME, createdAt = created(10)),
            Task(20, "Read the contract draft", listId = WORK, createdAt = created(11)),
            Task(21, "Find the bike pump", listId = null, createdAt = created(12)),
        )

        val steps = listOf(
            Step(100, RENEW_PASSPORT, "Get new photos", done = true, position = 0),
            Step(101, RENEW_PASSPORT, "Fill in the form", done = true, position = 1),
            Step(102, RENEW_PASSPORT, "Pay the fee", position = 2),
            Step(103, RENEW_PASSPORT, "Book the appointment", position = 3),
        )

        val positions = HandOrder.spacedOut(tasks)
        return MemoryState(lists = lists, tasks = tasks.map { it.copy(position = positions[it.id]) }, steps = steps)
    }
}
