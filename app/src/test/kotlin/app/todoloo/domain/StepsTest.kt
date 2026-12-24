package app.todoloo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StepsTest {

    private fun step(id: Long, title: String, parentId: Long? = null) =
        Step(id = id, taskId = 1, title = title, position = id.toInt(), parentId = parentId)

    /** Those under another step come first here, as their positions may be lower. */
    private val steps = listOf(
        step(1, "Socks", parentId = 5),
        step(2, "Papers"),
        step(3, "Jacket", parentId = 5),
        step(4, "Passport", parentId = 2),
        step(5, "Clothes"),
        step(6, "Snacks"),
    )

    private fun List<Step>.titles() = map { it.title }

    @Test
    fun `each step is followed by the ones under it`() {
        assertEquals(listOf("Papers", "Passport", "Clothes", "Socks", "Jacket", "Snacks"), steps.outline().titles())
        assertEquals(emptyList<Step>(), emptyList<Step>().outline())
    }

    @Test
    fun `a new step is listed where it is put`() {
        fun after(place: StepPlace): String? {
            val listed = steps.withNew("New", taskId = 1, place)
            // Listed again, as the calendar does, it stays there.
            assertEquals(listed, listed.outline())
            return listed.titles().let { it.getOrNull(it.indexOf("New") - 1) }
        }
        assertEquals("last", "Snacks", after(StepPlace()))
        assertEquals("last under a step", "Jacket", after(StepPlace(parentId = 5)))
        assertEquals("first under a step", "Snacks", after(StepPlace(parentId = 6)))
        assertEquals("before a step, after what is under the one above", "Passport", after(StepPlace(beforeId = 5)))
        assertEquals("before a step under a step", "Socks", after(StepPlace(parentId = 5, beforeId = 3)))
        assertEquals("before the first", null, after(StepPlace(beforeId = 2)))
    }

    @Test
    fun `a place that does not exist is the nearest one that does`() {
        assertEquals("under a step that is itself under one", StepPlace(), StepPlace(parentId = 4).within(steps))
        assertEquals("under a step that is gone", StepPlace(), StepPlace(parentId = 99, beforeId = 1).within(steps))
        assertEquals("before a step that is gone", StepPlace(parentId = 5), StepPlace(parentId = 5, beforeId = 99).within(steps))
        assertEquals("before a step elsewhere", StepPlace(), StepPlace(beforeId = 1).within(steps))
    }
}
