package app.todoloo.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ListMarkTest {

    @Test
    fun `the mark is the first letter as a capital`() {
        assertEquals("W", listMark("Work"))
        assertEquals("G", listMark("  garden"))
        assertEquals("Š", listMark("škola"))
        assertEquals("2", listMark("2027 plans"))
    }

    @Test
    fun `a sign made of several characters stays whole`() {
        assertEquals("\uD83C\uDFE0", listMark("\uD83C\uDFE0 House"))
        assertEquals("Z\u030C", listMark("z\u030Civot"))
        assertEquals("", listMark(" "))
    }
}
