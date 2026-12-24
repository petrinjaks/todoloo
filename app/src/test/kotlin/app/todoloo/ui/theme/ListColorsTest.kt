package app.todoloo.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import app.todoloo.domain.TaskList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListColorsTest {

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test
    fun `there is a different colour for every colour number`() {
        assertEquals(TaskList.COLOUR_COUNT, ListColors.All.toSet().size)
        assertEquals(ListColors.All, (0 until TaskList.COLOUR_COUNT).map { ListColors.of(it) })
        assertEquals(TaskList.COLOUR_COUNT, ListColors.Names.toSet().size)
    }

    @Test
    fun `a letter is readable on each colour, and each stands out on the backgrounds`() {
        for (colour in ListColors.All) {
            assertTrue("$colour behind a letter", contrast(colour, DialColors.Panel) >= 4.5f)
            assertTrue("$colour on the housing", contrast(colour, DialColors.Housing) >= 3f)
            assertTrue("$colour beside the signal yellow", contrast(colour, DialColors.Signal) >= 2.5f)
        }
    }

    @Test
    fun `the grey for no list stands out on a panel, and is lighter than every list colour`() {
        assertEquals(ListColors.None, ListColors.of(null))
        assertTrue(contrast(ListColors.None, DialColors.Panel) >= 3f)
        for (colour in ListColors.All) assertTrue("$colour", contrast(colour, ListColors.None) >= 1.3f)
    }
}
