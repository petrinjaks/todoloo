package app.todoloo.ui.quickadd

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.domain.DayRules
import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.TaskList
import app.todoloo.ui.theme.DialDimens
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.LocalDate

/**
 * The day chips of the quick-add bar on a narrow phone. With native graphics,
 * so that text has its real size.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class QuickAddBarTest {

    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View
    private var state by mutableStateOf(stateOn(SATURDAY, chosen = null))

    @Before
    fun openBar() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            Box(Modifier.padding(horizontal = DialDimens.ScreenPadding)) {
                QuickAddBar(
                    state, expanded = true, onTextChange = {}, onSubmit = {}, onDayOption = {}, onTimeOption = {},
                    onListOption = {}, onFocusChanged = {},
                )
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(controller.get().window.decorView.findRoot())
        settle()
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    @Test
    fun `every day chip is in view on one line, whatever the date and the chosen day`() {
        for (today in (0L..30L).map(SATURDAY::plusDays)) {
            for (chosen in listOf(null, today, today.plusDays(1), DayRules.quickAddDays(today).last())) {
                state = stateOn(today, chosen)
                settle()
                for (chip in state.dayChips) assertTrue("${chip.label} on $today with $chosen chosen", inView(chip.label))
                assertEquals("lines on $today", 1, state.dayChips.map { chip(it.label).boundsInRoot.top }.distinct().size)
            }
        }
    }

    @Test
    fun `a picked day is in view, also with its year`() {
        state = stateOn(SATURDAY, chosen = LocalDate.parse("2028-09-30"))
        settle()
        assertTrue(inView(state.dayChips.last().label))
    }

    @Test
    fun `TalkBack can take the chosen day back`() {
        state = stateOn(SATURDAY, chosen = SATURDAY.plusDays(1))
        settle()
        assertEquals("Remove the day", tapLabel("Tomorrow"))
        assertNull(tapLabel("Today"))
    }

    @Test
    fun `TalkBack can pick another day where a task always has one`() {
        state = stateOn(SATURDAY, chosen = SATURDAY.plusDays(3), allowNoDay = false)
        settle()
        assertEquals("Pick another day", tapLabel("Tue 22"))
    }

    /** What TalkBack says a tap on the chip does; null when it only says that there is a tap. */
    private fun tapLabel(label: String): CharSequence? {
        val info = checkNotNull(composeView.accessibilityNodeProvider.createAccessibilityNodeInfo(chip(label).id))
        return info.actionList.single { it.id == AccessibilityNodeInfo.ACTION_CLICK }.label
    }

    /** Whether the whole chip is in view, between the edges of the bar. */
    private fun inView(label: String): Boolean =
        node(label)?.let { it.boundsInRoot.width >= it.size.width && it.boundsInRoot.right <= composeView.width - 14 } == true

    private fun chip(label: String): SemanticsNode = checkNotNull(node(label))

    private fun node(label: String): SemanticsNode? = (composeView as RootForTest).semanticsOwner
        .getAllSemanticsNodes(mergingEnabled = true)
        .singleOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true }

    /** Lets pending work finish; nothing is drawn here, so the layout is asked for. */
    private fun settle() = repeat(2) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        (composeView as RootForTest).measureAndLayoutForTest()
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }

    private companion object {
        val SATURDAY: LocalDate = LocalDate.parse("2026-12-19")

        /** The bar of a list screen, where the chosen day can be taken back, unless [allowNoDay] is false. */
        fun stateOn(today: LocalDate, chosen: LocalDate?, allowNoDay: Boolean = true) = QuickAddUiState.build(
            QuickAddDraft(text = "Buy milk", day = chosen),
            today,
            SettingsRepository.DEFAULT_PRESET_TIMES,
            lists = listOf(TaskList(TaskList.HOME_ID, "Home")),
            allowNoDay = allowNoDay,
        )
    }
}
