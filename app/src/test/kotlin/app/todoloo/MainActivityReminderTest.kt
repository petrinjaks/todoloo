package app.todoloo

import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.domain.NewTask
import app.todoloo.reminders.ReminderTestEnv
import app.todoloo.reminders.ReminderTestEnv.Companion.TODAY
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalTime

/** The app opened by a tap on a reminder. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class MainActivityReminderTest {

    private val env = ReminderTestEnv()
    private lateinit var controller: ActivityController<MainActivity>

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    @Test
    fun `a reminder opens the list its task is in, whether the app was closed or open`() = runBlocking {
        val work = env.lists.create("Work")
        val call = tapOn(env.tasks.add(NewTask("Call the supplier", work, TODAY, LocalTime.of(9, 0))))
        val shed = tapOn(env.tasks.add(NewTask("Lock the shed", listId = null, TODAY, LocalTime.of(9, 30))))

        controller = Robolectric.buildActivity(MainActivity::class.java, call).setup()
        assertShown("Monday · Work", "Call the supplier")

        controller.newIntent(shed)
        assertShown("Monday · All", "Lock the shed")
    }

    /** Lets the reminder of [taskId] fire, and returns the intent a tap on it sends. */
    private fun tapOn(taskId: Long): Intent {
        val alarm = env.onlyAlarm
        env.clock.now = java.time.Instant.ofEpochMilli(alarm.triggerAtMs)
        env.fire(alarm)
        return shadowOf(env.notificationFor(taskId)!!.contentIntent).savedIntent
    }

    private fun assertShown(vararg texts: String) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val root = checkNotNull(controller.get().window.decorView.findRoot()) as RootForTest
        root.measureAndLayoutForTest()
        val shown = root.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false)
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
        for (text in texts) assertTrue("$text should be in $shown", text in shown)
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }
}
