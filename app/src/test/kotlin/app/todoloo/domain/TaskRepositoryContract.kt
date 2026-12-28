package app.todoloo.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What every [TaskRepository] must do. Run against the fake and against Room. */
abstract class TaskRepositoryContract : RepositoryContract() {

    private suspend fun openTitles(day: LocalDate, today: LocalDate = this.today): List<String> =
        tasks.observeOpenForDay(day, today).now().map { it.task.title }

    private suspend fun doneTitles(day: LocalDate, today: LocalDate = this.today): List<String> =
        tasks.observeDoneForDay(day, today).now().map { it.task.title }

    /** Adds a task one minute after the previous one, so "order added" is unambiguous. */
    private suspend fun add(
        title: String,
        day: LocalDate? = today,
        time: LocalTime? = null,
        listId: Long? = TaskList.HOME_ID,
    ): Long {
        clock.advanceSeconds(60)
        return tasks.add(NewTask(title, listId = listId, day = day, reminderTime = time))
    }

    private suspend fun addRepeating(title: String, rule: RepeatRule, day: LocalDate = today, time: LocalTime? = null): Long {
        val id = add(title, day, time)
        tasks.update(tasks.getTask(id)!!.copy(repeatRule = rule))
        return id
    }

    // Adding

    @Test
    fun `add trims the title, stamps the creation time and tells the scheduler`() = runTest {
        val id = tasks.add(NewTask("  Buy stamps  ", day = today, reminderTime = LocalTime.of(14, 55)))
        val stored = tasks.getTask(id)!!
        assertEquals("Buy stamps", stored.title)
        assertEquals(clock.now, stored.createdAt)
        assertEquals(TaskList.HOME_ID, stored.listId)
        assertEquals(LocalTime.of(14, 55), stored.reminderTime)
        assertNull(stored.completedAt)
        assertEquals(listOf(stored), scheduler.synced)
    }

    @Test
    fun `add rejects a blank title and stores nothing`() = runTest {
        assertRejected { tasks.add(NewTask("   ", day = today)) }
        assertEquals(emptyList<String>(), openTitles(today))
        assertTrue(scheduler.synced.isEmpty())
    }

    @Test
    fun `add drops a reminder without a day and puts a task for an unknown list in Home`() = runTest {
        val noDay = tasks.add(NewTask("Some day", reminderTime = LocalTime.of(7, 0)))
        assertNull(tasks.getTask(noDay)!!.reminderTime)
        val orphan = tasks.add(NewTask("Lost", listId = 999))
        assertEquals(TaskList.HOME_ID, tasks.getTask(orphan)!!.listId)
    }

    // Days and rollover

    @Test
    fun `a future task is not on today until today reaches its day`() = runTest {
        val monday = today.plusDays(2)
        add("Dentist", monday)
        assertEquals(emptyList<String>(), openTitles(today))
        assertEquals(listOf("Dentist"), openTitles(monday))
        assertEquals(listOf("Dentist"), openTitles(monday, today = monday))
        assertNull(DayRules.carriedFrom(tasks.observeOpenForDay(monday, monday).now().single().task, monday, monday))
    }

    @Test
    fun `an unfinished task from an earlier day is on today and tagged with its day`() = runTest {
        val monday = today.plusDays(2)
        add("Dentist", monday)

        val tuesday = monday.plusDays(1)
        val row = tasks.observeOpenForDay(tuesday, tuesday).now().single()
        assertEquals(monday, DayRules.carriedFrom(row.task, tuesday, tuesday))
        assertEquals("from Mon", DayRules.carriedLabel(monday, tuesday))
        // Six days old still says the weekday; seven days old says the date.
        assertEquals("from Mon", DayRules.carriedLabel(monday, monday.plusDays(6)))
        assertEquals("from 21 Dec", DayRules.carriedLabel(monday, monday.plusDays(7)))
        assertEquals(listOf("Dentist"), openTitles(monday.plusDays(7), today = monday.plusDays(7)))
        // A day that is not today shows only its own tasks.
        assertEquals(emptyList<String>(), openTitles(tuesday.plusDays(1), today = tuesday))
    }

    @Test
    fun `day screens agree with DayRules for every kind of task`() = runTest {
        add("Old", today.minusDays(9))
        add("Yesterday", today.minusDays(1))
        add("Today", today)
        add("Tomorrow", today.plusDays(1))
        add("No day", null)
        val finished = add("Finished", today)
        tasks.complete(finished)

        assertEquals(setOf("Old", "Yesterday", "Today"), openTitles(today).toSet())
        assertEquals(listOf("Tomorrow"), openTitles(today.plusDays(1)))
        assertEquals(listOf("Yesterday"), openTitles(today.minusDays(1)))
    }

    // The order set by hand

    @Test
    fun `a new task goes last, whatever its reminder and its day`() = runTest {
        add("First")
        add("Second", today.minusDays(4))
        add("Third", time = LocalTime.of(7, 0))
        assertEquals(listOf("First", "Second", "Third"), openTitles(today))
    }

    /** Puts back a task as it was stored before there was an order set by hand. */
    private suspend fun addOld(id: Long, title: String, day: LocalDate? = today, time: LocalTime? = null) = tasks.restore(
        TaskDetail(Task(id, title, day = day, reminderTime = time, createdAt = clock.instant().plusSeconds(id)), emptyList()),
    )

