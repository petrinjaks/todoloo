package app.todoloo.ui.cleanup

import android.database.sqlite.SQLiteFullException
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.AppContainer
import app.todoloo.LocalAppContainer
import app.todoloo.domain.CleanUp
import app.todoloo.domain.CleanUpQuestion
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.Task
import app.todoloo.domain.TaskDetail
import app.todoloo.domain.TestClock
import app.todoloo.fake.FixedTodaySource
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.TodolooRoot
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** The clean-up when the app starts, through the whole app: the question before the first one, and the choice in Settings. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
class CleanUpAtStartTest {

    private val clock = TestClock(SampleData.REFERENCE_DAY.atTime(10, 0).toInstant(ZoneOffset.UTC))
    private val memory =
        InMemoryAppContainer(clock, FixedTodaySource(SampleData.REFERENCE_DAY), SampleData.seed(SampleData.REFERENCE_DAY, ZoneOffset.UTC))

    /** What a clean-up fails with, if it does. */
    private var failure: Exception? = null
    private val container = object : AppContainer by memory {
        val store get() = memory.store
        override val cleanUp = object : CleanUp by memory.cleanUp {
            override suspend fun answer(question: CleanUpQuestion, after: DeleteFinishedAfter): Boolean {
                failure?.let { throw it }
                return memory.cleanUp.answer(question, after)
            }

            override suspend fun run(): Int {
                failure?.let { throw it }
                return memory.cleanUp.run()
            }
        }
    }
    private var controller: ActivityController<ComponentActivity>? = null
    private lateinit var composeView: View

