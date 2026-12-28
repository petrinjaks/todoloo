package app.todoloo.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What every [CleanUp] must do and, more than that, must not. Run against the fake and against Room. */
abstract class CleanUpContract : RepositoryContract() {

    private val cleanUp: CleanUp get() = repos.cleanUp

    /** Stores a task that was finished at [finished], or is unfinished with null. */
    private suspend fun store(id: Long, title: String, finished: Instant?, day: LocalDate? = today, steps: Int = 0) = tasks.restore(
        TaskDetail(
            Task(id, title, day = day, createdAt = Instant.EPOCH, completedAt = finished),
            (1..steps).map { Step(id * 100 + it, taskId = id, title = "Step $it", position = it) },
        ),
    )

    private fun daysAgo(days: Long): Instant = clock.now.minus(days, ChronoUnit.DAYS)

    private suspend fun titles(): Set<String> = tasks.observeAll().now().map { it.task.title }.toSet()

    @Test
    fun `nothing is deleted before it was chosen how long to keep finished tasks, however old they are`() = runTest {
        store(1, "Old", daysAgo(5_000))
        assertEquals(0, cleanUp.run())
        assertEquals(setOf("Old"), titles())
    }

    @Test
    fun `the first time it is asked, with what each choice would delete, and asking changes nothing`() = runTest {
        val ages = listOf(29L, 31L, 89L, 91L, 92L, 364L, 366L, 800L)
        for (days in ages) store(days, "$days", daysAgo(days))
        fun olderThan(limit: Long) = ages.filter { it > limit }.map { FinishedTask(it, daysAgo(it)) }.toSet()
        val question = CleanUpQuestion(
            DeleteFinishedAfter.DAYS_90,
            mapOf(
                DeleteFinishedAfter.DAYS_30 to olderThan(30),
                DeleteFinishedAfter.DAYS_90 to olderThan(90),
                DeleteFinishedAfter.YEAR_1 to olderThan(365),
                DeleteFinishedAfter.NEVER to emptySet(),
            ),
            at = clock.now,
        )
        assertEquals(question, cleanUp.question())
        assertEquals("it is asked until it is answered", question, cleanUp.question())
        assertEquals(8, titles().size)
        assertEquals(DeleteFinishedAfter.DAYS_90, settings.observeDeleteFinishedAfter().now())

        assertTrue(cleanUp.answer(question, DeleteFinishedAfter.YEAR_1))
        assertEquals(DeleteFinishedAfter.YEAR_1, settings.observeDeleteFinishedAfter().now())
        assertEquals(setOf("29", "31", "89", "91", "92", "364"), titles())
        assertNull("it is asked once", cleanUp.question())
        assertFalse("and answered once", cleanUp.answer(question, DeleteFinishedAfter.DAYS_30))
        assertEquals(0, cleanUp.run())
        assertEquals(DeleteFinishedAfter.YEAR_1, settings.observeDeleteFinishedAfter().now())
    }

    @Test
    fun `with Never as the answer nothing is deleted, then or later`() = runTest {
        store(1, "Old", daysAgo(5_000))
        assertTrue(cleanUp.answer(cleanUp.question()!!, DeleteFinishedAfter.NEVER))
        assertNull(cleanUp.question())
        assertEquals(0, cleanUp.run())
        assertEquals(setOf("Old"), titles())
    }

    @Test
    fun `an answer deletes what the question counted, and not what became due while it was open`() = runTest {
        for (days in listOf(88L, 89L, 100L, 101L)) store(days, "$days", daysAgo(days))
        val question = cleanUp.question()!!
        clock.advanceSeconds(3L * 24 * 60 * 60)
        assertEquals("nothing is chosen yet", 0, cleanUp.run())
        assertTrue(cleanUp.answer(question, DeleteFinishedAfter.DAYS_90))
        assertEquals(setOf("88", "89"), titles())
        assertEquals("the others go at the next start", 2, cleanUp.run())
    }

    @Test
    fun `an answer does nothing when the tasks are no longer those of the question`() = runTest {
        store(1, "Old", daysAgo(100), steps = 1)
        store(2, "Old, without a day", daysAgo(100), day = null)
        val changes = mapOf<String, suspend () -> Unit>(
            "one more is due" to { tasks.update(tasks.getTask(2)!!.copy(day = today)) },
            "one less is due" to { tasks.update(tasks.getTask(2)!!.copy(day = null)) },
            "it was finished at another time" to { tasks.delete(1).also { store(1, "Old", daysAgo(99)) } },
            "it was reopened" to { tasks.reopen(1) },
        )
        for ((change, make) in changes) {
            // Always one that is due, so that there is a question.
            store(3, "Older", daysAgo(200))
            val question = cleanUp.question()!!
            make()
            for (choice in DeleteFinishedAfter.entries) assertFalse("$change, $choice", cleanUp.answer(question, choice))
            assertEquals(change, setOf("Old", "Old, without a day", "Older"), titles())
            assertEquals("$change: nothing is chosen", 0, cleanUp.run())
            assertNotEquals(change, question, cleanUp.question()!!)
        }
        assertTrue("the new question can be answered", cleanUp.answer(cleanUp.question()!!, DeleteFinishedAfter.DAYS_90))
        assertEquals(setOf("Old", "Old, without a day"), titles())
    }

    @Test
    fun `nothing is asked while no task is due`() = runTest {
        store(1, "Finished 89 days ago", daysAgo(89))
        store(2, "Without a day", daysAgo(500), day = null)
        store(3, "Open", null, today.minusDays(500))
        assertNull(cleanUp.question())
        assertEquals(0, cleanUp.run())
    }