    private suspend fun addOldTasks() {
        addOld(11, "Plain early")
        addOld(12, "Evening", time = LocalTime.of(19, 0))
        addOld(13, "Carried", today.minusDays(3))
        addOld(14, "Morning", time = LocalTime.of(7, 0))
        addOld(15, "Plain late")
        addOld(16, "Old evening", today.minusDays(1), LocalTime.of(18, 0))
    }

    private val oldOrder = listOf("Morning", "Old evening", "Evening", "Plain early", "Carried", "Plain late")

    @Test
    fun `tasks from before there was an order keep the one they had, and new ones follow`() = runTest {
        addOldTasks()
        assertEquals(oldOrder, openTitles(today))
        add("New", time = LocalTime.of(6, 0))
        assertEquals(oldOrder + "New", openTitles(today))

        tasks.reorder(11, toId = 14)
        assertEquals(listOf("Plain early", "Morning", "Old evening", "Evening", "Carried", "Plain late", "New"), openTitles(today))
        assertTrue(tasks.observeAll().now().all { it.task.position != null })
    }

    @Test
    fun `a new reminder does not move a task, also not one from before there was an order`() = runTest {
        addOldTasks()
        tasks.update(tasks.getTask(15)!!.copy(reminderTime = LocalTime.of(5, 0)))
        assertEquals(oldOrder, openTitles(today))
        tasks.update(tasks.getTask(14)!!.copy(reminderTime = null))
        assertEquals(oldOrder, openTitles(today))
    }

    @Test
    fun `an old task that was deleted comes back to its place, also when others were moved since`() = runTest {
        addOldTasks()
        val deleted = tasks.delete(12)!!
        tasks.reorder(14, toId = 15)
        tasks.restore(deleted)
        assertEquals(listOf("Old evening", "Evening", "Plain early", "Carried", "Plain late", "Morning"), openTitles(today))
    }

    @Test
    fun `a new task that was deleted comes back last when the old ones got their positions since`() = runTest {
        addOldTasks()
        val deleted = tasks.delete(add("New"))!!
        tasks.reorder(11, toId = 14)
        tasks.restore(deleted)
        assertEquals(listOf("Plain early", "Morning", "Old evening", "Evening", "Carried", "Plain late", "New"), openTitles(today))
    }

    @Test
    fun `a new task stays last when the one that was last before it comes back`() = runTest {
        val a = add("A")
        val b = add("B")
        val c = add("C")
        tasks.reorder(b, toId = a)
        val deleted = tasks.delete(c)!!
        add("D")
        tasks.restore(deleted)
        assertEquals(listOf("B", "A", "C", "D"), openTitles(today))
    }

    @Test
    fun `a deleted task comes back to its place, however often others were moved into one gap`() = runTest {
        val order = (0..5).map { add("$it") }.toMutableList()
        repeat(40) { round ->
            val deleted = tasks.delete(order.removeAt(3))!!
            tasks.reorder(order.last(), toId = order[1])
            order.add(1, order.removeAt(order.lastIndex))
            tasks.restore(deleted)
            order.add(4, deleted.task.id)
            assertEquals("round $round", order, tasks.observeOpenForDay(today, today).now().map { it.task.id })
        }
    }

    @Test
    fun `a task moves to right after one that was behind it and right before one that was ahead`() = runTest {
        val ids = listOf("A", "B", "C", "D", "E").associateWith { add(it) }
        suspend fun move(title: String, to: String) = tasks.reorder(ids.getValue(title), ids.getValue(to))
        scheduler.synced.clear()

        move("B", to = "D")
        assertEquals("ACDBE", openTitles(today).joinToString(""))
        move("E", to = "A")
        assertEquals("EACDB", openTitles(today).joinToString(""))
        move("C", to = "D")
        assertEquals("EADCB", openTitles(today).joinToString(""))
        move("C", to = "C")
        tasks.reorder(ids.getValue("C"), toId = 999)
        tasks.reorder(999, ids.getValue("C"))
        assertEquals("EADCB", openTitles(today).joinToString(""))
        assertEquals("no reminder changes with it", emptyList<Task>(), scheduler.synced)
    }

    @Test
    fun `the order holds however often tasks are moved between the same two`() = runTest {
        val ids = (0..5).map { add("$it") }
        val expected = ids.toMutableList()
        repeat(100) { round ->
            // The one that is last goes to right after the first.
            val moved = expected.last()
            tasks.reorder(moved, toId = expected[1])
            expected.add(1, expected.removeAt(expected.lastIndex))
            assertEquals("round $round", expected, tasks.observeOpenForDay(today, today).now().map { it.task.id })
        }
    }

    @Test
    fun `the order is one for Today, the lists and All, and a move changes only the moved task`() = runTest {
        val work = lists.create("Work")
        val a = add("A")
        add("Work 1", listId = work)
        val b = add("B")
        add("Work 2", listId = work)
        val c = add("C")
        suspend fun titles(rows: List<TaskRow>) = ListSections.of(rows).scheduled.map { it.task.title }

        tasks.reorder(a, toId = b)
        val all = listOf("Work 1", "B", "A", "Work 2", "C")
        assertEquals(all, openTitles(today))
        assertEquals(all, titles(tasks.observeAll().now()))
        assertEquals(listOf("B", "A", "C"), titles(tasks.observeList(TaskList.HOME_ID).now()))
        assertEquals(listOf("Work 1", "Work 2"), titles(tasks.observeList(work).now()))

        tasks.reorder(c, toId = b)
        assertEquals(listOf("Work 1", "C", "B", "A", "Work 2"), openTitles(today))
    }

