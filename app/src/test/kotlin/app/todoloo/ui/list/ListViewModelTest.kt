package app.todoloo.ui.list

import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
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
    private fun TestScope.listVm(listId: Long?): ListViewModel = ListViewModel(container, listId, dispatcher).also { vm ->
        backgroundScope.launch { vm.state.collect {} }
        backgroundScope.launch { vm.quickAddState.collect {} }
    }

    private fun added(title: String): Task = tasks().single { it.title == title }

    private fun ListViewModel.tapDay(label: String) =
        chooseDayOption(quickAddState.value.dayChips.single { it.label == label }.option)

    private fun ListViewModel.tapTime(label: String) =
        chooseTimeOption(quickAddState.value.timeChips.single { it.label == label }.option)

    @Test
    fun `the Lists screen shows Home first, then the lists, with their open counts and that of All`() = test {
        val state = ListsViewModel(container).state.value
        assertEquals(listOf("Home", "Work", "Admin"), state.rows.map { it.name })
        assertEquals(listOf("5", "4", "1"), state.rows.map { it.openCount })
        assertEquals("one more than the lists hold: a task in no list", "11", state.allOpenCount)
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
        assertEquals("5 open", state.openCount)
        assertEquals(listOf("Plan the spring trip"), state.noDay.map { it.model.title })
        assertEquals(
            listOf("Pick up parcel", "Water the plants", "Take the bins out", "Dentist check-up"),
            state.scheduled.map { it.model.title },
        )
        assertEquals(listOf("Yesterday", "Today", "Tomorrow", "Tue 22"), state.scheduled.map { it.model.dayLabel })
        assertNull("no day label on a task without one", state.noDay.single().model.dayLabel)
        assertTrue("a row does not repeat the list's own name", (state.noDay + state.scheduled).all { it.model.listName == null })
        assertEquals("weekly", state.scheduled[1].model.repeatLabel)
    }

    @Test
    fun `Done starts closed with its count and opens on request`() = test {
        val vm = listVm(SampleData.HOME)
        assertEquals(listOf("Book car service"), vm.state.value.done.map { it.model.title })
        assertEquals("Done · 1", vm.state.value.doneLabel)
        assertFalse(vm.state.value.doneExpanded)
        vm.toggleDone()
        assertTrue(vm.state.value.doneExpanded)
    }

    @Test
    fun `a scheduled reminder has its dot only while its day has not passed`() = test {
        val dentist = listVm(SampleData.HOME).state.value.scheduled.single { it.model.title == "Dentist check-up" }.model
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
        assertEquals("Move to tomorrow", state.noDay.single().moveLabel)
        assertNull(state.scheduled.single { it.model.title == "Take the bins out" }.moveLabel)

        vm.moveToTomorrow(19L)
        vm.moveToTomorrow(12L)
        assertEquals(saturday.plusDays(1), tasks().single { it.id == 19L }.day)
        assertEquals(saturday.plusDays(1), tasks().single { it.id == 12L }.day)
        assertTrue(vm.state.value.noDay.isEmpty())
    }

    @Test
    fun `swiping a limited repeat that has not begun moves all of it`() = test {
        val later = saturday.plusDays(10)
        val bins = tasks().single { it.id == 17L }
        container.tasks.update(bins.copy(day = later, repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(later, days = 3)))
        listVm(SampleData.HOME).moveToTomorrow(17L)

        val moved = tasks().single { it.id == 17L }
        assertEquals(saturday.plusDays(1), moved.day)
        assertEquals(RepeatLimit(saturday.plusDays(1), days = 3), moved.repeatLimit)
    }

    @Test
    fun `a task without a day that was moved to tomorrow has no day again after undo`() = test {
        val vm = listVm(SampleData.HOME)
        val before = tasks().single { it.id == 19L }
        vm.moveToTomorrow(19L)
        assertEquals("Moved to tomorrow: Plan the spring trip", vm.undo.value?.message)
        vm.undo()
        assertEquals(before, tasks().single { it.id == 19L })
        assertTrue(vm.state.value.noDay.any { it.model.id == 19L })
    }

    @Test
    fun `deleting shows the undo bar on a list and on All, for open and finished tasks, and undo brings them back`() = test {
        for (vm in listOf(listVm(SampleData.HOME), listVm(null))) {
            for (id in listOf(19L, 15L)) {
                val before = container.store.state.value
                val task = tasks().single { it.id == id }
                vm.delete(id)
                assertEquals("Deleted: ${task.title}", vm.undo.value?.message)
                assertFalse((vm.state.value.noDay + vm.state.value.done).any { it.model.id == id })

                vm.undo()
                assertNull(vm.undo.value)
                assertEquals(before.tasks.toSet(), tasks().toSet())
                assertTrue((vm.state.value.noDay + vm.state.value.done).any { it.model.id == id })
            }
        }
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
    fun `editing a list changes its name and colour, and a blank name is ignored`() = test {
        val vm = listVm(SampleData.WORK)
        assertEquals(1, vm.state.value.colour)
        vm.editList("  Office ", colour = 4)
        assertEquals("Office", vm.state.value.name)
        assertEquals(4, vm.state.value.colour)
        vm.editList("  ", colour = 5)
        assertEquals("Office", vm.state.value.name)
        assertEquals(5, vm.state.value.colour)
    }

    @Test
    fun `Home can be edited but not deleted`() = test {
        val vm = listVm(SampleData.HOME)
        assertTrue(vm.state.value.canEdit)
        assertFalse(vm.state.value.canDelete)
        vm.editList("Family", colour = 3)
        vm.deleteList()
        assertEquals("Family", vm.state.value.name)
        assertEquals(3, vm.state.value.colour)
        assertFalse(vm.state.value.missing)
        assertEquals("other lists say where their tasks would go", "Family", listVm(SampleData.WORK).state.value.homeName)
    }

    @Test
    fun `All shows every task with its list, and cannot be edited or cleared`() = test {
        val vm = listVm(null)
        val state = vm.state.value
        assertEquals("All", state.name)
        assertEquals("11 open", state.openCount)
        val listNames = (state.noDay + state.scheduled + state.done).associate { it.model.title to it.model.listName }
        assertEquals(tasks().size, listNames.size)
        assertEquals("Home", listNames["Plan the spring trip"])
        assertEquals("Work", listNames["Call the supplier"])
        assertNull(listNames["Find the bike pump"])

        assertFalse(state.canEdit || state.canDelete || state.canClearDone)
        vm.editList("Everything", colour = 3)
        vm.deleteList()
        vm.clearDone()
        assertEquals(state, vm.state.value)
        assertEquals(listOf(0, 1, 2), container.store.state.value.lists.map { it.colour })
    }

    @Test
    fun `a task added on All goes to Home`() = test {
        val vm = listVm(null)
        vm.setQuickAddText("Call the bank")
        assertTrue(vm.submitQuickAdd())
        assertEquals(TaskList.HOME_ID, added("Call the bank").listId)
        assertTrue(vm.state.value.noDay.any { it.model.title == "Call the bank" })
    }

    @Test
    fun `deleting a list moves its tasks to Home and the screen learns it is gone`() = test {
        val vm = listVm(SampleData.WORK)
        val workTasks = tasks().filter { it.listId == SampleData.WORK }.map { it.id }
        vm.deleteList()
        assertTrue(vm.state.value.missing)
        assertTrue(tasks().filter { it.id in workTasks }.all { it.listId == TaskList.HOME_ID })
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
        assertTrue("other lists keep theirs", tasks().any { it.id == 20L })
    }

    @Test
    fun `quick add on a list adds to that list with no day by default`() = test {
        val vm = listVm(SampleData.WORK)
        val chips = vm.quickAddState.value
        assertNull(chips.day)
        assertEquals(listOf("Today", "Tomorrow", "Mon 21", "Pick a day"), chips.dayChips.map { it.label })
        assertTrue("no day is chosen", chips.dayChips.none { it.selected })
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
    fun `a task added on a list can go to another list or to none, and says so`() = test {
        val vm = listVm(SampleData.WORK)
        fun tapList(label: String) = vm.chooseListOption(vm.quickAddState.value.listChips.single { it.label == label }.option)
        assertEquals(listOf("Home", "Work", "Admin", "No list"), vm.quickAddState.value.listChips.map { it.label })
        assertEquals("Work", vm.quickAddState.value.listChips.single { it.selected }.label)

        vm.setQuickAddText("Renew the licence")
        tapList("Admin")
        vm.submitQuickAdd()
        assertEquals(SampleData.ADMIN, added("Renew the licence").listId)
        assertEquals("Added to Admin", vm.notice.value)
        assertEquals("the next one goes to this list again", "Work", vm.quickAddState.value.listChips.single { it.selected }.label)

        vm.setQuickAddText("Oil the bike")
        tapList("No list")
        vm.tapDay("Tomorrow")
        vm.submitQuickAdd()
        assertNull(added("Oil the bike").listId)
        assertEquals("Added to All, tomorrow", vm.notice.value)
    }

    @Test
    fun `nothing is read from the database while the list is not shown`() = test {
        val vm = ListViewModel(container, SampleData.HOME, dispatcher)
        assertFalse("not collected: still loading", vm.state.value.loaded)
        val shown = backgroundScope.launch { vm.state.collect {} }
        assertTrue(vm.state.value.loaded)
        shown.cancel()
        advanceTimeBy(5_100)
        assertFalse("the cached state is dropped once the screen is gone", vm.state.value.loaded)
    }

    @Test
    fun `a finish survives the list screen going away during the hold`() = test {
        val vm = ListViewModel(container, SampleData.HOME, dispatcher)
        val shown = backgroundScope.launch { vm.state.collect {} }
        vm.complete(19L, holdMillis = 380)
        assertEquals(setOf(19L), vm.finishing.value)
        assertEquals("the sound does not wait", 1, container.finishSound.played)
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
    fun `tapping the chosen day again takes it back, and the reminder too, and focus loss goes back to no day`() = test {
        val vm = listVm(SampleData.WORK)
        vm.tapDay("Tomorrow")
        vm.tapTime("19:00")
        assertNotNull(vm.quickAddState.value.time)
        vm.tapDay("Tomorrow")
        assertNull(vm.quickAddState.value.day)
        assertNull(vm.quickAddState.value.time)
        vm.pickQuickAddDay(saturday.plusDays(10))
        vm.tapDay("29 Dec")
        assertNull("a picked day too", vm.quickAddState.value.day)
        assertEquals("Pick a day", vm.quickAddState.value.dayChips.last().label)
        vm.tapDay("Tomorrow")
        vm.resetQuickAdd()
        assertNull(vm.quickAddState.value.day)
        vm.chooseTimeOption(TimeOption.None)
        assertNull("no reminder on no day changes nothing", vm.quickAddState.value.day)
    }
}