    @Test
    fun `a task is kept for the whole time that was chosen, to the moment`() = runTest {
        val ages = mapOf(DeleteFinishedAfter.DAYS_30 to 30L, DeleteFinishedAfter.DAYS_90 to 90L)
        for ((choice, days) in ages) {
            settings.setDeleteFinishedAfter(choice)
            store(days, "Task", daysAgo(days).plusMillis(1))
            assertEquals("$choice, a moment before", 0, cleanUp.run())
            clock.now = clock.now.plusMillis(1)
            assertEquals("$choice, at that moment", 1, cleanUp.run())
        }

        settings.setDeleteFinishedAfter(DeleteFinishedAfter.YEAR_1)
        clock.setLocal(LocalDate.of(2028, 3, 1), 12)
        store(1, "A year with a leap day ago", LocalDate.of(2027, 3, 1).atTime(12, 0).atZone(clock.zone).toInstant())
        store(2, "A minute less", LocalDate.of(2027, 3, 1).atTime(12, 1).atZone(clock.zone).toInstant())
        assertEquals(1, cleanUp.run())
        assertEquals(setOf("A minute less"), titles())
    }

    @Test
    fun `the days are those of the phone's time zone`() = runTest {
        // Summer time began on 28 March: 90 days back is the same time of the day, 89 days and 23 hours ago.
        clock.zoneId = ZoneId.of("Europe/Zagreb")
        clock.setLocal(LocalDate.of(2027, 5, 1), 10)
        settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_90)
        store(1, "At ten", LocalDate.of(2027, 1, 31).atTime(10, 0).atZone(clock.zone).toInstant())
        store(2, "A minute later", LocalDate.of(2027, 1, 31).atTime(10, 1).atZone(clock.zone).toInstant())
        assertEquals(1, cleanUp.run())
        assertEquals(setOf("A minute later"), titles())
    }

    @Test
    fun `with Never nothing is ever asked or deleted`() = runTest {
        store(1, "Very old", daysAgo(9_000))
        settings.setDeleteFinishedAfter(DeleteFinishedAfter.NEVER)
        assertNull(cleanUp.question())
        assertEquals(0, cleanUp.run())
        assertEquals(setOf("Very old"), titles())
    }

    @Test
    fun `it counts from when a task was finished, not from its day`() = runTest {
        settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_90)
        store(1, "Finished late, last week", daysAgo(7), day = today.minusDays(400))
        store(2, "Finished early, long ago", daysAgo(100), day = today.plusDays(3))
        assertEquals(1, cleanUp.run())
        assertEquals(setOf("Finished late, last week"), titles())
    }

    @Test
    fun `open tasks, carried-over ones and tasks without a day are never deleted`() = runTest {
        for (choice in DeleteFinishedAfter.entries) {
            settings.setDeleteFinishedAfter(choice)
            store(1, "Carried over", null, today.minusDays(4_000), steps = 2)
            store(2, "Open today", null)
            store(3, "Open later", null, today.plusDays(4))
            store(4, "Open without a day", null, day = null)
            store(5, "Finished without a day", daysAgo(4_000), day = null, steps = 1)
            assertEquals(0, cleanUp.run())
        }
        assertEquals(5, titles().size)
        assertEquals(2, tasks.observeTask(1).now()!!.steps.size)
        assertEquals(1, tasks.observeTask(5).now()!!.steps.size)
    }

    @Test
    fun `the steps go with their task, those of other tasks stay`() = runTest {
        settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_30)
        store(1, "Old", daysAgo(31), steps = 3)
        store(2, "Recent", daysAgo(29), steps = 2)
        store(3, "Open", null, steps = 1)
        assertEquals(1, cleanUp.run())
        assertNull(tasks.observeTask(1).now())
        assertEquals(2, tasks.observeTask(2).now()!!.steps.size)
        assertEquals(1, tasks.observeTask(3).now()!!.steps.size)
        // Its steps are really gone: a task with their ids can be stored.
        store(1, "Old", daysAgo(0), steps = 3)
        assertEquals(3, tasks.observeTask(1).now()!!.steps.size)
    }

    @Test
    fun `deleting an old occurrence of a repeating task leaves the next one as it is`() = runTest {
        settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_30)
        val id = tasks.add(NewTask("Water the plants", day = today, reminderTime = LocalTime.of(9, 0)))
        tasks.addStep(id, "Fill the can")
        tasks.update(tasks.getTask(id)!!.copy(repeatRule = RepeatRule.Weekly(today.dayOfWeek)))
        val nextId = tasks.complete(id)!!.nextTaskId!!
        val next = tasks.observeTask(nextId).now()

        clock.advanceSeconds(31L * 24 * 60 * 60)
        assertEquals(1, cleanUp.run())
        assertNull(tasks.getTask(id))
        assertEquals(next, tasks.observeTask(nextId).now())
        val after = tasks.getTask(tasks.complete(nextId)!!.nextTaskId!!)!!
        assertEquals("it goes on repeating", RepeatRule.Weekly(today.dayOfWeek), after.repeatRule)
        assertEquals(0, cleanUp.run())
    }

    @Test
    fun `a task that was reopened and finished again counts from then`() = runTest {
        settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_30)
        store(1, "Report", daysAgo(29))
        tasks.reopen(1)
        clock.advanceSeconds(5L * 24 * 60 * 60)
        assertEquals("open now", 0, cleanUp.run())
        tasks.complete(1)
        assertEquals(0, cleanUp.run())
        clock.advanceSeconds(30L * 24 * 60 * 60)
        assertEquals(1, cleanUp.run())
    }
}