    @Test
    fun `a list keeps its days in order, and each day has the order set by hand`() = runTest {
        val later = add("Later", today.plusDays(1))
        val first = add("First")
        val second = add("Second")
        val loose = add("Loose", day = null)
        val looseToo = add("Loose too", day = null)
        tasks.reorder(second, toId = first)
        tasks.reorder(looseToo, toId = loose)
        val sections = ListSections.of(tasks.observeAll().now())
        assertEquals(listOf("Loose too", "Loose"), sections.noDay.map { it.task.title })
        assertEquals(listOf("Second", "First", "Later"), sections.scheduled.map { it.task.title })

        tasks.update(tasks.getTask(later)!!.copy(day = today))
        assertEquals("with a new day it has the place it had", listOf("Later", "Second", "First"), openTitles(today))
    }

    @Test
    fun `a finished task comes back to its place, and the next occurrence takes it`() = runTest {
        add("A")
        val b = addRepeating("B", RepeatRule.Daily)
        val c = add("C")
        add("A tomorrow", today.plusDays(1))
        val completion = tasks.complete(b)!!
        assertEquals(listOf("B", "A tomorrow"), openTitles(today.plusDays(1)))
        tasks.reorder(completion.nextTaskId!!, toId = c)
        tasks.undoComplete(completion)
        assertEquals(listOf("A", "B", "C"), openTitles(today))
    }

    @Test
    fun `the next occurrence of a task from before there was an order takes its place too`() = runTest {
        val added = clock.instant()
        clock.advanceSeconds(3_600)
        tasks.restore(TaskDetail(Task(20, "Daily", day = today, repeatRule = RepeatRule.Daily, createdAt = added), emptyList()))
        tasks.restore(TaskDetail(Task(21, "Tomorrow", day = today.plusDays(1), createdAt = added.plusSeconds(9)), emptyList()))
        val completion = tasks.complete(20)!!
        assertEquals(listOf("Daily", "Tomorrow"), openTitles(today.plusDays(1)))
        tasks.undoComplete(completion)
        assertEquals(listOf("Daily"), openTitles(today))
        assertEquals(listOf("Tomorrow"), openTitles(today.plusDays(1)))
    }

    @Test
    fun `a task can be moved next to a reopened one and its next occurrence, which have one place`() = runTest {
        val a = add("A")
        val b = addRepeating("B", RepeatRule.Daily)
        add("C")
        val next = tasks.complete(b)!!.nextTaskId!!
        tasks.reopen(b)
        tasks.update(tasks.getTask(next)!!.copy(title = "B again", day = today))
        assertEquals(listOf("A", "B", "B again", "C"), openTitles(today))
        tasks.reorder(a, toId = b)
        assertEquals(listOf("B", "A", "B again", "C"), openTitles(today))
        tasks.reorder(next, toId = b)
        assertEquals(listOf("B again", "B", "A", "C"), openTitles(today))
    }

    @Test
    fun `done today means finished on today's date in the clock's zone`() = runTest {
        // Auckland is UTC+13 in December: local midnight is 11:00 UTC the day before.
        clock.zoneId = ZoneId.of("Pacific/Auckland")
        val friday = today.minusDays(1)

        clock.setLocal(friday, 23, 30) // 10:30 UTC on Friday: Friday locally.
        val lateFriday = add("Late Friday", friday)
        tasks.complete(lateFriday)

        clock.setLocal(today, 9, 0) // 20:00 UTC on Friday: already Saturday locally.
        val earlySaturday = add("Early Saturday", friday)
        tasks.complete(earlySaturday)
        clock.advanceSeconds(60)
        tasks.complete(add("Later Saturday", today.plusDays(3)))

        assertEquals(listOf("Later Saturday", "Early Saturday"), doneTitles(today))
        // Another day's Done section shows the finished tasks assigned to it, whenever finished.
        assertEquals(listOf("Early Saturday", "Late Friday"), doneTitles(friday))
    }

    // Updating

    @Test
    fun `update saves the editable fields and keeps the stored timestamps`() = runTest {
        val listId = lists.create("Work")
        val id = add("Draft", today)
        tasks.complete(id)
        val stored = tasks.getTask(id)!!
        scheduler.synced.clear()

        tasks.update(
            stored.copy(
                title = " Final ",
                notes = "Line one\nLine two",
                listId = listId,
                day = today.plusDays(1),
                reminderTime = LocalTime.of(8, 30),
                repeatRule = RepeatRule.Daily,
                createdAt = stored.createdAt.plusSeconds(999),
                completedAt = null,
            ),
        )
        val saved = tasks.getTask(id)!!
        assertEquals(
            stored.copy(
                title = "Final",
                notes = "Line one\nLine two",
                listId = listId,
                day = today.plusDays(1),
                reminderTime = LocalTime.of(8, 30),
                repeatRule = RepeatRule.Daily,
            ),
            saved,
        )
        assertEquals(listOf(saved), scheduler.synced)
    }

