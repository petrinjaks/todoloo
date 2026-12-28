package app.todoloo.ui.detail

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.CalendarContract
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import app.todoloo.AppContainer
import app.todoloo.LocalAppContainer
import app.todoloo.domain.TaskRepository
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.theme.DialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.Instant

/** "Add to calendar" in the detail sheet: what the calendar app is given, and coming back from it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class AddToCalendarTest {

    private val memory = InMemoryAppContainer.preview()

    /** Reading a task takes a moment, as from the database. */
    private val container = object : AppContainer by memory {
        override val tasks = object : TaskRepository by memory.tasks {
            override fun observeTask(taskId: Long) =
                memory.tasks.observeTask(taskId).onStart { withContext(Dispatchers.Main) { delay(20) } }
        }
    }
    private lateinit var controller: ActivityController<ComponentActivity>
    private val activity get() = controller.get()
    private lateinit var composeView: View

    @Before
    fun openSheet() {
        // Without this, starting an activity that no app has would seem to work.
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).checkActivities(true)
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        // With "remove animations" on, the sheet is in its place at once.
        Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    @Test
    fun `the calendar app gets the task with what was just typed`() {
        installCalendar()
        show(SampleData.RENEW_PASSPORT)
        type("Title", "Renew my passport")
        type("Notes", "Bring the old one.")
        type("Add a subtask", "Buy stamps")

        click(ADD)

        val intent = checkNotNull(shadowOf(activity).nextStartedActivity)
        assertEquals(Intent.ACTION_INSERT, intent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, intent.data)
        assertEquals("Renew my passport", intent.getStringExtra(CalendarContract.Events.TITLE))
        assertEquals(
            """
            Bring the old one.

            • Get new photos (done)
            • Fill in the form (done)
            • Pay the fee
            • Book the appointment
            • Buy stamps
            """.trimIndent(),
            intent.getStringExtra(CalendarContract.Events.DESCRIPTION),
        )
        assertTrue(intent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false))
        val begin = intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, -1)
        val end = intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, -1)
        assertEquals("2026-12-19T00:00:00Z", Instant.ofEpochMilli(begin).toString())
        assertEquals("2026-12-19T01:00:00Z", Instant.ofEpochMilli(end).toString())
        assertNull(node(NO_CALENDAR))
    }

    @Test
    fun `a double tap opens the calendar once, and a later tap opens it again`() {
        installCalendar()
        show(SampleData.RENEW_PASSPORT)

        tap(ADD)
        tap(ADD)
        settle()
        assertNotNull(shadowOf(activity).nextStartedActivity)
        assertNull(shadowOf(activity).nextStartedActivity)

        // The pause runs on the real clock, unlike the rest.
        val again = (1..40).firstNotNullOfOrNull {
            Thread.sleep(250)
            settle()
            click(ADD)
            shadowOf(activity).nextStartedActivity
        }
        assertNotNull(again)
    }

    @Test
    fun `a phone without a calendar app says so`() {
        show(SampleData.RENEW_PASSPORT)
        assertNull(node(NO_CALENDAR))

        click(ADD)

        assertNotNull(node(NO_CALENDAR))
        assertNull(shadowOf(activity).nextStartedActivity)
        installCalendar()
        click(ADD)
        assertNull("the line goes once it works", node(NO_CALENDAR))
    }

    @Test
    fun `a task without a day has no button`() {
        show(SampleData.RENEW_PASSPORT)
        assertNotNull(node(ADD))

        click("No day")

        assertNull(node(ADD))
        assertNotNull(node("Day"))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the button is yellow, unlike the chips under it, and TalkBack calls it a button`() {
        show(SampleData.RENEW_PASSPORT)
        val drawn = Bitmap.createBitmap(composeView.width, composeView.height, Bitmap.Config.ARGB_8888)
        composeView.draw(Canvas(drawn))

        /** The colour at the left end of [label]'s shape, before its sign and words. */
        fun fill(label: String) = node(label)!!.boundsInRoot.let { Color(drawn.getPixel(it.left.toInt() + 6, it.center.y.toInt())) }

        assertEquals(DialColors.Signal, fill(ADD))
        assertEquals(DialColors.Housing, fill("Pick a day"))
        assertEquals(Role.Button, node(ADD)!!.config.getOrNull(SemanticsProperties.Role))
    }

    @Test
    fun `the sheet is as it was after a while in the calendar app`() {
        show(SampleData.RENEW_PASSPORT)
        click("Pick a time")
        assertNotNull(node("Set time"))

        controller.pause().stop()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
        controller.restart().start().resume()
        settle()

        assertNotNull("the time picker is still open", node("Set time"))
    }

    private fun installCalendar() {
        val name = ComponentName("some.calendar", "some.calendar.NewEvent")
        shadowOf(activity.packageManager).run {
            addActivityIfNotPresent(name)
            addIntentFilterForActivity(
                name,
                IntentFilter(Intent.ACTION_INSERT, "vnd.android.cursor.dir/event").apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
    }

    private fun show(taskId: Long) {
        activity.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                TaskDetailRoute(taskId, onClose = {}, onReminderChosen = {})
            }
        }
        settle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        settle()
    }

    private fun type(field: String, text: String) {
        val node = nodes().first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(field) == true }
        assertTrue(checkNotNull(node.config.getOrNull(SemanticsActions.SetText)?.action)(AnnotatedString(text)))
        settle()
    }

    private fun click(label: String) {
        tap(label)
        settle()
    }

    private fun tap(label: String) {
        val tap = checkNotNull(node(label)?.config?.getOrNull(SemanticsActions.OnClick)?.action) { "$label cannot be tapped" }
        assertTrue("$label did not take the tap", tap())
    }

    private fun node(label: String): SemanticsNode? =
        nodes().firstOrNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true }

    private fun nodes(): List<SemanticsNode> =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    /** Lets pending work finish; nothing is drawn here, so the layout is asked for. */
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
        const val ADD = "Add to calendar"
        const val NO_CALENDAR = "No calendar app was found on this phone."
    }
}
