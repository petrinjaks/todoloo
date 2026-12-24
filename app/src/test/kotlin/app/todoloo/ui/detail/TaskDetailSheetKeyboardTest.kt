package app.todoloo.ui.detail

import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.todoloo.domain.SettingsRepository
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The detail sheet laid out with the keyboard open: its buttons, its scrolling fields, and closing it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class TaskDetailSheetKeyboardTest {

    private val scroll = ScrollState(0)
    private val container = InMemoryAppContainer.preview()
    private val id = SampleData.RENEW_PASSPORT
    private var closed = false
    private lateinit var composeView: View

    @Before
    fun openSheet() {
        val state = runBlocking {
            TaskDetailUiState.build(
                id,
                container.tasks.observeTask(id).first(),
                container.lists.getLists(),
                SettingsRepository.DEFAULT_PRESET_TIMES,
                SampleData.REFERENCE_DAY,
            )
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        // With "remove animations" on, the sheet is in its place at once.
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        activity.setContent {
            TaskDetailSheet(state, TaskDetailViewModel(container, id), onClose = { closed = true }, scrollState = scroll)
        }
        settle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        settle()
    }

    @Test
    fun `Delete task and Done stay above the open keyboard`() {
        openKeyboard()

        assertTrue("the fields should need scrolling", scroll.maxValue > 0)
        for (label in listOf("Delete task", "Done")) assertAboveKeyboard(label)
    }

    @Test
    fun `the buttons stay in place while the fields scroll`() {
        openKeyboard()
        val before = node("Done")!!.boundsInRoot

        scrollTo(scroll.maxValue)

        assertEquals(before, node("Done")!!.boundsInRoot)
        val notes = node("Notes", field = true)!!.boundsInRoot
        assertTrue("the notes should be in view: $notes", notes.height > 0 && notes.bottom <= before.top)
    }

    @Test
    fun `the fields are where they were after the time picker closes`() {
        openKeyboard()
        val place = scroll.maxValue / 2
        scrollTo(place)

        click("Pick a time")
        assertNotNull(node("Set time"))
        assertEquals("only the fields have the fixed buttons", null, node("Done"))
        click("Cancel")

        assertNotNull(node("Done"))
        assertEquals(place, scroll.value)
    }

    @Test
    fun `Done keeps a step that was typed but not added`() {
        openKeyboard()
        val before = stepTitles()

        val field = checkNotNull(node("Add a step", field = true)?.config?.getOrNull(SemanticsActions.SetText)?.action)
        assertTrue(field(AnnotatedString("Buy stamps")))
        settle()
        assertEquals("a step is not added while it is being typed", before, stepTitles())
        click("Done")

        assertTrue(closed)
        assertEquals(before + "Buy stamps", stepTitles())
    }

    @Test
    fun `Done adds no empty step`() {
        val before = stepTitles()

        click("Done")

        assertTrue(closed)
        assertEquals(before, stepTitles())
    }

    private fun stepTitles(): List<String> =
        runBlocking { container.tasks.observeTask(id).first()!!.steps.map { it.title } }

    private fun assertAboveKeyboard(label: String) {
        val bounds = checkNotNull(node(label)) { "$label is not shown" }.boundsInRoot
        assertFalse("$label is clipped away", bounds.isEmpty)
        assertTrue("$label ends at ${bounds.bottom}", bounds.bottom <= composeView.height - KEYBOARD)
    }

    private fun openKeyboard() {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, KEYBOARD))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        ViewCompat.dispatchApplyWindowInsets(composeView.rootView, insets)
        settle()
    }

    private fun scrollTo(value: Int) {
        scroll.dispatchRawDelta((value - scroll.value).toFloat())
        settle()
        assertEquals(value, scroll.value)
    }

    private fun click(label: String) {
        val tap = checkNotNull(node(label)?.config?.getOrNull(SemanticsActions.OnClick)?.action) { "$label cannot be tapped" }
        assertTrue("$label did not take the tap", tap())
        settle()
    }

    /** The node showing [label], or with [field] the text field described by it. */
    private fun node(label: String, field: Boolean = false): SemanticsNode? =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).firstOrNull { node ->
            if (field) {
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
            } else {
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            }
        }

    /** Lets animations and pending work finish; nothing is drawn here, so the layout is asked for. */
    private fun settle() {
        repeat(2) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            if (::composeView.isInitialized) (composeView as RootForTest).measureAndLayoutForTest()
        }
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }

    private companion object {
        /** The keyboard's height in pixels, which are dp here. */
        const val KEYBOARD = 300
    }
}
