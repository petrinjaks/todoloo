package app.todoloo.ui.day

import androidx.lifecycle.SavedStateHandle
import app.todoloo.domain.NewTask
import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.fake.FixedTodaySource
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.RecordingReminderScheduler
import app.todoloo.fake.SampleData
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalCoroutinesApi::class)
class DayViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val saturday: LocalDate = SampleData.REFERENCE_DAY
    private lateinit var container: InMemoryAppContainer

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

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) = DayViewModel(container, saved)

    /** The day screen showing every list's tasks. */
    private fun viewModelOnAll() = viewModel().also { it.showList(null) }

    /** A tap on the list key that TalkBack reads as [spoken]. */
    private fun DayViewModel.tapList(spoken: String) = showList(state.value.listKeys.single { it.spoken == spoken }.listId)

    /** A tap on the chip with [label] in the list row. */
    private fun DayViewModel.tapListChip(label: String) =
        chooseListOption(quickAddState.value.listChips.single { it.label == label }.option)

    private fun DayViewModel.titles() = state.value.open.map { it.title }

    /** What each list key says, the shown one in brackets. */
    private fun DayViewModel.keys() = state.value.listKeys.map { if (it.selected) "[${it.spoken}]" else it.spoken }

    private fun tasks(): List<Task> = container.store.state.value.tasks

    private fun added(title: String): Task = tasks().single { it.title == title }

    /** A tap on the chip with [label] in the day row. */
    private fun DayViewModel.tapDay(label: String) =
        chooseDayOption(quickAddState.value.dayChips.single { it.label == label }.option)

    /** A tap on the chip with [label] in the reminder row. */
    private fun DayViewModel.tapTime(label: String) =
        chooseTimeOption(quickAddState.value.timeChips.single { it.label == label }.option)

    @Test
    fun `Today on All shows the sample tasks in the repository's order with their meta items`() = test {
        val state = viewModelOnAll().state.value
        assertTrue(state.loaded)
        assertEquals("Saturday", state.weekday)
        assertEquals("19 December", state.date)
        assertEquals("5 open", state.openCount)
        assertEquals(
            listOf("Call the supplier", "Send the revised offer", "Pick up parcel", "Water the plants", "Renew passport"),
            state.open.map { it.title },
        )
        val call = state.open[0]
        assertEquals("Work", call.listName)
        assertEquals("14:00", call.time)
        assertTrue(call.reminderLive)
        assertEquals("from Fri", state.open[2].carriedTag)
        assertEquals("weekly", state.open[3].repeatLabel)
        assertEquals(listOf("Get new photos", "Fill in the form", "Pay the fee", "Book the appointment"), state.open[4].steps.map { it.title })
        assertEquals(listOf(true, true, false, false), state.open[4].steps.map { it.done })
        assertEquals("Done today", state.doneLabel)
        assertEquals(listOf("Book car service"), state.done.map { it.title })
        assertEquals("Home", state.done.single().listName)
        assertEquals(saturday, state.dayKeys.first())
    }

    @Test
    fun `Today opens on Home, and the other lists say how many tasks they have that day`() = test {
        val vm = viewModel()
        val state = vm.state.value
        assertEquals(TaskList.HOME_ID, state.shownList)
        assertEquals("Home", state.listName)
        assertEquals("2 open", state.openCount)
        assertEquals("the carried-over task is included", listOf("Pick up parcel", "Water the plants"), vm.titles())
        assertTrue("a row does not repeat the list's own name", (state.open + state.done).all { it.listName == null })
        assertEquals(listOf("All", "[Home]", "Work, 2 open", "Admin, 1 open"), vm.keys())
        assertEquals(listOf("All", "H", "W", "A"), state.listKeys.map { it.mark })
        assertEquals(listOf(null, 0, 1, 2), state.listKeys.map { it.colour })
    }

    @Test
    fun `a list key shows that list's tasks, open and done`() = test {
        val vm = viewModel()
        vm.tapList("Work, 2 open")
        assertEquals("Work", vm.state.value.listName)
        assertEquals(listOf("Call the supplier", "Send the revised offer"), vm.titles())
        assertTrue("the car service was in Home", vm.state.value.done.isEmpty())
        assertEquals(listOf("All", "Home, 2 open", "[Work]", "Admin, 1 open"), vm.keys())

        vm.tapList("All")
        assertEquals("All", vm.state.value.listName)
        assertEquals(5, vm.titles().size)
        assertEquals(listOf("[All]", "Home, 2 open", "Work, 2 open", "Admin, 1 open"), vm.keys())
    }

    @Test
    fun `the counts are those of the shown day, and leave out finished tasks`() = test {
        val vm = viewModel()
        vm.selectDay(saturday.plusDays(1))
        assertEquals(listOf("All", "[Home]", "Work, 1 open", "Admin"), vm.keys())
        vm.complete(16L)
        assertEquals(listOf("All", "[Home]", "Work", "Admin"), vm.keys())
    }

    @Test
    fun `tasks without a list are counted on All, and seen there`() = test {
        container.tasks.add(NewTask("Oil the bike", listId = null, day = saturday.minusDays(2)))
        val vm = viewModel()
        assertFalse("Oil the bike" in vm.titles())
        assertEquals("All, 1 open without a list", vm.keys().first())

        vm.showList(null)
        assertTrue("Oil the bike" in vm.titles())
        assertEquals("nothing is hidden on All", "[All]", vm.keys().first())
    }

    @Test
    fun `an empty list says so without claiming that the day is empty`() = test {
        val vm = viewModel()
        vm.selectDay(saturday.plusDays(1))
        vm.tapList("Admin")
        assertEquals("Nothing planned in Admin for this day.", vm.state.value.emptyLine)
        vm.showToday()
        vm.complete(14L)
        assertEquals("Nothing to do in Admin today.", vm.state.value.emptyLine)
        vm.selectDay(saturday.plusDays(4))
        assertEquals("Nothing planned for this day.", vm.state.value.emptyLine)
    }

    @Test
    fun `a new task goes to the list being viewed`() = test {
        val vm = viewModel()
        vm.tapList("Work, 2 open")
        assertEquals("Work", vm.quickAddState.value.listChips.single { it.selected }.label)
        vm.setQuickAddText("Draft the budget")
        vm.submitQuickAdd()
        assertEquals(SampleData.WORK, added("Draft the budget").listId)
        assertTrue("Draft the budget" in vm.titles())
        assertNull("it is in view", vm.notice.value)
    }

    @Test
    fun `a new task on All goes to Home, unless another list or none is chosen`() = test {
        val vm = viewModelOnAll()
        assertEquals(listOf("Home", "Work", "Admin", "No list"), vm.quickAddState.value.listChips.map { it.label })
        assertEquals("Home", vm.quickAddState.value.listChips.single { it.selected }.label)
        vm.setQuickAddText("To Home")
        vm.submitQuickAdd()
        vm.setQuickAddText("To Work")
        vm.tapListChip("Work")
        vm.submitQuickAdd()
        vm.setQuickAddText("To none")
        vm.tapListChip("No list")
        vm.submitQuickAdd()

        assertEquals(TaskList.HOME_ID, added("To Home").listId)
        assertEquals(SampleData.WORK, added("To Work").listId)
        assertNull(added("To none").listId)
        assertTrue(vm.titles().containsAll(listOf("To Home", "To Work", "To none")))
        assertNull("All shows them all", vm.notice.value)
    }

    @Test
    fun `a task for another list, day and time takes typing plus one tap each`() = test {
        val vm = viewModel()
        vm.setQuickAddText("Order toner") // typing
        vm.tapDay("Tomorrow") // tap 1
        vm.tapTime("14:55") // tap 2
        vm.tapListChip("Work") // tap 3
        vm.submitQuickAdd() // tap 4: the add key

        val task = added("Order toner")
        assertEquals(SampleData.WORK, task.listId)
        assertEquals(saturday.plusDays(1), task.day)
        assertEquals(LocalTime.of(14, 55), task.reminderTime)
        assertEquals("Added to Work, tomorrow", vm.notice.value)
    }

    @Test
    fun `a task added to a list that is not shown says where it went`() = test {
        val vm = viewModel()
        vm.setQuickAddText("Order toner")
        vm.tapListChip("Work")
        vm.submitQuickAdd()
        assertEquals("Added to Work", vm.notice.value)

        vm.setQuickAddText("Oil the bike")
        vm.tapListChip("No list")
        vm.submitQuickAdd()
        assertEquals("Added to All", vm.notice.value)
    }

    @Test
    fun `after adding or losing focus, the draft is back on the viewed list`() = test {
        val vm = viewModel()
        fun chosen() = vm.quickAddState.value.listChips.single { it.selected }.label
        vm.setQuickAddText("Order toner")
        vm.tapListChip("Work")
        vm.submitQuickAdd()
        assertEquals("Home", chosen())
        vm.tapListChip("No list")
        vm.resetQuickAdd()
        assertEquals("Home", chosen())
        vm.showList(SampleData.ADMIN)
        assertEquals("Admin", chosen())
    }

    @Test
    fun `the shown list stays with the day, survives being recreated, and gives way to Home after a long time away`() = test {
        val saved = SavedStateHandle()
        viewModel(saved).showList(SampleData.WORK)
        val vm = viewModel(saved)
        vm.selectDay(saturday.plusDays(1))
        assertEquals("Work", vm.state.value.listName)

        vm.onAppLeft(1_000_000)
        vm.onAppReturned(1_000_000 + 60_000)
        assertEquals("Work", vm.state.value.listName)
        vm.onAppLeft(2_000_000)
        vm.onAppReturned(2_000_000 + PickedDayRule.AWAY_LIMIT_MILLIS + 1)
        assertEquals("Home", vm.state.value.listName)
        assertEquals("Home", vm.quickAddState.value.listChips.single { it.selected }.label)
    }

    @Test
    fun `when the shown list is deleted, Home is shown and takes the new tasks`() = test {
        val vm = viewModel()
        vm.showList(SampleData.WORK)
        container.lists.delete(SampleData.WORK)
        assertEquals("Home", vm.state.value.listName)
        assertTrue("its tasks moved to Home", "Call the supplier" in vm.titles())
        vm.setQuickAddText("Buy milk")
        vm.submitQuickAdd()
        assertEquals(TaskList.HOME_ID, added("Buy milk").listId)
    }

    @Test
    fun `an opened reminder shows the list its task is in`() = test {
        val vm = viewModel()
        vm.openRequestedDay(saturday, taskId = 10L)
        assertEquals("Work", vm.state.value.listName)
        assertTrue("Call the supplier" in vm.titles())

        val noList = container.tasks.add(NewTask("Oil the bike", listId = null, day = saturday, reminderTime = LocalTime.of(11, 0)))
        vm.openRequestedDay(saturday, taskId = noList)
        assertEquals("All", vm.state.value.listName)
        assertTrue("Oil the bike" in vm.titles())
    }

    @Test
    fun `opening the summary of several reminders shows All`() = test {
        val vm = viewModel()
        vm.openRequestedDay(saturday, taskId = null)
        assertEquals("All", vm.state.value.listName)
        assertEquals("a new task still goes to Home", "Home", vm.quickAddState.value.listChips.single { it.selected }.label)
    }

    @Test
    fun `a new task on Today goes to Home on today with no reminder`() = test {
        val vm = viewModel()
        assertNull(vm.quickAddState.value.time)
        assertEquals(listOf("Today", "Tomorrow", "Mon 21", "Pick a day"), vm.quickAddState.value.dayChips.map { it.label })
        assertTrue(vm.quickAddState.value.dayChips.single { it.label == "Today" }.selected)
        assertTrue(vm.quickAddState.value.timeChips.single { it.label == "No reminder" }.selected)

        vm.tapDay("Today") // A task added here always has a day.
        assertEquals(saturday, vm.quickAddState.value.day)
        vm.setQuickAddText("Buy milk")
        assertTrue(vm.submitQuickAdd())

        val task = added("Buy milk")
        assertEquals(saturday, task.day)
        assertNull(task.reminderTime)
        assertEquals(TaskList.HOME_ID, task.listId)
    }

    @Test
    fun `a new task on another day defaults to that day`() = test {
        val vm = viewModel()
        val tuesday = saturday.plusDays(3)
        vm.selectDay(tuesday)
        assertEquals(tuesday, vm.quickAddState.value.day)
        assertEquals("Tue 22", vm.quickAddState.value.dayChips.single { it.selected }.label)

        vm.setQuickAddText("Buy stamps")
        vm.submitQuickAdd()

        assertEquals(tuesday, added("Buy stamps").day)
        assertNull(added("Buy stamps").reminderTime)
    }

    @Test
    fun `a task for today takes typing plus one tap`() = test {
        val vm = viewModel()
        vm.setQuickAddText("Ring the bank") // typing
        vm.submitQuickAdd() // tap 1: the add key

        assertEquals(saturday, added("Ring the bank").day)
        assertTrue(vm.state.value.open.any { it.title == "Ring the bank" })
    }

    @Test
    fun `a task for tomorrow at 14 55 takes typing plus three taps`() = test {
        val vm = viewModel()
        vm.setQuickAddText("Collect the suit") // typing
        vm.tapDay("Tomorrow") // tap 1
        vm.tapTime("14:55") // tap 2
        vm.submitQuickAdd() // tap 3: the add key

        val task = added("Collect the suit")
        assertEquals(saturday.plusDays(1), task.day)
        assertEquals(LocalTime.of(14, 55), task.reminderTime)
        assertTrue((container.reminders as RecordingReminderScheduler).synced.any { it.id == task.id })
    }

    @Test
    fun `after adding, the input is empty and the draft is back on the viewed day with no reminder`() = test {
        val vm = viewModel()
        vm.setQuickAddText("First")
        vm.tapDay("Tomorrow")
        vm.tapTime("19:00")
        vm.submitQuickAdd()

        val draft = vm.quickAddState.value
        assertEquals("", draft.text)
        assertEquals(saturday, draft.day)
        assertNull(draft.time)

        vm.setQuickAddText("Second")
        vm.submitQuickAdd()
        assertEquals("the next task goes to the day in view", saturday, added("Second").day)
        assertEquals(saturday.plusDays(1), added("First").day)
    }

    @Test
    fun `after adding on another day, the draft goes back to that day`() = test {
        val vm = viewModel()
        val tuesday = saturday.plusDays(3)
        vm.selectDay(tuesday)
        vm.setQuickAddText("Elsewhere")
        vm.tapDay("Tomorrow")
        vm.submitQuickAdd()
        assertEquals(tuesday, vm.quickAddState.value.day)
    }

    @Test
    fun `losing focus puts the draft back on the viewed day and keeps the text`() = test {
        val vm = viewModel()
        vm.setQuickAddText("Half typed")
        vm.tapDay("Tomorrow")
        vm.tapTime("19:00")
        vm.resetQuickAdd()
        assertEquals(saturday, vm.quickAddState.value.day)
        assertNull(vm.quickAddState.value.time)
        assertEquals("Half typed", vm.quickAddState.value.text)
    }

    @Test
    fun `a reminder already past today says it will not ring, and still adds`() = test {
        val vm = viewModel() // 10:00 on Saturday
        vm.setQuickAddText("Too late")
        vm.tapTime("07:00")
        assertEquals("That time has already passed, so no reminder will ring.", vm.quickAddState.value.passedLine)
        assertFalse(vm.quickAddReminderCanRing())

        vm.tapDay("Tomorrow")
        assertNull("tomorrow at 07:00 is ahead", vm.quickAddState.value.passedLine)
        assertTrue(vm.quickAddReminderCanRing())

        vm.tapDay("Today")
        vm.tapTime("14:55")
        assertNull(vm.quickAddState.value.passedLine)
        assertTrue(vm.quickAddReminderCanRing())

        vm.tapTime("07:00")
        assertTrue(vm.submitQuickAdd())
        assertEquals(LocalTime.of(7, 0), added("Too late").reminderTime)
        assertNull("the line goes with the reminder", vm.quickAddState.value.passedLine)
    }

    @Test
    fun `no reminder is no reminder to ring`() = test {
        val vm = viewModel()
        assertFalse(vm.quickAddReminderCanRing())
        assertNull(vm.quickAddState.value.passedLine)
    }

    @Test
    fun `a task added to another day than the one shown says where it went, for three seconds`() = test {
        val vm = viewModel()
        vm.setQuickAddText("Here")
        vm.submitQuickAdd()
        assertNull("a task added to the day in view needs no notice", vm.notice.value)

        vm.setQuickAddText("Later")
        vm.pickQuickAddDay(saturday.plusDays(1))
        vm.submitQuickAdd()
        assertEquals("Added to tomorrow", vm.notice.value)
        advanceTimeBy(2_900)
        assertNotNull(vm.notice.value)
        advanceTimeBy(200)
        assertNull(vm.notice.value)

        vm.setQuickAddText("Much later")
        vm.pickQuickAddDay(saturday.plusDays(10))
        vm.submitQuickAdd()
        assertEquals("Added to 29 Dec", vm.notice.value)
    }

    @Test
    fun `a blank title adds nothing`() = test {
        val vm = viewModel()
        val before = tasks().size
        vm.setQuickAddText("   ")
        assertFalse(vm.submitQuickAdd())
        assertEquals(before, tasks().size)
    }

    @Test
    fun `a picked day and time show on the pick chips`() = test {
        val vm = viewModel()
        vm.pickQuickAddDay(saturday.plusDays(10))
        vm.pickQuickAddTime(LocalTime.of(8, 5))
        val state = vm.quickAddState.value
        assertEquals("29 Dec", state.dayChips.last().label)
        assertTrue(state.dayChips.last().selected)
        assertEquals("08:05", state.timeChips.last().label)
        assertTrue(state.timeChips.last().selected)
        assertEquals(DayOption.Pick, state.dayChips.last().option)
        assertEquals(TimeOption.Pick, state.timeChips.last().option)
    }

    @Test
    fun `finishing a task moves it to Done and undo brings it back`() = test {
        val vm = viewModelOnAll()
        vm.complete(11L)

        assertFalse(vm.state.value.open.any { it.id == 11L })
        assertTrue(vm.state.value.done.any { it.id == 11L && it.done })
        assertEquals("Finished: Send the revised offer", vm.undo.value?.message)

        vm.undo()
        assertNull(vm.undo.value)
        assertTrue(vm.state.value.open.any { it.id == 11L })
        assertFalse(vm.state.value.done.any { it.id == 11L })
    }

    @Test
    fun `the undo bar goes away by itself after five seconds`() = test {
        val vm = viewModel()
        vm.complete(10L)
        assertNotNull(vm.undo.value)
        advanceTimeBy(4_900)
        assertNotNull(vm.undo.value)
        advanceTimeBy(200)
        assertNull(vm.undo.value)
    }

    @Test
    fun `undoing a recurring task removes the occurrence it created`() = test {
        val vm = viewModel()
        val before = tasks().size
        vm.complete(13L) // "Water the plants", weekly
        assertEquals(before + 1, tasks().size)
        vm.undo()
        assertEquals(before, tasks().size)
        assertNull(tasks().single { it.id == 13L }.completedAt)
    }

    @Test
    fun `tapping a finished task's circle reopens it`() = test {
        val vm = viewModel()
        vm.reopen(15L)
        assertTrue(vm.state.value.open.any { it.id == 15L })
        assertTrue(vm.state.value.done.isEmpty())
    }

    @Test
    fun `swiping on Today moves a task to tomorrow, keeping its time`() = test {
        val vm = viewModelOnAll()
        assertEquals("Move to tomorrow", vm.state.value.moveLaterLabel)
        vm.moveLater(10L)
        val moved = tasks().single { it.id == 10L }
        assertEquals(saturday.plusDays(1), moved.day)
        assertEquals(LocalTime.of(14, 0), moved.reminderTime)
        assertFalse(vm.state.value.open.any { it.id == 10L })
    }

    @Test
    fun `swiping a carried-over task on Today moves it to tomorrow`() = test {
        val vm = viewModel()
        vm.moveLater(12L)
        assertEquals(saturday.plusDays(1), tasks().single { it.id == 12L }.day)
    }

    @Test
    fun `swiping on a later day moves a task to the day after that`() = test {
        val vm = viewModel()
        vm.selectDay(saturday.plusDays(1))
        assertEquals("Move to Mon 21", vm.state.value.moveLaterLabel)
        vm.moveLater(16L)
        assertEquals(saturday.plusDays(2), tasks().single { it.id == 16L }.day)

        vm.selectDay(saturday.plusDays(3))
        assertEquals("Move to Wed 23", vm.state.value.moveLaterLabel)
    }

    @Test
    fun `swiping a limited repeat moves the whole run before it begins, and only that day once it has`() = test {
        val vm = viewModel()
        for ((first, expected) in listOf(saturday to saturday.plusDays(1), saturday.minusDays(1) to saturday.minusDays(1))) {
            val task = tasks().single { it.id == 11L }
            container.tasks.update(task.copy(day = first, repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(first, days = 7)))
            vm.moveLater(11L)
            val moved = tasks().single { it.id == 11L }
            assertEquals(saturday.plusDays(1), moved.day)
            assertEquals(RepeatLimit(expected, days = 7), moved.repeatLimit)
        }
    }

    @Test
    fun `undoing a move puts the task back as it was, a limited repeat included`() = test {
        val vm = viewModel()
        val task = tasks().single { it.id == 11L }
        for (first in listOf(saturday, saturday.minusDays(1))) {
            val before = task.copy(
                day = first, reminderTime = LocalTime.of(9, 0), repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(first, days = 7),
            )
            container.tasks.update(before)
            vm.moveLater(11L)
            assertEquals("Moved to tomorrow: Send the revised offer", vm.undo.value?.message)
            vm.undo()
            assertNull(vm.undo.value)
            assertEquals(before, tasks().single { it.id == 11L })
        }
    }

    @Test
    fun `undoing a move keeps what was changed after it`() = test {
        val vm = viewModel()
        val before = tasks().single { it.id == 11L }
        vm.moveLater(11L)
        container.tasks.update(tasks().single { it.id == 11L }.copy(title = "Send the final offer", notes = "By noon"))
        vm.undo()
        assertEquals(before.copy(title = "Send the final offer", notes = "By noon"), tasks().single { it.id == 11L })
    }

    @Test
    fun `a limited repeat chosen after a move keeps its number of days when the move is undone`() = test {
        val vm = viewModel()
        val task = tasks().single { it.id == 11L }
        val begun = task.copy(repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(saturday.minusDays(3), days = 7))
        for (before in listOf(task, begun)) {
            container.tasks.update(before)
            vm.moveLater(11L)
            val sunday = saturday.plusDays(1)
            container.tasks.update(
                tasks().single { it.id == 11L }.copy(repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(sunday, days = 5)),
            )
            vm.undo()
            val after = tasks().single { it.id == 11L }
            assertEquals(saturday, after.day)
            assertEquals(RepeatLimit(saturday, days = 5), after.repeatLimit)
        }
    }

    @Test
    fun `the undo bar of a move on a later day names the day after that one`() = test {
        val vm = viewModel()
        vm.selectDay(saturday.plusDays(1))
        vm.moveLater(16L)
        assertEquals("Moved to Mon 21: Order printer paper", vm.undo.value?.message)
        vm.undo()
        assertEquals(saturday.plusDays(1), tasks().single { it.id == 16L }.day)
    }

    @Test
    fun `deleting a task shows the undo bar, and undo brings it back with its steps`() = test {
        val vm = viewModelOnAll()
        val before = container.store.state.value
        vm.delete(SampleData.RENEW_PASSPORT)
        assertFalse(vm.state.value.open.any { it.id == SampleData.RENEW_PASSPORT })
        assertFalse(container.store.state.value.steps.any { it.taskId == SampleData.RENEW_PASSPORT })
        assertEquals("Deleted: Renew passport", vm.undo.value?.message)

        vm.undo()
        assertNull(vm.undo.value)
        assertEquals(before.tasks.toSet(), tasks().toSet())
        assertEquals(before.steps.toSet(), container.store.state.value.steps.toSet())
        assertEquals(4, vm.state.value.open.single { it.id == SampleData.RENEW_PASSPORT }.steps.size)
    }

    @Test
    fun `ticking every step under a task leaves the task open`() = test {
        val vm = viewModelOnAll()
        fun row() = vm.state.value.open.single { it.id == SampleData.RENEW_PASSPORT }
        row().steps.forEach { vm.setStepDone(it.id, done = true) }
        assertEquals(listOf(true, true, true, true), row().steps.map { it.done })
        vm.setStepDone(row().steps.first().id, done = false)
        assertEquals(listOf(false, true, true, true), row().steps.map { it.done })
    }

    @Test
    fun `deleting a repeating task ends the repeat, and undo restores it`() = test {
        val vm = viewModel()
        val before = tasks()
        vm.delete(13L) // "Water the plants", weekly
        assertTrue("no next occurrence is made", tasks().none { it.title == "Water the plants" })
        vm.undo()
        assertEquals(before.toSet(), tasks().toSet())
    }

    @Test
    fun `a finished task can be deleted, and undo brings it back finished`() = test {
        val vm = viewModel()
        val before = tasks().single { it.id == 15L }
        vm.delete(15L)
        assertTrue(vm.state.value.done.isEmpty())
        vm.undo()
        assertEquals(before, tasks().single { it.id == 15L })
        assertEquals(listOf("Book car service"), vm.state.value.done.map { it.title })
    }

    @Test
    fun `swiping on a past day moves a task to tomorrow, in lower case`() = test {
        val vm = viewModel()
        vm.selectDay(saturday.minusDays(1))
        assertEquals("Move to tomorrow", vm.state.value.moveLaterLabel)
        vm.selectDay(saturday.minusDays(2))
        assertEquals("Move to tomorrow", vm.state.value.moveLaterLabel)
        vm.moveLater(12L) // "Pick up parcel", from Friday
        assertEquals(saturday.plusDays(1), tasks().single { it.id == 12L }.day)
    }

    @Test
    fun `a finish waits for its hold in the view model, drawn finished meanwhile`() = test {
        val vm = viewModelOnAll()
        vm.complete(11L, holdMillis = 380)
        assertEquals(setOf(11L), vm.finishing.value)
        assertEquals("the sound does not wait", 1, container.finishSound.played)
        assertTrue("not yet stored", tasks().single { it.id == 11L }.completedAt == null)
        advanceTimeBy(400)
        assertTrue(tasks().single { it.id == 11L }.completedAt != null)
        assertTrue(vm.finishing.value.isEmpty())
        assertEquals("Finished: Send the revised offer", vm.undo.value?.message)
    }

    @Test
    fun `each task that is ticked off makes a sound, and nothing else does`() = test {
        val vm = viewModelOnAll()
        for (id in listOf(10L, 11L, 12L)) vm.complete(id, holdMillis = 380)
        assertEquals(3, container.finishSound.played)
        advanceTimeBy(400)
        vm.undo()
        vm.reopen(10L)
        vm.setStepDone(102L, done = true)
        vm.moveLater(13L)
        vm.delete(14L)
        assertEquals(3, container.finishSound.played)
    }

    @Test
    fun `a second tap during the hold does not finish twice`() = test {
        val vm = viewModel()
        val before = tasks().size
        vm.complete(13L, holdMillis = 380) // weekly: a second finish would add another occurrence
        vm.complete(13L, holdMillis = 380)
        assertEquals(1, container.finishSound.played)
        advanceTimeBy(400)
        assertEquals(before + 1, tasks().size)
    }

    @Test
    fun `the screen follows a change of today`() = test {
        val vm = viewModelOnAll()
        (container.today as FixedTodaySource).set(saturday.plusDays(1))

        val state = vm.state.value
        assertEquals(saturday.plusDays(1), state.day)
        assertEquals("Sunday", state.weekday)
        assertTrue("tomorrow's task arrives", state.open.any { it.title == "Order printer paper" })
        assertEquals("from Sat", state.open.single { it.title == "Send the revised offer" }.carriedTag)
        assertFalse("a carried-over reminder has no dot", state.open.single { it.title == "Call the supplier" }.reminderLive)
        assertEquals(saturday.plusDays(1), vm.quickAddState.value.day)
        assertEquals("Today", vm.quickAddState.value.dayChips.first().label)
        assertEquals(saturday.plusDays(1), vm.quickAddState.value.dayChips.first().let { (it.option as DayOption.On).day })
    }

    @Test
    fun `a picked day is given up when the date changes, keeping the typed text`() = test {
        val vm = viewModel()
        val tuesday = saturday.plusDays(3)
        vm.selectDay(tuesday)
        vm.setQuickAddText("Half typed")
        (container.today as FixedTodaySource).set(saturday.plusDays(1))
        assertEquals(saturday.plusDays(1), vm.state.value.day)
        assertTrue(vm.state.value.isToday)
        assertEquals("Half typed", vm.quickAddState.value.text)

        (container.today as FixedTodaySource).set(saturday)
        assertTrue("the old pick does not come back", vm.state.value.isToday)
    }

    @Test
    fun `a pick made on an earlier date is not restored after process death`() = test {
        val saved = SavedStateHandle()
        viewModel(saved).selectDay(saturday.plusDays(3))
        (container.today as FixedTodaySource).set(saturday.plusDays(1))
        assertTrue(viewModel(saved).state.value.isToday)
    }

    @Test
    fun `a picked day stays after a short time away`() = test {
        val vm = viewModel()
        val tuesday = saturday.plusDays(3)
        vm.selectDay(tuesday)
        vm.onAppLeft(1_000_000)
        vm.onAppReturned(1_000_000 + 60_000)
        assertEquals(tuesday, vm.state.value.day)
        vm.onAppLeft(2_000_000)
        vm.onAppReturned(2_000_000 + PickedDayRule.AWAY_LIMIT_MILLIS)
        assertEquals("exactly ten minutes is not more than ten", tuesday, vm.state.value.day)
    }

    @Test
    fun `a picked day is given up after more than ten minutes away, keeping the typed text`() = test {
        val vm = viewModel()
        vm.selectDay(saturday.plusDays(3))
        vm.setQuickAddText("Half typed")
        vm.onAppLeft(1_000_000)
        vm.onAppReturned(1_000_000 + PickedDayRule.AWAY_LIMIT_MILLIS + 1)
        assertTrue(vm.state.value.isToday)
        assertEquals("Half typed", vm.quickAddState.value.text)
    }

    @Test
    fun `the time away survives process death`() = test {
        val saved = SavedStateHandle()
        val before = viewModel(saved)
        before.selectDay(saturday.plusDays(3))
        before.onAppLeft(1_000_000)
        val restored = viewModel(saved)
        restored.onAppReturned(1_000_000 + 11 * 60_000)
        assertTrue(restored.state.value.isToday)
    }

    @Test
    fun `a restart in between counts as long away`() {
        assertTrue(PickedDayRule.awayTooLong(leftAt = 5_000_000, now = 30_000))
        assertFalse(PickedDayRule.awayTooLong(leftAt = null, now = 30_000))
    }

    @Test
    fun `a notification's day wins over the time away, in either order`() = test {
        val monday = saturday.plusDays(2)

        val startFirst = viewModel()
        startFirst.onAppLeft(1_000_000)
        startFirst.onAppReturned(1_000_000 + 3_600_000)
        startFirst.openRequestedDay(monday, taskId = 10L)
        assertEquals(monday, startFirst.state.value.day)
        assertEquals("Work", startFirst.state.value.listName)

        val intentFirst = viewModel()
        intentFirst.onAppLeft(1_000_000)
        intentFirst.openRequestedDay(monday, taskId = 10L)
        intentFirst.onAppReturned(1_000_000 + 3_600_000)
        assertEquals(monday, intentFirst.state.value.day)
        assertEquals("Work", intentFirst.state.value.listName)
    }

    @Test
    fun `a requested day is shown, and survives the screen being recreated`() = test {
        val saved = SavedStateHandle()
        val vm = viewModel(saved)
        val monday = saturday.plusDays(2)
        vm.selectDay(monday)
        assertEquals(monday, vm.state.value.day)
        assertEquals("Done", vm.state.value.doneLabel)

        val recreated = viewModel(saved)
        assertEquals(monday, recreated.state.value.day)
    }

    @Test
    fun `back to Today shows today again`() = test {
        val vm = viewModel()
        vm.selectDay(saturday.plusDays(4))
        assertTrue(vm.state.value.open.isEmpty())
        assertTrue(vm.state.value.loaded)
        assertEquals("an empty day shows no count", "", vm.state.value.openCount)
        vm.showToday()
        assertTrue(vm.state.value.isToday)
    }

    @Test
    fun `a shown day beyond the key row adds keys up to it`() = test {
        val vm = viewModel()
        val far = saturday.plusDays(120)
        vm.selectDay(far)
        assertTrue(far in vm.state.value.dayKeys)
        assertEquals(saturday, vm.state.value.dayKeys.first())
    }
}
