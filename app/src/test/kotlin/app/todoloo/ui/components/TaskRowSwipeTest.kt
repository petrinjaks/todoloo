package app.todoloo.ui.components

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/** Swiping a task row to either side. One dp is one pixel, so a third of the row is 120. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class TaskRowSwipeTest {

    private var model by mutableStateOf(TaskRowModel(1, "Buy milk"))
    private var finishing by mutableStateOf(false)
    private var moveLabel by mutableStateOf<String?>("Move to tomorrow")
    private var canDelete by mutableStateOf(true)
    private val done = mutableListOf<String>()
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    @Before
    fun showRow() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            TaskRow(
                model,
                onToggle = {},
                onOpen = { done += "open" },
                finishing = finishing,
                moveLabel = moveLabel,
                onMove = { done += "move" },
                onDelete = if (canDelete) ({ done += "delete" }) else null,
                onStepDone = { id, ticked -> done += "$id $ticked" },
            )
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
    fun `a swipe to the left deletes and one to the right moves`() {
        swipe(-200f)
        assertEquals(listOf("delete"), done)
        awaitRowBack()
        swipe(200f)
        assertEquals(listOf("delete", "move"), done)
    }

    @Test
    fun `the words for what will happen show on the side that opens`() {
        val lift = drag(-60f)
        assertTrue("Delete" in texts())
        assertEquals(-60f, rowLeft())
        lift()
        settle()
        val liftAgain = drag(60f)
        assertTrue("Move to tomorrow" in texts())
        assertEquals(60f, rowLeft())
        liftAgain()
    }

    @Test
    fun `a swipe that is too short does nothing, and the row goes back`() {
        swipe(-100f)
        swipe(100f)
        assertEquals(emptyList<String>(), done)
        assertEquals(0f, rowLeft())
    }

    @Test
    fun `the row does not move to a side with nothing to do`() {
        moveLabel = null
        settle()
        val lift = drag(200f)
        assertEquals(0f, rowLeft())
        lift()
        settle()
        assertEquals(emptyList<String>(), done)
        assertEquals(listOf("Delete"), spokenActions())

        moveLabel = "Move to tomorrow"
        canDelete = false
        settle()
        swipe(-200f)
        assertEquals(emptyList<String>(), done)
        assertEquals(listOf("Move to tomorrow"), spokenActions())
    }

    @Test
    fun `a finger that goes to a side with nothing to do and back does nothing`() {
        moveLabel = null
        settle()
        swipe(150f, 0f)
        assertEquals(emptyList<String>(), done)
        assertEquals(0f, rowLeft())

        swipe(150f, -200f)
        assertEquals(listOf("delete"), done)
    }

    @Test
    fun `a second swipe before the row is gone does nothing`() {
        val calls = soonAfterSwipe {
            drag(150f)()
            idle(300)
            done.toList()
        }
        assertEquals(listOf("move"), calls)
    }

    @Test
    fun `a finished row can only be deleted, and one that is being finished stays put`() {
        finishing = true
        settle()
        swipe(-200f)
        swipe(200f)
        assertEquals(emptyList<String>(), done)
        assertEquals(emptyList<String>(), spokenActions())

        finishing = false
        model = model.copy(done = true)
        settle()
        swipe(200f)
        assertEquals(emptyList<String>(), done)
        assertEquals(listOf("Delete"), spokenActions())
        swipe(-200f)
        assertEquals(listOf("delete"), done)
    }

    @Test
    fun `TalkBack offers both, and they do the same`() {
        assertEquals(listOf("Move to tomorrow", "Delete"), spokenActions())
        row().config[SemanticsActions.CustomActions].forEach { assertTrue(it.action()) }
        assertEquals(listOf("move", "delete"), done)
    }

    @Test
    fun `a row that stays after its swipe is back as soon as it shows the change, and otherwise after a while`() {
        val places = soonAfterSwipe {
            val away = rowLeft()
            model = model.copy(dayLabel = if (model.dayLabel == null) "Tomorrow" else null)
            idle(100)
            away to rowLeft()
        }
        assertEquals(360f to 0f, places)

        assertEquals(360f, soonAfterSwipe { rowLeft() })
        awaitRowBack()
    }

    @Test
    fun `the steps go along with a swipe of their task, but a drag from a step does nothing`() {
        model = model.copy(steps = listOf(StepUi(7, "Oat", done = false), StepUi(8, "Whole", done = true, parentId = 7)))
        settle()
        val place = node("Oat").positionInRoot.x
        val lift = drag(-60f)
        assertEquals(place - 60f, node("Oat").positionInRoot.x)
        lift()
        settle()

        for (y in listOf(node("Oat"), node("Whole")).map { it.boundsInRoot.center.y }) {
            for (by in listOf(-200f, 200f)) {
                val liftFromStep = drag(by, y = y)
                assertEquals(0f, rowLeft())
                liftFromStep()
                settle()
            }
        }
        assertEquals(emptyList<String>(), done)
        swipe(-200f)
        assertEquals(listOf("delete"), done)
    }

    @Test
    fun `what a drag does depends on where the finger came down, however it moves then`() {
        model = model.copy(steps = listOf(StepUi(7, "Oat", done = false)))
        settle()
        drag(-200f, y = 46f, drift = -6f)()
        settle()
        assertEquals("from the first step, up into the row", emptyList<String>(), done)
        assertEquals(0f, rowLeft())

        drag(-200f, y = 41f, drift = 6f)()
        settle()
        assertEquals("from the row, down onto the step", listOf("delete"), done)
    }

    @Test
    fun `the circle of a step ticks it and its title opens the task`() {
        model = model.copy(steps = listOf(StepUi(7, "Oat", done = false), StepUi(8, "Whole", done = true, parentId = 7)))
        settle()
        for (title in listOf("Oat", "Whole")) {
            val y = node(title).boundsInRoot.center.y
            tap(circle(title).boundsInRoot.center.x, y)
            tap(300f, y)
        }
        assertEquals(listOf("7 true", "open", "8 false", "open"), done)
    }

    /**
     * Swipes the row to the right and returns what [look] finds before the row can be back by
     * itself. That wait is in real time, so on a machine that was too slow it is done again.
     */
    private fun <T> soonAfterSwipe(look: () -> T): T {
        repeat(10) {
            done.clear()
            val lift = drag(200f)
            val start = System.nanoTime()
            lift()
            idle(300)
            val found = look()
            if (System.nanoTime() - start < Duration.ofMillis(900).toNanos()) return found
            awaitRowBack()
        }
        error("Too slow to look at the row before it was back")
    }

    /** Waits until a row that is still there comes back after its swipe. That wait is in real time. */
    private fun awaitRowBack() {
        val giveUp = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (rowLeft() != 0f) {
            check(System.nanoTime() < giveUp) { "The row did not come back" }
            Thread.sleep(20)
            idle(20)
        }
    }

    private fun swipe(vararg by: Float) {
        val lift = drag(*by)
        lift()
        settle()
    }

    /**
     * Moves the finger sideways to [by] pixels from where it starts, one after the other, on top of the
     * distance it covers before it counts as a drag, and leaves it down. It comes down at [y] and
     * is [drift] further down from the first move on. Returns what lifts it.
     */
    private fun drag(vararg by: Float, y: Float = 22f, drift: Float = 0f): () -> Unit {
        val start = SystemClock.uptimeMillis()
        val from = 180f
        fun send(action: Int, x: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, if (action == MotionEvent.ACTION_DOWN) y else y + drift, 0)
            composeView.dispatchTouchEvent(event)
            event.recycle()
            idle(16)
        }
        val slop = ViewConfiguration.get(composeView.context).scaledTouchSlop * if (by[0] < 0) -1 else 1
        send(MotionEvent.ACTION_DOWN, from)
        send(MotionEvent.ACTION_MOVE, from + slop)
        var at = 0f
        for (to in by) {
            for (step in 1..8) send(MotionEvent.ACTION_MOVE, from + slop + at + (to - at) * step / 8)
            at = to
        }
        return { send(MotionEvent.ACTION_UP, from + slop + at) }
    }

    private fun tap(x: Float, y: Float) {
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            composeView.dispatchTouchEvent(event)
            event.recycle()
            idle(16)
        }
        settle()
    }

    /** The line of the step called [title], and its check circle. */
    private fun node(title: String): SemanticsNode = nodes().single { title in it.texts() }

    private fun circle(title: String): SemanticsNode =
        nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(title) }

    /** Where the row's own left edge is: its place is 0. */
    private fun rowLeft(): Float = row().positionInRoot.x

    /** The node of the row, which opens the task and has its title. */
    private fun row(): SemanticsNode = nodes().single { "Buy milk" in it.texts() && SemanticsActions.OnClick in it.config }

    private fun spokenActions(): List<String> = row().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    private fun texts(): List<String> = nodes().flatMap { it.texts() }

    private fun SemanticsNode.texts(): List<String> = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun nodes(): List<SemanticsNode> = (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    /** Lets [millis] pass, then asks for the layout: nothing is drawn here. */
    private fun idle(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        (composeView as RootForTest).measureAndLayoutForTest()
    }

    private fun settle() = repeat(2) { idle(1_000) }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }
}
