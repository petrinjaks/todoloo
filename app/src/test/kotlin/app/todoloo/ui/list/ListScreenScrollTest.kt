package app.todoloo.ui.list

import android.os.Looper
import android.view.View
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
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRow
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.quickadd.QuickAddDraft
import app.todoloo.ui.quickadd.QuickAddUiState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.Instant
import java.time.LocalDate

/** What a list screen has in view when its tasks arrive and change. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class ListScreenScrollTest {

    private val today: LocalDate = SampleData.REFERENCE_DAY
    private var state by mutableStateOf(ListUiState.Loading)
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    @Before
    fun openScreen() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val quickAdd = QuickAddUiState.build(
            QuickAddDraft(), today, SettingsRepository.DEFAULT_PRESET_TIMES, listOf(TaskList(TaskList.HOME_ID, "Home")), allowNoDay = true,
        )
        val actions = ListViewModel(InMemoryAppContainer.preview(), TaskList.HOME_ID)
        activity.setContent {
            ListScreen(state, quickAdd, undo = null, notice = null, today, actions, onBack = {}, onOpenTask = {}, onReminderChosen = {})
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
    fun `a long list opens at its top once its tasks arrive`() {
        show((1L..40L).map { task(it) })

        assertInView("No day", "Task 1", "Task 2")
        assertFalse("the list should be longer than the screen", inView("Task 40"))
    }

    @Test
    fun `a task without a day that joins a long list of scheduled ones is in view`() {
        val scheduled = (1L..20L).map { task(it, day = today.plusDays(2)) }
        show(scheduled)
        assertInView("Scheduled", "Task 1")

        show(scheduled + task(21))
        assertInView("No day", "Task 21", "Scheduled", "Task 1")
    }

    @Test
    fun `finishing the only task without a day and undoing it brings it back into view`() {
        val scheduled = (1L..20L).map { task(it, day = today.plusDays(2)) }
        show(scheduled + task(21))
        show(scheduled + task(21, done = true))
        assertInView("Scheduled", "Task 1")

        show(scheduled + task(21))
        assertInView("No day", "Task 21", "Scheduled")
    }

    @Test
    fun `with Done open, finishing and reopening tasks keeps the top of the list in view`() {
        val finished = (100L..140L).map { task(it, done = true) }
        show(finished + task(1) + task(2), doneExpanded = true)
        assertInView("No day", "Task 1", "Task 2", "Done · 41", "Task 140")

        show(finished + task(1, done = true) + task(2), doneExpanded = true)
        assertInView("No day", "Task 2", "Done · 42", "Task 140")

        show(finished.dropLast(1) + task(140) + task(1) + task(2), doneExpanded = true)
        assertInView("No day", "Task 1", "Task 2", "Task 140", "Done · 40", "Task 139")
    }

    @Test
    fun `a list scrolled down does not move when tasks join or leave above what is in view`() {
        val tasks = (1L..60L).map { task(it, day = today.plusDays(2), steps = 8) }
        show(tasks)
        scrollBy(3_000f)
        val places = places()
        assertTrue("the list is scrolled down", places.isNotEmpty() && "Task 1" !in places)

        show(tasks + task(61, steps = 8))
        assertEquals("a first task without a day", places, places())
        show(tasks + task(61, steps = 8) + task(62))
        assertEquals("another one", places, places())
        show(tasks.drop(1) + task(61, steps = 8) + task(62))
        assertEquals("a task above is finished", places, places())
        show(tasks + task(61, steps = 8) + task(62))
        assertEquals("and brought back", places, places())
    }

    @Test
    fun `the task at the top of a list scrolled down makes room when it goes, and is back in its place after Undo`() {
        val tasks = (1L..60L).map { task(it, day = today.plusDays(2), steps = 2) }
        show(tasks)
        val listTop = placeOf("Scheduled")
        scrollBy(3_000f)
        val top = (1L..60L).first { inView("Task $it") }
        // It is the first row, with only a little of it scrolled away.
        scrollBy(placeOf("Task $top") - listTop + 17f)
        val before = places()
        assertFalse(before.keys.any { it.endsWith(" of ${top - 1}") })
        fun after(change: (TaskRow) -> TaskRow?) = tasks.mapNotNull { if (it.task.id == top) change(it) else it }

        val gone = listOf(
            "moved to another day" to after { task(top, day = today.plusDays(9), steps = 2) },
            "finished" to after { task(top, done = true) },
            "deleted" to after { null },
        )
        for ((what, rows) in gone) {
            show(rows)
            assertFalse("Task $top is $what", inView("Task $top"))
            assertInView("Task ${top + 1}", "Task ${top + 2}")
            show(tasks)
            assertEquals("Task $top was $what", before, places())
        }

        show(after { null })
        scrollBy(1_000f)
        val scrolled = places()
        show(tasks)
        assertEquals("the list was scrolled since", scrolled, places())
    }

    @Test
    fun `with the Done section at the top, reopening a finished task leaves it there`() {
        val open = (1L..10L).map { task(it, steps = 8) }
        val done = (100L..140L).map { task(it, done = true) }
        show(open + done, doneExpanded = true)
        val top = placeOf("No day")
        while (!inView("Done · 41")) scrollBy(300f)
        scrollBy(placeOf("Done · 41") - top)
        val header = placeOf("Done · 41")
        assertFalse("nothing open is in view", inView("Task 10"))

        show(open + done.drop(1) + task(100, steps = 8), doneExpanded = true)
        assertEquals(header, placeOf("Done · 40"))
        assertFalse(inView("Task 100"))
    }

    @Test
    fun `only the rows in view are made`() {
        show((1L..500L).map { task(it, steps = 6) })
        assertInView("Task 1", "Step 6 of 1")
        val made = nodes().count { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("Task ") } == true }
        assertTrue("$made rows were made", made < 20)
    }

    private fun task(id: Long, day: LocalDate? = null, done: Boolean = false, steps: Int = 0): TaskRow {
        val created = Instant.EPOCH.plusSeconds(id)
        return TaskRow(
            Task(id, "Task $id", day = day, createdAt = created, completedAt = created.takeIf { done }),
            listName = "Home",
            steps = (1..steps).map { Step(id * 1_000 + it, taskId = id, title = "Step $it of $id", position = it) },
        )
    }

    private fun show(rows: List<TaskRow>, doneExpanded: Boolean = false) {
        state = ListUiState.build(TaskList.HOME_ID, listOf(TaskList(TaskList.HOME_ID, "Home")), rows, today, doneExpanded)
        settle()
    }

    private fun scrollBy(pixels: Float) {
        nodes().first { SemanticsActions.ScrollBy in it.config }.config[SemanticsActions.ScrollBy].action!!(0f, pixels)
        settle()
    }

    /** Where each task and step in view is, by its title. */
    private fun places(): Map<String, Float> = shown().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text to node.positionInRoot.y }
    }.filter { (title, _) -> title.startsWith("Task ") || title.startsWith("Step ") }.toMap()

    private fun placeOf(text: String): Float =
        shown().single { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true }.positionInRoot.y

    private fun assertInView(vararg texts: String) = texts.forEach { assertTrue("$it should be in view", inView(it)) }

    private fun inView(text: String): Boolean =
        shown().any { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
        }

    /** What is in view. A lazy column keeps some of what has left the view, to use it again. */
    private fun shown(): List<SemanticsNode> = nodes().filter { it.layoutInfo.isPlaced && !it.boundsInRoot.isEmpty }

    private fun nodes(): List<SemanticsNode> =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)

    /** Lets pending work finish; nothing is drawn here, so the layout is asked for. */
    private fun settle() = repeat(2) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        (composeView as RootForTest).measureAndLayoutForTest()
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }
}