    @Test
    fun `clearing the day clears the reminder and the repeat rule`() = runTest {
        val id = addRepeating("Water the plants", RepeatRule.Weekly(DayOfWeek.SATURDAY), time = LocalTime.of(9, 0))
        tasks.update(tasks.getTask(id)!!.copy(day = null))
        val saved = tasks.getTask(id)!!
        assertNull(saved.reminderTime)
        assertNull(saved.repeatRule)
    }

    @Test
    fun `update ignores unknown ids and rejects a blank title`() = runTest {
        val id = add("Keep me")
        scheduler.synced.clear()
        tasks.update(Task(id = 999, title = "Ghost", createdAt = clock.now))
        assertNull(tasks.getTask(999))
        assertTrue(scheduler.synced.isEmpty())
        assertRejected { tasks.update(tasks.getTask(id)!!.copy(title = " ")) }
        assertEquals("Keep me", tasks.getTask(id)!!.title)
    }

    @Test
    fun `update to a list that does not exist puts the task in Home`() = runTest {
        val listId = lists.create("Home")
        val id = add("Bins", listId = listId)
        tasks.update(tasks.getTask(id)!!.copy(listId = 999))
        assertEquals(TaskList.HOME_ID, tasks.getTask(id)!!.listId)
    }

    @Test
    fun `a task can be added to no list, moved out of its list and back`() = runTest {
        val loose = add("Loose", listId = null)
        assertNull(tasks.getTask(loose)!!.listId)
        val id = add("Bins")
        tasks.update(tasks.getTask(id)!!.copy(listId = null))
        assertNull(tasks.getTask(id)!!.listId)
        assertEquals("both still on their day", listOf("Loose", "Bins"), openTitles(today))
        assertEquals(emptyList<TaskRow>(), tasks.observeList(TaskList.HOME_ID).now())
        tasks.update(tasks.getTask(loose)!!.copy(listId = TaskList.HOME_ID))
        assertEquals(TaskList.HOME_ID, tasks.getTask(loose)!!.listId)
    }

    @Test
    fun `the repeat limit is stored only with a daily repeat, and an update leaves the position alone`() = runTest {
        val id = add("Stretch")
        val position = tasks.getTask(id)!!.position!!
        val limit = RepeatLimit(today, days = 7)
        tasks.update(tasks.getTask(id)!!.copy(repeatRule = RepeatRule.Daily, repeatLimit = limit, position = position + 4))
        val next = tasks.getTask(tasks.complete(id)!!.nextTaskId!!)!!
        for (stored in listOf(tasks.getTask(id)!!, next)) {
            assertEquals(limit, stored.repeatLimit)
            assertEquals(position, stored.position)
        }
        tasks.update(next.copy(repeatRule = RepeatRule.Weekdays))
        assertNull(tasks.getTask(next.id)!!.repeatLimit)
    }

    // Completing

    @Test
    fun `completing a one-off task finishes it now and tells the scheduler`() = runTest {
        val id = add("Call the supplier", time = LocalTime.of(14, 0))
        scheduler.synced.clear()
        clock.advanceSeconds(300)

        val completion = tasks.complete(id)
        assertEquals(Completion(id, null), completion)
        val finished = tasks.getTask(id)!!
        assertEquals(clock.now, finished.completedAt)
        assertEquals(listOf(finished), scheduler.synced)
        assertEquals(emptyList<String>(), openTitles(today))
        assertEquals(listOf("Call the supplier"), doneTitles(today))
    }

    @Test
    fun `completing a finished or unknown task returns null`() = runTest {
        val id = add("Once")
        tasks.complete(id)
        assertNull(tasks.complete(id))
        assertNull(tasks.complete(999))
    }

    @Test
    fun `completing a recurring task creates exactly one next occurrence with steps reset`() = runTest {
        val listId = lists.create("Home")
        val id = add("Weekly review", time = LocalTime.of(14, 55), listId = listId)
        tasks.update(tasks.getTask(id)!!.copy(notes = "Bring the folder", repeatRule = RepeatRule.Weekly(DayOfWeek.SATURDAY)))
        val first = tasks.addStep(id, "Clear the inbox")
        tasks.addStep(id, "Plan the week")
        tasks.setStepDone(first, done = true)
        scheduler.synced.clear()

        val completion = tasks.complete(id)!!
        val nextId = completion.nextTaskId!!
        val next = tasks.observeTask(nextId).now()!!
        assertEquals("Weekly review", next.task.title)
        assertEquals("Bring the folder", next.task.notes)
        assertEquals(listId, next.task.listId)
        assertEquals(today.plusDays(7), next.task.day)
        assertEquals(LocalTime.of(14, 55), next.task.reminderTime)
        assertEquals(RepeatRule.Weekly(DayOfWeek.SATURDAY), next.task.repeatRule)
        assertNull(next.task.completedAt)
        assertEquals(clock.now, next.task.createdAt)
        assertEquals(listOf("Clear the inbox", "Plan the week"), next.steps.map { it.title })
        assertEquals(listOf(false, false), next.steps.map { it.done })
        assertEquals(listOf(true, false), tasks.observeTask(id).now()!!.steps.map { it.done })

        assertEquals(listOf(id, nextId), scheduler.synced.map { it.id })
        assertEquals(listOf("Weekly review"), openTitles(today.plusDays(7)))
    }

