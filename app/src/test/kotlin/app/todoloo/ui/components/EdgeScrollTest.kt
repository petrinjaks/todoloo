package app.todoloo.ui.components

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How fast something scrolls under a dragged finger. From 0 to 500 is in view, and the edges are 56 pixels high. */
class EdgeScrollTest {

    private val edge = EdgeScroll(ScrollableState { it }, TestScope(), Density(1f))

    private fun speed(from: Float, y: Float, moreAbove: Boolean = true, moreBelow: Boolean = true) =
        edge.speedAt(from, y, start = 0f, end = 500f, moreAbove, moreBelow)

    @Test
    fun `it scrolls towards the edge the finger is near, and faster nearer to it`() {
        assertEquals(0f, speed(from = 250f, y = 60f))
        assertEquals(0f, speed(from = 250f, y = 440f))
        assertTrue(speed(from = 250f, y = 40f) < 0f)
        assertTrue(speed(from = 250f, y = 10f) < speed(from = 250f, y = 40f))
        assertEquals(-speed(from = 250f, y = 10f), speed(from = 250f, y = 490f))
        assertEquals("no faster past the edge", speed(from = 250f, y = 0f), speed(from = 250f, y = -300f))
    }

    @Test
    fun `it does not scroll where there is no more, or when the finger comes from the edge`() {
        assertEquals(0f, speed(from = 250f, y = 10f, moreAbove = false))
        assertEquals(0f, speed(from = 250f, y = 490f, moreBelow = false))
        assertEquals("picked up at the top and dragged down", 0f, speed(from = 10f, y = 30f))
        assertEquals("picked up at the bottom and dragged up", 0f, speed(from = 490f, y = 470f))
        assertTrue("picked up there and dragged on", speed(from = 10f, y = -20f) < 0f)
    }
}
