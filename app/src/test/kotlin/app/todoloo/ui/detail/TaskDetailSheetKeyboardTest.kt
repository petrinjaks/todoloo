package app.todoloo.ui.detail

import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.todoloo.LocalAppContainer
import app.todoloo.domain.SettingsRepository
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/** The detail sheet laid out with the keyboard open: its buttons, its scrolling fields, typing subtasks, and closing it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class TaskDetailSheetKeyboardTest {

    private val scroll = ScrollState(0)
    private val container = InMemoryAppContainer.preview()
    private val id = SampleData.RENEW_PASSPORT
    private lateinit var controller: ActivityController<ComponentActivity>
    private val activity get() = controller.get()
    private lateinit var composeView: View

    /** Whether [showRoute]'s sheet is open. */
    private var open by mutableStateOf(true)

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
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        // With "remove animations" on, the sheet is in its place at once.
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        activity.setContent {
            TaskDetailSheet(state, TaskDetailViewModel(container, id), onClose = {}, scrollState = scroll)
        }
        findComposeView()
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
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
    fun `in a window with no room for both, the buttons scroll with the fields`() {
        openKeyboard(height = 600)

        assertTrue("the title should be in view", node("Title", field = true)!!.boundsInRoot.height > 0)
        assertTrue("Done should be out of view", node("Done")?.boundsInRoot?.isEmpty != false)

        scrollTo(scroll.maxValue)
        assertAboveKeyboard("Done", height = 600)
    }

    @Test
    fun `a step that was typed but not added is there after a picker, and is added when the sheet closes`() {
        showRoute()
        val before = stepTitles()
        typeStep("Buy stamps")

        click("Pick a time")
        click("Cancel")
        assertEquals("Buy stamps", typedStep())
        assertEquals("a step is not added while it is being typed", before, stepTitles())
        click("Done")

        assertFalse(open)
        assertEquals(before + "Buy stamps", stepTitles())
    }

    @Test
    fun `a step that was typed but not added is there after a rotation, and is added once`() {
        showRoute()
        val before = stepTitles()
        typeStep("Buy stamps")

        controller.recreate()
        showRoute()
        assertEquals("Buy stamps", typedStep())
        assertEquals("a rotation does not add the step", before, stepTitles())
        click("Done")

        assertEquals(before + "Buy stamps", stepTitles())
    }

    @Test
    fun `typed text is saved at once when a picker takes the place of the fields`() {
        showRoute()
        fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        fun notes() = container.store.state.value.tasks.single { it.id == id }.notes
        node("Notes", field = true)!!.config[SemanticsActions.SetText].action!!(AnnotatedString("Two photos"))
        idle()
        assertEquals("Old passport expires in March.", notes())
        node("Pick a time")!!.config[SemanticsActions.OnClick].action!!()
        idle()
        assertEquals("Two photos", notes())
    }

    @Test
    fun `Enter goes on to the next subtask, after a new one and from one that is there`() {
        showRoute()
        assertEquals(listOf("Get new photos", "Fill in the form", "Pay the fee", "Book the appointment", FIELD), lines())

        focus("Fill in the form")
        enter("Fill in the form")
        assertEquals(listOf("Get new photos", "Fill in the form", FIELD, "Pay the fee", "Book the appointment"), lines())
        for (title in listOf("Sign it", "Copy it")) {
            assertTrue("the field has the focus", isFocused(FIELD))
            typeStep(title)
            enter(FIELD)
        }

        assertEquals(
            listOf("Get new photos", "Fill in the form", "Sign it", "Copy it", FIELD, "Pay the fee", "Book the appointment"),
            lines(),
        )
        assertTrue("the field has the focus", isFocused(FIELD))
    }

    @Test
    fun `the field for the next subtask stays in view above the keyboard`() {
        showRoute()
        openKeyboard()
        focus(FIELD)
        repeat(12) {
            typeStep("Subtask $it")
            enter(FIELD)
        }
        val field = subtask(FIELD).boundsInRoot
        assertTrue("the field is in view: $field", field.height > 0 && field.bottom <= node("Done")!!.boundsInRoot.top)

        focus("Get new photos")
        val place = subtask("Get new photos").positionInRoot
        enter("Get new photos")
        assertTrue("and when it goes to the top", subtask(FIELD).boundsInRoot.height > 0)
        assertEquals(1, lines().indexOf(FIELD))
        assertEquals("the sheet does not scroll to where the field was", place, subtask("Get new photos").positionInRoot)
    }

    @Test
    fun `nothing is asked to scroll to where the field was when it goes to another line`() {
        val viewModel = TaskDetailViewModel(container, id)
        val asked = mutableListOf<Float>()
        activity.setContent {
            val state by viewModel.state.collectAsState()
            Box(ScrollRequests { asked += it }) { if (state.loaded) Subtasks(state, viewModel, rememberScrollState()) }
        }
        findComposeView()
        focus("Get new photos")
        asked.clear()

        enter("Get new photos")
        val line = subtask(FIELD).boundsInRoot
        assertEquals(1, lines().indexOf(FIELD))
        assertTrue("the new line is asked for", asked.isNotEmpty())
        assertTrue("$asked should be in $line", asked.all { it >= line.top && it < line.bottom })
    }

    /** Tells [onRequest] the top of what is to be scrolled into view, in the window. */
    private data class ScrollRequests(val onRequest: (Float) -> Unit) : ModifierNodeElement<ScrollRequestsNode>() {
        override fun create() = ScrollRequestsNode(onRequest)
        override fun update(node: ScrollRequestsNode) {
            node.onRequest = onRequest
        }
    }

    private class ScrollRequestsNode(var onRequest: (Float) -> Unit) : Modifier.Node(), BringIntoViewModifierNode {
        override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
            boundsProvider()?.let { onRequest(childCoordinates.localToRoot(it.topLeft).y) }
        }
    }

    @Test
    fun `the plus of a subtask adds under it, and Enter on an empty line leads back out`() {
        showRoute()
        clickKey("Add a subtask under Fill in the form")
        assertTrue("the field has the focus", isFocused(FIELD))
        typeStep("Find the old number")
        enter(FIELD)
        assertEquals(listOf("Fill in the form", "Find the old number", FIELD, "Pay the fee"), lines().subList(1, 5))
        assertTrue("further in", left("Find the old number") > left("Fill in the form"))
        assertEquals(left("Find the old number"), left(FIELD))

        enter(FIELD)
        assertTrue("the field has the focus", isFocused(FIELD))
        assertEquals(left("Fill in the form"), left(FIELD))
        typeStep("Sign it")
        enter(FIELD)
        assertEquals(listOf("Fill in the form", "Find the old number", "Sign it", FIELD, "Pay the fee"), lines().subList(1, 6))
        assertEquals(left("Fill in the form"), left("Sign it"))
    }

    @Test
    fun `text typed for one place is added there when the field goes to another`() {
        showRoute()
        focus(FIELD)
        typeStep("Buy stamps")
        focus("Get new photos")
        enter("Get new photos")
        assertEquals(listOf("Get new photos", FIELD, "Fill in the form", "Pay the fee", "Book the appointment", "Buy stamps"), lines())
        assertEquals("", typedStep())
    }

    @Test
    fun `an empty field goes back to the end when it is left`() {
        showRoute()
        focus("Get new photos")
        enter("Get new photos")
        focus("Pay the fee")
        assertEquals(FIELD, lines().last())
        assertTrue(isFocused("Pay the fee"))
    }

    @Test
    fun `a subtask being typed under another is there after a rotation`() {
        showRoute()
        clickKey("Add a subtask under Get new photos")
        typeStep("Passport size")
        controller.recreate()
        showRoute()
        assertEquals("Passport size", typedStep())
        assertEquals(1, lines().indexOf(FIELD))
        click("Done")
        assertEquals("Passport size", stepTitles()[4])
        assertEquals(100L, runBlocking { container.tasks.observeTask(id).first()!!.steps.single { it.title == "Passport size" }.parentId })
    }

    /** The titles of the subtasks from top to bottom, with [FIELD] for the field of the next one. */
    private fun lines(): List<String> = subtaskFields().sortedBy { it.positionInRoot.y }.map(::title)

    private fun subtaskFields(): List<SemanticsNode> =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true).filter { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == "Subtask" || it == FIELD }
        }

    private fun title(field: SemanticsNode): String =
        if (field.config[SemanticsProperties.ContentDescription] == listOf(FIELD)) FIELD else field.config[SemanticsProperties.EditableText].text

    private fun subtask(title: String): SemanticsNode = subtaskFields().single { title(it) == title }

    private fun left(title: String): Float = subtask(title).positionInRoot.x

    private fun isFocused(title: String): Boolean = subtask(title).config.getOrNull(SemanticsProperties.Focused) == true

    private fun focus(title: String) {
        assertTrue(checkNotNull(subtask(title).config.getOrNull(SemanticsActions.OnClick)?.action)())
        settle()
        assertTrue("$title has the focus", isFocused(title))
    }

    /** The keyboard's action key in the field of [title]. */
    private fun enter(title: String) {
        assertTrue(checkNotNull(subtask(title).config.getOrNull(SemanticsActions.OnImeAction)?.action)())
        settle()
    }

    private fun clickKey(description: String) {
        assertTrue(checkNotNull(node(description, field = true)?.config?.getOrNull(SemanticsActions.OnClick)?.action)())
        settle()
    }

    /** The sheet as the app shows it, with its own view model, until it is closed. */
    private fun showRoute() {
        activity.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                if (open) TaskDetailRoute(id, onClose = { open = false }, onReminderChosen = {})
            }
        }
        findComposeView()
    }

    private fun typeStep(title: String) {
        val setText = checkNotNull(node("Add a subtask", field = true)?.config?.getOrNull(SemanticsActions.SetText)?.action)
        assertTrue(setText(AnnotatedString(title)))
        settle()
    }

    private fun typedStep(): String? =
        node("Add a subtask", field = true)?.config?.getOrNull(SemanticsProperties.EditableText)?.text

    private fun stepTitles(): List<String> =
        runBlocking { container.tasks.observeTask(id).first()!!.steps.map { it.title } }

    private fun assertAboveKeyboard(label: String, height: Int = KEYBOARD) {
        val bounds = checkNotNull(node(label)) { "$label is not shown" }.boundsInRoot
        assertFalse("$label is clipped away", bounds.isEmpty)
        assertTrue("$label ends at ${bounds.bottom}", bounds.bottom <= composeView.height - height)
    }

    private fun openKeyboard(height: Int = KEYBOARD) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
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

    private fun findComposeView() {
        settle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        settle()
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

        /** What the field for the next subtask is called. */
        const val FIELD = "Add a subtask"
    }
}