    @Test
    fun `every repeat choice creates its next occurrence on the day Recurrence gives`() = runTest {
        val kinds = RepeatKind.entries - RepeatKind.NEVER
        for (kind in kinds) {
            // Due two days ago, so the occurrence is finished late.
            val due = today.minusDays(2)
            val rule = RepeatRule.of(kind, due, everyDays = 3)!!
            val id = addRepeating("Repeat ${kind.label}", rule, day = due, time = LocalTime.of(6, 45))
            val next = tasks.getTask(tasks.complete(id)!!.nextTaskId!!)!!
            assertEquals(kind.label, Recurrence.next(rule, due, today), next.day)
            assertEquals(rule, next.repeatRule)
            assertEquals(LocalTime.of(6, 45), next.reminderTime)
        }
        assertEquals(kinds.size, tasks.openTasksWithReminder().size)
    }

    @Test
    fun `a daily repeat for a number of days makes no occurrence after its last day`() = runTest {
        var id = add("Take the tablet", time = LocalTime.of(20, 0))
        val limit = RepeatLimit(today, days = 3)
        tasks.update(tasks.getTask(id)!!.copy(repeatRule = RepeatRule.Daily, repeatLimit = limit))
        for (offset in 1L..2L) {
            id = tasks.complete(id)!!.nextTaskId!!
            assertEquals(today.plusDays(offset), tasks.getTask(id)!!.day)
            clock.advanceSeconds(24 * 60 * 60)
        }
        scheduler.synced.clear()
        val last = tasks.complete(id)!!
        assertNull(last.nextTaskId)
        assertEquals(listOf(id), scheduler.synced.map { it.id })

        tasks.undoComplete(last)
        assertEquals(limit, tasks.getTask(id)!!.repeatLimit)
        assertNull("finishing the last one again still ends it", tasks.complete(id)!!.nextTaskId)
    }

    @Test
    fun `missed days count, and an unfinished last occurrence carries over`() = runTest {
        val id = add("Water the seedlings")
        tasks.update(tasks.getTask(id)!!.copy(repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(today, days = 3)))
        clock.advanceSeconds(24 * 60 * 60) // One day late: only the third day is left.
        val last = tasks.complete(id)!!.nextTaskId!!
        assertEquals(today.plusDays(2), tasks.getTask(last)!!.day)

        val later = today.plusDays(9)
        assertEquals(listOf("Water the seedlings"), openTitles(later, later))
        clock.advanceSeconds(8 * 24 * 60 * 60)
        assertNull(tasks.complete(last)!!.nextTaskId)
    }

    @Test
    fun `a task without a day or rule never creates an occurrence`() = runTest {
        assertNull(tasks.complete(add("No day", day = null))!!.nextTaskId)
        assertNull(tasks.complete(add("No rule"))!!.nextTaskId)
    }

    @Test
    fun `a recurring task in no list comes back in no list, and only once`() = runTest {
        val id = addRepeating("Stretch", RepeatRule.Daily)
        tasks.update(tasks.getTask(id)!!.copy(listId = null))
        assertNull(tasks.getTask(tasks.complete(id)!!.nextTaskId!!)!!.listId)
        tasks.reopen(id)
        assertNull(tasks.complete(id)!!.nextTaskId)
    }

    @Test
    fun `a recurring task finished late comes back after today, not in the past`() = runTest {
        val id = addRepeating("Stretch", RepeatRule.Daily, day = today.minusDays(5))
        val next = tasks.getTask(tasks.complete(id)!!.nextTaskId!!)!!
        assertEquals(today.plusDays(1), next.day)
    }

    @Test
    fun `undo removes the next occurrence with its steps and reopens the task`() = runTest {
        val id = addRepeating("Water the plants", RepeatRule.Daily, time = LocalTime.of(9, 0))
        tasks.addStep(id, "Fill the can")
        val completion = tasks.complete(id)!!
        val nextId = completion.nextTaskId!!
        scheduler.synced.clear()

        tasks.undoComplete(completion)
        assertNull(tasks.getTask(nextId))
        assertNull(tasks.observeTask(nextId).now())
        val reopened = tasks.getTask(id)!!
        assertNull(reopened.completedAt)
        assertEquals(listOf("Fill the can"), tasks.observeTask(id).now()!!.steps.map { it.title })
        assertEquals(listOf(nextId), scheduler.cancelled)
        assertEquals(listOf(reopened), scheduler.synced)
        assertEquals(emptyList<String>(), openTitles(today.plusDays(1)))
    }

    @Test
    fun `undo leaves the next occurrence alone when the finished task was cleared`() = runTest {
        val id = addRepeating("Water the plants", RepeatRule.Daily, time = LocalTime.of(9, 0))
        val completion = tasks.complete(id)!!
        tasks.clearDone(TaskList.HOME_ID)
        scheduler.cancelled.clear()

        tasks.undoComplete(completion)
        assertNull(tasks.getTask(id))
        assertEquals(listOf("Water the plants"), openTitles(today.plusDays(1)))
        assertEquals(emptyList<Long>(), scheduler.cancelled)
    }

    @Test
    fun `finishing again after reopening does not duplicate the next occurrence`() = runTest {
        val id = addRepeating("Water the plants", RepeatRule.Daily)
        val firstCompletion = tasks.complete(id)!!
        assertNotNull(firstCompletion.nextTaskId)

        tasks.reopen(id)
        assertNull(tasks.getTask(id)!!.completedAt)
        assertNotNull("reopen leaves the later occurrence alone", tasks.getTask(firstCompletion.nextTaskId!!))

        val second = tasks.complete(id)!!
        assertNull(second.nextTaskId)
        assertEquals(listOf("Water the plants"), openTitles(today.plusDays(1)))
    }

