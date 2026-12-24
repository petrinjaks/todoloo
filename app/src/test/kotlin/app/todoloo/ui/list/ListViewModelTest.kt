package app.todoloo.ui.list

import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.lists.ListsViewModel
import app.todoloo.ui.quickadd.DayOption
import app.todoloo.ui.quickadd.TimeOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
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
class ListViewModelTest {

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

    private fun tasks(): List<Task> = container.store.state.value.tasks

    /** A list's view model with its screen collecting, as when the list is shown. */
    private fun TestScope.listVm(listId: Long): ListViewModel = ListViewModel(container, listId).also { vm ->
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.quickAddState.collect {} }
    }

    private fun added(title: String): Task = tasks().single { it.title == title }

    private fun ListViewModel.tapDay(label: String) =
        chooseDayOption(quickAddState.value.dayChips.single { it.label == label }.option)

    private fun ListViewModel.tapTime(label: String) =
        chooseTimeOption(quickAddState.value.timeChips.single { it.label == label }.option)

    @Test
    fun `the Lists screen shows the Inbox first, then the lists with their open counts`() = test {
        val state = ListsViewModel(container).state.value
        assertEquals(listOf("Inbox", "Work", "Home", "Admin"), state.rows.map { it.name })
        assertEquals(listOf("2", "4", "4", "1"), state.rows.map { it.openCount })
    }

    @Test
    fun `a new list is created from the typed name, and a blank name adds nothing`() = test {
        val vm = ListsViewModel(container)
        vm.setNewListName("   ")
        assertFalse(vm.createList())
        vm.setNewListName("  Garden ")
        assertTrue(vm.createList())
        assertEquals("", vm.newListName.value)
        assertEquals("Garden", vm.state.value.rows.last().name)
        assertEquals("0", vm.state.value.rows.last().openCount)
    }

    @Test
    fun `a list screen has No day, Scheduled with each day, and Done, in that order`() = test {
        val vm = listVm(SampleData.HOME)
        val state = vm.state.value
        assertEquals("Home", state.name)
        assertEquals("4 open", state.openCount)
        assertEquals(listOf("Plan the spring trip"), state.noDay.map { it.model.title })
        assertEquals(
            listOf("Pick up parcel", "Water the plants", "Take the bins out"),
            state.scheduled.map { it.model.title },
        )
        assertEquals(listOf("Yesterday", "Today", "Tomorrow"), state.scheduled.map { it.model.dayLabel })
        assertNull("no day label on a task without one", state.noDay.single().model.dayLabel)
        assertTrue("a row does not repeat the list's own name", (state.noDay + state.scheduled).all { it.model.listName == null })
        assertEquals("weekly", state.scheduled[1].model.repeatLabel)
    }

    @Test
    fun `Done starts closed with its count and opens on request`() = test {
        val vm = listVm(TaskList.INBOX_ID)
        assertEquals(listOf("Book car service"), vm.state.value.done.map { it.model.title })
        assertEquals("Done · 1", vm.state.value.doneLabel)
        assertFalse(vm.state.value.doneExpanded)
        vm.toggleDone()
        assertTrue(vm.state.value.doneExpanded)
    }

    @Test
    fun `a scheduled reminder has its dot only while its day has not passed`() = test {
        val inbox = listVm(TaskList.INBOX_ID).state.value
        val dentist = inbox.scheduled.single { it.model.title == "Dentist check-up" }.model
        assertEquals("Tue 22", dentist.dayLabel)
        assertEquals("14:55", dentist.time)
        assertTrue(dentist.reminderLive)

        val parcel = container.tasks.getTask(12L)!!
        container.tasks.update(parcel.copy(reminderTime = LocalTime.of(9, 0)))
        val home = listVm(SampleData.HOME).state.value
        assertFalse(home.scheduled.single { it.model.id == 12L }.model.reminderLive)
    }

    @Test
    fun `swiping moves a task to tomorrow, with or without a day, but not one already there`() = test {
        val vm = listVm(SampleData.HOME)
        val state = vm.state.value
        assertEquals("Move to tomorrow", state.noDay.single().swipeLabel)
        assertNull(state.scheduled.single { it.model.title == "Take the bins out" }.swipeLabel)

        vm.moveToTomorrow(19L)
        vm.moveToTomorrow(12L)
        assertEquals(saturday.plusDays(1), tasks().single { it.id == 19L }.day)
        assertEquals(saturday.plusDays(1), tasks().single { it.id == 12L }.day)
        assertTrue(vm.state.value.noDay.isEmpty())
    }

    @Test
    fun `finishing a task shows the undo bar, and undo brings it back`() = test {
        val vm = listVm(SampleData.HOME)
        vm.complete(19L)
        assertEquals("Finished: Plan the spring trip", vm.undo.value?.message)
        assertTrue(vm.state.value.done.any { it.model.id == 19L })
        vm.undo()
        assertNull(vm.undo.value)
        assertTrue(vm.state.value.noDay.any { it.model.id == 19L })
        vm.complete(19L)
        advanceTimeBy(5_100)
        assertNull(vm.undo.value)
    }

    @Test
    fun `renaming a list changes its name, and a blank name is ignored`() = test {
        val vm = listVm(SampleData.WORK)
        vm.rename("  Office ")
        assertEquals("Office", vm.state.value.name)
        vm.rename("  ")
        assertEquals("Office", vm.state.value.name)
    }

    @Test
    fun `the Inbox can be renamed but not deleted`() = test {
        val vm = listVm(TaskList.INBOX_ID)
        vm.rename("  Someday ")
        assertEquals("Someday", vm.state.value.name)
        vm.rename("  ")
        assertEquals("Someday", vm.state.value.name)
        assertEquals(listOf("Someday", "Work", "Home", "Admin"), ListsViewModel(container).state.value.rows.map { it.name })

        vm.deleteList()
        assertFalse(vm.state.value.missing)
        assertTrue("so the Edit sheet leaves out Delete list", vm.state.value.isInbox)
    }

    @Test
    fun `deleting another list names the Inbox as it is called now`() = test {
        val vm = listVm(SampleData.WORK)
        assertEquals("Its tasks move to “Inbox”.", vm.state.value.deleteMessage)
        container.lists.rename(TaskList.INBOX_ID, "Someday")
        assertEquals("Its tasks move to “Someday”.", vm.state.value.deleteMessage)
    }

    @Test
    fun `deleting a list moves its tasks to the Inbox and the screen learns it is gone`() = test {
        val vm = listVm(SampleData.WORK)
        val workTasks = tasks().filter { it.listId == SampleData.WORK }.map { it.id }
        vm.deleteList()
        assertTrue(vm.state.value.missing)
        assertTrue(tasks().filter { it.id in workTasks }.all { it.listId == TaskList.INBOX_ID })
        assertFalse(container.store.state.value.lists.any { it.id == SampleData.WORK })
    }

    @Test
    fun `clearing done tasks deletes only this list's finished tasks`() = test {
        val vm = listVm(SampleData.HOME)
        vm.complete(19L)
        vm.complete(17L)
        vm.toggleDone()
        assertEquals(ListUiState.clearQuestion(2), "Clear 2 done tasks?")
        vm.clearDone()
        assertTrue(vm.state.value.done.isEmpty())
        assertFalse(vm.state.value.doneExpanded)
        assertFalse(tasks().any { it.id == 19L || it.id == 17L })
        assertTrue("other lists keep theirs", tasks().any { it.id == 15L })
    }

    @Test
    fun `quick add on a list adds to that list with no day by default`() = test {
        val vm = listVm(SampleData.WORK)
        val chips = vm.quickAddState.value
        assertNull(chips.day)
        assertTrue(chips.dayChips.single { it.label == "No day" }.selected)
        assertTrue("the reminder chips show even without a day", chips.timeChips.isNotEmpty())

        vm.setQuickAddText("Draft the budget")
        assertTrue(vm.submitQuickAdd())
        val task = added("Draft the budget")
        assertEquals(SampleData.WORK, task.listId)
        assertNull(task.day)
        assertNull(task.reminderTime)
        assertNull("nothing to announce: it is in view", vm.notice.value)
        assertTrue(vm.state.value.noDay.any { it.model.title == "Draft the budget" })
    }

    @Test
    fun `choosing a reminder on a list without a day sets the day to today`() = test {
        val vm = listVm(SampleData.WORK)
        vm.setQuickAddText("Call the bank")
        vm.tapTime("14:55")
        assertEquals(saturday, vm.quickAddState.value.day)
        assertTrue(vm.quickAddState.value.dayChips.single { it.label == "Today" }.selected)
        vm.submitQuickAdd()
        val task = added("Call the bank")
        assertEquals(saturday, task.day)
        assertEquals(LocalTime.of(14, 55), task.reminderTime)
    }

    @Test
    fun `a task given a day from a list says where it went`() = test {
        val vm = listVm(SampleData.WORK)
        vm.setQuickAddText("Send invoices")
        vm.tapDay("Mon 21")
        vm.submitQuickAdd()
        assertEquals(saturday.plusDays(2), added("Send invoices").day)
        assertEquals("Added to Mon 21", vm.notice.value)
        advanceTimeBy(3_100)
        assertNull(vm.notice.value)

        vm.setQuickAddText("Order toner")
        vm.tapDay("Tomorrow")
        vm.submitQuickAdd()
        assertEquals("Added to tomorrow", vm.notice.value)
    }

    @Test
    fun `nothing is read from the database while the list is not shown`() = test {
        val vm = ListViewModel(container, SampleData.HOME)
        assertFalse("not collected: still loading", vm.state.value.loaded)
        val shown = backgroundScope.launch { vm.state.collect {} }
        assertTrue(vm.state.value.loaded)
        shown.cancel()
        advanceTimeBy(5_100)
        assertFalse("the cached state is dropped once the screen is gone", vm.state.value.loaded)
    }

    @Test
    fun `a finish survives the list screen going away during the hold`() = test {
        val vm = ListViewModel(container, SampleData.HOME)
        val shown = backgroundScope.launch { vm.state.collect {} }
        vm.complete(19L, holdMillis = 380)
        assertEquals(setOf(19L), vm.finishing.value)
        shown.cancel() // the owner left the screen
        advanceTimeBy(400)
        assertTrue(tasks().single { it.id == 19L }.isDone)
    }

    @Test
    fun `after adding on a list, the draft goes back to no day and no reminder`() = test {
        val vm = listVm(SampleData.WORK)
        vm.setQuickAddText("Call the bank")
        vm.tapDay("Tomorrow")
        vm.tapTime("14:55")
        vm.submitQuickAdd()
        assertNull(vm.quickAddState.value.day)
        assertNull(vm.quickAddState.value.time)
        vm.setQuickAddText("Next one")
        vm.submitQuickAdd()
        assertNull(added("Next one").day)
    }

    @Test
    fun `a reminder already past on a list says it will not ring`() = test {
        val vm = listVm(SampleData.WORK)
        vm.tapTime("07:00") // today, and it is 10:00
        assertEquals("That time has already passed, so no reminder will ring.", vm.quickAddState.value.passedLine)
        assertFalse(vm.quickAddReminderCanRing())
        vm.tapTime("19:00")
        assertNull(vm.quickAddState.value.passedLine)
        assertTrue(vm.quickAddReminderCanRing())
    }

    @Test
    fun `No day after a day clears the reminder too, and focus loss goes back to no day`() = test {
        val vm = listVm(SampleData.WORK)
        vm.tapDay("Tomorrow")
        vm.tapTime("19:00")
        assertNotNull(vm.quickAddState.value.time)
        vm.chooseDayOption(DayOption.NoDay)
        assertNull(vm.quickAddState.value.time)
        vm.tapDay("Tomorrow")
        vm.resetQuickAdd()
        assertNull(vm.quickAddState.value.day)
        vm.chooseTimeOption(TimeOption.None)
        assertNull("no reminder on no day changes nothing", vm.quickAddState.value.day)
    }
}
