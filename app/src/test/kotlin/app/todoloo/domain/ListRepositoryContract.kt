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
    fun `a fresh store has only the Inbox`() = runTest {
        val inbox = lists.getLists().single()
        assertEquals(TaskList.INBOX_ID, inbox.id)
        assertEquals(TaskList.INBOX_NAME, inbox.name)
        assertTrue(inbox.isInbox)
        assertEquals(listOf(ListSummary(inbox, 0)), lists.observeLists().now())
    }

    @Test
    fun `new lists are trimmed and added after the others, Inbox first`() = runTest {
        val work = lists.create("  Work ")
        val home = lists.create("Home")
        assertRejected { lists.create("  ") }
        assertEquals(listOf("Inbox", "Work", "Home"), names())
        assertEquals(listOf(TaskList.INBOX_ID, work, home), lists.observeLists().now().map { it.list.id })
        val positions = lists.getLists().map { it.position }
        assertEquals(positions.sorted(), positions)
    }

    @Test
    fun `a list can be renamed, but not to a blank name`() = runTest {
        val id = lists.create("Wrok")
        lists.rename(id, " Work ")
        assertEquals(listOf("Inbox", "Work"), names())
        assertRejected { lists.rename(id, " ") }
        assertEquals(listOf("Inbox", "Work"), names())
    }

    @Test
    fun `a renamed Inbox keeps its id, its place and its role`() = runTest {
        val work = lists.create("Work")
        val before = lists.getLists().first()
        lists.rename(TaskList.INBOX_ID, "  Zero ")
        assertRejected { lists.rename(TaskList.INBOX_ID, "  ") }

        assertEquals(before.copy(name = "Zero"), lists.getLists().first())
        assertEquals(listOf("Zero", "Work"), names())
        assertEquals(listOf("Zero", "Work"), lists.observeLists().now().map { it.list.name })

        val loose = tasks.add(NewTask("Loose"))
        val orphan = tasks.add(NewTask("Orphan", listId = 999))
        val moved = tasks.add(NewTask("Moved", listId = work))
        assertRejected { lists.delete(TaskList.INBOX_ID) }
        lists.delete(work)
        val rows = tasks.observeList(TaskList.INBOX_ID).now()
        assertEquals(setOf(loose, orphan, moved), rows.map { it.task.id }.toSet())
        assertTrue(rows.all { it.listName == "Zero" && it.listIsInbox })
    }

    @Test
    fun `deleting a list moves all its tasks to the Inbox`() = runTest {
        val home = lists.create("Home")
        val keep = lists.create("Keep")
        val open = tasks.add(NewTask("Bins", listId = home, day = today, reminderTime = LocalTime.of(20, 0)))
        val finished = tasks.add(NewTask("Plants", listId = home))
        tasks.complete(finished)
        val other = tasks.add(NewTask("Other", listId = keep))

        lists.delete(home)
        assertEquals(listOf("Inbox", "Keep"), names())
        assertEquals(TaskList.INBOX_ID, tasks.getTask(open)!!.listId)
        assertEquals(TaskList.INBOX_ID, tasks.getTask(finished)!!.listId)
        assertEquals(keep, tasks.getTask(other)!!.listId)
        assertEquals(setOf("Bins", "Plants"), tasks.observeList(TaskList.INBOX_ID).now().map { it.task.title }.toSet())
        assertEquals(LocalTime.of(20, 0), tasks.getTask(open)!!.reminderTime)
    }

    @Test
    fun `the Inbox cannot be deleted`() = runTest {
        assertRejected { lists.delete(TaskList.INBOX_ID) }
        assertEquals(listOf("Inbox"), names())
    }

    @Test
    fun `open counts count unfinished tasks with or without a day`() = runTest {
        val work = lists.create("Work")
        tasks.add(NewTask("Today", listId = work, day = today))
        tasks.add(NewTask("Some day", listId = work))
        tasks.complete(tasks.add(NewTask("Finished", listId = work, day = today)))
        tasks.add(NewTask("Inbox task"))
        assertEquals(mapOf("Inbox" to 1, "Work" to 2), counts())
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
