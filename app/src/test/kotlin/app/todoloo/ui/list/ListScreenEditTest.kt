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
import androidx.compose.ui.text.AnnotatedString
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskList
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.quickadd.QuickAddDraft
import app.todoloo.ui.quickadd.QuickAddUiState
import app.todoloo.ui.theme.ListColors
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

/** The "Edit list" sheet on the narrowest phone: a colour is chosen from one row and saved. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h640dp-mdpi")
class ListScreenEditTest {

    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View
    private val container = InMemoryAppContainer.preview()
    private var state by mutableStateOf(ListUiState.Loading)

    @Before
    fun openSheet() {
        val today = SampleData.REFERENCE_DAY
        val home = TaskList(TaskList.HOME_ID, "Home", colour = 5)
        state = ListUiState.build(TaskList.HOME_ID, listOf(home), rows = emptyList(), today, doneExpanded = false)
        val quickAdd = QuickAddUiState.build(
            QuickAddDraft(), today, SettingsRepository.DEFAULT_PRESET_TIMES, listOf(home), allowNoDay = true,
        )
        val actions = ListViewModel(container, TaskList.HOME_ID)
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            ListScreen(
                state, quickAdd, undo = null, notice = null, today, actions, onBack = {}, onOpenTask = {}, onReminderChosen = {},
                initialOverlay = ListOverlay.Edit,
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
    fun `the eight colours are in one row, whole and apart, with the list's own selected`() {
        val keys = ListColors.Names.map(::colourKey)
        assertEquals(listOf("Pink"), ListColors.Names.filter { colourKey(it).config[SemanticsProperties.Selected] })
        assertEquals(1, keys.map { it.boundsInRoot.top }.toSet().size)
        assertTrue(keys.all { it.boundsInRoot.width >= 32f && it.boundsInRoot.height >= 44f })
        assertTrue(keys.zipWithNext().all { (a, b) -> a.boundsInRoot.right <= b.boundsInRoot.left })
        assertTrue(keys.last().boundsInRoot.right <= composeView.width - 28)
    }

    @Test
    fun `a chosen colour is saved with Save, together with the name`() {
        click(colourKey("Green"))
        assertTrue(colourKey("Green").config[SemanticsProperties.Selected])
        assertEquals("nothing is saved yet", 0, storedHome().colour)

        click(nodes().single { it.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == "Save" })
        assertEquals(2, storedHome().colour)
        assertEquals("Home", storedHome().name)
    }

    @Test
    fun `a new name and colour are still there after the list was read again`() {
        val name = nodes().single { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "Home" }
        assertTrue(name.config[SemanticsActions.SetText].action!!(AnnotatedString("Family")))
        click(colourKey("Green"))

        // What the screen gets when the app comes back after a while.
        val read = state
        state = ListUiState.Loading
        settle()
        state = read
        settle()
        assertEquals(listOf("Green"), ListColors.Names.filter { colourKey(it).config[SemanticsProperties.Selected] })

        click(nodes().single { it.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == "Save" })
        assertEquals("Family", storedHome().name)
        assertEquals(2, storedHome().colour)
    }

    private fun storedHome(): TaskList = container.store.state.value.lists.single { it.isHome }

    private fun colourKey(name: String): SemanticsNode =
        nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.singleOrNull() == name }

    private fun click(node: SemanticsNode) {
        assertTrue(node.config[SemanticsActions.OnClick].action!!())
        settle()
    }

    private fun nodes(): List<SemanticsNode> = (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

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
