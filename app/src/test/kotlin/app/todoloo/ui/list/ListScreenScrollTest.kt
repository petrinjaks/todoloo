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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import app.todoloo.domain.TaskRow
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.quickadd.QuickAddDraft
import app.todoloo.ui.quickadd.QuickAddUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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
    private lateinit var composeView: View

    @Before
    fun openScreen() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val quickAdd = QuickAddUiState.build(QuickAddDraft(), today, SettingsRepository.DEFAULT_PRESET_TIMES, allowNoDay = true)
        val actions = ListViewModel(InMemoryAppContainer.preview(), TaskList.HOME_ID)
        activity.setContent {
            ListScreen(state, quickAdd, undo = null, notice = null, today, actions, onBack = {}, onOpenTask = {}, onReminderChosen = {})
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        settle()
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

    private fun task(id: Long, day: LocalDate? = null, done: Boolean = false): TaskRow {
        val created = Instant.EPOCH.plusSeconds(id)
        return TaskRow(
            Task(id, "Task $id", day = day, createdAt = created, completedAt = created.takeIf { done }),
            listName = "Home",
            stepsDone = 0,
            stepsTotal = 0,
        )
    }

    private fun show(rows: List<TaskRow>) {
        state = ListUiState.build(TaskList.HOME_ID, listOf(TaskList(TaskList.HOME_ID, "Home")), rows, today, doneExpanded = false)
        settle()
    }

    private fun assertInView(vararg texts: String) = texts.forEach { assertTrue("$it should be in view", inView(it)) }

    private fun inView(text: String): Boolean =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).any { node ->
            !node.boundsInRoot.isEmpty && node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
        }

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
