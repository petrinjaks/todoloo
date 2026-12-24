package app.todoloo.ui

import android.os.Looper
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
import app.todoloo.fake.InMemoryAppContainer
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

/** Deleting a task in its sheet, through the whole app: no question, and Undo on the screen under the sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class DeleteWithUndoTest {

    private val container = InMemoryAppContainer.preview()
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

    /** Waits for [label] to show. A list's tasks are put in order on another thread, in real time. */
    private fun await(label: String): SemanticsNode {
        val giveUp = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (true) {
            node(label)?.let { return it }
            check(System.nanoTime() < giveUp) { "$label does not show" }
            Thread.sleep(20)
            idle(20)
        }
    }

    /** What shows or is described by [label]; something that can be tapped comes first. */
    private fun node(label: String): SemanticsNode? =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            .filter { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(label)
            }
            .maxByOrNull { if (SemanticsActions.OnClick in it.config) 1 else 0 }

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
