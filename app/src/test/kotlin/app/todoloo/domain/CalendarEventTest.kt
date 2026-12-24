package app.todoloo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class CalendarEventTest {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val day = LocalDate.of(2026, 12, 19)
    private val task = Task(id = 1, title = "Renew passport", day = day, createdAt = Instant.EPOCH)

    private fun event(task: Task, steps: List<Step> = emptyList(), typedStep: String = "", zone: ZoneId = berlin) =
        CalendarEvent.of(TaskDetail(task, steps), typedStep, zone)

    private fun step(id: Long, title: String, parentId: Long? = null, done: Boolean = false) =
        Step(id = id, taskId = 1, title = title, done = done, position = id.toInt(), parentId = parentId)

    @Test
    fun `with a reminder the event starts then and lasts 30 minutes`() {
        val event = event(task.copy(reminderTime = LocalTime.of(14, 55)))!!
        assertFalse(event.allDay)
        assertEquals(Instant.parse("2026-12-19T13:55:00Z"), event.begin)
        assertEquals(Instant.parse("2026-12-19T14:25:00Z"), event.end)
    }

    @Test
    fun `it starts when the reminder rings, also when the clocks change that night`() {
        // 02:30 does not exist on this day; the reminder rings at 03:30.
        val task = task.copy(day = LocalDate.of(2027, 3, 28), reminderTime = LocalTime.of(2, 30))
        val event = event(task)!!
        assertEquals(Instant.parse("2027-03-28T01:30:00Z"), event.begin)
        assertEquals(Duration.ofMinutes(30), Duration.between(event.begin, event.end))
    }

    @Test
    fun `without a reminder it is the whole day, on the task's day in every time zone`() {
        for (zone in listOf("Pacific/Kiritimati", "Pacific/Auckland", "Europe/Berlin", "UTC", "America/Los_Angeles", "Pacific/Pago_Pago")) {
            val event = event(task, zone = ZoneId.of(zone))!!
            assertTrue(zone, event.allDay)
            // Calendar apps differ in which of the two zones they read the day in.
            for (readIn in listOf(ZoneOffset.UTC, ZoneId.of(zone))) {
                assertEquals("$zone read in $readIn", day, event.begin.atZone(readIn).toLocalDate())
                assertEquals("$zone read in $readIn", day, event.end.atZone(readIn).toLocalDate())
            }
        }
    }

    @Test
    fun `a task without a day has no event`() {
        assertNull(event(task.copy(day = null)))
    }

    @Test
    fun `the notes and the steps are in the description, with steps under their step`() {
        val steps = listOf(
            step(1, "Get photos"),
            step(2, "Fill in the form", done = true),
            step(3, "Find a shop", parentId = 1, done = true),
            step(4, "Check the size", parentId = 1),
        )
        val event = event(task.copy(notes = "Expires in March.\nBring the old one.\n"), steps, typedStep = " Pay the fee ")!!
        assertEquals("Renew passport", event.title)
        assertEquals(
            """
            Expires in March.
            Bring the old one.

            • Get photos
                – Find a shop (done)
                – Check the size
            • Fill in the form (done)
            • Pay the fee
            """.trimIndent(),
            event.description,
        )
    }

    @Test
    fun `the description has only what the task has`() {
        assertEquals("", event(task, typedStep = "  ")!!.description)
        assertEquals("Expires in March.", event(task.copy(notes = "Expires in March."))!!.description)
        assertEquals("• Get photos", event(task, listOf(step(1, "Get photos")))!!.description)
    }

    @Test
    fun `the repeat changes nothing`() {
        assertEquals(event(task), event(task.copy(repeatRule = RepeatRule.Daily)))
    }
}
