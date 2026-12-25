package app.todoloo.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.todoloo.domain.DayRules
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.NewTask
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.domain.TestClock
import app.todoloo.fake.RecordingReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * What version 1 of the app stored, opened by this version: its database file, through the
 * same [DataModule] the app builds, and its backup file. Both must end up the same.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UpgradeFromVersion1Test {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val today: LocalDate = LocalDate.of(2026, 12, 19)
    private val clock = TestClock(today.atTime(10, 0).toInstant(ZoneOffset.UTC))
    private val opened = mutableListOf<DataModule>()

    @After
    fun closeDatabases() {
        opened.forEach { it.database.close() }
    }

    private fun upgraded(contents: ContentsV1): DataModule {
        contents.writeDatabase(context)
        return DataModule(context, clock, RecordingReminderScheduler()).also { opened += it }
    }

    private suspend fun imported(contents: ContentsV1): DataModule =
        DataModule.inMemory(context, clock, RecordingReminderScheduler()).also {
            opened += it
            it.backup.importFrom(ByteArrayInputStream(contents.backupText().toByteArray()))
        }

    /** The tasks of [contents] as they must be now, when those of list [oldHome] have moved to Home. */
    private fun expectedTasks(contents: ContentsV1, oldHome: Long? = null): List<Task> = contents.tasks.map {
        Task(
            id = it.id,
            title = it.title,
            notes = it.notes,
            listId = if (it.listId == oldHome) TaskList.HOME_ID else it.listId,
            day = it.day,
            reminderTime = it.time,
            repeatRule = RepeatRule.decode(it.repeatRule),
            createdAt = it.createdAt,
            completedAt = it.completedAt,
        )
    }

    /** Checks both ways of upgrading [contents]: nothing but the lists and the list of a task may change. */
    private fun assertUpgrades(contents: ContentsV1, lists: List<TaskList>, oldHome: Long? = null) = runBlocking {
        val expected = Snapshot(
            lists = lists,
            tasks = expectedTasks(contents, oldHome),
            steps = contents.steps.map { Step(it.id, it.taskId, it.title, it.done, it.position) },
            presets = contents.presetTimes,
            deleteFinishedAfter = DeleteFinishedAfter.DAYS_90,
            finishSound = true,
        )
        assertEquals("database", expected, upgraded(contents).snapshot())
        assertEquals("backup", expected, imported(contents).snapshot())
    }

    @Test
    fun `without a Home, the Inbox becomes Home and every list gets a colour`() = assertUpgrades(
        ContentsV1.sample(1L to "Inbox", 2L to "Work", 3L to "Garden", 5L to "Admin"),
        lists = listOf(
            TaskList(1, "Home", position = 0, colour = 0),
            TaskList(2, "Work", position = 1, colour = 1),
            TaskList(3, "Garden", position = 2, colour = 2),
            TaskList(5, "Admin", position = 3, colour = 3),
        ),
    )

    @Test
    fun `an existing Home, in any capitals, takes in the Inbox tasks and keeps its name`() = assertUpgrades(
        ContentsV1.sample(1L to "Inbox", 2L to "Work", 3L to "hOME", 5L to "Admin"),
        lists = listOf(
            TaskList(1, "hOME", position = 0, colour = 0),
            TaskList(2, "Work", position = 1, colour = 1),
            TaskList(5, "Admin", position = 3, colour = 2),
        ),
        oldHome = 3,
    )

    @Test
    fun `of two lists called Home the first takes in the Inbox tasks and the other stays`() = assertUpgrades(
        ContentsV1.sample(1L to "Inbox", 5L to "Home", 2L to "home", 3L to "Homework"),
        lists = listOf(
            TaskList(1, "Home", position = 0, colour = 0),
            TaskList(2, "home", position = 2, colour = 1),
            TaskList(3, "Homework", position = 3, colour = 2),
        ),
        oldHome = 5,
    )

    @Test
    fun `colours start again after the eighth list`() {
        val more = (6L..13L).map { it to "List $it" }.toTypedArray()
        val contents = ContentsV1.sample(1L to "Inbox", 2L to "Work", 3L to "Garden", 5L to "Admin", *more)
        assertUpgrades(
            contents,
            lists = contents.lists.mapIndexed { i, (id, name) ->
                TaskList(id, if (id == 1L) "Home" else name, position = i, colour = i % 8)
            },
        )
    }

    @Test
    fun `an app that held nothing upgrades to an empty Home`() = assertUpgrades(
        ContentsV1(
            lists = listOf(1L to "Inbox"),
            tasks = emptyList(),
            steps = emptyList(),
            presetTimes = listOf(LocalTime.of(7, 0), LocalTime.of(14, 55), LocalTime.of(19, 0)),
        ),
        lists = listOf(TaskList(1, "Home", position = 0, colour = 0)),
    )

    @Test
    fun `no upgraded task has a hand-set position, so the order stays as it was`() = runBlocking {
        val contents = ContentsV1.sample(1L to "Inbox", 2L to "Work", 3L to "Home", 5L to "Admin")
        val before = expectedTasks(contents, oldHome = 3).filter { DayRules.showsOn(it, today, today) }.sortedWith(DayRules.dayOrder)
        val data = upgraded(contents)
        assertTrue(data.snapshot().tasks.all { it.position == null })
        assertEquals(before, data.tasks.observeOpenForDay(today, today).first().map { it.task })
    }

    @Test
    fun `old finished tasks are not deleted after the upgrade before it was asked, with 90 days as the default`() = runBlocking {
        val contents = ContentsV1.sample(1L to "Inbox", 2L to "Work", 3L to "Home", 5L to "Admin")
        clock.advanceSeconds(200L * 24 * 60 * 60)
        for (data in listOf(upgraded(contents), imported(contents))) {
            assertEquals(0, data.cleanUp.run())
            assertEquals(contents.tasks.size, data.snapshot().tasks.size)
            val question = data.cleanUp.question()!!
            assertEquals(DeleteFinishedAfter.DAYS_90, question.after)
            assertEquals(2, question.due[DeleteFinishedAfter.DAYS_90])
            data.settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_90)
            assertEquals(2, data.cleanUp.run())
            assertEquals(contents.tasks.filter { it.completedAt == null }.map { it.id }, data.snapshot().tasks.map { it.id })
        }
    }

    @Test
    fun `the upgraded database keeps working and is not upgraded twice`() = runBlocking {
        val contents = ContentsV1.sample(1L to "Inbox", 2L to "Work", 3L to "Home", 5L to "Admin")
        val data = upgraded(contents)
        data.lists.rename(TaskList.HOME_ID, "Family")
        val garden = data.lists.create("Garden")
        val loose = data.tasks.add(NewTask("In no list", listId = null))
        // The rules between the tables still hold: steps go with their task, tasks survive their list.
        data.tasks.delete(11)
        assertEquals(listOf(102L, 110L), data.database.steps().all().map { it.id }.sorted())
        data.lists.delete(2)
        assertEquals(TaskList.HOME_ID, data.tasks.getTask(20)!!.listId)
        val after = data.snapshot()
        data.database.close()

        val again = DataModule(context, clock, RecordingReminderScheduler()).also { opened += it }
        assertEquals(after, again.snapshot())
        assertEquals(listOf("Family", "Admin", "Garden"), again.lists.getLists().map { it.name })
        assertEquals(garden, again.lists.getLists().last().id)
        assertEquals(null, again.tasks.getTask(loose)!!.listId)
    }

    @Test
    fun `the id of a task or list deleted before the upgrade is not given out again`() = runBlocking {
        val contents = ContentsV1.sample(1L to "Inbox", 2L to "Work", 3L to "Home", 5L to "Admin")
        contents.writeDatabase(context)
        SQLiteDatabase.openDatabase(context.getDatabasePath(TodolooDatabase.FILE_NAME).path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("UPDATE sqlite_sequence SET seq = 900 WHERE name = 'tasks'")
            it.execSQL("UPDATE sqlite_sequence SET seq = 90 WHERE name = 'lists'")
        }
        val data = DataModule(context, clock, RecordingReminderScheduler()).also { opened += it }
        assertEquals(901L, data.tasks.add(NewTask("New")))
        assertEquals(91L, data.lists.create("New"))
    }
}
