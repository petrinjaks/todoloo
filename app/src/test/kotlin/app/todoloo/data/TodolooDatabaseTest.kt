package app.todoloo.data

import android.app.Application
import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.NewTask
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.StepPlace
import app.todoloo.domain.TaskList
import app.todoloo.domain.TestClock
import app.todoloo.fake.RecordingReminderScheduler
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * With a plain [Application]: [app.todoloo.TodolooApp] opens the same database file in the
 * background when it starts, at a moment these tests cannot know.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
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
        assertEquals(listOf(TaskList.HOME_ID), second.lists.getLists().map { it.id })
        second.database.close()
    }

    @Test
    fun `the order set by hand survives closing and reopening the database file`() = runBlocking {
        val first = DataModule(context, clock, RecordingReminderScheduler())
        val ids = listOf("A", "B", "C").map { first.tasks.add(NewTask(it, day = today)) }
        val steps = listOf("One", "Two", "Three").map { first.tasks.addStep(ids[0], it) }
        first.tasks.reorder(ids[2], toId = ids[0])
        first.tasks.reorderStep(steps[0], toId = steps[1])
        first.database.close()

        val second = DataModule(context, clock, RecordingReminderScheduler())
        val rows = second.tasks.observeOpenForDay(today, today).first()
        assertEquals(listOf("C", "A", "B"), rows.map { it.task.title })
        assertEquals(listOf("Two", "One", "Three"), rows[1].steps.map { it.title })
        second.database.close()
    }

    @Test
    fun `the finish sound stays off after closing and reopening the database file`() = runBlocking {
        val first = DataModule(context, clock, RecordingReminderScheduler())
        assertTrue(first.settings.observeFinishSound().first())
        first.settings.setFinishSound(false)
        first.database.close()

        val second = DataModule(context, clock, RecordingReminderScheduler())
        assertFalse(second.settings.observeFinishSound().first())
        second.database.close()
    }

    @Test
    fun `after closing and reopening the database file finished tasks are deleted as it was chosen before`() = runBlocking {
        val first = DataModule(context, clock, RecordingReminderScheduler())
        first.settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_30)
        first.tasks.complete(first.tasks.add(NewTask("Finished", day = today)))
        first.database.close()

        clock.advanceSeconds(30L * 24 * 60 * 60)
        val second = DataModule(context, clock, RecordingReminderScheduler())
        assertEquals(DeleteFinishedAfter.DAYS_30, second.settings.observeDeleteFinishedAfter().first())
        assertEquals(1, second.cleanUp.run())
        second.database.close()
    }

    @Test
    fun `a damaged choice deletes nothing`() = runBlocking {
        val data = DataModule.inMemory(context, clock, RecordingReminderScheduler())
        data.tasks.complete(data.tasks.add(NewTask("Finished", day = today)))
        clock.advanceSeconds(4_000L * 24 * 60 * 60)
        for ((after, chosen) in listOf("3 DAYS" to "true", "3 DAYS" to "yes", "90_DAYS" to "yes")) {
            data.database.settings().putAll(
                listOf(
                    SettingEntity(SettingKeys.DELETE_FINISHED_AFTER, after),
                    SettingEntity(SettingKeys.DELETE_FINISHED_AFTER_CHOSEN, chosen),
                ),
            )
            assertEquals("$after, $chosen", 0, data.cleanUp.run())
            assertEquals("$after, $chosen", if (after == "90_DAYS") 1 else null, data.cleanUp.question()?.due?.get(DeleteFinishedAfter.DAYS_90)?.size)
        }
        data.database.close()
    }

    @Test
    fun `an answer that cannot delete is not stored as the choice either`() = runBlocking {
        val data = DataModule.inMemory(context, clock, RecordingReminderScheduler())
        data.tasks.complete(data.tasks.add(NewTask("Finished", day = today)))
        clock.advanceSeconds(100L * 24 * 60 * 60)
        val question = data.cleanUp.question()!!
        data.database.openHelper.writableDatabase
            .execSQL("CREATE TRIGGER refuse BEFORE DELETE ON tasks BEGIN SELECT RAISE(ABORT, 'refused'); END")
        assertTrue(runCatching { data.cleanUp.answer(question, DeleteFinishedAfter.DAYS_30) }.isFailure)
        assertEquals("it is asked again", question, data.cleanUp.question())
        data.database.close()
    }

    @Test
    fun `a clean-up that has to wait for an import goes by what the import leaves`() = runBlocking {
        val data = DataModule(context, clock, RecordingReminderScheduler())
        data.settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_30)
        data.tasks.complete(data.tasks.add(NewTask("Finished", day = today)))
        clock.advanceSeconds(100L * 24 * 60 * 60)
        val begun = CompletableDeferred<Unit>()
        val importing = launch(Dispatchers.Default) {
            data.database.withTransaction {
                data.database.settings().deleteEverything()
                begun.complete(Unit)
                delay(300)
            }
        }
        begun.await()
        assertEquals(0, data.cleanUp.run())
        importing.join()
        assertEquals(1, data.tasks.observeAll().first().size)
        data.database.close()
    }

    @Test
    fun `Home exists from the first query`() = runBlocking {
        val data = DataModule.inMemory(context, clock, RecordingReminderScheduler())
        val home = data.database.lists().all().single()
        assertEquals(TaskList(TaskList.HOME_ID, "Home", position = 0, colour = 0), home.toDomain())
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
    fun `the next occurrence of a repeating task keeps which step is under which`() = runBlocking {
        val data = DataModule.inMemory(context, clock, RecordingReminderScheduler())
        val id = data.tasks.add(NewTask("Pack", day = today))
        data.tasks.update(data.tasks.getTask(id)!!.copy(repeatRule = RepeatRule.Daily))
        val clothes = data.tasks.addStep(id, "Clothes")
        val papers = data.tasks.addStep(id, "Papers")
        val passport = data.tasks.addStep(id, "Passport", StepPlace(parentId = papers))
        data.tasks.addStep(id, "Socks", StepPlace(parentId = clothes))
        data.tasks.setStepDone(passport, done = true)

        val next = data.database.steps().forTask(data.tasks.complete(id)!!.nextTaskId!!)
        val titles = next.associate { it.id to it.title }
        assertEquals(
            mapOf("Clothes" to null, "Papers" to null, "Passport" to "Papers", "Socks" to "Clothes"),
            next.associate { step -> step.title to step.parentId?.let(titles::getValue) },
        )
        assertTrue(next.none { it.done })
        data.database.close()
    }

    @Test
    fun `the schema of every version is exported for migrations`() {
        for (version in 1..2) {
            val schema = File("schemas/${TodolooDatabase::class.java.name}/$version.json")
            assertTrue("missing ${schema.absoluteFile}", schema.exists())
            val text = schema.readText()
            listOf("\"tasks\"", "\"steps\"", "\"lists\"", "\"settings\"").forEach { assertTrue(it, text.contains(it)) }
        }
    }
}
