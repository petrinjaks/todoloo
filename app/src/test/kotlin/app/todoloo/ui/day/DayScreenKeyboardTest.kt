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
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.SavedStateHandle
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskList
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.quickadd.QuickAddDraft
import app.todoloo.ui.quickadd.QuickAddUiState
import org.junit.After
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
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * The day screen laid out while a task is typed: the chips must be in reach above the
 * keyboard. With native graphics, so that text has its real size.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DayScreenKeyboardTest {

    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View
    private var notice by mutableStateOf<String?>(null)

    @Before
    fun openScreen() {
        val today = SampleData.REFERENCE_DAY
        val lists = listOf(TaskList(TaskList.HOME_ID, "Home")) + (2L..12L).map { TaskList(it, "List number $it") }
        val quickAdd = QuickAddUiState.build(
            QuickAddDraft(text = "Buy milk", day = today), today, SettingsRepository.DEFAULT_PRESET_TIMES, lists, allowNoDay = false,
        )
        val state = DayUiState.build(today, today, open = emptyList(), done = emptyList(), lists, shownList = TaskList.HOME_ID)
        val actions = DayViewModel(InMemoryAppContainer.preview(), SavedStateHandle())
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            DayScreen(
                state, quickAdd, undo = null, actions, onOpenLists = {}, onOpenTask = {}, onReminderChosen = {},
                notice = notice, initialQuickAddExpanded = true,
            )
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        setKeyboard(open = true)
    }

    private fun setKeyboard(open: Boolean) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, if (open) KEYBOARD else 0))
            .setVisible(WindowInsetsCompat.Type.ime(), open)
            .build()
        ViewCompat.dispatchApplyWindowInsets(composeView.rootView, insets)
        settle()
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-mdpi")
    fun `on an ordinary phone the list keys and every row of chips are in view`() {
        assertFalse("the key should be in view", key("Home")!!.boundsInRoot.isEmpty)
        for (label in listOf("Today", "Pick a time", "Home")) assertInReach(label)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun `on a short phone the keys make room for the chips`() {
        assertNull(key("Home"))
        for (label in listOf("Today", "Sat 26", "Pick a day", "No reminder", "Pick a time", "Home")) assertInReach(label)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    fun `on a short phone the keys are back once the keyboard is closed, while the chips are still there`() {
        setKeyboard(open = false)
        assertNotNull(key("Home"))
        assertNotNull(node("No reminder"))
    }

    @Test
    @Config(qualifiers = "w360dp-h500dp-mdpi")
    fun `a notice is whole even where the keyboard leaves no room for tasks`() {
        notice = "Added to Work"
        settle()
        val text = node("Added to Work")!!.boundsInRoot
        assertTrue("the whole line should be in view: $text", text.height >= LINE_HEIGHT)
        assertTrue("it ends above the input", text.bottom <= node("Today")!!.boundsInRoot.top)
    }

    @Test
    @Config(qualifiers = "w740dp-h360dp-land-mdpi")
    fun `in landscape the list keys are in the header`() {
        setKeyboard(open = false)
        val key = key("Home")!!.boundsInRoot
        val lists = key("Lists")!!.boundsInRoot
        assertTrue("$key should be beside $lists", key.right <= lists.left && key.bottom > lists.top)
    }

    @Test
    @Config(qualifiers = "w360dp-h530dp-mdpi")
    fun `where the chips do not fit, they scroll`() {
        assertInReach("Today")
        assertFalse("the list chips should not fit", inReach("Home"))
        scrollChips()
        assertInReach("Home")
    }

    private fun assertInReach(label: String) = assertTrue("$label should be whole above the keyboard", inReach(label))

    private fun inReach(label: String): Boolean {
        val bounds = node(label)?.boundsInRoot ?: return false
        return bounds.height >= CHIP_HEIGHT && bounds.bottom <= composeView.height - KEYBOARD
    }

    private fun node(label: String): SemanticsNode? =
        nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true }

    private fun key(spoken: String): SemanticsNode? =
        nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(spoken) == true }

    /** Scrolls every column to its end; only the chips have anything to scroll. */
    private fun scrollChips() {
        nodes().forEach { it.config.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 1_000f) }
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

    private companion object {
        /** The height of a keyboard with a row of suggestions, in pixels, which are dp here. */
        const val KEYBOARD = 330

        /** Less than a whole chip is not in reach. */
        const val CHIP_HEIGHT = 24

        /** The height of the notice's text. */
        const val LINE_HEIGHT = 18
    }
}