    /** Finished 40, 100 and 101 days ago, next to the sample tasks, of which one was finished today. */
    @Before
    fun storeOldTasks() = runBlocking {
        for (days in listOf(40L, 100L, 101L)) {
            val finished = container.clock.instant().minus(days, ChronoUnit.DAYS)
            container.tasks.restore(
                TaskDetail(
                    Task(days, "Old $days", day = container.today.today.value.minusDays(days), createdAt = Instant.EPOCH, completedAt = finished),
                    emptyList(),
                ),
            )
        }
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeApp() {
        controller?.pause()?.stop()?.destroy()
        controller = null
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    private fun startApp(saved: Bundle? = null) {
        closeApp()
        val started = Robolectric.buildActivity(ComponentActivity::class.java).also { controller = it }
        if (saved == null) started.setup() else started.setup(saved)
        show(started.get())
    }

    private fun show(activity: ComponentActivity) {
        activity.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                TodolooRoot(requestedDay = null, onRequestedDayHandled = {})
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
    }

    private fun old(): Set<Long> =
        container.store.state.value.tasks.map { it.id }.filter { it in listOf(40L, 100L, 101L) }.toSet()

    @Test
    fun `at the first start it is asked, and only the answer deletes`() {
        val others = container.store.state.value.tasks.size - 3
        startApp()
        idle(400)
        assertNotNull(node(TITLE))
        // Taps that were meant for what was there before.
        tap("30 days")
        tap("Delete 2 tasks")
        idle(5_000)
        assertEquals(setOf(40L, 100L, 101L), old())
        assertNotNull("it still asks", node(TITLE))

        waitUntilReady()
        tap("Delete 2 tasks")
        idle(500)
        assertEquals(setOf(40L), old())
        assertEquals(others + 1, container.store.state.value.tasks.size)
        assertNull(node(TITLE))

        startApp()
        idle(5_000)
        assertNull("it is asked once", node(TITLE))
        assertEquals(setOf(40L), old())
    }

    @Test
    fun `each choice says what it deletes, and Never deletes nothing`() {
        startApp()
        idle(400)
        assertNotNull(node("2 tasks are older and would be deleted now."))
        waitUntilReady()
        tap("30 days")
        assertNotNull(node("3 tasks are older and would be deleted now."))
        assertNotNull(node("Delete 3 tasks"))
        tap("1 year")
        assertNotNull(node("No task is that old yet."))
        tap("Never")
        tap("Save")
        idle(5_000)
        assertEquals(DeleteFinishedAfter.NEVER, container.store.state.value.deleteFinishedAfter)
        startApp()
        idle(5_000)
        assertNull(node(TITLE))
        assertEquals(setOf(40L, 100L, 101L), old())
    }

    @Test
    fun `Not now deletes nothing, and it is asked again at the next start`() {
        startApp()
        idle(400)
        waitUntilReady()
        tap("30 days")
        val delete = action("Delete 3 tasks")
        val notNow = action("Not now")
        // The second one comes before the sheet is gone.
        assertTrue(notNow())
        assertTrue(delete())
        idle(5_000)
        assertNull(node(TITLE))
        assertEquals(DeleteFinishedAfter.DAYS_90, container.store.state.value.deleteFinishedAfter)
        assertEquals(setOf(40L, 100L, 101L), old())
        startApp()
        idle(5_000)
        assertNotNull(node(TITLE))
        assertEquals(setOf(40L, 100L, 101L), old())
    }

    @Test
    fun `back and a tap beside it are no answer`() {
        for (leave in listOf({ back() }, { tap("Close") })) {
            startApp()
            idle(400)
            leave()
            assertNotNull("not in the first moment", node(TITLE))
            waitUntilReady()
            leave()
            idle(5_000)
            assertNull(node(TITLE))
            assertFalse("the app is still open", checkNotNull(controller).get().isFinishing)
            assertFalse(container.store.state.value.deleteFinishedAfterChosen)
            assertEquals(setOf(40L, 100L, 101L), old())
        }
    }

    @Test
    fun `the button does nothing while it still shows the number of the choice before`() {
        startApp()
        idle(400)
        waitUntilReady()
        val choose = action("30 days")
        val delete = action("Delete 2 tasks")
        assertTrue(choose())
        assertTrue(delete())
        idle(500)
        assertFalse(container.store.state.value.deleteFinishedAfterChosen)
        assertEquals(setOf(40L, 100L, 101L), old())
        tap("Delete 3 tasks")
        assertEquals(emptySet<Long>(), old())
    }

    @Test
    fun `when one more task has become due by a change, it is asked again with the new number`() {
        storeOldTaskWithoutDay()
        startApp()
        idle(400)
        waitUntilReady()
        giveItADay()
        // The second tap of a double tap, before the new number shows.
        val delete = action("Delete 2 tasks")
        repeat(2) { assertTrue(delete()) }
        idle(500)
        assertFalse(container.store.state.value.deleteFinishedAfterChosen)
        assertEquals(setOf(40L, 100L, 101L), old())
        tap("Delete 3 tasks")
        assertEquals("a second tap comes too early", setOf(40L, 100L, 101L), old())
        waitUntilReady()
        tap("Delete 3 tasks")
        assertNull(node(TITLE))
        assertEquals(setOf(40L), old())
        assertTrue(container.store.state.value.tasks.none { it.id == 200L })
    }

    @Test
    fun `an answer days later deletes as many as it says`() {
        startApp()
        idle(400)
        waitUntilReady()
        tap("30 days")
        val finished = clock.now.minus(29, ChronoUnit.DAYS)
        runBlocking {
            container.tasks.restore(
                TaskDetail(Task(29, "Old 29", day = SampleData.REFERENCE_DAY, createdAt = finished, completedAt = finished), emptyList()),
            )
        }
        clock.advanceSeconds(3L * 24 * 60 * 60)
        tap("Delete 3 tasks")
        idle(5_000)
        assertEquals(emptySet<Long>(), old())
        assertTrue("this one was not counted", container.store.state.value.tasks.any { it.id == 29L })
    }

    @Test
    fun `the question is still there after a rotation, with what was picked`() {
        startApp()
        idle(400)
        waitUntilReady()
        tap("30 days")
        val rotated = checkNotNull(controller).recreate().get()
        show(rotated)
        idle(400)
        assertNotNull(node("Delete 3 tasks"))
        assertEquals(setOf(40L, 100L, 101L), old())
    }

    @Test
    fun `a clean-up that fails leaves the app running`() {
        runBlocking { container.settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_90) }
        failure = SQLiteFullException("no room")
        startApp()
        idle(5_000)
        assertNotNull(node("Pick up parcel"))
        assertEquals(setOf(40L, 100L, 101L), old())
        assertEquals("caught, not thrown on", listOf(failure), ShadowLog.getLogsForTag("Todoloo").mapNotNull { it.throwable })
    }

    @Test
    fun `an answer that fails deletes nothing and leaves the question open`() {
        failure = SQLiteFullException("no room")
        startApp()
        idle(400)
        waitUntilReady()
        tap("Delete 2 tasks")
        assertNotNull(node(TITLE))
        assertEquals(setOf(40L, 100L, 101L), old())
        assertEquals(listOf(failure), ShadowLog.getLogsForTag("Todoloo").mapNotNull { it.throwable })
        failure = null
        tap("Delete 2 tasks")
        assertNull(node(TITLE))
        assertEquals(setOf(40L), old())
    }

    @Test
    fun `once it is chosen, old tasks go at each start without a question`() {
        runBlocking { container.settings.setDeleteFinishedAfter(DeleteFinishedAfter.DAYS_90) }
        startApp()
        idle(400)
        assertNull(node(TITLE))
        assertEquals("not while the app starts", setOf(40L, 100L, 101L), old())
        idle(3_000)
        assertEquals(setOf(40L), old())
        assertNull(node(TITLE))
    }

    @Test
    fun `the question waits until an open task is closed, and counts then`() {
        storeOldTaskWithoutDay()
        startApp()
        idle(50)
        tap("Pick up parcel")
        idle(1_000)
        assertNotNull(node("Delete task"))
        assertNull(node(TITLE))
        giveItADay()
        tap("Done")
        idle(500)
        assertNotNull(node(TITLE))
        assertNotNull(node("Delete 3 tasks"))
        assertEquals(setOf(40L, 100L, 101L), old())
    }

    @Test
    fun `the question does not come over a sheet that was open when the app was closed in the background`() {
        startApp()
        idle(400)
        waitUntilReady()
        tap("Not now")
        tap("Lists")
        tap("Settings")
        tap("Delete finished tasks after")
        val saved = Bundle()
        checkNotNull(controller).saveInstanceState(saved)

        startApp(saved)
        idle(5_000)
        assertNotNull("the sheet is open again", node("Save"))
        assertNull(node(TITLE))
        repeat(2) {
            back()
            assertNull(node(TITLE))
        }
        back()
        assertNotNull("on the day screen", node("Delete 2 tasks"))
        assertEquals(setOf(40L, 100L, 101L), old())
    }

    @Test
    fun `a choice in Settings while the question waits is the answer`() {
        startApp()
        idle(50)
        tap("Lists")
        tap("Settings")
        tap("Delete finished tasks after")
        tap("1 year")
        waitUntilReady()
        tap("Save")
        back()
        back()
        idle(5_000)
        assertNotNull(node("Pick up parcel"))
        assertNull(node(TITLE))
        assertEquals(setOf(40L, 100L, 101L), old())
    }

    @Test
    fun `it can be changed in Settings, and deletes at the next start`() {
        runBlocking { container.settings.setDeleteFinishedAfter(DeleteFinishedAfter.YEAR_1) }
        startApp()
        idle(3_000)
        tap("Lists")
        tap("Settings")
        assertNotNull(node("1 year"))
        tap("Delete finished tasks after")
        tap("30 days")
        tap("Cancel")
        assertEquals("only Save changes it", DeleteFinishedAfter.YEAR_1, container.store.state.value.deleteFinishedAfter)
        tap("Delete finished tasks after")
        tap("30 days")
        waitUntilReady()
        tap("Save")
        idle(5_000)
        assertEquals(DeleteFinishedAfter.DAYS_30, container.store.state.value.deleteFinishedAfter)
        assertNotNull("the sheet is closed, and the row shows it", node("30 days"))
        assertNull(node("Never"))
        assertEquals(setOf(40L, 100L, 101L), old())
        startApp()
        idle(3_000)
        assertEquals(emptySet<Long>(), old())
    }

    @Test
    fun `a double tap on the row in Settings chooses nothing`() {
        startApp()
        idle(400)
        waitUntilReady()
        tap("Not now")
        tap("Lists")
        tap("Settings")
        tap("Delete finished tasks after")
        tap("Save")
        assertNotNull("the sheet is still open", node("Save"))
        assertFalse(container.store.state.value.deleteFinishedAfterChosen)
        waitUntilReady()
        tap("Save")
        assertNull(node("Save"))
        assertTrue(container.store.state.value.deleteFinishedAfterChosen)
    }

    private fun storeOldTaskWithoutDay() = runBlocking {
        val finished = clock.now.minus(200, ChronoUnit.DAYS)
        container.tasks.restore(TaskDetail(Task(200, "Old, no day", createdAt = finished, completedAt = finished), emptyList()))
    }

    private fun giveItADay() = runBlocking {
        container.tasks.update(container.tasks.getTask(200)!!.copy(day = SampleData.REFERENCE_DAY))
    }

    private fun back() {
        checkNotNull(controller).get().onBackPressedDispatcher.onBackPressed()
        idle(500)
    }

    /** For a moment after it comes, the question takes no answer. That is in real time. */
    private fun waitUntilReady() {
        Thread.sleep(900)
        idle(20)
    }

    private fun tap(label: String) {
        assertTrue(action(label)())
        idle(500)
    }

    /** What a tap on [label] does as long as the screen is not drawn again. */
    private fun action(label: String): () -> Boolean {
        val node = checkNotNull(node(label)) { "$label does not show" }
        return checkNotNull(node.config.getOrNull(SemanticsActions.OnClick)?.action) { "$label cannot be tapped" }
    }

    /** What shows or is described by [label]; something that can be tapped comes first. */
    private fun node(label: String): SemanticsNode? =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)
            .filter { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
                    label in node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            }
            .maxByOrNull { if (SemanticsActions.OnClick in it.config) 1 else 0 }

    /** Lets [millis] pass, then asks for the layout: nothing is drawn here. */
    private fun idle(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        (composeView as RootForTest).measureAndLayoutForTest()
    }

    private fun View.findRoot(): View? = when {
        this is RootForTest -> this
        this is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findRoot() }
        else -> null
    }

    private companion object {
        const val TITLE = "Delete old finished tasks?"
    }
}
