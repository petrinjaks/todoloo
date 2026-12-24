package app.todoloo.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import app.todoloo.domain.Formats
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.ListColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.LocalDate

/** The calendar as laid out and drawn: its months, and the dots under its days. One dp is one pixel. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class DialCalendarTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 19)
    private var selected: LocalDate by mutableStateOf(LocalDate.of(2026, 12, 24))
    private val marks = mapOf(
        today to DayMark(listOf(0, 6, null), "open tasks in Home, Car and without a list"),
        selected to DayMark(listOf(7), "open tasks in Boat"),
        LocalDate.of(2027, 1, 5) to DayMark(listOf(2), "open tasks in Garden"),
    )
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View
    private var picked: LocalDate? = null
    private var savedState by mutableStateOf(SaveableStateRegistry(restoredValues = null) { true })
    private var open by mutableStateOf(true)

    @Before
    fun openCalendar() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides savedState) {
                Box(Modifier.background(DialColors.Panel)) {
                    if (open) DialCalendar(today, selected, marks, onPick = { picked = it }, onCancel = {})
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        settle()
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    @Test
    fun `it opens on the month of the selected day, and a tap picks a day`() {
        assertNotNull(heading("December 2026"))
        assertNotNull(day("Tuesday 1 December"))
        assertNull("the next month is out of view", day("Monday 4 January"))
        tap("Wednesday 30 December")
        assertEquals(LocalDate.of(2026, 12, 30), picked)
    }

    @Test
    fun `swiping sideways changes the month, there and back`() {
        swipe(from = 300f, to = 60f)
        assertNotNull(heading("January 2027"))
        assertNotNull(day("Tuesday 5 January, open tasks in Garden"))
        swipe(from = 60f, to = 300f)
        swipe(from = 60f, to = 300f)
        assertNotNull(heading("November 2026"))
        assertNull("a swipe picks no day", picked)
    }

    @Test
    fun `a rotation in the middle of a swipe leaves a whole month in view`() {
        val monday = day("Monday 14 December")!!.boundsInRoot
        for (dragged in listOf(60f, 120f, 170f, 240f)) {
            drag(from = 320f, to = 320f - dragged)
            assertNotEquals("the swipe is under way", monday, (day("Monday 14 December") ?: day("Monday 11 January"))!!.boundsInRoot)
            rotate()
            val shown = if (heading("December 2026") != null) "Monday 14 December" else "Monday 11 January"
            assertEquals("after $dragged", monday, day(shown)!!.boundsInRoot)
            if (heading("January 2027") != null) tap("Previous month")
            settle()
        }
    }

    /** What a rotation does to the calendar: it goes, and is built again from the state it saved. */
    private fun rotate() {
        val saved = savedState.performSave()
        open = false
        settle()
        savedState = SaveableStateRegistry(saved) { true }
        open = true
        settle()
    }

    @Test
    fun `the month keys change the month, and quick taps add up`() {
        tap("Previous month")
        settle()
        assertNotNull(heading("November 2026"))
        repeat(3) {
            tap("Next month")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        settle()
        assertNotNull(heading("February 2027"))
    }

    @Test
    fun `it goes to the month of the selected day when that changes, as when a picked day lapses`() {
        swipe(from = 300f, to = 60f)
        selected = LocalDate.of(2026, 12, 25)
        settle()
        assertNotNull("the same month: it stays where it was moved to", heading("January 2027"))
        selected = LocalDate.of(2027, 3, 1)
        settle()
        assertNotNull(heading("March 2027"))
        tap("Next month")
        settle()
        assertNotNull(heading("April 2027"))
    }

    @Test
    fun `the calendar is as high in a month of four weeks as in one of six`() {
        val cancel = nodes().single { it.text() == "Cancel" }.boundsInRoot
        repeat(2) { tap("Next month"); settle() }
        assertNotNull("1 to 28 February 2027 fill four weeks exactly", heading("February 2027"))
        assertEquals(cancel, nodes().single { it.text() == "Cancel" }.boundsInRoot)
        repeat(3) { tap("Next month"); settle() }
        assertNotNull("May 2027 starts on a Saturday", heading("May 2027"))
        assertEquals(cancel, nodes().single { it.text() == "Cancel" }.boundsInRoot)
        assertTrue(day("Monday 31 May")!!.boundsInRoot.bottom < cancel.top)
    }

    @Test
    fun `the Tab key goes through the days in view and on to Cancel, and back to the month keys`() {
        useKeyboard()
        tap("Next month")
        settle()
        focus("Next month")

        val forward = List(32) { press(KeyEvent.KEYCODE_TAB) }
        assertEquals(listOf("Friday 1 January", "Sunday 31 January", "Cancel"), listOf(forward[0], forward[30], forward[31]))
        val back = List(32) { press(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON) }
        assertEquals(listOf("Sunday 31 January", "Friday 1 January", "Next month"), listOf(back[0], back[30], back[31]))
        assertNotNull(heading("January 2027"))
    }

    @Test
    fun `Down and Up go by a week in the month in view, and past its ends to Cancel and the month keys`() {
        useKeyboard()
        // From four to six weeks, beside months with more and with fewer.
        for (month in 0L until 6L) {
            val first = LocalDate.of(2026, 12, 1).plusMonths(month)
            val days = first.datesUntil(first.plusMonths(1)).toList()
            for (key in MONTH_KEYS) {
                focus(key)
                val into = press(KeyEvent.KEYCODE_DPAD_DOWN)
                assertTrue("Down from $key: $into", into in days.map(::spoken))
            }
            for (day in days) {
                val below = day.plusWeeks(1)
                focus(spoken(day))
                assertEquals("Down from $day", if (below.month == day.month) spoken(below) else "Cancel", press(KeyEvent.KEYCODE_DPAD_DOWN))
                val above = day.minusWeeks(1)
                focus(spoken(day))
                val up = press(KeyEvent.KEYCODE_DPAD_UP)
                if (above.month == day.month) assertEquals("Up from $day", spoken(above), up) else assertTrue("Up from $day: $up", up in MONTH_KEYS)
            }
            focus("Cancel")
            assertEquals(spoken(first.plusMonths(1).minusDays(1)), press(KeyEvent.KEYCODE_DPAD_UP))
            tap("Next month")
            settle()
        }
    }

    /** What TalkBack reads for [day]. */
    private fun spoken(day: LocalDate): String =
        Formats.weekdayLong(day) + " " + Formats.dayMonthLong(day) +
            (if (day == today) ", today" else "") + (marks[day]?.let { ", ${it.spoken}" } ?: "")

    /** Opens the calendar again as with a keyboard: only then do keys and days take the focus. */
    private fun useKeyboard() {
        closeActivity()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        openCalendar()
        controller.windowFocusChanged(true)
        awaitNeighbours()
    }

    /** Waits until the months on either side are laid out. That comes a moment later, in real time. */
    private fun awaitNeighbours() {
        val giveUp = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (nodes().none { it.spoken() == "Monday 30 November" }) {
            check(System.nanoTime() < giveUp) { "The month before December was not laid out" }
            Thread.sleep(20)
            settle()
        }
    }

    private fun focus(spoken: String) {
        val node = nodes().first { (it.spoken() ?: it.text()) == spoken && !it.boundsInRoot.isEmpty }
        assertTrue(node.config[SemanticsActions.RequestFocus].action!!())
        settle()
    }

    /** Presses a key of the keyboard and returns what has the focus then. */
    private fun press(keyCode: Int, meta: Int = 0): String? {
        val now = SystemClock.uptimeMillis()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            composeView.dispatchKeyEvent(KeyEvent(now, now, action, keyCode, 0, meta))
        }
        settle()
        return nodes().singleOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }?.let { it.spoken() ?: it.text() }
    }

    @Test
    fun `TalkBack reads what a day is marked with`() {
        assertNotNull(day("Saturday 19 December, today, open tasks in Home, Car and without a list"))
        assertNotNull(day("Thursday 24 December, open tasks in Boat"))
        assertNotNull("no mark, nothing more to read", day("Friday 25 December"))
    }

    @Test
    fun `TalkBack goes on from the last day of the month, instead of scrolling through all the months`() {
        awaitNeighbours()
        val pager = nodes().single { SemanticsProperties.HorizontalScrollAxisRange in it.config }
        val info = checkNotNull(composeView.accessibilityNodeProvider.createAccessibilityNodeInfo(pager.id))
        assertFalse(info.isScrollable)
        assertFalse(AccessibilityAction.ACTION_SCROLL_FORWARD in info.actionList)
        assertFalse(AccessibilityAction.ACTION_SCROLL_BACKWARD in info.actionList)
        assertEquals("the weeks and days of one month", 6 to 7, info.collectionInfo.run { rowCount to columnCount })
    }

    @Test
    fun `today's and the selected day's dots are drawn in the lists' colours, on the panel`() {
        val drawn = draw()
        val todayKey = day("Saturday 19 December, today, open tasks in Home, Car and without a list")!!.boundsInRoot
        assertEquals(DialColors.Signal, drawn.at(todayKey.center.x, todayKey.top + 4))
        assertEquals(
            listOf(DialColors.Panel, ListColors.of(0), DialColors.Panel, ListColors.of(6), DialColors.Panel, ListColors.None, DialColors.Panel),
            listOf(-12f, -8f, -4f, 0f, 4f, 8f, 12f).map { drawn.under(todayKey, it) },
        )
        val selectedKey = day("Thursday 24 December, open tasks in Boat")!!.boundsInRoot
        assertEquals(DialColors.Ink, drawn.at(selectedKey.center.x, selectedKey.top + 4))
        assertEquals(
            listOf(DialColors.Panel, ListColors.of(7), DialColors.Panel),
            listOf(-4f, 0f, 4f).map { drawn.under(selectedKey, it) },
        )
        val unmarked = day("Friday 25 December")!!.boundsInRoot
        assertEquals(DialColors.Panel, drawn.under(unmarked, 0f))
    }

    @Test
    @Config(qualifiers = "w200dp-h720dp-mdpi")
    fun `in a very narrow window no day is drawn over the one before it`() {
        val todayKey = day("Saturday 19 December, today, open tasks in Home, Car and without a list")!!.boundsInRoot
        val drawn = draw()
        assertEquals(DialColors.Signal, drawn.at(todayKey.center.x - 12, todayKey.center.y))
        assertEquals(DialColors.Signal, drawn.at(todayKey.center.x + 12, todayKey.center.y))
    }

    private fun draw(): Bitmap = Bitmap.createBitmap(composeView.width, composeView.height, Bitmap.Config.ARGB_8888)
        .also { composeView.draw(Canvas(it)) }

    private fun Bitmap.at(x: Float, y: Float) = Color(getPixel(x.toInt(), y.toInt()))

    /** The colour in the row of dots under [key], [dx] from its middle. */
    private fun Bitmap.under(key: Rect, dx: Float) = at(key.center.x + dx, key.bottom + 4.5f)

    private fun swipe(from: Float, to: Float) {
        val lift = drag(from, to)
        lift()
        settle()
    }

    /** Moves a finger sideways and leaves it down. Returns what lifts it. */
    private fun drag(from: Float, to: Float): () -> Unit {
        val y = 200f // Among the weeks.
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            composeView.dispatchTouchEvent(event)
            event.recycle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
        send(MotionEvent.ACTION_DOWN, from)
        for (step in 1..8) send(MotionEvent.ACTION_MOVE, from + (to - from) * step / 8)
        return { send(MotionEvent.ACTION_UP, to) }
    }

    private fun tap(spoken: String) {
        val node = nodes().single { it.spoken() == spoken }
        assertTrue(node.config[SemanticsActions.OnClick].action!!())
    }

    private fun heading(text: String): SemanticsNode? =
        nodes().firstOrNull { SemanticsProperties.Heading in it.config && it.text() == text }

    /** The day's key if it is in view: the months on either side are laid out too. */
    private fun day(spoken: String): SemanticsNode? = nodes().firstOrNull { it.spoken() == spoken && !it.boundsInRoot.isEmpty }

    private fun SemanticsNode.spoken(): String? = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()

    private fun SemanticsNode.text(): String? = config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }

    private fun nodes(): List<SemanticsNode> = (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    /** Lets pending work and motion finish, then asks for the layout. */
    private fun settle() = repeat(2) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        (composeView as RootForTest).measureAndLayoutForTest()
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }

    private companion object {
        val MONTH_KEYS = listOf("Previous month", "Next month")
    }
}
