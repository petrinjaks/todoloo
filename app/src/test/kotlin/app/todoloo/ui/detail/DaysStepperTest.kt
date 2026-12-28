package app.todoloo.ui.detail

import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.LocalAppContainer
import app.todoloo.domain.RepeatLimit
import app.todoloo.domain.RepeatRule
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.RecordingReminderScheduler
import app.todoloo.fake.SampleData
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/** Tapping and holding the − and + keys of "Daily for N days" in the detail sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1200dp-mdpi")
class DaysStepperTest {

    private val container = InMemoryAppContainer.preview()
    private val id = SampleData.RENEW_PASSPORT
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    @Before
    fun openSheet() {
        runBlocking {
            val task = container.tasks.getTask(id)!!
            container.tasks.update(
                task.copy(repeatRule = RepeatRule.Daily, repeatLimit = RepeatLimit(SampleData.REFERENCE_DAY, days = 7)),
            )
        }
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        // With "remove animations" on, the sheet is in its place at once.
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        activity.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                TaskDetailRoute(id, onClose = {}, onReminderChosen = {})
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        pass(500)
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    @Test
    fun `a tap changes the number by one`() {
        press("More days", millis = 50)
        assertEquals(8, storedDays())
        assertNotNull(text("For 8 days, until 26 Dec"))
        press("Fewer days", millis = 50)
        press("Fewer days", millis = 50)
        assertEquals(6, storedDays())
    }

    @Test
    fun `holding a key runs through the numbers and saves once, when it is let go`() {
        val writes = (container.reminders as RecordingReminderScheduler).synced
        writes.clear()
        press("More days", millis = 2_000) {
            assertEquals("nothing is saved while it is held", 7, storedDays())
        }
        val days = storedDays()
        assertTrue("two seconds should be many steps, not $days", days >= 10)
        assertEquals(1, writes.size)
        assertTrue("the label should say $days", texts().any { it.startsWith("For $days days, until ") })

        press("Fewer days", millis = 50)
        assertEquals("a tap goes on from there", days - 1, storedDays())
    }

    @Test
    fun `holding stops at the fewest days`() {
        press("Fewer days", millis = 2_000)
        assertEquals(2, storedDays())
        press("More days", millis = 50)
        assertEquals(3, storedDays())
    }

    private fun storedDays(): Int = runBlocking { container.tasks.getTask(id)!!.repeatLimit!!.days }

    /** A finger on the key called [description] for [millis]; [before] runs just before it is lifted. */
    private fun press(description: String, millis: Long, before: () -> Unit = {}) {
        val key = nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(description) == true }
        val at = key.boundsInRoot.center
        val down = SystemClock.uptimeMillis()
        fun send(action: Int) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, at.x, at.y, 0)
            composeView.dispatchTouchEvent(event)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN)
        pass(millis)
        before()
        send(MotionEvent.ACTION_UP)
        pass(500)
    }

    private fun texts(): List<String> =
        nodes().flatMap { node -> node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } }

    private fun text(text: String): String? = texts().firstOrNull { it == text }

    private fun nodes(): List<SemanticsNode> = (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    /**
     * Lets [millis] go by in real time, which is what Compose times a held finger with here,
     * a frame at a time. Nothing is drawn, so the layout is asked for.
     */
    private fun pass(millis: Long) {
        val end = System.nanoTime() + millis * 1_000_000
        do {
            Thread.sleep(FRAME)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(FRAME))
            (composeView as RootForTest).measureAndLayoutForTest()
        } while (System.nanoTime() < end)
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }

    private companion object {
        const val FRAME = 16L
    }
}