    @Test
    fun `reopen tells the scheduler and ignores unknown ids`() = runTest {
        val id = add("Once", time = LocalTime.of(20, 0))
        tasks.complete(id)
        scheduler.synced.clear()
        tasks.reopen(id)
        assertEquals(listOf(tasks.getTask(id)!!), scheduler.synced)
        tasks.reopen(999)
        assertEquals(1, scheduler.synced.size)
    }

    // Deleting

    @Test
    fun `delete removes the task and its steps and cancels its reminder`() = runTest {
        val id = add("Renew passport", time = LocalTime.of(9, 0))
        tasks.addStep(id, "Get new photos")
        tasks.delete(id)
        assertNull(tasks.getTask(id))
        assertNull(tasks.observeTask(id).now())
        assertEquals(listOf(id), scheduler.cancelled)
    }

    @Test
    fun `a deleted task is restored exactly, with its nested steps and its reminder`() = runTest {
        val work = lists.create("Work")
        val limited = TaskDetail(
            Task(
                id = 70, title = "Stretch", notes = "Slowly", listId = work, day = today, reminderTime = LocalTime.of(20, 0),
                repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(today.minusDays(2), days = 7), position = 3,
                createdAt = clock.instant().minusSeconds(3600),
            ),
            listOf(
                Step(id = 81, taskId = 70, title = "Under legs", done = true, position = 0, parentId = 83),
                Step(id = 82, taskId = 70, title = "Arms", done = true, position = 1),
                Step(id = 83, taskId = 70, title = "Legs", position = 2),
            ),
        )
        val finished = TaskDetail(
            Task(id = 71, title = "Book car service", listId = null, createdAt = clock.instant().minusSeconds(60), completedAt = clock.instant()),
            steps = emptyList(),
        )
        for (detail in listOf(limited, finished)) {
            val id = detail.task.id
            tasks.restore(detail)
            assertEquals(detail, tasks.observeTask(id).now())

            assertEquals(detail, tasks.delete(id))
            assertNull(tasks.observeTask(id).now())
            scheduler.synced.clear()
            tasks.restore(detail)
            assertEquals(detail, tasks.observeTask(id).now())
            assertEquals(listOf(detail.task), scheduler.synced)
        }
    }

    @Test
    fun `a deleted task whose list is gone is restored to Home, and only once`() = runTest {
        val work = lists.create("Work")
        val id = add("Send the offer", listId = work)
        val deleted = tasks.delete(id)!!
        lists.delete(work)

        tasks.restore(deleted)
        assertEquals(TaskList.HOME_ID, tasks.getTask(id)!!.listId)

        tasks.update(tasks.getTask(id)!!.copy(title = "Send the new offer"))
        tasks.restore(deleted)
        assertEquals("Send the new offer", tasks.getTask(id)!!.title)
    }

    @Test
    fun `deleting a task that does not exist returns nothing to restore`() = runTest {
        assertNull(tasks.delete(999))
    }

    @Test
    fun `clear done removes only the finished tasks of that list`() = runTest {
        val work = lists.create("Work")
        val home = lists.create("Home")
        val doneWork = add("Done at work", listId = work)
        tasks.addStep(doneWork, "A step")
        add("Open at work", listId = work)
        val doneHome = add("Done at home", listId = home)
        tasks.complete(doneWork)
        tasks.complete(doneHome)

        tasks.clearDone(work)
        assertEquals(listOf("Open at work"), tasks.observeList(work).now().map { it.task.title })
        assertEquals(listOf("Done at home"), tasks.observeList(home).now().map { it.task.title })
        assertNull(tasks.observeTask(doneWork).now())
        assertEquals(listOf(doneWork), scheduler.cancelled)
    }

    // Steps, notes and rows

    @Test
    fun `steps are appended in order, trimmed, edited and deleted`() = runTest {
        val id = add("Renew passport")
        val photos = tasks.addStep(id, "  Get new photos ")
        val form = tasks.addStep(id, "Fill in the form")
        val fee = tasks.addStep(id, "Pay the fee")
        assertRejected { tasks.addStep(id, " ") }

        tasks.renameStep(form, " Fill in the long form ")
        assertRejected { tasks.renameStep(form, " ") }
        tasks.setStepDone(form, done = true)
        tasks.deleteStep(photos)

        val detail = tasks.observeTask(id).now()!!
        assertEquals(listOf(form, fee), detail.steps.map { it.id })
        assertEquals(listOf("Fill in the long form", "Pay the fee"), detail.steps.map { it.title })
        assertEquals(listOf(true, false), detail.steps.map { it.done })
        assertTrue(detail.steps[0].position < detail.steps[1].position)
    }

    /** The steps of the task as they are listed, those under another step with a dash. */
    private suspend fun outline(id: Long): List<String> =
        tasks.observeTask(id).now()!!.steps.outline().map { if (it.parentId == null) it.title else "- ${it.title}" }

