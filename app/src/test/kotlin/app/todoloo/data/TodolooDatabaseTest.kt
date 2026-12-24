package app.todoloo.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.todoloo.domain.NewTask
import app.todoloo.domain.TaskList
import app.todoloo.domain.TestClock
import app.todoloo.fake.RecordingReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class TodolooDatabaseTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val today: LocalDate = LocalDate.of(2026, 12, 19)
    private val clock = TestClock(today.atTime(10, 0).toInstant(ZoneOffset.UTC))

    @Test
    fun `building the data module does not open the database`() {
        val data = DataModule(context, clock, RecordingReminderScheduler())
        assertFalse(data.database.isOpen)
        assertFalse(context.getDatabasePath(TodolooDatabase.FILE_NAME).exists())
    }

    @Test
    fun `tasks survive closing and reopening the database file`() = runBlocking {
        val first = DataModule(context, clock, RecordingReminderScheduler())
        val id = first.tasks.add(NewTask("Keep me", day = today, reminderTime = LocalTime.of(14, 55)))
        first.tasks.addStep(id, "And my step")
        first.database.close()
        assertTrue(context.getDatabasePath(TodolooDatabase.FILE_NAME).exists())

        val second = DataModule(context, clock, RecordingReminderScheduler())
        val detail = second.tasks.observeTask(id).first()!!
        assertEquals("Keep me", detail.task.title)
        assertEquals(LocalTime.of(14, 55), detail.task.reminderTime)
        assertEquals(listOf("And my step"), detail.steps.map { it.title })
        assertEquals(listOf(TaskList.INBOX_ID), second.lists.getLists().map { it.id })
        second.database.close()
    }

    @Test
    fun `a renamed Inbox keeps its name when the database file is reopened`() = runBlocking {
        val first = DataModule(context, clock, RecordingReminderScheduler())
        first.lists.rename(TaskList.INBOX_ID, "Someday")
        first.database.close()

        val second = DataModule(context, clock, RecordingReminderScheduler())
        assertEquals(
            listOf(TaskList(TaskList.INBOX_ID, "Someday", position = 0, isInbox = true)),
            second.lists.getLists(),
        )
        second.database.close()
    }

    @Test
    fun `the Inbox exists from the first query`() = runBlocking {
        val data = DataModule.inMemory(context, clock, RecordingReminderScheduler())
        val inbox = data.database.lists().all().single()
        assertEquals(TaskList(TaskList.INBOX_ID, TaskList.INBOX_NAME, position = 0, isInbox = true), inbox.toDomain())
        data.database.close()
    }

    @Test
    fun `deleting a task deletes its steps in the table`() = runBlocking {
        val data = DataModule.inMemory(context, clock, RecordingReminderScheduler())
        val keep = data.tasks.add(NewTask("Keep"))
        data.tasks.addStep(keep, "Kept step")
        val drop = data.tasks.add(NewTask("Drop"))
        data.tasks.addStep(drop, "Dropped step")
        data.tasks.delete(drop)
        assertEquals(listOf("Kept step"), data.database.steps().all().map { it.title })
        data.database.close()
    }

    @Test
    fun `the version 1 schema is exported for future migrations`() {
        val schema = File("schemas/${TodolooDatabase::class.java.name}/1.json")
        assertTrue("missing ${schema.absoluteFile}", schema.exists())
        val text = schema.readText()
        listOf("\"tasks\"", "\"steps\"", "\"lists\"", "\"settings\"").forEach { assertTrue(it, text.contains(it)) }
    }
}
