package app.todoloo.fake

import app.todoloo.domain.NewTask
import app.todoloo.domain.RepeatRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId

class InMemoryTaskRepositoryTest {

    private val zone = ZoneId.of("UTC")
    private val today = SampleData.REFERENCE_DAY
    private val container = InMemoryAppContainer.preview(today, zone)
    private val tasks = container.tasks

    @Test
    fun `today lists the sample tasks in the sample order`() = runTest {
        val titles = tasks.observeOpenForDay(today, today).first().map { it.task.title }
        assertEquals(
            listOf("Call the supplier", "Send the revised offer", "Pick up parcel", "Water the plants", "Renew passport"),
            titles,
        )
        assertEquals(listOf("Book car service"), tasks.observeDoneForDay(today, today).first().map { it.task.title })
    }

    @Test
    fun `a task added for today appears on today and a reminder without a day is dropped`() = runTest {
        val id = tasks.add(NewTask("  Buy stamps  ", day = today))
        assertEquals("Buy stamps", tasks.getTask(id)?.title)
        assertTrue(tasks.observeOpenForDay(today, today).first().any { it.task.id == id })

        val noDay = tasks.add(NewTask("Some day", reminderTime = LocalTime.of(7, 0)))
        assertNull(tasks.getTask(noDay)?.reminderTime)
    }

    @Test
    fun `finishing a weekly task creates next week's with its steps reset and undo removes it`() = runTest {
        val id = tasks.add(NewTask("Weekly review", day = today, reminderTime = LocalTime.of(14, 55)))
        tasks.update(tasks.getTask(id)!!.copy(repeatRule = RepeatRule.Weekly(today.dayOfWeek)))
        val stepId = tasks.addStep(id, "Clear the inbox")
        tasks.updateStep(tasks.observeTask(id).first()!!.steps.single { it.id == stepId }.copy(done = true))

        val completion = tasks.complete(id)
        assertNotNull(completion)
        val next = tasks.observeTask(completion!!.nextTaskId!!).first()!!
        assertEquals(today.plusDays(7), next.task.day)
        assertEquals(LocalTime.of(14, 55), next.task.reminderTime)
        assertEquals(listOf(false), next.steps.map { it.done })

        tasks.undoComplete(completion)
        assertNull(tasks.getTask(next.task.id))
        assertNull(tasks.getTask(id)!!.completedAt)
    }
}
