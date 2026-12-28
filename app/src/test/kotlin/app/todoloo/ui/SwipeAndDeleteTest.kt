package app.todoloo.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.LocalAppContainer
import app.todoloo.domain.Step
import app.todoloo.domain.StepPlace
import app.todoloo.domain.Task
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.Duration

/** Swiping tasks and deleting them in their sheet, through the whole app: no question, and Undo on the screen shown. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class SwipeAndDeleteTest {

    private val container = InMemoryAppContainer.preview()
    private val tomorrow = SampleData.REFERENCE_DAY.plusDays(1)
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    @Before
    fun openApp() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                TodolooRoot(requestedDay = null, onRequestedDayHandled = {})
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
    fun `Delete task on Today closes the sheet and offers Undo, which brings the task back`() = deleteAndUndo()

    @Test
    fun `Delete task on a list's screen offers Undo there`() {
        click("Lists")
        click("Home")
        deleteAndUndo()
    }

    @Test
    fun `on Today a task swiped left is deleted, and one swiped right goes to tomorrow`() {
        checkSwipe("Pick up parcel", by = -200f, says = "Deleted: Pick up parcel") { assertNull(task("Pick up parcel")) }
        checkSwipe("Pick up parcel", by = 200f, says = "Moved to tomorrow: Pick up parcel") {
            assertEquals(tomorrow, task("Pick up parcel")?.day)
        }
    }

    @Test
    fun `in a list a task swiped left is deleted, and one swiped right goes to tomorrow, with or without a day`() {
        click("Lists")
        click("Home")
        for (title in listOf("Plan the spring trip", "Pick up parcel")) {
            checkSwipe(title, by = -200f, says = "Deleted: $title") { assertNull(task(title)) }
            checkSwipe(title, by = 200f, says = "Moved to tomorrow: $title") { assertEquals(tomorrow, task(title)?.day) }
        }
    }

    @Test
    fun `a finished task is deleted by a swipe to the left, on Today and in a list`() {
        val title = "Book car service"
        checkSwipe(title, by = -200f, says = "Deleted: $title") { assertNull(task(title)) }
        click("Lists")
        click("Home")
        click("Show")
        checkSwipe(title, by = -200f, says = "Deleted: $title") { assertNull(task(title)) }
    }

    @Test
    fun `a subtask is ticked on Today and in a list, with the ones under it and without its task`() {
        val parcel = 12L
        val steps = runBlocking {
            val bag = container.tasks.addStep(parcel, "Take a bag")
            listOf(bag, container.tasks.addStep(parcel, "A big one", StepPlace(parentId = bag)))
        }
        fun done() = container.store.state.value.steps.filter { it.id in steps && it.done }.map { it.title }

        tick("Take a bag")
        assertEquals(listOf("Take a bag", "A big one"), done())
        click("Lists")
        click("Home")
        tick("A big one")
        assertEquals(listOf("Take a bag"), done())
        assertNull(task("Pick up parcel")?.completedAt)
    }

    @Test
    fun `a task deleted with its subtasks comes back with them`() {
        click("Lists")
        click("All")
        val before = container.store.state.value.steps.toSet()
        swipe(await("Renew passport"), by = -200f)
        assertEquals(emptySet<Step>(), container.store.state.value.steps.toSet())
        click("Undo")
        assertEquals(before, container.store.state.value.steps.toSet())
        await("Pay the fee")
    }

    /** Taps the check circle of [title]. */
    private fun tick(title: String) {
        await(title)
        val circle = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(title) }
        assertTrue(circle.config[SemanticsActions.OnClick].action!!())
        settle()
    }

    /** Swipes the task, checks the undo bar and with [change] what was stored, then undoes it. */
    private fun checkSwipe(title: String, by: Float, says: String, change: () -> Unit) {
        val before = container.store.state.value.tasks.toSet()
        val row = await(title)
        val shown = row.texts()
        swipe(row, by)
        assertNotNull(says, node(says))
        change()
        awaitUntil("$title still shows as it was") { node(title)?.texts() != shown }

        click("Undo")
        assertNull(node(says))
        assertEquals(before, container.store.state.value.tasks.toSet())
        awaitUntil("$title does not show as it was") { node(title)?.texts() == shown }
    }

    private fun task(title: String): Task? = container.store.state.value.tasks.singleOrNull { it.title == title }

    /** Moves a finger over [row], [by] pixels to the side. */
    private fun swipe(row: SemanticsNode, by: Float) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, row.boundsInRoot.center.y, 0)
            composeView.dispatchTouchEvent(event)
            event.recycle()
            idle(16)
        }
        send(MotionEvent.ACTION_DOWN, 180f)
        for (step in 1..8) send(MotionEvent.ACTION_MOVE, 180f + by * step / 8)
        send(MotionEvent.ACTION_UP, 180f + by)
        settle()
    }

    private fun deleteAndUndo() {
        val before = container.store.state.value
        click("Pick up parcel")
        click("Delete task")
        assertNull("the sheet is closed", node("Delete task"))
        assertFalse(container.store.state.value.tasks.any { it.title == "Pick up parcel" })
        assertNotNull(node("Deleted: Pick up parcel"))

        click("Undo")
        assertNull(node("Deleted: Pick up parcel"))
        await("Pick up parcel")
        assertEquals(before.tasks.toSet(), container.store.state.value.tasks.toSet())
    }

    private fun click(label: String) {
        val tap = checkNotNull(await(label).config.getOrNull(SemanticsActions.OnClick)?.action) { "$label cannot be tapped" }
        assertTrue("$label did not take the tap", tap())
        settle()
    }

    /** Waits for [label] to show. */
    private fun await(label: String): SemanticsNode {
        awaitUntil("$label does not show") { node(label) != null }
        return node(label)!!
    }

    /** Waits until [met]. A list's tasks are put in order on another thread, in real time. */
    private fun awaitUntil(failure: String, met: () -> Boolean) {
        val giveUp = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!met()) {
            check(System.nanoTime() < giveUp) { failure }
            Thread.sleep(20)
            idle(20)
        }
    }

    private fun SemanticsNode.texts(): List<String> = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** What shows or is described by [label]; something that can be tapped comes first. */
    private fun node(label: String): SemanticsNode? =
        nodes()
            .filter { node ->
                label in node.texts() ||
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(label)
            }
            .maxByOrNull { if (SemanticsActions.OnClick in it.config) 1 else 0 }

    private fun nodes(): List<SemanticsNode> =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    /** Lets pending work finish, well within the time the undo bar shows; nothing is drawn here, so the layout is asked for. */
    private fun settle() = repeat(2) { idle(500) }

    private fun idle(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        (composeView as RootForTest).measureAndLayoutForTest()
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }
}