    @Test
    fun `a step goes before another one or under it, and otherwise last`() = runTest {
        val id = add("Pack")
        val other = add("Shop")
        val bread = tasks.addStep(other, "Bread")
        val clothes = tasks.addStep(id, "Clothes")
        val papers = tasks.addStep(id, "Papers")
        val socks = tasks.addStep(id, "Socks", StepPlace(parentId = clothes))
        tasks.addStep(id, "Jacket", StepPlace(parentId = clothes, beforeId = socks))
        tasks.addStep(id, "Snacks", StepPlace(beforeId = papers))
        tasks.addStep(id, "Boots", StepPlace(parentId = clothes))
        tasks.addStep(id, "Torch")
        assertEquals(listOf("Clothes", "- Jacket", "- Socks", "- Boots", "Snacks", "Papers", "Torch"), outline(id))

        tasks.addStep(id, "Not a third level", StepPlace(parentId = socks))
        tasks.addStep(id, "Not under another task's", StepPlace(parentId = bread))
        tasks.addStep(id, "Not before one that is elsewhere", StepPlace(parentId = clothes, beforeId = papers))
        assertEquals(
            listOf(
                "Clothes", "- Jacket", "- Socks", "- Boots", "- Not before one that is elsewhere",
                "Snacks", "Papers", "Torch", "Not a third level", "Not under another task's",
            ),
            outline(id),
        )
        assertEquals(listOf("Bread"), outline(other))

        tasks.deleteStep(clothes)
        assertEquals(listOf("Snacks", "Papers", "Torch", "Not a third level", "Not under another task's"), outline(id))
    }

    @Test
    fun `a step moves among the ones beside it with those under it, and never to another level`() = runTest {
        val id = add("Pack")
        val clothes = tasks.addStep(id, "Clothes")
        val papers = tasks.addStep(id, "Papers")
        val torch = tasks.addStep(id, "Torch")
        val socks = tasks.addStep(id, "Socks", StepPlace(parentId = clothes))
        val boots = tasks.addStep(id, "Boots", StepPlace(parentId = clothes))
        val passport = tasks.addStep(id, "Passport", StepPlace(parentId = papers))
        tasks.setStepDone(boots, done = true)

        tasks.reorderStep(clothes, toId = papers)
        assertEquals(listOf("Papers", "- Passport", "Clothes", "- Socks", "- Boots", "Torch"), outline(id))
        tasks.reorderStep(torch, toId = papers)
        assertEquals(listOf("Torch", "Papers", "- Passport", "Clothes", "- Socks", "- Boots"), outline(id))
        tasks.reorderStep(boots, toId = socks)
        val moved = listOf("Torch", "Papers", "- Passport", "Clothes", "- Boots", "- Socks")
        assertEquals(moved, outline(id))
        assertEquals(listOf("Boots"), tasks.observeTask(id).now()!!.steps.filter { it.done }.map { it.title })

        val elsewhere = tasks.addStep(add("Shop"), "Bread")
        tasks.reorderStep(boots, toId = passport)
        tasks.reorderStep(boots, toId = papers)
        tasks.reorderStep(torch, toId = boots)
        tasks.reorderStep(torch, toId = elsewhere)
        tasks.reorderStep(torch, toId = torch)
        tasks.reorderStep(torch, toId = 999)
        tasks.reorderStep(999, toId = torch)
        assertEquals(moved, outline(id))

        // The next one is still added where it is asked for.
        tasks.addStep(id, "Gloves", StepPlace(parentId = clothes, beforeId = socks))
        tasks.addStep(id, "Map", StepPlace(beforeId = papers))
        assertEquals(
            listOf("Torch", "Map", "Papers", "- Passport", "Clothes", "- Boots", "- Gloves", "- Socks"),
            outline(id),
        )
    }

    @Test
    fun `ticking a step ticks the ones under it, unticking only itself, and the task stays open`() = runTest {
        val id = add("Pack")
        val clothes = tasks.addStep(id, "Clothes")
        val jacket = tasks.addStep(id, "Jacket", StepPlace(parentId = clothes))
        tasks.addStep(id, "Socks", StepPlace(parentId = clothes))
        val papers = tasks.addStep(id, "Papers")
        suspend fun done() = tasks.observeTask(id).now()!!.steps.filter { it.done }.map { it.title }.toSet()

        tasks.setStepDone(jacket, done = true)
        assertEquals("the step above is not ticked", setOf("Jacket"), done())
        tasks.setStepDone(clothes, done = true)
        assertEquals(setOf("Clothes", "Jacket", "Socks"), done())
        tasks.setStepDone(clothes, done = false)
        assertEquals(setOf("Jacket", "Socks"), done())

        tasks.setStepDone(clothes, done = true)
        tasks.setStepDone(papers, done = true)
        assertNull("the task is not finished with its last step", tasks.getTask(id)!!.completedAt)
    }

    @Test
    fun `a row has the steps of an unfinished task in position order, and none once it is finished`() = runTest {
        val id = add("Pack")
        val papers = tasks.addStep(id, "Papers")
        tasks.addStep(id, "Clothes", StepPlace(beforeId = papers))
        add("No steps")
        for (rows in listOf(tasks.observeOpenForDay(today, today), tasks.observeList(TaskList.HOME_ID), tasks.observeAll())) {
            val steps = rows.now().associate { row -> row.task.title to row.steps.map { it.title } }
            assertEquals(mapOf("Pack" to listOf("Clothes", "Papers"), "No steps" to emptyList()), steps)
        }

        tasks.complete(id)
        for (rows in listOf(tasks.observeDoneForDay(today, today), tasks.observeList(TaskList.HOME_ID), tasks.observeAll())) {
            assertEquals(emptyList<Step>(), rows.now().single { it.task.id == id }.steps)
        }
    }

