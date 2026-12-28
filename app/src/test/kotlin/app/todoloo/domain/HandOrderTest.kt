package app.todoloo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class HandOrderTest {

    @Test
    fun `a position is found between two others, before the first and after the last`() {
        assertEquals(15, HandOrder.between(10, 20))
        assertEquals(-15, HandOrder.between(-20, -10))
        assertEquals(10 - HandOrder.GAP, HandOrder.between(null, 10))
        assertEquals(10 + HandOrder.GAP, HandOrder.between(10, null))
        assertEquals(11, HandOrder.between(10, 12))
    }

    @Test
    fun `there is none between neighbours or past the last number`() {
        assertNull(HandOrder.between(10, 11))
        assertNull(HandOrder.between(-11, -10))
        assertNull(HandOrder.between(Int.MAX_VALUE, null))
        assertNull(HandOrder.between(null, Int.MIN_VALUE))
        assertEquals(0, HandOrder.between(Int.MIN_VALUE + 1, Int.MAX_VALUE))
    }

    @Test
    fun `a position after others is past the highest, or any when none has one`() {
        assertEquals(30 + HandOrder.GAP, HandOrder.after(null, 30, 20))
        assertEquals(HandOrder.between(null, null), HandOrder.after(null, null))
        assertNull(HandOrder.after(Int.MAX_VALUE, 3))
    }

    @Test
    fun `spaced out tasks are in the same order with room between all of them`() {
        fun task(id: Long, position: Int?) = Task(id, "Task $id", position = position, createdAt = Instant.EPOCH.plusSeconds(id))
        val tasks = listOf(task(1, 7), task(2, null), task(3, 6), task(4, 7), task(5, null))
        val positions = HandOrder.spacedOut(tasks)
        assertEquals(listOf(2L, 5L, 3L, 1L, 4L), tasks.map { it.id }.sortedBy(positions::getValue))
        assertEquals(List(4) { HandOrder.GAP }, positions.values.sorted().zipWithNext { a, b -> b - a })
    }
}
