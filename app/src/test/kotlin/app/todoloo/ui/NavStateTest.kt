package app.todoloo.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavStateTest {

    @Test
    fun `the app starts on the day screen with nothing to go back to`() {
        val nav = NavState()
        assertEquals(Screen.Day, nav.top)
        assertFalse(nav.canGoBack)
        assertEquals(nav, nav.back())
    }

    @Test
    fun `back walks down the stack to Today`() {
        val nav = NavState().push(Screen.Lists).push(Screen.ListOf(3)).push(Screen.Settings)
        assertEquals(Screen.Settings, nav.top)
        val one = nav.back()
        assertEquals(Screen.ListOf(3), one.top)
        val two = one.back()
        assertEquals(Screen.Lists, two.top)
        val three = two.back()
        assertEquals(Screen.Day, three.top)
        assertFalse(three.canGoBack)
    }

    @Test
    fun `back closes an open sheet before it leaves the screen`() {
        val nav = NavState().push(Screen.Lists).push(Screen.ListOf(2)).openTask(14)
        assertTrue(nav.canGoBack)
        val closed = nav.back()
        assertNull(closed.openTask)
        assertEquals(Screen.ListOf(2), closed.top)
    }

    @Test
    fun `a sheet on Today can be closed with back`() {
        val nav = NavState().openTask(10)
        assertTrue(nav.canGoBack)
        assertEquals(NavState(), nav.back())
    }

    @Test
    fun `opening the screen already on top does not stack it twice`() {
        val nav = NavState().push(Screen.Lists).push(Screen.Lists)
        assertEquals(listOf(Screen.Day, Screen.Lists), nav.stack)
    }

    @Test
    fun `a requested day goes home from anywhere and closes the sheet`() {
        val nav = NavState().push(Screen.Lists).push(Screen.ListOf(4)).openTask(20)
        val home = nav.home()
        assertEquals(listOf<Screen>(Screen.Day), home.stack)
        assertNull(home.openTask)
    }

    @Test
    fun `the place survives being saved and restored`() {
        val nav = NavState().push(Screen.Lists).push(Screen.ListOf(42)).openTask(7)
        assertEquals(nav, NavState.decode(nav.encode()))
        val all = NavState().push(Screen.Lists).push(Screen.All)
        assertEquals(all, NavState.decode(all.encode()))
        val settings = NavState().push(Screen.Lists).push(Screen.Settings)
        assertEquals(settings, NavState.decode(settings.encode()))
    }

    @Test
    fun `unreadable saved text falls back to the day screen`() {
        assertEquals(NavState(), NavState.decode(listOf("nonsense", "list:x", "task:y")))
        assertEquals(NavState(), NavState.decode(emptyList()))
    }
}