    @Test
    fun `a step for a task that does not exist is refused`() = runTest {
        assertRejected { tasks.addStep(999, "Nowhere") }
    }

    @Test
    fun `notes are saved and read back`() = runTest {
        val id = add("Renew passport")
        val notes = "Old passport expires in March.\nBring the \"old\" one — and 2 photos."
        tasks.update(tasks.getTask(id)!!.copy(notes = notes))
        assertEquals(notes, tasks.observeTask(id).now()!!.task.notes)
    }

    @Test
    fun `rows carry their list's name`() = runTest {
        val work = lists.create("Work")
        add("At work", listId = work)
        add("At home")
        add("In no list", listId = null)
        val rows = tasks.observeOpenForDay(today, today).now().associateBy { it.task.title }
        assertEquals("Work", rows.getValue("At work").listName)
        assertEquals("Home", rows.getValue("At home").listName)
        assertNull(rows.getValue("In no list").listName)
    }

    @Test
    fun `a list holds all its tasks and splits into the three sections`() = runTest {
        val home = lists.create("Home")
        add("Some day", day = null, listId = home)
        add("Later", today.plusDays(2), listId = home)
        add("Now", today, LocalTime.of(8, 0), listId = home)
        val done = add("Finished", listId = home)
        tasks.complete(done)
        add("Elsewhere")

        val sections = ListSections.of(tasks.observeList(home).now())
        assertEquals(listOf("Some day"), sections.noDay.map { it.task.title })
        assertEquals(listOf("Now", "Later"), sections.scheduled.map { it.task.title })
        assertEquals(listOf("Finished"), sections.done.map { it.task.title })
    }

    @Test
    fun `All holds every task, with and without a list, and counts the open ones`() = runTest {
        val work = lists.create("Work")
        add("At work", listId = work)
        add("At home", day = null)
        add("Loose", listId = null)
        tasks.complete(add("Finished loose", listId = null))
        assertEquals(
            setOf("At work", "At home", "Loose", "Finished loose"),
            tasks.observeAll().now().map { it.task.title }.toSet(),
        )
        assertEquals(3, tasks.observeOpenCount().now())
    }

    @Test
    fun `the open days name each list with an unfinished task on a day once`() = runTest {
        val work = lists.create("Work")
        val sunday = today.plusDays(1)
        add("Bins")
        add("Plants")
        add("Report", listId = work)
        add("Pump", sunday, listId = null)
        add("Parcel", today.minusDays(1))
        add("Some day", day = null)
        tasks.complete(add("Finished", today.plusDays(2)))
        assertEquals(
            setOf(
                OpenDay(today, TaskList.HOME_ID),
                OpenDay(today, work),
                OpenDay(sunday, null),
                OpenDay(today.minusDays(1), TaskList.HOME_ID),
            ),
            tasks.observeOpenDays().now(),
        )
    }

    @Test
    fun `a repeating task is on one open day, which moves on when it is finished`() = runTest {
        val id = addRepeating("Plants", RepeatRule.Daily)
        assertUpdates(
            tasks.observeOpenDays(),
            before = { it == setOf(OpenDay(today, TaskList.HOME_ID)) },
            after = { it == setOf(OpenDay(today.plusDays(1), TaskList.HOME_ID)) },
        ) { tasks.complete(id) }
    }

    @Test
    fun `tasks with reminders are the unfinished ones with a day and a time`() = runTest {
        add("Timed", time = LocalTime.of(14, 55))
        add("Untimed")
        add("No day", day = null, time = LocalTime.of(7, 0))
        tasks.complete(add("Finished timed", time = LocalTime.of(9, 0)))
        add("Carried timed", today.minusDays(2), LocalTime.of(9, 0))
        assertEquals(setOf("Timed", "Carried timed"), tasks.openTasksWithReminder().map { it.title }.toSet())
    }

    // Live updates

    @Test
    fun `day screens update after every write`() = runTest {
        assertUpdates(
            tasks.observeOpenForDay(today, today),
            before = { it.isEmpty() },
            after = { rows -> rows.map { it.task.title } == listOf("Buy stamps") },
        ) { add("Buy stamps") }

        val id = tasks.observeOpenForDay(today, today).now().single().task.id
        assertUpdates(
            tasks.observeDoneForDay(today, today),
            before = { it.isEmpty() },
            after = { rows -> rows.map { it.task.id } == listOf(id) },
        ) { tasks.complete(id) }
    }

    @Test
    fun `rows update when a step changes`() = runTest {
        val id = add("Renew passport")
        val step = tasks.addStep(id, "Pay the fee")
        for (rows in listOf(tasks.observeOpenForDay(today, today), tasks.observeAll())) {
            assertUpdates(
                rows,
                before = { !it.single().steps.single().done },
                after = { it.single().steps.single().done },
            ) { tasks.setStepDone(step, done = true) }
            tasks.setStepDone(step, done = false)
        }
    }

    @Test
    fun `the detail sheet updates when a step changes`() = runTest {
        val id = add("Renew passport")
        assertUpdates(
            tasks.observeTask(id),
            before = { it!!.steps.isEmpty() },
            after = { it!!.steps.map { step -> step.title } == listOf("Pay the fee") },
        ) { tasks.addStep(id, "Pay the fee") }
    }
}
