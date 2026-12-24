package app.todoloo.ui.detail

import androidx.lifecycle.SavedStateHandle
import app.todoloo.AppContainer
import app.todoloo.domain.RepeatKind
import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.StepPlace
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRepository
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.RecordingReminderScheduler
import app.todoloo.fake.SampleData
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.StepUi
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
class TaskDetailViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val saturday: LocalDate = SampleData.REFERENCE_DAY
    private lateinit var container: InMemoryAppContainer

    /** "Find the bike pump": no list, no day. */
    private val noDayTask = 21L

    /** "Pick up parcel": Home, carried over from Friday. */
    private val carried = 12L

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        container = InMemoryAppContainer.preview()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun test(body: suspend TestScope.() -> Unit) = runTest(dispatcher) { body() }

    /** The sheet's view model with the sheet collecting its state, as when it is open. */
    private fun TestScope.vm(id: Long = SampleData.RENEW_PASSPORT, saved: SavedStateHandle = SavedStateHandle()) =
        TaskDetailViewModel(container, id, saved).also { vm -> backgroundScope.launch { vm.state.collect {} } }

    /** Long enough for typed text to be saved. */
    private fun TestScope.pauseTyping() = advanceTimeBy(501)

    private fun task(id: Long): Task = container.store.state.value.tasks.single { it.id == id }

    private fun TaskDetailViewModel.tapDay(label: String) =
        chooseDay(state.value.dayChips.single { it.label == label }.option)

    private fun TaskDetailViewModel.tapTime(label: String) =
        chooseTime(state.value.timeChips.single { it.label == label }.option)

    private fun TaskDetailUiState.selectedDay() = dayChips.single { it.selected }.label

    private fun TaskDetailUiState.selectedTime() = timeChips.single { it.selected }

    @Test
    fun `the sheet shows the sample task as drawn`() = test {
        val state = vm().state.value
        assertTrue(state.loaded)
        assertEquals("Renew passport", state.title)
        assertEquals(listOf("Today", "Tomorrow", "Mon 21", "Tue 22", "Sat 26", "Pick a day", "No day"), state.dayChips.map { it.label })
        assertEquals("Today", state.selectedDay())
        assertEquals(listOf("No reminder", "07:00", "14:55", "19:00", "Pick a time"), state.timeChips.map { it.label })
        assertEquals("No reminder", state.selectedTime().label)
        assertEquals(
            listOf("Never", "Daily", "Daily for N days", "Weekdays", "Weekly", "Monthly", "Yearly", "Every N days"),
            state.repeatChips.map { it.label },
        )
        assertEquals("Never", state.repeatChips.single { it.selected }.label)
        assertEquals(listOf("Home", "Work", "Admin", "No list"), state.listChips.map { it.label })
        assertEquals("Admin", state.listChips.single { it.selected }.label)
        assertEquals(listOf(true, true, false, false), state.steps.map { it.done })
        assertEquals("Old passport expires in March.", state.notes)
    }

    @Test
    fun `the title is saved as typed, but never blank`() = test {
        val vm = vm()
        vm.setTitle("Renew passport now ")
        pauseTyping()
        assertEquals("Renew passport now", task(SampleData.RENEW_PASSPORT).title)
        vm.setTitle("   ")
        pauseTyping()
        assertEquals("Renew passport now", task(SampleData.RENEW_PASSPORT).title)
    }

    @Test
    fun `typed text is saved once, when the typing pauses`() = test {
        val vm = vm()
        val writes = (container.reminders as RecordingReminderScheduler).synced
        writes.clear()
        for (end in 1.."Photos".length) {
            vm.setNotes("Photos".take(end))
            vm.renameStep(102L, "Pay it".take(end))
            advanceTimeBy(400)
        }
        assertEquals("nothing is written while typing", emptyList<Task>(), writes)
        assertEquals("Pay the fee", vm.state.value.steps.single { it.id == 102L }.title)

        advanceTimeBy(101)
        assertEquals(listOf("Photos"), writes.map { it.notes })
        assertEquals("Pay it", vm.state.value.steps.single { it.id == 102L }.title)
    }

    @Test
    fun `typed text is saved before any other change, and when the sheet closes`() = test {
        val vm = vm()
        vm.renameStep(102L, "Pay it")
        vm.setNotes("Photos")
        vm.setStepDone(102L, done = true)
        assertEquals("Photos", vm.state.value.notes)
        assertEquals(StepUi(102L, "Pay it", done = true), vm.state.value.steps.single { it.id == 102L })

        vm.setTitle("Renew it")
        assertEquals("Renew it", vm.calendarEvent()!!.title)
        vm.setTitle("Renew it now")
        vm.sheetClosed()
        assertEquals("Renew it now", task(SampleData.RENEW_PASSPORT).title)
        vm.setTitle("Renew it tomorrow")
        vm.deleteTask()
        container.undo.undo()
        assertEquals("Renew it tomorrow", task(SampleData.RENEW_PASSPORT).title)
    }

    @Test
    fun `a day chip moves the task, keeping its reminder`() = test {
        val vm = vm(10L)
        vm.tapDay("Tomorrow")
        assertEquals(saturday.plusDays(1), task(10L).day)
        assertEquals(LocalTime.of(14, 0), task(10L).reminderTime)
        assertEquals("Tomorrow", vm.state.value.selectedDay())
    }

    @Test
    fun `a picked day is shown as a selected chip, and so is a carried-over task's past day`() = test {
        val vm = vm()
        vm.pickDay(saturday.plusDays(10))
        val chip = vm.state.value.dayChips.single { it.selected }
        assertEquals("29 Dec", chip.label)
        assertEquals(DayOption.Pick, chip.option)

        assertEquals("Yesterday", vm(carried).state.value.selectedDay())
    }

    @Test
    fun `No day clears the reminder and the repeat at once`() = test {
        val vm = vm(10L)
        vm.chooseRepeat(RepeatKind.DAILY)
        vm.chooseDay(DayOption.NoDay)
        val t = task(10L)
        assertNull(t.day)
        assertNull(t.reminderTime)
        assertNull(t.repeatRule)
        val state = vm.state.value
        assertEquals("No day", state.selectedDay())
        assertEquals("No reminder", state.selectedTime().label)
        assertEquals("Never", state.repeatChips.single { it.selected }.label)
    }

    @Test
    fun `a reminder on a task without a day sets the day to today`() = test {
        val vm = vm(noDayTask)
        vm.tapTime("07:00")
        assertEquals(saturday, task(noDayTask).day)
        assertEquals(LocalTime.of(7, 0), task(noDayTask).reminderTime)
        assertEquals("Today", vm.state.value.selectedDay())
    }

    @Test
    fun `a picked time is shown as a selected chip with the dot while it is ahead`() = test {
        val vm = vm()
        vm.pickTime(LocalTime.of(16, 35))
        val chip = vm.state.value.selectedTime()
        assertEquals("16:35", chip.label)
        assertEquals(TimeOption.Pick, chip.option)
        assertTrue(chip.dot)

        vm.chooseTime(TimeOption.None)
        assertNull(task(SampleData.RENEW_PASSPORT).reminderTime)
        assertFalse(vm.state.value.timeChips.any { it.dot })
    }

    @Test
    fun `a carried-over task given a time still ahead today moves to today, so it rings`() = test {
        val vm = vm(carried) // it is 10:00
        val asked = mutableListOf<LocalTime>()
        backgroundScope.launch { vm.reminderSet.collect { asked += it } }
        vm.tapTime("19:00")
        assertEquals(saturday, task(carried).day)
        val chip = vm.state.value.selectedTime()
        assertEquals("19:00", chip.label)
        assertTrue(chip.dot)
        assertNull(vm.state.value.passedLine)
        assertEquals("permission is asked for a reminder that rings", listOf(LocalTime.of(19, 0)), asked)
    }

    @Test
    fun `a carried-over task given a time already past stays on its day and says it will not ring`() = test {
        val vm = vm(carried)
        val asked = mutableListOf<LocalTime>()
        backgroundScope.launch { vm.reminderSet.collect { asked += it } }
        vm.tapTime("07:00")
        assertEquals(saturday.minusDays(1), task(carried).day)
        assertFalse(vm.state.value.selectedTime().dot)
        assertEquals("That time has already passed, so no reminder will ring.", vm.state.value.passedLine)
        assertTrue("no permission asked for a reminder that cannot ring", asked.isEmpty())
    }

    @Test
    fun `a time already past today on today's task says it will not ring`() = test {
        val vm = vm() // Renew passport, today, it is 10:00
        vm.tapTime("07:00")
        assertEquals(saturday, task(SampleData.RENEW_PASSPORT).day)
        assertEquals("That time has already passed, so no reminder will ring.", vm.state.value.passedLine)

        vm.tapDay("Tomorrow")
        assertNull("picking a day where it rings answers again", vm.state.value.passedLine)
        vm.tapDay("Today")
        assertEquals("a picked day can leave it in the past too", Words.REMINDER_PASSED, vm.state.value.passedLine)
        vm.tapTime("No reminder")
        assertNull(vm.state.value.passedLine)
    }

    @Test
    fun `an old reminder that has rung shows no line when the sheet opens`() = test {
        container.tasks.update(task(SampleData.RENEW_PASSPORT).copy(reminderTime = LocalTime.of(7, 0)))
        assertNull(vm().state.value.passedLine)
    }

    @Test
    fun `the line goes when the sheet closes`() = test {
        val vm = vm()
        vm.tapTime("07:00")
        vm.sheetClosed()
        assertNull(vm.state.value.passedLine)
    }

    @Test
    fun `nothing typed is lost when the sheet stops collecting`() = test {
        val vm = TaskDetailViewModel(container, SampleData.RENEW_PASSPORT)
        val shown = backgroundScope.launch { vm.state.collect {} }
        vm.setNotes("Written just before closing")
        vm.sheetClosed()
        shown.cancel()
        advanceTimeBy(5_100)
        assertEquals("Written just before closing", task(SampleData.RENEW_PASSPORT).notes)
        assertFalse("the stale state is not kept", vm.state.value.loaded)
    }

    @Test
    fun `a repeat on a task without a day sets the day to today and anchors the rule there`() = test {
        val vm = vm(noDayTask)
        vm.chooseRepeat(RepeatKind.WEEKLY)
        assertEquals(saturday, task(noDayTask).day)
        assertEquals(RepeatRule.Weekly(DayOfWeek.SATURDAY), task(noDayTask).repeatRule)
        assertEquals("Weekly", vm.state.value.repeatChips.single { it.selected }.label)
    }

    @Test
    fun `changing the day later does not re-anchor the rule`() = test {
        val vm = vm()
        vm.chooseRepeat(RepeatKind.MONTHLY)
        assertEquals(RepeatRule.Monthly(19), task(SampleData.RENEW_PASSPORT).repeatRule)
        vm.pickDay(saturday.plusDays(5))
        assertEquals(RepeatRule.Monthly(19), task(SampleData.RENEW_PASSPORT).repeatRule)
        vm.chooseRepeat(RepeatKind.MONTHLY)
        assertEquals("choosing the same repeat again changes nothing", RepeatRule.Monthly(19), task(SampleData.RENEW_PASSPORT).repeatRule)
    }

    @Test
    fun `every N days has a stepper that stays within its limits`() = test {
        val vm = vm()
        vm.chooseRepeat(RepeatKind.EVERY_N_DAYS)
        assertEquals(RepeatRule.EveryNDays(2), task(SampleData.RENEW_PASSPORT).repeatRule)
        assertEquals(2, vm.state.value.everyDays)
        vm.setEveryDays(3)
        assertEquals(RepeatRule.EveryNDays(3), task(SampleData.RENEW_PASSPORT).repeatRule)
        vm.setEveryDays(0)
        assertEquals(RepeatRule.EveryNDays(1), task(SampleData.RENEW_PASSPORT).repeatRule)
        assertEquals(1, vm.state.value.everyDays)
        assertEquals(listOf("Every day", "Every 2 days"), listOf(1, 2).map(TaskDetailUiState::everyDaysLabel))
        vm.chooseRepeat(RepeatKind.NEVER)
        assertNull(task(SampleData.RENEW_PASSPORT).repeatRule)
        assertNull(vm.state.value.everyDays)
    }

    @Test
    fun `the stepper does nothing unless every N days is chosen`() = test {
        val vm = vm()
        vm.chooseRepeat(RepeatKind.DAILY)
        vm.setEveryDays(5)
        assertEquals(RepeatRule.Daily, task(SampleData.RENEW_PASSPORT).repeatRule)
        assertNull(vm.state.value.everyDays)
    }

    /** The end of the task's repeat, and how the sheet says it. */
    private fun TaskDetailViewModel.limit(): Pair<RepeatLimit, String> =
        state.value.repeatLimit!!.let { it to state.value.limitLabel(it, it.days) }

    @Test
    fun `daily for N days starts at a week that includes the task's day, and has a stepper`() = test {
        val vm = vm()
        vm.chooseRepeat(RepeatKind.DAILY_FOR_N_DAYS)
        assertEquals(RepeatRule.Daily, task(SampleData.RENEW_PASSPORT).repeatRule)
        assertEquals(RepeatLimit(saturday, 7) to "For 7 days, until Fri 25", vm.limit())
        assertEquals("Daily for N days", vm.state.value.repeatChips.single { it.selected }.label)

        vm.setRepeatDays(2)
        assertEquals(RepeatLimit(saturday, 2) to "For 2 days, until tomorrow", vm.limit())
        vm.setRepeatDays(1)
        assertEquals("one day would not repeat", 2, vm.limit().first.days)
        vm.setRepeatDays(1_000)
        assertEquals(RepeatLimit(saturday, 365) to "For 365 days, until 18 Dec 2027", vm.limit())
        vm.chooseRepeat(RepeatKind.DAILY_FOR_N_DAYS)
        assertEquals("choosing it again changes nothing", 365, vm.limit().first.days)
    }

    @Test
    fun `a daily repeat without an end can be chosen before and after one with an end`() = test {
        val vm = vm()
        vm.chooseRepeat(RepeatKind.DAILY)
        assertNull(vm.state.value.repeatLimit)
        vm.setRepeatDays(5)
        assertNull("nothing to set without an end", task(SampleData.RENEW_PASSPORT).repeatLimit)
        vm.chooseRepeat(RepeatKind.DAILY_FOR_N_DAYS)
        assertEquals(7, vm.limit().first.days)
        vm.chooseRepeat(RepeatKind.DAILY)
        assertEquals(RepeatRule.Daily, task(SampleData.RENEW_PASSPORT).repeatRule)
        assertNull(task(SampleData.RENEW_PASSPORT).repeatLimit)
        assertEquals("Daily", vm.state.value.repeatChips.single { it.selected }.label)
    }

    @Test
    fun `daily for N days counts from today on a carried-over task and on one without a day`() = test {
        for (id in listOf(carried, noDayTask)) {
            val vm = vm(id)
            vm.chooseRepeat(RepeatKind.DAILY_FOR_N_DAYS)
            assertEquals(RepeatLimit(saturday, 7), vm.limit().first)
        }
        assertEquals("the task itself stays where it was", saturday.minusDays(1), task(carried).day)
        assertEquals(saturday, task(noDayTask).day)
    }

    @Test
    fun `choosing another day before the run begins moves all of it, later only that occurrence`() = test {
        val vm = vm()
        vm.chooseRepeat(RepeatKind.DAILY_FOR_N_DAYS)
        vm.tapDay("Mon 21")
        assertEquals(RepeatLimit(saturday.plusDays(2), 7) to "For 7 days, until 27 Dec", vm.limit())

        container.tasks.complete(SampleData.RENEW_PASSPORT)
        val second = vm(container.store.state.value.tasks.maxOf { it.id })
        assertEquals(saturday.plusDays(3), task(second.taskId).day)
        second.pickDay(saturday.plusDays(5))
        assertEquals("the last day stays", RepeatLimit(saturday.plusDays(2), 7), second.limit().first)
    }

    @Test
    fun `moving the first occurrence once its day has passed does not make the run longer`() = test {
        val vm = vm()
        val begun = RepeatLimit(saturday.minusDays(1), 7)
        container.tasks.update(
            task(SampleData.RENEW_PASSPORT).copy(day = begun.firstDay, repeatRule = RepeatRule.Daily, repeatLimit = begun),
        )
        vm.tapDay("Today")
        assertEquals(saturday, task(SampleData.RENEW_PASSPORT).day)
        assertEquals(begun, vm.limit().first)
    }

    @Test
    fun `a list chip moves the task to that list`() = test {
        val vm = vm()
        vm.chooseList(TaskList.HOME_ID)
        assertEquals(TaskList.HOME_ID, task(SampleData.RENEW_PASSPORT).listId)
        assertEquals("Home", vm.state.value.listChips.single { it.selected }.label)
    }

    @Test
    fun `No list takes the task out of its list and leaves the rest as it was`() = test {
        val before = task(10L)
        val vm = vm(10L)
        vm.chooseList(vm.state.value.listChips.single { it.label == "No list" }.option)
        assertEquals(before.copy(listId = null), task(10L))
        assertEquals("No list", vm.state.value.listChips.single { it.selected }.label)
    }

    @Test
    fun `steps can be checked, unchecked, added, renamed and deleted`() = test {
        val vm = vm()
        vm.setStepDone(102L, done = true)
        assertTrue(vm.state.value.steps.single { it.id == 102L }.done)
        vm.setStepDone(100L, done = false)
        assertFalse(vm.state.value.steps.single { it.id == 100L }.done)

        assertFalse(vm.addStep("  "))
        assertTrue(vm.addStep("Collect it"))
        assertEquals("Collect it", vm.state.value.steps.last().title)

        vm.renameStep(103L, "Book the appointment online")
        pauseTyping()
        assertEquals("Book the appointment online", vm.state.value.steps.single { it.id == 103L }.title)
        vm.renameStep(103L, " ")
        pauseTyping()
        assertEquals("Book the appointment online", vm.state.value.steps.single { it.id == 103L }.title)

        vm.deleteStep(101L)
        assertFalse(vm.state.value.steps.any { it.id == 101L })
        assertEquals(4, vm.state.value.steps.size)
    }

    /** The steps as listed, those under another step with a dash, and "|" where the one being typed is. */
    private fun TaskDetailViewModel.lines(): List<String> = state.value.run {
        fun line(title: String, nested: Boolean) = if (nested) "- $title" else title
        steps.map { line(it.title, it.nested) }.toMutableList().apply { add(newStepIndex, line("|", newStepParent != null)) }
    }

    @Test
    fun `the next step goes after the one it was asked from, and stays there for the ones after`() = test {
        val vm = vm()
        assertEquals(listOf("Get new photos", "Fill in the form", "Pay the fee", "Book the appointment", "|"), vm.lines())

        vm.typeStepAfter(101L)
        assertEquals(listOf("Get new photos", "Fill in the form", "|", "Pay the fee", "Book the appointment"), vm.lines())
        vm.addStep("Sign it")
        vm.addStep("Copy it")
        assertEquals(
            listOf("Get new photos", "Fill in the form", "Sign it", "Copy it", "|", "Pay the fee", "Book the appointment"),
            vm.lines(),
        )

        vm.typeStepAfter(103L)
        assertEquals("|", vm.lines().last())
        vm.typeStepAfter(100L)
        vm.typeStepLast()
        assertEquals("|", vm.lines().last())
    }

    @Test
    fun `the next step goes right after a step also when one that was just typed is still being stored`() = test {
        val memory = container
        val slow = object : AppContainer by memory {
            override val tasks = object : TaskRepository by memory.tasks {
                override suspend fun addStep(taskId: Long, title: String, place: StepPlace): Long {
                    delay(50)
                    return memory.tasks.addStep(taskId, title, place)
                }
            }
        }
        val vm = TaskDetailViewModel(slow, SampleData.RENEW_PASSPORT)
        backgroundScope.launch { vm.state.collect {} }
        vm.addStep("Collect it")
        vm.typeStepAfter(103L)
        advanceTimeBy(51)
        assertEquals(listOf("Book the appointment", "|", "Collect it"), vm.lines().drop(3))
        vm.addStep("Take the receipt")
        vm.addStep("Sign it")
        advanceTimeBy(200)
        assertEquals(listOf("Book the appointment", "Take the receipt", "Sign it", "|", "Collect it"), vm.lines().drop(3))
    }

    @Test
    fun `the step being typed never shows elsewhere while one before it is being stored and read again`() = test {
        val memory = container
        val slow = object : AppContainer by memory {
            override val tasks = object : TaskRepository by memory.tasks {
                private var reads = 0

                /** The sheet is the first to read and learns of changes late; other reads are at once. */
                override fun observeTask(taskId: Long) =
                    if (reads++ == 0) memory.tasks.observeTask(taskId).onEach { delay(50) } else memory.tasks.observeTask(taskId)
            }
        }
        val vm = TaskDetailViewModel(slow, SampleData.RENEW_PASSPORT)
        val shown = mutableListOf<List<String>>()
        backgroundScope.launch { vm.state.collect { if (it.loaded) shown += vm.lines() } }
        advanceTimeBy(60)
        vm.typeStepAfter(100L)
        advanceTimeBy(60)
        shown.clear()

        vm.addStep("Sign it")
        vm.typeStepAfter(100L)
        advanceTimeBy(200)
        assertEquals(listOf("Get new photos", "|", "Sign it", "Fill in the form"), vm.lines().take(4))
        assertTrue("$shown", shown.all { it.indexOf("|") in 1..2 })
    }

    @Test
    fun `steps can be put under a step, and the next ones there too, until the way back out`() = test {
        val vm = vm()
        vm.typeStepUnder(101L)
        vm.addStep("Find the old number")
        vm.addStep("Sign it")
        assertEquals(
            listOf("Get new photos", "Fill in the form", "- Find the old number", "- Sign it", "- |", "Pay the fee", "Book the appointment"),
            vm.lines(),
        )

        vm.typeStepAfter(vm.state.value.steps.single { it.title == "Find the old number" }.id)
        vm.addStep("Copy it")
        assertEquals(listOf("- Find the old number", "- Copy it", "- |", "- Sign it", "Pay the fee"), vm.lines().subList(2, 7))

        vm.typeStepAfter(101L)
        assertEquals(listOf("- Sign it", "|", "Pay the fee"), vm.lines().subList(4, 7))
    }

    @Test
    fun `ticking a step ticks the ones under it, but never the task`() = test {
        val vm = vm()
        vm.typeStepUnder(102L)
        vm.addStep("Find the card")
        vm.setStepDone(102L, done = true)
        assertTrue(vm.state.value.steps.single { it.title == "Find the card" }.done)
        vm.setStepDone(103L, done = true)
        assertTrue(vm.state.value.steps.all { it.done })
        assertNull(task(SampleData.RENEW_PASSPORT).completedAt)
    }

    @Test
    fun `a step being typed stays where it is when the one after it is deleted`() = test {
        val vm = vm()
        vm.typeStepAfter(100L)
        vm.newStep = "Sign it"
        vm.deleteStep(101L)
        assertEquals(listOf("Get new photos", "|", "Pay the fee", "Book the appointment"), vm.lines())
    }

    @Test
    fun `when the step it was going under is deleted, a step being typed goes last`() = test {
        val vm = vm()
        vm.typeStepUnder(101L)
        vm.newStep = "Sign it"
        vm.deleteStep(101L)
        assertEquals(listOf("Get new photos", "Pay the fee", "Book the appointment", "|"), vm.lines())
        vm.sheetClosed()
        assertEquals(listOf("Get new photos", "Pay the fee", "Book the appointment", "Sign it", "|"), vm.lines())
    }

    @Test
    fun `a step being typed is added where it was when the sheet closes, and the next time it starts last`() = test {
        val vm = vm()
        vm.typeStepUnder(100L)
        vm.newStep = "Passport size"
        vm.sheetClosed()
        assertEquals(listOf("Get new photos", "- Passport size", "Fill in the form", "Pay the fee", "Book the appointment", "|"), vm.lines())
    }

    @Test
    fun `a step being typed is still there, at its place, after Android ended the app`() = test {
        val saved = SavedStateHandle()
        vm(saved = saved).run {
            typeStepAfter(100L)
            newStep = "Buy stam"
        }
        val vm = vm(saved = SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }))
        assertEquals("Buy stam", vm.newStep)
        assertEquals(listOf("Get new photos", "|", "Fill in the form"), vm.lines().take(3))
    }

    @Test
    fun `the calendar event has the step being typed at its place`() = test {
        val vm = vm()
        vm.typeStepUnder(100L)
        vm.newStep = " Passport size "
        assertEquals(
            """
            Old passport expires in March.

            • Get new photos (done)
                – Passport size
            • Fill in the form (done)
            • Pay the fee
            • Book the appointment
            """.trimIndent(),
            vm.calendarEvent()!!.description,
        )
    }

    @Test
    fun `closing the sheet adds a step that was typed but not added, once`() = test {
        val vm = vm()
        val before = vm.state.value.steps.map { it.title }
        vm.newStep = "Collect it"
        assertEquals(before, vm.state.value.steps.map { it.title })

        vm.sheetClosed()
        vm.sheetClosed()

        assertEquals(before + "Collect it", vm.state.value.steps.map { it.title })
    }

    @Test
    fun `a step that was added or left blank is not added again when the sheet closes`() = test {
        val vm = vm()
        val before = vm.state.value.steps.size
        vm.newStep = "Collect it"
        assertTrue(vm.addStep("Collect it"))
        vm.sheetClosed()
        vm.newStep = "  "
        vm.sheetClosed()
        assertEquals(before + 1, vm.state.value.steps.size)
    }

    @Test
    fun `a step still being typed goes with a deleted task`() = test {
        val vm = vm()
        vm.typeStepUnder(100L)
        vm.newStep = "Collect it"
        vm.deleteTask()
        vm.sheetClosed()
        assertTrue(vm.addStep("Too late"))
        assertTrue(vm.state.value.missing)
        assertFalse(container.store.state.value.steps.any { it.taskId == SampleData.RENEW_PASSPORT })

        container.undo.undo()
        assertEquals(listOf("Get new photos", "- Collect it", "Fill in the form", "Pay the fee", "Book the appointment", "|"), vm.lines())
    }

    @Test
    fun `notes are saved as typed`() = test {
        val vm = vm()
        vm.setNotes("Old passport expires in March.\nPhotos at the chemist.")
        pauseTyping()
        assertEquals("Old passport expires in March.\nPhotos at the chemist.", task(SampleData.RENEW_PASSPORT).notes)
        assertEquals("Old passport expires in March.\nPhotos at the chemist.", vm.state.value.notes)
    }

    @Test
    fun `deleting the task removes it and the sheet learns it is gone`() = test {
        val vm = vm()
        vm.deleteTask()
        assertTrue(vm.state.value.missing)
        assertFalse(container.store.state.value.tasks.any { it.id == SampleData.RENEW_PASSPORT })
        assertFalse(container.store.state.value.steps.any { it.taskId == SampleData.RENEW_PASSPORT })
        assertEquals("Deleted: Renew passport", container.undo.bar.value?.message)
    }

    @Test
    fun `a title is one line`() {
        assertEquals("Buy milk and bread", oneLine("Buy milk\nand bread").toString())
        assertEquals("Buy milk", oneLine("Buy milk").toString())
    }
}
