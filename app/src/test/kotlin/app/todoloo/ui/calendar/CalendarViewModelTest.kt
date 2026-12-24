package app.todoloo.ui.calendar

import app.todoloo.domain.OpenDay
import app.todoloo.domain.TaskList
import app.todoloo.fake.FixedTodaySource
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.components.DayMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val saturday: LocalDate = SampleData.REFERENCE_DAY
    private val lists = listOf("Home", "Work", "Admin", "Garden").mapIndexed { i, name -> TaskList(i + 1L, name, i, colour = 7 - i) }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun mark(vararg listIds: Long?): DayMark? =
        dayMarks(listIds.map { OpenDay(saturday, it) }.toSet(), lists, saturday)[saturday]

    @Test
    fun `a day has a dot in each list's colour, in the order of the lists, and grey for no list at the end`() {
        assertEquals(DayMark(listOf(7), "open tasks in Home"), mark(1))
        assertEquals(DayMark(listOf(7, 5, null), "open tasks in Home, Admin and without a list"), mark(null, 3, 1))
        assertEquals(DayMark(listOf(null), "open tasks without a list"), mark(null))
        assertNull(mark())
    }

    @Test
    fun `there are three dots at most, and every list is spoken`() {
        assertEquals(
            DayMark(listOf(7, 6, 5), "open tasks in Home, Work, Admin, Garden and without a list"),
            mark(4, 3, 2, 1, null),
        )
    }

    @Test
    fun `today also has what is carried over, and the earlier day keeps its own mark`() {
        val friday = saturday.minusDays(1)
        val sunday = saturday.plusDays(1)
        val marks = dayMarks(setOf(OpenDay(friday, 1), OpenDay(saturday, 2), OpenDay(sunday, 3)), lists, saturday)
        assertEquals(mapOf(friday to listOf(7), saturday to listOf(7, 6), sunday to listOf(5)), marks.mapValues { it.value.dots })
    }

    @Test
    fun `a list that is not known yet leaves no mark`() {
        assertNull(mark(99))
    }

    @Test
    fun `the marks follow tasks, colours and the date while a calendar is open`() = runTest(dispatcher) {
        val container = InMemoryAppContainer.preview()
        val vm = CalendarViewModel(container, dispatcher)
        assertTrue("nothing is read before a calendar opens", vm.marks.value.isEmpty())
        val open = backgroundScope.launch { vm.marks.collect {} }
        assertEquals(listOf(0, 1, 2), vm.marks.value[saturday]?.dots)

        container.lists.setColour(TaskList.HOME_ID, 6)
        assertEquals(listOf(6, 1, 2), vm.marks.value[saturday]?.dots)

        // "Water the plants" repeats weekly: only its next date is marked.
        val nextSaturday = saturday.plusWeeks(1)
        assertNull(vm.marks.value[nextSaturday])
        container.tasks.complete(13L)
        assertEquals(listOf(6), vm.marks.value[nextSaturday]?.dots)
        assertNull(vm.marks.value[nextSaturday.plusWeeks(1)])

        (container.today as FixedTodaySource).set(saturday.plusDays(1))
        assertEquals("Work and Admin are carried over", listOf(6, 1, 2), vm.marks.value[saturday.plusDays(1)]?.dots)

        open.cancel()
        advanceTimeBy(5_100)
        assertTrue("and nothing is kept once it is closed", vm.marks.value.isEmpty())
    }
}
