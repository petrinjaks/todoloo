package app.todoloo.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which lines move together and make room when a step is dragged. A line is 10 pixels high. */
class StepDragTest {

    /** Clothes with Socks and Boots, Papers with Passport, Torch. */
    private val steps = listOf(step(1), step(11, 1), step(12, 1), step(2), step(21, 2), step(3))

    private fun step(id: Long, parentId: Long? = null) = StepLine(id, parentId)
    private fun field(parentId: Long? = null) = StepLine(null, parentId)

    @Test
    fun `a step moves with the ones under it, and only among the ones beside it`() {
        assertEquals(listOf(0..2, 3..4, 5..5), steps.blocksBeside(3))
        assertEquals(listOf(1..1, 2..2), steps.blocksBeside(12))
        assertEquals(listOf(4..4), steps.blocksBeside(21))
        assertNull("it has none beside it", StepDrag.of(21, steps, 10f))
    }

    @Test
    fun `the field for a new step goes with the step it is before, and otherwise stays last`() {
        assertEquals("last of all", listOf(0..2, 3..4, 5..5), (steps + field()).blocksBeside(1))
        assertEquals("before Papers", listOf(0..2, 3..5, 6..6), steps.with(3, field()).blocksBeside(1))
        assertEquals("before Clothes", listOf(0..3, 4..5, 6..6), steps.with(0, field()).blocksBeside(1))
        assertEquals("last under Clothes", listOf(0..3, 4..5, 6..6), steps.with(3, field(1)).blocksBeside(1))
        assertEquals(listOf(1..1, 2..2), steps.with(3, field(1)).blocksBeside(11))
        assertEquals("before Boots", listOf(1..1, 2..3), steps.with(2, field(1)).blocksBeside(11))
        assertEquals("last under the last", listOf(0..2, 3..4, 5..6), (steps + field(3)).blocksBeside(1))
    }

    @Test
    fun `a step takes the place of the last one whose middle it has passed`() {
        val drag = StepDrag.of(3, steps, 10f)!!
        fun toIdAt(by: Float) = drag.apply { dragTo(by) }.toId
        assertNull(toIdAt(-9f))
        assertEquals("past the middle of Papers and Passport", 2L, toIdAt(-11f))
        assertEquals(2L, toIdAt(-34f))
        assertEquals(1L, toIdAt(-36f))
        assertEquals(listOf(10f, 10f, 10f, 10f, 10f, 0f), steps.indices.map(drag::aside))
        assertEquals(2L, toIdAt(-20f))
        assertEquals(listOf(0f, 0f, 0f, 10f, 10f, 0f), steps.indices.map(drag::aside))
        assertNull("back in its place", toIdAt(5f))
        assertEquals("there is nothing below it", 0f, drag.shift(5, aside = 0f))
    }

    @Test
    fun `a step with others under it takes them along, and the ones it passes make room for all of them`() {
        val drag = StepDrag.of(1, steps, 10f)!!
        drag.dragTo(11f)
        assertEquals(2L, drag.toId)
        assertEquals(listOf(11f, 11f, 11f, -30f, -30f, 0f), steps.indices.map { drag.shift(it, drag.aside(it)) })
        drag.dragTo(500f)
        assertEquals(3L, drag.toId)
        assertEquals("it stops at the end", listOf(30f, 30f, 30f, -30f, -30f, -30f), steps.indices.map { drag.shift(it, drag.aside(it)) })
    }

    private fun List<StepLine>.with(at: Int, line: StepLine) = toMutableList().apply { add(at, line) }
}
