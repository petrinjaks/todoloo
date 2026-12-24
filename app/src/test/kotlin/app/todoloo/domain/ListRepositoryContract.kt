package app.todoloo.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

/** What every [ListRepository] must do. Run against the fake and against Room. */
abstract class ListRepositoryContract : RepositoryContract() {

    private suspend fun names(): List<String> = lists.getLists().map { it.name }

    private suspend fun counts(): Map<String, Int> =
        lists.observeLists().now().associate { it.list.name to it.openCount }

    @Test
    fun `a fresh store has only Home`() = runTest {
        val home = lists.getLists().single()
        assertEquals(TaskList.HOME_ID, home.id)
        assertEquals("Home", home.name)
        assertTrue(home.isHome)
        assertEquals(listOf(ListSummary(home, 0)), lists.observeLists().now())
    }

    @Test
    fun `new lists are trimmed and added after the others, Home first`() = runTest {
        val work = lists.create("  Work ")
        val garden = lists.create("Garden")
        assertRejected { lists.create("  ") }
        assertEquals(listOf("Home", "Work", "Garden"), names())
        assertEquals(listOf(TaskList.HOME_ID, work, garden), lists.observeLists().now().map { it.list.id })
        val positions = lists.getLists().map { it.position }
        assertEquals(positions.sorted(), positions)
    }

    @Test
    fun `each new list gets the least used colour`() = runTest {
        repeat(TaskList.COLOUR_COUNT) { lists.create("List $it") }
        assertEquals((0 until TaskList.COLOUR_COUNT) + 0, lists.getLists().map { it.colour })
        lists.delete(lists.getLists().single { it.colour == 3 }.id)
        lists.create("Takes the free colour")
        assertEquals(3, lists.getLists().last().colour)
    }

    @Test
    fun `every list can be renamed, Home too`() = runTest {
        val id = lists.create("Wrok")
        lists.rename(id, " Work ")
        assertEquals(listOf("Home", "Work"), names())
        assertRejected { lists.rename(id, " ") }
        lists.rename(TaskList.HOME_ID, "Family")
        assertEquals(listOf("Family", "Work"), names())
        assertEquals("still the default list", TaskList.HOME_ID, tasks.getTask(tasks.add(NewTask("Bins")))!!.listId)
    }

    @Test
    fun `every list can change its colour, Home too, but only to a fixed one`() = runTest {
        val work = lists.create("Work")
        lists.setColour(TaskList.HOME_ID, 7)
        assertUpdates(
            lists.observeListsOnly(),
            before = { all -> all.map { it.colour } == listOf(7, 1) },
            after = { all -> all.map { it.colour } == listOf(7, 7) },
        ) { lists.setColour(work, 7) }
        assertRejected { lists.setColour(work, TaskList.COLOUR_COUNT) }
        assertRejected { lists.setColour(work, -1) }
        assertEquals(listOf("Home", "Work"), names())
    }

    @Test
    fun `deleting a list moves all its tasks to Home`() = runTest {
        val gone = lists.create("Gone")
        val keep = lists.create("Keep")
        val open = tasks.add(NewTask("Bins", listId = gone, day = today, reminderTime = LocalTime.of(20, 0)))
        val finished = tasks.add(NewTask("Plants", listId = gone))
        tasks.complete(finished)
        val other = tasks.add(NewTask("Other", listId = keep))

        lists.delete(gone)
        assertEquals(listOf("Home", "Keep"), names())
        assertEquals(TaskList.HOME_ID, tasks.getTask(open)!!.listId)
        assertEquals(TaskList.HOME_ID, tasks.getTask(finished)!!.listId)
        assertEquals(keep, tasks.getTask(other)!!.listId)
        assertEquals(setOf("Bins", "Plants"), tasks.observeList(TaskList.HOME_ID).now().map { it.task.title }.toSet())
        assertEquals(LocalTime.of(20, 0), tasks.getTask(open)!!.reminderTime)
    }

    @Test
    fun `Home cannot be deleted`() = runTest {
        assertRejected { lists.delete(TaskList.HOME_ID) }
        assertEquals(listOf("Home"), names())
    }

    @Test
    fun `open counts count unfinished tasks with or without a day`() = runTest {
        val work = lists.create("Work")
        tasks.add(NewTask("Today", listId = work, day = today))
        tasks.add(NewTask("Some day", listId = work))
        tasks.complete(tasks.add(NewTask("Finished", listId = work, day = today)))
        tasks.add(NewTask("Home task"))
        tasks.add(NewTask("In no list", listId = null))
        assertEquals(mapOf("Home" to 1, "Work" to 2), counts())
    }

    @Test
    fun `the lists without counts have the same order, and follow a new list and a new name`() = runTest {
        val work = lists.create("Work")
        lists.create("Garden")
        assertEquals(lists.getLists(), lists.observeListsOnly().now())
        assertUpdates(
            lists.observeListsOnly(),
            before = { all -> all.single { it.id == work }.name == "Work" },
            after = { all -> all.single { it.id == work }.name == "Office" },
        ) { lists.rename(work, "Office") }
    }

    @Test
    fun `the Lists screen updates when a task is added`() = runTest {
        val work = lists.create("Work")
        assertUpdates(
            lists.observeLists(),
            before = { rows -> rows.single { it.list.id == work }.openCount == 0 },
            after = { rows -> rows.single { it.list.id == work }.openCount == 1 },
        ) { tasks.add(NewTask("Report", listId = work)) }
    }
}
