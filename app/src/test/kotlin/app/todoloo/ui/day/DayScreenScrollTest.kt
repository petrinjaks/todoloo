package app.todoloo.ui.day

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
import androidx.lifecycle.SavedStateHandle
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
import java.time.LocalTime

/** What the day screen has in view when its tasks, its day and its list change. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class DayScreenScrollTest {

    private val today: LocalDate = SampleData.REFERENCE_DAY
    private val lists = listOf(TaskList(TaskList.HOME_ID, "Home"), TaskList(2, "Work"))
    private var state by mutableStateOf(DayUiState.loading(today, today))
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    @Before
    fun openScreen() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val quickAdd = QuickAddUiState.build(
            QuickAddDraft(day = today), today, SettingsRepository.DEFAULT_PRESET_TIMES, lists, allowNoDay = false,
        )
        val actions = DayViewModel(InMemoryAppContainer.preview(), SavedStateHandle())
        activity.setContent {
            DayScreen(state, quickAdd, undo = null, actions, onOpenLists = {}, onOpenTask = {}, onReminderChosen = {})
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
    fun `a day opens at its top, and so does another day or list after scrolling`() {
        show()
        assertTrue(inView("Task 1"))
        scrollDown()

        show(day = today.plusDays(1))
        assertTrue("another day", inView("Task 1"))
        scrollDown()
        show(day = today.plusDays(1), shownList = null)
        assertTrue("another list", inView("Task 1"))
    }

    @Test
    fun `giving the first task in view a reminder, which sorts it first, leaves the others where they are`() {
        show()
        scrollDown()
        val first = (1L..40L).first { inView("Task $it") }
        fun place() = nodes().single { it.layoutInfo.isPlaced && it.shows("Task ${first + 2}") }.positionInRoot.y
        // The row before it is out of view.
        while (inView("Step 4 of ${first - 1}")) scrollBy(10f)
        val before = place()

        val rows = (1L..40L).map { row(it, today) }
        val timed = rows.single { it.task.id == first }.let { it.copy(task = it.task.copy(reminderTime = LocalTime.of(14, 55))) }
        state = DayUiState.build(today, today, listOf(timed) + rows.filter { it.task.id != first }, emptyList(), lists, TaskList.HOME_ID)
        settle()
        assertFalse(inView("Task $first"))
        assertEquals(before, place())
    }

    @Test
    fun `a task that comes back above the others is in view at the top of the day`() {
        show(ids = 2L..40L)
        assertTrue(inView("Task 2"))
        show()
        assertTrue(inView("Task 1"))
    }

    @Test
    fun `a task just finished can be among the open and the finished ones for a moment`() {
        show(ids = 1L..1L, done = listOf(row(1, today, done = true)))
        assertTrue(inView("Done today"))
    }

    private fun show(day: LocalDate = today, shownList: Long? = TaskList.HOME_ID, ids: LongRange = 1L..40L, done: List<TaskRow> = emptyList()) {
        state = DayUiState.build(today, day, ids.map { row(it, day) }, done, lists, shownList)
        settle()
    }

    private fun row(id: Long, day: LocalDate, done: Boolean = false): TaskRow {
        val created = Instant.EPOCH.plusSeconds(id)
        return TaskRow(
            Task(id, "Task $id", day = day, createdAt = created, completedAt = created.takeIf { done }),
            listName = "Home",
            steps = if (done) emptyList() else (1..4).map { Step(id * 100 + it, taskId = id, title = "Step $it of $id", position = it) },
        )
    }

    /** The day and list keys scroll sideways, so only the tasks move. */
    private fun scrollBy(pixels: Float) {
        nodes().forEach { it.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, pixels) }
        settle()
    }

    private fun scrollDown() {
        scrollBy(2_000f)
        assertFalse("the day is scrolled down", inView("Task 1"))
    }

    private fun inView(text: String): Boolean = nodes().any { it.layoutInfo.isPlaced && !it.boundsInRoot.isEmpty && it.shows(text) }

    private fun SemanticsNode.shows(text: String): Boolean =
        config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true

    private fun nodes() = (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)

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
