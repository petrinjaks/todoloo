package app.todoloo.data

import androidx.test.core.app.ApplicationProvider
import app.todoloo.domain.BackupException
import app.todoloo.domain.BackupSummary
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.NewTask
import app.todoloo.domain.RepeatKind
import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.domain.TestClock
import app.todoloo.fake.RecordingReminderScheduler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class JsonBackupServiceTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 19)
    private val clock = TestClock(today.atTime(10, 0).toInstant(ZoneOffset.UTC))
    private val opened = mutableListOf<DataModule>()

    private fun newModule(scheduler: RecordingReminderScheduler = RecordingReminderScheduler()): DataModule =
        DataModule.inMemory(ApplicationProvider.getApplicationContext(), clock, scheduler).also { opened += it }

    @After
    fun closeDatabases() {
        opened.forEach { it.database.close() }
    }

    /** Lists, tasks in every state, every repeat rule, steps on both levels, notes and changed settings. */
    private suspend fun DataModule.fill() {
        val work = lists.create("Work")
        val home = lists.create("Garden")
        lists.rename(home, "House and garden")
        lists.rename(TaskList.HOME_ID, "Family")
        val gone = lists.create("Gone")
        lists.delete(gone)

        fun later() = clock.advanceSeconds(61)
        later()
        tasks.add(NewTask("Some day", listId = home))
        later()
        tasks.add(NewTask("Plain today", listId = work, day = today))
        later()
        val timed = tasks.add(NewTask("Timed", day = today.plusDays(1), reminderTime = LocalTime.of(14, 55)))
        tasks.update(tasks.getTask(timed)!!.copy(notes = "Line one\nLine \"two\" â€” with Ã¼nÃ¯code âœ“"))
        tasks.addStep(timed, "First step")
        val second = tasks.addStep(timed, "Second step")
        tasks.setStepDone(second, done = true)
        later()
        val carried = tasks.add(NewTask("Carried", day = today.minusDays(3), reminderTime = LocalTime.of(8, 5)))
        later()
        val finished = tasks.add(NewTask("Finished", listId = work, day = today))
        tasks.addStep(finished, "Done step")
        tasks.complete(finished)
        for (kind in RepeatKind.entries - RepeatKind.NEVER) {
            later()
            val id = tasks.add(NewTask("Repeats ${kind.label}", listId = home, day = today, reminderTime = LocalTime.of(7, 0)))
            tasks.update(tasks.getTask(id)!!.copy(repeatRule = RepeatRule.of(kind, today, everyDays = 4)))
        }
        later()
        // Completing a recurring task leaves a finished one and a fresh occurrence with steps.
        val weekly = tasks.add(NewTask("Weekly review", day = today))
        tasks.update(tasks.getTask(weekly)!!.copy(repeatRule = RepeatRule.Weekly(today.dayOfWeek)))
        tasks.addStep(weekly, "Look back")
        tasks.complete(weekly)
        tasks.reopen(carried)
        settings.setPresetTime(0, LocalTime.of(6, 30))
        settings.setPresetTime(2, LocalTime.of(21, 0))
        settings.setDeleteFinishedAfter(DeleteFinishedAfter.YEAR_1)
        settings.setFinishSound(false)

        later()
        val limited = tasks.add(NewTask("In no list, daily for a week", listId = null, day = today))
        tasks.update(
            tasks.getTask(limited)!!.copy(repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(today, days = 7)),
        )
        tasks.reorder(limited, toId = carried)
        // The step above is stored last, so its id is higher than that of the step under it.
        val under = tasks.addStep(limited, "Under the other")
        val above = tasks.addStep(limited, "Above")
        database.steps().deleteEveryStepAndPutBack { if (it.id == under) it.copy(parentId = above) else it }
        tasks.complete(limited)
    }

    /** Rewrites the steps, parents first. The app itself only puts a step under an older one. */
    private suspend fun StepDao.deleteEveryStepAndPutBack(change: (StepEntity) -> StepEntity) {
        val changed = all().map(change).sortedBy { it.parentId != null }
        deleteEverything()
        insertAll(changed)
    }

    private suspend fun DataModule.todayTitles(): List<String> =
        tasks.observeOpenForDay(today, today).first().map { it.task.title }

    private suspend fun DataModule.exportText(): String {
        val out = ByteArrayOutputStream()
        backup.exportTo(out)
        return out.toString(Charsets.UTF_8.name())
    }

    private suspend fun DataModule.importText(text: String): BackupSummary =
        backup.importFrom(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))

    @Test
    fun `export then import into an empty database restores everything field by field`() = runBlocking {
        val source = newModule()
        source.fill()
        val original = source.snapshot()
        assertTrue("the sample uses every field", original.steps.any { it.parentId != null })
        assertTrue(original.tasks.any { it.listId == null && it.repeatLimit != null && it.position != null })
        val text = source.exportText()

        val scheduler = RecordingReminderScheduler()
        val target = newModule(scheduler)
        val summary = target.importText(text)

        assertEquals(original, target.snapshot())
        assertEquals("the order set by hand", source.todayTitles(), target.todayTitles())
        val reminders = original.tasks.count { !it.isDone && it.day != null && it.reminderTime != null }
        assertEquals(BackupSummary(original.lists.size, original.tasks.size, original.steps.size, reminders), summary)
        assertEquals(1, scheduler.rescheduleAllCalls)
        // The restored database keeps working: new rows do not collide with restored ids.
        val added = target.tasks.add(NewTask("After the import", day = today))
        assertTrue(added > original.tasks.maxOf { it.id })
    }

    @Test
    fun `a task that was deleted and comes back with an older backup keeps its place there`() = runBlocking {
        fun task(id: Long) =
            """{"id": $id, "title": "Task $id", "listId": 1, "day": "$today", "createdAt": "2026-12-17T09:0$id:00Z"}"""
        val module = newModule()
        module.importText(file2(tasks = (1L..4L).joinToString(prefix = "[", postfix = "]", transform = ::task), steps = "[]"))
        val backup = module.exportText()
        assertTrue("it is from before there was an order", module.snapshot().tasks.all { it.position == null })

        module.tasks.reorder(4, toId = 1)
        module.tasks.delete(2)
        module.importText(backup)
        module.tasks.reorder(4, toId = 3)
        assertEquals(listOf("Task 1", "Task 2", "Task 4", "Task 3"), module.todayTitles())
    }

    @Test
    fun `how long finished tasks are kept goes through a backup, but is chosen anew before anything is deleted`() = runBlocking {
        for (choice in DeleteFinishedAfter.entries) {
            val source = newModule()
            source.settings.setDeleteFinishedAfter(choice)
            source.tasks.complete(source.tasks.add(NewTask("Long finished", day = today)))
            val text = source.exportText()
            assertEquals(
                "whether it was chosen is not in the file",
                setOf("format", "schemaVersion", "presetTimes", "deleteFinishedAfter", "finishSound", "lists", "tasks", "steps"),
                Json.parseToJsonElement(text).jsonObject.keys,
            )

            // On a phone where it had been chosen before, too.
            val target = newModule()
            target.settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_30)
            target.importText(text)
            val start = clock.now
            clock.advanceSeconds(400L * 24 * 60 * 60)
            assertEquals(choice, target.settings.observeDeleteFinishedAfter().first())
            assertEquals("$choice", 0, target.cleanUp.run())
            assertEquals(1, target.snapshot().tasks.size)
            assertEquals(if (choice == DeleteFinishedAfter.NEVER) null else choice, target.cleanUp.question()?.after)

            target.settings.setDeleteFinishedAfter(choice)
            assertEquals(if (choice == DeleteFinishedAfter.NEVER) 0 else 1, target.cleanUp.run())
            clock.now = start
        }
    }

    @Test
    fun `an answer to a question from before an import does nothing`() = runBlocking {
        val source = newModule()
        source.tasks.complete(source.tasks.add(NewTask("In the file", day = today)))
        val text = source.exportText()
        val target = newModule()
        clock.advanceSeconds(1)
        target.tasks.complete(target.tasks.add(NewTask("Replaced by it", day = today)))
        clock.advanceSeconds(400L * 24 * 60 * 60)
        val question = target.cleanUp.question()!!

        target.importText(text)
        val imported = target.snapshot()
        assertEquals("both have the same id", question.due.getValue(DeleteFinishedAfter.DAYS_90).map { it.id }, imported.tasks.map { it.id })
        for (choice in DeleteFinishedAfter.entries) assertFalse("$choice", target.cleanUp.answer(question, choice))
        assertEquals(0, target.cleanUp.run())
        assertEquals(imported, target.snapshot())
        assertTrue(target.cleanUp.answer(target.cleanUp.question()!!, DeleteFinishedAfter.DAYS_90))
        assertEquals(emptyList<Task>(), target.snapshot().tasks)
    }

    @Test
    fun `a file that is refused leaves the choice as it was`() = runBlocking {
        val module = newModule()
        module.settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_30)
        module.tasks.complete(module.tasks.add(NewTask("Finished", day = today)))
        assertTrue(module.inspectMessage("{}").isNotEmpty())
        runCatching { module.importText("{}") }
        clock.advanceSeconds(31L * 24 * 60 * 60)
        assertEquals(1, module.cleanUp.run())
    }

    @Test
    fun `the file is readable JSON with a marker, a schema version and plain values`() = runBlocking {
        val source = newModule()
        val id = source.tasks.add(NewTask("Dentist", day = today, reminderTime = LocalTime.of(14, 55)))
        source.tasks.update(source.tasks.getTask(id)!!.copy(repeatRule = RepeatRule.Monthly(19)))
        val text = source.exportText()

        assertTrue("pretty-printed", text.contains("\n    \"format\""))
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals(JsonBackupService.FORMAT_MARKER, root.getValue("format").jsonPrimitive.content)
        assertEquals(2, root.getValue("schemaVersion").jsonPrimitive.int)
        assertEquals(listOf("07:00", "14:55", "19:00"), root.getValue("presetTimes").jsonArray.map { it.jsonPrimitive.content })
        val task = root.getValue("tasks").jsonArray.single().jsonObject
        assertEquals("2026-12-19", task.getValue("day").jsonPrimitive.content)
        assertEquals("14:55", task.getValue("reminderTime").jsonPrimitive.content)
        assertEquals("MONTHLY:19", task.getValue("repeatRule").jsonPrimitive.content)
        assertEquals("2026-12-19T10:00:00Z", task.getValue("createdAt").jsonPrimitive.content)
        assertEquals("90_DAYS", root.getValue("deleteFinishedAfter").jsonPrimitive.content)
        assertEquals("true", root.getValue("finishSound").jsonPrimitive.content)
        val home = root.getValue("lists").jsonArray.single().jsonObject
        assertEquals(TaskList.HOME_ID.toInt(), home.getValue("id").jsonPrimitive.int)
        assertEquals(setOf("id", "name", "position", "colour"), home.keys)
    }

    @Test
    fun `import over existing data replaces it and cancels the replaced reminders`() = runBlocking {
        val source = newModule()
        source.lists.create("From the backup")
        source.tasks.add(NewTask("From the backup", day = today))
        val text = source.exportText()

        val scheduler = RecordingReminderScheduler()
        val target = newModule(scheduler)
        target.fill()
        val replacedReminders = target.tasks.openTasksWithReminder().map { it.id }.toSet()
        scheduler.cancelled.clear()
        target.importText(text)

        assertEquals(source.snapshot(), target.snapshot())
        assertEquals(replacedReminders, scheduler.cancelled.toSet())
        assertEquals(1, scheduler.rescheduleAllCalls)
    }

    @Test
    fun `a file with unknown extra fields imports`() = runBlocking {
        val text = file(
            extra = """"exportedBy": "a later version", "themes": [1, 2],""",
            lists = """[{"id": 1, "name": "Inbox", "position": 0, "isInbox": true, "colour": "yellow"}]""",
            tasks = """[{"id": 7, "title": "Hello", "listId": 1, "day": "2026-12-20", "reminderTime": "07:30",
                "repeatRule": null, "createdAt": "2026-12-19T09:00:00Z", "completedAt": null, "priority": 3}]""",
            steps = """[{"id": 9, "taskId": 7, "title": "Wave", "done": true, "position": 0, "emoji": "x"}]""",
        )
        val target = newModule()
        assertEquals(BackupSummary(lists = 1, tasks = 1, steps = 1, reminders = 1), target.importText(text))
        val task = target.tasks.getTask(7)!!
        assertEquals("Hello", task.title)
        assertEquals(LocalDate.of(2026, 12, 20), task.day)
        assertEquals(LocalTime.of(7, 30), task.reminderTime)
        assertEquals(listOf(Step(9, 7, "Wave", done = true, position = 0)), target.tasks.observeTask(7).first()!!.steps)
    }

    @Test
    fun `bad files are rejected with a plain message and change nothing`() = runBlocking {
        val inbox = """{"id": 1, "name": "Inbox", "position": 0, "isInbox": true}"""
        fun task(fields: String) =
            """[{"id": 7, "title": "Hello", "listId": 1, "createdAt": "2026-12-19T09:00:00Z" $fields}]"""

        val badFiles = mapOf(
            "empty" to "",
            "not JSON" to "this is a shopping list",
            "a JSON array" to "[1, 2, 3]",
            "no marker" to file(format = null),
            "wrong marker" to file(format = "\"other-app-backup\""),
            "newer schema" to file(version = "3"),
            "no schema version" to file(version = null),
            "text schema version" to file(version = "\"1\""),
            "no Inbox" to file(lists = """[{"id": 2, "name": "Work", "position": 1, "isInbox": false}]"""),
            "Inbox with the wrong id" to file(lists = """[{"id": 5, "name": "Inbox", "position": 0, "isInbox": true}]"""),
            "two lists with one id" to file(lists = "[$inbox, $inbox]"),
            "task in a missing list" to file(tasks = """[{"id": 7, "title": "Hello", "listId": 3, "createdAt": "2026-12-19T09:00:00Z"}]"""),
            "step of a missing task" to file(steps = """[{"id": 9, "taskId": 70, "title": "Wave", "position": 0}]"""),
            "unreadable repeat rule" to file(tasks = task(""", "day": "2026-12-19", "repeatRule": "FORTNIGHTLY"""")),
            "unreadable day" to file(tasks = task(""", "day": "19/12/2026"""")),
            "unreadable time" to file(tasks = task(""", "day": "2026-12-19", "reminderTime": "7pm"""")),
            "unreadable instant" to file(tasks = """[{"id": 7, "title": "Hello", "listId": 1, "createdAt": "yesterday"}]"""),
            "blank title" to file(tasks = """[{"id": 7, "title": "  ", "listId": 1, "createdAt": "2026-12-19T09:00:00Z"}]"""),
            "missing title" to file(tasks = """[{"id": 7, "listId": 1, "createdAt": "2026-12-19T09:00:00Z"}]"""),
            "number where text belongs" to file(tasks = """[{"id": 7, "title": 5, "listId": 1, "createdAt": 0}]"""),
            "two preset times" to file(presets = """["07:00", "19:00"]"""),
            "no lists" to file(lists = null),
            "task with a null list in version 1" to
                file(tasks = """[{"id": 7, "title": "Hello", "listId": null, "createdAt": "2026-12-19T09:00:00Z"}]"""),
            "two lists with one id, one of them Home" to
                file(lists = """[$inbox, {"id": 2, "name": "Home", "position": 1, "isInbox": false},
                    {"id": 2, "name": "Work", "position": 2, "isInbox": false}]"""),
        ) + badVersion2Files()

        val scheduler = RecordingReminderScheduler()
        val target = newModule(scheduler)
        target.fill()
        val before = target.snapshot()
        scheduler.cancelled.clear()

        for ((name, text) in badFiles) {
            try {
                target.importText(text)
                fail("$name was accepted")
            } catch (e: BackupException) {
                val message = e.message.orEmpty()
                assertTrue("$name: $message", message.startsWith("This ") && message.endsWith("."))
            }
            assertEquals(name, before, target.snapshot())
        }
        assertEquals(0, scheduler.rescheduleAllCalls)
        assertTrue(scheduler.cancelled.isEmpty())
    }

    private fun badVersion2Files(): Map<String, String> {
        val good = file2()
        fun task(fields: String) = file2(
            tasks = """[{"id": 7, "title": "Hello", "createdAt": "2026-12-19T09:00:00Z", "day": "2026-12-19", $fields}]""",
        )
        fun steps(vararg steps: String) = file2(
            tasks = """[{"id": 7, "title": "A", "listId": 1, "createdAt": "2026-12-19T09:00:00Z"},
                {"id": 8, "title": "B", "listId": 1, "createdAt": "2026-12-19T09:00:00Z"}]""",
            steps = steps.joinToString(prefix = "[", postfix = "]"),
        )
        fun step(id: Int, taskId: Int, parentId: Int?) =
            """{"id": $id, "taskId": $taskId, "title": "Step", "position": 0, "parentId": $parentId}"""

        return mapOf(
            "version 2 without Home" to file2(lists = """[{"id": 2, "name": "Home", "position": 0, "colour": 0}]"""),
            "unknown colour" to file2(lists = """[{"id": 1, "name": "Home", "position": 0, "colour": 8}]"""),
            "no colour" to file2(lists = """[{"id": 1, "name": "Home", "position": 0}]"""),
            "no clean-up setting" to good.replace("\"deleteFinishedAfter\"", "\"other\""),
            "unknown clean-up setting" to good.replace("90_DAYS", "5_DAYS"),
            "no sound setting" to good.replace("\"finishSound\"", "\"other\""),
            "task that does not say its list" to task(""""notes": """""),
            "repeat limit of no days" to
                task(""""listId": 1, "repeatRule": "DAILY", "repeatLimit": {"firstDay": "2026-12-19", "days": 0}"""),
            "repeat limit without a first day" to task(""""listId": 1, "repeatRule": "DAILY", "repeatLimit": {"days": 3}"""),
            "step under a missing step" to steps(step(1, 7, 99)),
            "step under itself" to steps(step(1, 7, 1)),
            "step under another task's step" to steps(step(1, 7, null), step(2, 8, 1)),
            "steps three levels deep" to steps(step(1, 7, null), step(2, 7, 1), step(3, 7, 2)),
        )
    }

    @Test
    fun `the version 2 test file is a good one`() = runBlocking {
        assertEquals(BackupSummary(lists = 1, tasks = 0, steps = 0), newModule().importText(file2()))
    }

    @Test
    fun `a newer backup says to update the app`() = runBlocking {
        try {
            newModule().importText(file(version = "3"))
            fail("accepted")
        } catch (e: BackupException) {
            assertEquals("This backup was made by a newer version of Todoloo. Update the app, then import it again.", e.message)
        }
    }

    private suspend fun DataModule.inspectText(text: String): BackupSummary =
        backup.inspect(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))

    private suspend fun DataModule.inspectMessage(text: String): String = try {
        inspectText(text)
        fail("accepted")
        ""
    } catch (e: BackupException) {
        e.message.orEmpty()
    }

    @Test
    fun `inspect tells what a good file holds and changes nothing`() = runBlocking {
        val source = newModule()
        source.fill()
        val text = source.exportText()
        val original = source.snapshot()

        val scheduler = RecordingReminderScheduler()
        val target = newModule(scheduler)
        target.tasks.add(NewTask("Already here", day = today, reminderTime = LocalTime.of(18, 0)))
        val before = target.snapshot()
        scheduler.synced.clear()
        scheduler.cancelled.clear()

        val summary = target.inspectText(text)

        val reminders = original.tasks.count { !it.isDone && it.day != null && it.reminderTime != null }
        assertTrue("the sample has reminders to count", reminders > 0)
        assertEquals(BackupSummary(original.lists.size, original.tasks.size, original.steps.size, reminders), summary)
        assertEquals("nothing written", before, target.snapshot())
        assertTrue("no reminder touched", scheduler.synced.isEmpty() && scheduler.cancelled.isEmpty())
        assertEquals(0, scheduler.rescheduleAllCalls)

        assertEquals("export, inspect and import agree", summary, source.backup.exportTo(ByteArrayOutputStream()))
        assertEquals(summary, target.importText(text))
    }

    @Test
    fun `inspect refuses bad files with the same words as import`() = runBlocking {
        val module = newModule()
        val good = module.exportText()
        val truncated = good.substring(0, good.length / 2)
        val dangling = file(tasks = """[{"id": 7, "title": "Hello", "listId": 3, "createdAt": "2026-12-19T09:00:00Z"}]""")

        assertEquals("This backup file is damaged and cannot be read.", module.inspectMessage(truncated))
        assertEquals("This file is not a Todoloo backup.", module.inspectMessage("""{"name": "a shopping list", "items": [1, 2]}"""))
        assertEquals("This backup is damaged: a task belongs to a list that is not in the file.", module.inspectMessage(dangling))
        assertEquals(
            "This backup was made by a newer version of Todoloo. Update the app, then import it again.",
            module.inspectMessage(file(version = "3")),
        )
        for (text in listOf(truncated, dangling)) {
            val imported = try {
                module.importText(text)
                "accepted"
            } catch (e: BackupException) {
                e.message
            }
            assertEquals(module.inspectMessage(text), imported)
        }
    }

    @Test
    fun `a truncated backup is called damaged, not something else`() = runBlocking {
        val text = newModule().exportText()
        try {
            newModule().importText(text.dropLast(40))
            fail("accepted")
        } catch (e: BackupException) {
            assertEquals("This backup file is damaged and cannot be read.", e.message)
        }
    }

    @Test
    fun `the suggested file name carries the date`() {
        assertEquals("todoloo-backup-2026-12-19.json", newModule().backup.suggestedFileName(today))
    }

    /** A version 2 backup file. Defaults make a valid file holding only Home. */
    private fun file2(
        lists: String = """[{"id": 1, "name": "Home", "position": 0, "colour": 0}]""",
        tasks: String = "[]",
        steps: String = "[]",
    ): String = file(
        version = "2",
        lists = lists,
        tasks = tasks,
        steps = steps,
        extra = """"deleteFinishedAfter": "90_DAYS", "finishSound": true,""",
    )

    /**
     * A version 1 backup file built from parts. A null part is left out. Defaults make a
     * valid file holding only the Inbox.
     */
    private fun file(
        format: String? = "\"todoloo-backup\"",
        version: String? = "1",
        presets: String? = """["07:00", "14:55", "19:00"]""",
        lists: String? = """[{"id": 1, "name": "Inbox", "position": 0, "isInbox": true}]""",
        tasks: String? = "[]",
        steps: String? = "[]",
        extra: String = "",
    ): String {
        val parts = listOfNotNull(
            format?.let { "\"format\": $it" },
            version?.let { "\"schemaVersion\": $it" },
            presets?.let { "\"presetTimes\": $it" },
            lists?.let { "\"lists\": $it" },
            tasks?.let { "\"tasks\": $it" },
            steps?.let { "\"steps\": $it" },
        )
        val text = "{ $extra ${parts.joinToString(", ")} }"
        check(Json.parseToJsonElement(text) is JsonObject) { "test file is not an object" }
        return text
    }
}
