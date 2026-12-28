package app.todoloo.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.LayoutDirection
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
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration

/** What is drawn while a task is ticked off, and the switch for its sound. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h200dp-xhdpi")
class TickTest {

    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private var finishing by mutableStateOf(false)
    private var stepDone by mutableStateOf(false)
    private var on by mutableStateOf<Boolean?>(null)
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    @Before
    fun createActivity() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        ShadowChoreographer.setPaused(false)
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    private fun show() {
        controller.get().setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Column {
                    TaskRow(TaskRowModel(1, "Send the revised offer", steps = listOf(StepUi(5, "Attach it", stepDone))), {}, {}, finishing = finishing)
                    SwitchRow("Sound", on, onChange = { on = it })
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(controller.get().window.decorView.findRoot())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME))
    }

    private fun frames(count: Int) = repeat(count) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME)) }

    private fun draw(): Bitmap = Bitmap.createBitmap(composeView.width, composeView.height, Bitmap.Config.ARGB_8888)
        .also { composeView.draw(Canvas(it)) }

    /** How many pixels between [left] and [right], in dp, are as dark as ink in the row of the task, or of its step. */
    private fun ink(left: Int, right: Int, step: Boolean = false): Int {
        val bitmap = draw()
        val top = if (step) 44 else 0
        return (left * 2 until right * 2).sumOf { x ->
            (top * 2 until (top + 40) * 2).count { y -> bitmap.getPixel(x, y).let { Color.alpha(it) == 255 && Color.red(it) < 90 } }
        }
    }

    /** How long the line through the title is, in pixels: the longest stretch of its colour side by side. */
    private fun line(): Int {
        val bitmap = draw()
        return (0 until 80).maxOf { y ->
            var longest = 0
            var length = 0
            for (x in 96 until bitmap.width) {
                length = if (Color.red(bitmap.getPixel(x, y)) in 150..180) length + 1 else 0
                longest = maxOf(longest, length)
            }
            longest
        }
    }

    /** How many pixels from [left] to [right] and [top] to [bottom], in dp, are not the colour of the panel, or are with [panel]. */
    private fun count(left: Int, right: Int, top: Int, bottom: Int, panel: Boolean = false): Int {
        val bitmap = draw()
        return (left * 2 until right * 2).sumOf { x ->
            (top * 2 until bottom * 2).count { y -> (Color.red(bitmap.getPixel(x, y)) >= 0xf5) == panel }
        }
    }

    @Test
    fun `a line runs through the title from the circle on, and all of it is done before the row leaves`() {
        show()
        val start = ink(48, 100)
        val end = ink(160, 220)
        assertTrue("the title and the circle are ink", start > 100 && end > 100 && ink(0, 44) > 50)

        assertTrue("there is no line yet", line() < 20)
        assertEquals("nor anything beside the circle", 0, count(2, 9, 4, 40))

        finishing = true
        frames(5)
        assertEquals("the start of the title is struck through", 0, ink(48, 80))
        assertEquals("its end is as it was", end, ink(200, 220) + ink(160, 200))
        val line = line()
        assertTrue("the line has begun: $line", line > 60)
        frames(10)
        assertTrue("a ring runs out from the circle", count(2, 9, 4, 40) > 20)
        frames((DialMotion.FINISH_HOLD / FRAME).toInt() - 15)
        assertEquals(0, ink(0, 360))
        assertTrue("the line goes all the way: ${line()}", line() > line + 60)
        assertEquals("the ring is gone", 0, count(2, 9, 4, 40))
        assertTrue("the circle has a check mark", count(17, 27, 17, 27, panel = true) > 20)

        finishing = false
        frames(30)
        assertEquals("a task that could not be finished is as before", start, ink(48, 100))
    }

    @Test
    fun `on a phone that is read from the right the line starts at the circle too`() {
        direction = LayoutDirection.Rtl
        show()
        assertTrue("the circle is on the right", ink(316, 360) > 50 && ink(0, 44) == 0)
        val left = (0..340).first { ink(it, it + 1) > 0 }
        val end = ink(left, left + 40)

        finishing = true
        frames(5)
        assertEquals("the title is struck through beside the circle", 0, ink(290, 312))
        assertEquals("its other end is as it was", end, ink(left, left + 40))
        frames(20)
        assertEquals(0, ink(0, 360))
    }

    @Test
    fun `without animations a ticked task has its finished look at once`() {
        Settings.Global.putFloat(controller.get().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        show()
        finishing = true
        stepDone = true
        frames(2)
        assertEquals(0, ink(0, 360))
        assertEquals(0, ink(0, 360, step = true))
    }

    @Test
    fun `a subtask is ticked and unticked`() {
        show()
        val open = ink(30, 60, step = true)
        assertTrue(open > 50)
        stepDone = true
        frames(30)
        assertEquals(0, ink(30, 60, step = true))
        stepDone = false
        frames(5)
        val emptying = ink(30, 60, step = true)
        assertTrue("it is answered at once", emptying > 0)
        frames(30)
        assertEquals(open, ink(30, 60, step = true))
    }

    @Test
    fun `the whole row is the switch, once it is known whether it is on`() {
        show()
        assertNull(row().config.getOrNull(SemanticsProperties.ToggleableState))
        on = true
        frames(20)
        assertEquals(ToggleableState.On, row().config[SemanticsProperties.ToggleableState])
        assertEquals(Role.Switch, row().config[SemanticsProperties.Role])
        assertTrue(row().config[SemanticsActions.OnClick].action!!())
        frames(20)
        assertEquals(false, on)
        assertEquals(ToggleableState.Off, row().config[SemanticsProperties.ToggleableState])
    }

    private fun row(): SemanticsNode = (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
        .single { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Sound" } }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }

    private companion object {
        const val FRAME = 16L
    }
}
