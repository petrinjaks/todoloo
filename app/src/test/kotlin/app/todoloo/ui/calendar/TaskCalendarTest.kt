package app.todoloo.ui.calendar

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.LocalAppContainer
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import org.junit.After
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

/** The calendar the screens open: its marks come from the stored tasks. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class TaskCalendarTest {

    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    @Before
    fun openCalendar() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            CompositionLocalProvider(LocalAppContainer provides InMemoryAppContainer.preview()) {
                TaskCalendar(SampleData.REFERENCE_DAY, selected = null, onPick = {}, onCancel = {})
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    @Test
    fun `the days with open tasks are marked`() {
        val expected = listOf(
            "Saturday 19 December, today, open tasks in Home, Work, Admin",
            "Sunday 20 December, open tasks in Home, Work",
            "Monday 21 December",
            "Tuesday 22 December, open tasks in Home",
        )
        // The marks are built on another thread.
        val giveUp = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!spoken().containsAll(expected) && System.nanoTime() < giveUp) Thread.sleep(20)
        assertTrue("${spoken()}", spoken().containsAll(expected))
    }

    private fun spoken(): List<String> {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        (composeView as RootForTest).measureAndLayoutForTest()
        return (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() }
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }
}
