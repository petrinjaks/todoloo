package app.todoloo.ui.settings

import app.todoloo.AppContainer
import app.todoloo.domain.BackupException
import app.todoloo.domain.BackupService
import app.todoloo.domain.BackupSummary
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.ReminderStatus
import app.todoloo.domain.Task
import app.todoloo.domain.TaskDetail
import app.todoloo.fake.FixedReminderHealth
import app.todoloo.fake.InMemoryAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var memory: InMemoryAppContainer
    private lateinit var backup: FakeBackup
    private lateinit var container: AppContainer

    /** Writes a fixed text, reads anything back, or fails as told. */
    private class FakeBackup : BackupService {
        var failWith: Exception? = null
        var imported: String? = null
        var inspected: String? = null
        var summary = BackupSummary(lists = 1, tasks = 1, steps = 0)

        override suspend fun inspect(input: InputStream): BackupSummary {
            failWith?.let { throw it }
            inspected = input.readBytes().decodeToString()
            return summary
        }

        override suspend fun exportTo(output: OutputStream): BackupSummary {
            failWith?.let { throw it }
            output.write("backup".toByteArray())
            return BackupSummary(lists = 4, tasks = 12, steps = 1)
        }

        override suspend fun importFrom(input: InputStream): BackupSummary {
            failWith?.let { throw it }
            imported = input.readBytes().decodeToString()
            return summary
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        memory = InMemoryAppContainer.preview()
        backup = FakeBackup()
        container = object : AppContainer by memory {
            override val backup: BackupService = this@SettingsViewModelTest.backup
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun test(body: suspend TestScope.() -> Unit) = runTest(dispatcher) { body() }

    private fun vm() = SettingsViewModel(container, io = dispatcher)

    @Test
    fun `finished tasks are kept 90 days until something else is chosen, and choosing deletes nothing yet`() = runTest(dispatcher) {
        val vm = SettingsViewModel(container, dispatcher)
        assertEquals(DeleteFinishedAfter.DAYS_90, vm.state.value.deleteFinishedAfter)
        val finished = memory.clock.instant().minus(Duration.ofDays(1_000))
        memory.tasks.restore(
            TaskDetail(Task(77, "Very old", day = memory.today.today.value, createdAt = finished, completedAt = finished), steps = emptyList()),
        )
        val before = memory.store.state.value.tasks
        for (choice in DeleteFinishedAfter.entries) {
            vm.setDeleteFinishedAfter(choice)
            assertEquals(choice, vm.state.value.deleteFinishedAfter)
        }
        assertEquals(before, memory.store.state.value.tasks)
    }

    @Test
    fun `the finish sound is on until it is switched off, and follows what is stored`() = runTest(dispatcher) {
        val vm = SettingsViewModel(container, dispatcher)
        assertEquals(true, vm.state.value.finishSound)
        vm.setFinishSound(false)
        assertEquals(false, vm.state.value.finishSound)
        assertFalse(memory.store.state.value.finishSound)
        // As after an import.
        memory.settings.setFinishSound(true)
        assertEquals(true, vm.state.value.finishSound)
    }

    @Test
    fun `the three preset times are listed and can be changed`() = test {
        val vm = vm()
        assertEquals(listOf("07:00", "14:55", "19:00"), vm.state.value.presets.map { it.label })
        vm.setPreset(1, LocalTime.of(15, 30))
        assertEquals(listOf("07:00", "15:30", "19:00"), vm.state.value.presets.map { it.label })
        assertEquals(LocalTime.of(15, 30), memory.store.state.value.presetTimes[1])
    }

    @Test
    fun `all is well is one line, and each problem is its own line, re-read on resume`() = test {
        val vm = vm()
        assertTrue(vm.state.value.problems.isEmpty())
        assertEquals("Reminders can fire on time.", vm.state.value.allWellLine)

        (memory.reminderHealth as FixedReminderHealth).current =
            ReminderStatus(notificationsAllowed = false, exactAlarmsAllowed = false, batteryUnrestricted = false)
        assertTrue("not read again until asked", vm.state.value.problems.isEmpty())
        vm.refreshStatus()
        assertEquals(
            listOf(ReminderProblem.Notifications, ReminderProblem.ExactAlarms, ReminderProblem.Battery),
            vm.state.value.problems,
        )

        (memory.reminderHealth as FixedReminderHealth).current =
            ReminderStatus(notificationsAllowed = true, exactAlarmsAllowed = true, batteryUnrestricted = false)
        vm.refreshStatus()
        assertEquals(listOf(ReminderProblem.Battery), vm.state.value.problems)
    }

    @Test
    fun `the backup file is named after today`() = test {
        assertEquals("todoloo-backup-2026-12-19.json", vm().suggestedFileName())
    }

    @Test
    fun `export writes the file, closes it and says what was written`() = test {
        val vm = vm()
        var closed = false
        val out = object : ByteArrayOutputStream() {
            override fun close() {
                closed = true
            }
        }
        vm.export { out }
        assertEquals("backup", out.toString())
        assertTrue(closed)
        assertEquals("Backup saved: 4 lists, 12 tasks and 1 subtask.", vm.state.value.backup?.text)
        assertFalse(vm.state.value.backup!!.busy)
    }

    @Test
    fun `import reads the file and says what was restored`() = test {
        val vm = vm()
        vm.import { ByteArrayInputStream("my backup".toByteArray()) }
        assertEquals("my backup", backup.imported)
        assertEquals("Backup restored: 1 list, 1 task and 0 subtasks.", vm.state.value.backup?.text)
    }

    @Test
    fun `a backup error is shown in its own words`() = test {
        val vm = vm()
        backup.failWith = BackupException("This file is not a Todoloo backup.")
        vm.import { ByteArrayInputStream(ByteArray(0)) }
        assertEquals("This file is not a Todoloo backup.", vm.state.value.backup?.text)
    }

    @Test
    fun `a picked file is checked first, and a good one is asked about with its numbers`() = test {
        val vm = vm()
        backup.summary = BackupSummary(lists = 4, tasks = 34, steps = 8)
        var bad = false
        vm.checkImport(open = { ByteArrayInputStream("my backup".toByteArray()) }, onBad = { bad = true })
        assertEquals("my backup", backup.inspected)
        assertNull("nothing replaced yet", backup.imported)
        assertFalse(bad)
        val question = vm.state.value.importQuestion!!
        assertEquals("Replace everything with this backup?", question.title)
        assertEquals(
            "It holds 34 tasks in 4 lists. Every task, list and subtask now in the app is replaced. This cannot be undone.",
            question.message,
        )

        vm.import { ByteArrayInputStream("my backup".toByteArray()) }
        assertNull(vm.state.value.importQuestion)
        assertEquals("my backup", backup.imported)
    }

    @Test
    fun `the import question uses singular words for one`() {
        assertEquals(
            "It holds 1 task in 1 list. Every task, list and subtask now in the app is replaced. This cannot be undone.",
            SettingsUiState.importQuestion(BackupSummary(lists = 1, tasks = 1, steps = 0)).message,
        )
    }

    @Test
    fun `a bad file says so at once and asks nothing`() = test {
        val vm = vm()
        backup.failWith = BackupException("This backup file is damaged and cannot be read.")
        var bad = false
        vm.checkImport(open = { ByteArrayInputStream(ByteArray(0)) }, onBad = { bad = true })
        assertTrue(bad)
        assertNull(vm.state.value.importQuestion)
        assertEquals("This backup file is damaged and cannot be read.", vm.state.value.backup?.text)
        assertNull(backup.imported)
    }

    @Test
    fun `saying no to the question changes nothing`() = test {
        val vm = vm()
        vm.checkImport(open = { ByteArrayInputStream("x".toByteArray()) }, onBad = {})
        vm.cancelImport()
        assertNull(vm.state.value.importQuestion)
        assertNull(backup.imported)
    }

    @Test
    fun `restoring reminders while notifications are off asks for them once`() = test {
        val vm = vm()
        (memory.reminderHealth as FixedReminderHealth).current =
            ReminderStatus(notificationsAllowed = false, exactAlarmsAllowed = true, batteryUnrestricted = true)
        backup.summary = BackupSummary(lists = 1, tasks = 3, steps = 0, reminders = 2)
        vm.import { ByteArrayInputStream("x".toByteArray()) }
        assertTrue(vm.state.value.askForNotifications)
        vm.notificationsAsked()
        assertFalse(vm.state.value.askForNotifications)
    }

    @Test
    fun `restoring without reminders, or with notifications on, asks nothing`() = test {
        val vm = vm()
        backup.summary = BackupSummary(lists = 1, tasks = 3, steps = 0, reminders = 2)
        vm.import { ByteArrayInputStream("x".toByteArray()) }
        assertFalse("notifications are allowed", vm.state.value.askForNotifications)

        (memory.reminderHealth as FixedReminderHealth).current =
            ReminderStatus(notificationsAllowed = false, exactAlarmsAllowed = true, batteryUnrestricted = true)
        backup.summary = BackupSummary(lists = 1, tasks = 3, steps = 0, reminders = 0)
        vm.import { ByteArrayInputStream("x".toByteArray()) }
        assertFalse("no reminders in the backup", vm.state.value.askForNotifications)
    }

    @Test
    fun `the backup message goes when the owner leaves Settings`() = test {
        val vm = vm()
        vm.export { ByteArrayOutputStream() }
        assertNotNull(vm.state.value.backup)
        vm.forgetBackupNote()
        assertNull(vm.state.value.backup)
    }

    @Test
    fun `a file that cannot be opened or written says so`() = test {
        val vm = vm()
        vm.import { null }
        assertEquals("That file could not be read.", vm.state.value.backup?.text)
        backup.failWith = IOException("disk full")
        vm.export { ByteArrayOutputStream() }
        assertEquals("The backup could not be saved to that file.", vm.state.value.backup?.text)
    }
}
