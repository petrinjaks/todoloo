package app.todoloo.ui

import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import app.todoloo.AppContainer
import app.todoloo.LocalAppContainer
import app.todoloo.domain.DayRules
import app.todoloo.domain.NewTask
import app.todoloo.domain.StepPlace
import app.todoloo.domain.TaskRepository
import app.todoloo.domain.outline
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.time.LocalDate

/** Holding tasks and subtasks and dragging them into another order, through the whole app. One dp is one pixel. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h1000dp-mdpi")
class DragToReorderTest {

    private val today: LocalDate = SampleData.REFERENCE_DAY
    private val memory = InMemoryAppContainer.preview()

    /** How long storing a new order takes. */
    private var storing = Duration.ZERO
    private val container = object : AppContainer by memory {
        val store get() = memory.store
        override val tasks = object : TaskRepository by memory.tasks {
            override suspend fun reorder(taskId: Long, toId: Long) {
                if (!storing.isZero) delay(storing.toMillis())
                memory.tasks.reorder(taskId, toId)
            }

            override suspend fun reorderStep(stepId: Long, toId: Long) {
                if (!storing.isZero) delay(storing.toMillis())
                memory.tasks.reorderStep(stepId, toId)
            }
        }
    }
    private lateinit var controller: ActivityController<ComponentActivity>
    private lateinit var composeView: View

    /** How often something was picked up. */
    private var picks = 0
    private val haptics = object : HapticFeedback {
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            if (hapticFeedbackType == HapticFeedbackType.LongPress) picks++
        }
    }

    /** The finger, while it is down. */
    private var downAt = 0L
    private var x = 0f
    private var y = 0f

    @Before
    fun openApp() {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            CompositionLocalProvider(LocalAppContainer provides container, LocalHapticFeedback provides haptics) {
                TodolooRoot(requestedDay = null, onRequestedDayHandled = {})
            }
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeView = checkNotNull(activity.window.decorView.findRoot())
        settle()
    }

    /** An activity left open keeps Compose from drawing in the test classes that run after this one. */
    @After
    fun closeActivity() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }

    // Tasks

    @Test
    fun `on Today a held task is dragged to another place, which All has too`() {
        click("All")
        val before = listOf("Call the supplier", "Send the revised offer", "Pick up parcel", "Water the plants", "Renew passport")
        assertEquals(before, shownOf(before))

        hold("Call the supplier")
        moveBy(50f)
        val after = listOf("Send the revised offer", "Call the supplier", "Pick up parcel", "Water the plants", "Renew passport")
        assertEquals("while the finger is down", after, shownOf(before))
        assertEquals("nothing is stored yet", before, storedToday())
        lift()
        assertEquals(after, storedToday())
        assertEquals(after, shownOf(before))
        assertNull("the task was not opened", node("Delete task"))

        click("Lists")
        click("All")
        await("Tomorrow")
        val todays = after - "Pick up parcel"
        assertEquals("after the one from yesterday", listOf("Pick up parcel") + todays, shownOf(before))
    }

    @Test
    fun `a task is dragged up over a tall one with subtasks`() {
        click("All")
        hold("Renew passport")
        moveBy(-60f)
        assertEquals(listOf("Pick up parcel", "Renew passport", "Water the plants"), storedAfterLift().subList(2, 5))
        hold("Water the plants")
        moveBy(-130f)
        assertEquals("over its middle", listOf("Pick up parcel", "Water the plants", "Renew passport"), storedAfterLift().subList(2, 5))
    }

    @Test
    fun `a held task that is dragged back or let go of in its place stays there`() {
        click("All")
        val before = container.store.state.value
        hold("Pick up parcel")
        lift()
        assertNull("it is not opened either", node("Delete task"))
        hold("Pick up parcel")
        moveBy(90f)
        moveBy(-90f)
        lift()
        assertEquals(before, container.store.state.value)
    }

    @Test
    fun `a drag that is taken away changes nothing`() {
        click("All")
        val before = container.store.state.value
        hold("Pick up parcel")
        moveBy(90f)
        send(MotionEvent.ACTION_CANCEL)
        settle()
        assertEquals(before, container.store.state.value)
        assertEquals(storedToday(), shownOf(storedToday()))
    }

    @Test
    fun `in a list a task stays on its day and in its section`() {
        click("Lists")
        click("All")
        await("Order printer paper")
        val before = container.store.state.value.tasks.associate { it.title to it.day }

        hold("Water the plants")
        moveBy(600f)
        assertEquals("the last of its day", "Water the plants", storedAfterLift().last())
        val shown = listOf("Renew passport", "Water the plants", "Order printer paper", "Take the bins out")
        assertEquals(shown, shownOf(shown))

        hold("Find the bike pump")
        moveBy(300f)
        lift()
        hold("Plan the spring trip")
        moveBy(60f)
        lift()
        val loose = listOf("Read the contract draft", "Plan the spring trip", "Find the bike pump")
        assertEquals(loose, shownOf(loose))
        assertEquals("no day changes", before, container.store.state.value.tasks.associate { it.title to it.day })
    }

    @Test
    fun `a task that is alone on its day is not dragged`() {
        click("Lists")
        click("All")
        hold("Dentist check-up", picked = false)
        moveBy(-100f)
        val before = container.store.state.value
        lift()
        assertEquals(before, container.store.state.value)
    }

    @Test
    fun `dragged to the edge the day scrolls on, and stays where it is when the new order is stored`() {
        val ids = runBlocking { addMany(60) }
        click("Lists")
        click("Home")
        await("Task 1")
        hold("Task 1")
        // Near the bottom of the tasks, and kept there.
        moveTo(900f)
        repeat(150) { idle(16) }
        assertFalse("it scrolls", inView("Task 2"))
        // Off the edge, where it stands still.
        moveTo(500f)
        settle()
        val shown = places()
        val above = shown.entries.filter { it.value < 500f - 44f && it.key != "Task 1" }.maxBy { it.value }.key
        lift()
        val stored = storedToday().filter { it.startsWith("Task ") }
        assertEquals(ids.size, stored.size)
        assertEquals("right after the one above it", stored.indexOf(above) + 1, stored.indexOf("Task 1"))
        assertEquals("the others are as they were", (2..60).map { "Task $it" }, stored - "Task 1")
        assertEquals(shown - "Task 1", places() - "Task 1")

        val top = places().minBy { it.value }.key
        hold(top)
        moveTo(90f)
        repeat(300) { idle(16) }
        lift()
        assertEquals("back up to the top", top, storedToday().first())
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-mdpi")
    fun `at the edge a task is dragged on past others that are taller, down and up`() {
        for (steps in listOf(1, 3, 7)) {
            runBlocking { addMany(12, steps = { if (it in 2..11) steps else 0 }) }
            openHome()
            dragToEdge("Task 1", down = true)
            assertEquals("$steps each, down", (2..12).map { "Task $it" } + "Task 1", storedToday())
            assertTrue("it is in view", inView("Task 1"))
            dragToEdge("Task 1", down = false)
            assertEquals("$steps each, up", (1..12).map { "Task $it" }, storedToday())
            assertTrue("it is in view", inView("Task 1"))
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-mdpi")
    fun `a task is dragged past one that is taller than the screen, and a tall one past the others`() {
        runBlocking { addMany(20, steps = { if (it == 2) 26 else 0 }) }
        openHome()
        dragToEdge("Task 1", down = true)
        assertEquals("Task 1", storedToday().last())
        dragToEdge("Task 1", down = false)
        assertEquals("Task 1", storedToday().first())
        dragToEdge("Task 2", down = true)
        assertEquals("Task 2", storedToday().last())
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-mdpi")
    fun `a task whose new place is behind a tall one, out of view, still follows the finger`() {
        runBlocking { addMany(12, steps = { if (it == 8) 7 else 0 }) }
        openHome()
        val before = storedToday()
        val top = places().getValue("Task 1")
        // Not so near that it scrolls.
        val nearBottom = list().boundsInRoot.bottom - 60f
        hold("Task 1")
        frameByFrame {
            moveTo(nearBottom)
            frames(20)
            moveTo(top + 22f)
            frames(20)
        }
        lift()
        assertEquals("back in its place", before, storedToday())

        hold("Task 1")
        frameByFrame {
            moveTo(nearBottom)
            frames(20)
            assertFalse("its place is out of view", inView("Task 1"))
        }
        lift()
        assertEquals((2..8).map { "Task $it" } + "Task 1", storedToday().take(8))
        val row = await("Task 1").boundsInRoot
        assertEquals("all of it is in view after the drop", 44f, row.height)
    }

    @Test
    fun `the first task in view does not take the list along when it is dragged down`() {
        runBlocking { addMany(60) }
        click("Lists")
        click("Home")
        await("Task 1")
        val scroll = nodes().first { SemanticsActions.ScrollBy in it.config }.config[SemanticsActions.ScrollBy].action!!
        assertTrue(scroll(0f, 700f))
        settle()
        val before = places()
        val first = before.entries.filter { it.value > 60f }.minBy { it.value }.key
        hold(first)
        moveBy(100f)
        lift()
        val after = places()
        val far = before.entries.filter { it.value > before.getValue(first) + 150f }
        assertTrue(far.size > 3)
        for ((title, place) in far) assertEquals(title, place, after[title])
        assertTrue(after.getValue(first) > before.getValue(first))
    }

    @Test
    fun `a task that is finished while another one is held leaves, and the held one goes where it is dropped`() {
        click("All")
        hold("Water the plants")
        moveBy(-50f)
        runBlocking { container.tasks.complete(10) }
        settle()
        assertNull("the call is done", storedToday().find { it == "Call the supplier" })
        // The list has moved up under the finger.
        moveBy(-40f)
        assertEquals(listOf("Send the revised offer", "Water the plants", "Pick up parcel", "Renew passport"), storedAfterLift())

        hold("Pick up parcel")
        runBlocking { container.tasks.complete(12) }
        settle()
        moveBy(-60f)
        assertEquals("the held one itself", listOf("Send the revised offer", "Water the plants", "Renew passport"), storedAfterLift())
    }

    @Test
    fun `a held task stays between the same ones when the one it was dragged past is finished`() {
        click("All")
        hold("Water the plants")
        moveBy(-110f)
        assertEquals(listOf("Call the supplier", "Water the plants", "Send the revised offer"), shownOf(storedToday()).take(3))
        runBlocking { container.tasks.complete(11) }
        settle()
        val order = listOf("Call the supplier", "Water the plants", "Pick up parcel", "Renew passport")
        assertEquals(order, shownOf(order))
        lift()
        assertEquals(order, storedToday())
        assertEquals(order, shownOf(order))
    }

    @Test
    fun `a task that gets another day while it is held goes there, and others can still be dragged`() {
        click("Lists")
        click("All")
        hold("Take the bins out")
        moveBy(-50f)
        runBlocking { container.tasks.update(container.tasks.getTask(17)!!.copy(day = today)) }
        awaitUntil { shownOf(listOf("Take the bins out", "Order printer paper")).first() == "Take the bins out" }
        moveBy(-50f)
        lift()
        val order = listOf("Call the supplier", "Send the revised offer", "Water the plants", "Renew passport", "Take the bins out", "Order printer paper")
        assertEquals(order, shownOf(order))

        hold("Call the supplier")
        moveBy(50f)
        runBlocking { container.tasks.update(container.tasks.getTask(11)!!.copy(day = today.plusDays(1))) }
        awaitUntil { shownOf(order).indexOf("Send the revised offer") > 2 }
        settle()
        val then = listOf("Call the supplier", "Water the plants", "Renew passport", "Take the bins out", "Order printer paper", "Send the revised offer")
        assertEquals("the one it was dragged past does not take it along", then, shownOf(order))
        lift()
        assertEquals(then, shownOf(order))
    }

    @Test
    fun `two tasks dragged one after the other are both where they were dropped`() {
        click("All")
        hold("Call the supplier")
        moveBy(50f)
        send(MotionEvent.ACTION_UP)
        idle(200)
        hold("Pick up parcel")
        moveBy(-50f)
        assertEquals(listOf("Send the revised offer", "Pick up parcel", "Call the supplier"), storedAfterLift().take(3))
    }

    @Test
    fun `while a new order is being stored it shows already, and holding something else does nothing`() {
        click("All")
        storing = Duration.ofSeconds(4)
        val before = storedToday()
        val titles = listOf("Send the revised offer", "Call the supplier", "Pick up parcel")
        hold("Call the supplier")
        moveBy(50f)
        lift()
        assertEquals(before, storedToday())
        assertEquals(titles, shownOf(titles))
        hold("Pick up parcel", picked = false)
        moveBy(-60f)
        lift()
        assertNull(node("Delete task"))
        assertEquals(titles, shownOf(titles))
        awaitUntil { storedToday().take(3) == titles }
        settle()
        assertEquals(titles, shownOf(titles))

        val steps = listOf("Fill in the form", "Get new photos", "Pay the fee")
        hold("Get new photos")
        moveBy(40f)
        lift()
        hold("Pay the fee", picked = false)
        moveBy(-80f)
        lift()
        assertEquals("Get new photos", storedSteps().first())
        assertEquals(steps, shownOf(steps))
        awaitUntil { storedSteps().take(3) == steps }
        settle()
        assertEquals(steps, shownOf(steps))
    }

    @Test
    fun `holding something during a slow drop animation does nothing, and works again after it`() {
        Settings.Global.putFloat(controller.get().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 10f)
        idle(20)
        click("All")
        frameByFrame {
            hold("Call the supplier")
            moveBy(50f)
            send(MotionEvent.ACTION_UP)
            frames(5)
            hold("Pick up parcel", picked = false)
            moveBy(60f)
            send(MotionEvent.ACTION_UP)
        }
        repeat(6) { settle() }
        val order = listOf("Send the revised offer", "Call the supplier", "Pick up parcel", "Water the plants", "Renew passport")
        assertEquals(order, storedToday())
        assertEquals(order, shownOf(order))
        hold("Water the plants")
        moveBy(-60f)
        lift()
        assertEquals("Water the plants", storedToday()[2])
    }

    @Test
    fun `a task that leaves during its slow drop animation does not take the next held one with it`() {
        Settings.Global.putFloat(controller.get().contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 10f)
        idle(20)
        click("All")
        val order = listOf("Send the revised offer", "Water the plants", "Pick up parcel", "Renew passport")
        frameByFrame {
            hold("Call the supplier")
            moveBy(50f)
            send(MotionEvent.ACTION_UP)
            frames(5)
            runBlocking { container.tasks.complete(10) }
            frames(2)
            hold("Water the plants")
            moveBy(-50f)
            // Longer than the first drop takes.
            frames(120)
            assertEquals(order, shownOf(order))
            send(MotionEvent.ACTION_UP)
        }
        repeat(6) { settle() }
        assertEquals(order, storedToday())
        assertEquals(order, shownOf(order))
        hold("Renew passport")
        lift()
    }

    @Test
    fun `TalkBack can move a task up and down`() {
        click("All")
        assertEquals(listOf("Move to tomorrow", "Delete", "Move down"), spokenActions("Call the supplier"))
        val down = await("Call the supplier").config[SemanticsActions.CustomActions].single { it.label == "Move down" }
        assertTrue(down.action() && down.action())
        settle()
        assertEquals("only once before it shows", "Call the supplier", storedToday()[1])
        speak("Pick up parcel", "Move up")
        val order = listOf("Send the revised offer", "Pick up parcel", "Call the supplier", "Water the plants", "Renew passport")
        assertEquals(order, storedToday())
        assertEquals(order, shownOf(order))
        assertEquals(listOf("Move to tomorrow", "Delete", "Move up"), spokenActions("Renew passport"))
    }

    // Subtasks

    @Test
    fun `a subtask is dragged among the ones beside it on Today, with those under it`() {
        addNested()
        click("All")
        val lines = listOf("Get new photos", "Glasses off", "Fill in the form", "Pay the fee", "Book the appointment")
        assertEquals(lines, shownOf(lines))
        hold("Get new photos")
        moveBy(70f)
        send(MotionEvent.ACTION_UP)
        settle()
        assertEquals(listOf("Fill in the form", "Pay the fee", "Get new photos", "- Glasses off", "Book the appointment"), storedSteps())
        assertEquals(listOf("Fill in the form", "Pay the fee", "Get new photos", "Glasses off", "Book the appointment"), shownOf(lines))
        assertNull("the task was not opened", node("Delete task"))

        hold("Pay the fee")
        moveBy(-400f)
        lift()
        assertEquals("it stays in its task", listOf("Pay the fee", "Fill in the form"), storedSteps().take(2))

        hold("Glasses off", picked = false)
        moveBy(-100f)
        lift()
        assertEquals("one that is alone stays", "- Glasses off", storedSteps()[3])
    }

    @Test
    fun `a subtask is dragged in its task, but not while it is being typed in`() {
        addNested()
        click("All")
        click("Renew passport")
        await("Delete task")
        dragField("Book the appointment", by = -90f)
        assertEquals(listOf("Get new photos", "- Glasses off", "Book the appointment", "Fill in the form", "Pay the fee"), storedSteps())
        assertFalse("holding it did not start typing", field("Book the appointment").config[SemanticsProperties.Focused])

        assertTrue(field("Pay the fee").config[SemanticsActions.OnClick].action!!())
        settle()
        assertTrue(field("Pay the fee").config[SemanticsProperties.Focused])
        val before = storedSteps()
        // In the title itself it would select text.
        dragField("Pay the fee", by = -90f, picked = false, circle = true)
        assertEquals(before, storedSteps())
        dragField("Fill in the form", by = -50f)
        assertEquals(listOf("Get new photos", "- Glasses off", "Fill in the form", "Book the appointment", "Pay the fee"), storedSteps())
        assertTrue("the other one is still being typed in", field("Pay the fee").config[SemanticsProperties.Focused])
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-mdpi")
    fun `a subtask that is dragged to the edge of its task scrolls it on`() {
        runBlocking { addMany(1, steps = { 30 }) }
        settle()
        click("Task 1")
        await("Delete task")
        fun titles() = container.store.state.value.steps.sortedBy { it.position }.map { it.title }
        val before = titles()
        val bounds = field("Step 2 of 1").boundsInRoot
        holdAt(bounds.left + 20f, bounds.center.y, picked = true)
        frameByFrame {
            moveTo(await("Delete task").boundsInRoot.top - 20f)
            frames(400)
        }
        lift()
        assertEquals(before - "Step 2 of 1" + "Step 2 of 1", titles())
        assertTrue("it is in view", field("Step 2 of 1").boundsInRoot.height > 0f)
    }

    @Test
    fun `TalkBack can move a subtask up and down, on Today and in its task`() {
        click("All")
        assertEquals(listOf("Move down"), spokenActions("Get new photos"))
        speak("Get new photos", "Move down")
        assertEquals(listOf("Fill in the form", "Get new photos"), storedSteps().take(2))
        click("Renew passport")
        val field = field("Pay the fee")
        val up = field.config[SemanticsActions.CustomActions].single { it.label == "Move up" }
        assertTrue(up.action())
        settle()
        assertEquals(listOf("Fill in the form", "Pay the fee", "Get new photos", "Book the appointment"), storedSteps())
    }

    /** "Glasses off" under "Get new photos". */
    private fun addNested() {
        runBlocking { container.tasks.addStep(SampleData.RENEW_PASSPORT, "Glasses off", StepPlace(parentId = 100)) }
        settle()
    }

    /** Adds tasks to Home, for today, each with as many subtasks as [steps] says. Everything else goes. */
    private suspend fun addMany(count: Int, steps: (Int) -> Int = { 0 }): List<Long> {
        for (task in container.store.state.value.tasks) container.tasks.delete(task.id)
        return (1..count).map { n ->
            container.tasks.add(NewTask("Task $n", day = today)).also { id ->
                for (step in 1..steps(n)) container.tasks.addStep(id, "Step $step of $n")
            }
        }
    }

    /** Opens the list Home, or shows it as it is now when it is open. */
    private fun openHome() {
        if (node("Edit") == null) {
            click("Lists")
            click("Home")
        }
        await("Task 1")
        settle()
    }

    /** What the tasks scroll in. */
    private fun list(): SemanticsNode =
        nodes().first { SemanticsActions.ScrollBy in it.config && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }

    private fun scrolled(): Float = list().config[SemanticsProperties.VerticalScrollAxisRange].value()

    /** Drags the task to the edge of the list, stays there until nothing scrolls any more, and lets go. */
    private fun dragToEdge(title: String, down: Boolean) {
        hold(title)
        frameByFrame {
            moveTo(if (down) list().boundsInRoot.bottom - 5f else list().boundsInRoot.top + 5f)
            do {
                val before = scrolled()
                frames(20)
            } while (scrolled() != before)
        }
        lift()
    }

    /** Draws one frame every 16 ms for [block], each with its layout. Otherwise many can go by without one. */
    private fun frameByFrame(block: () -> Unit) {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        try {
            block()
        } finally {
            ShadowChoreographer.setPaused(false)
        }
    }

    private fun frames(count: Int) = repeat(count) { idle(16) }

    private fun storedToday(): List<String> = container.store.state.value.tasks
        .filter { DayRules.showsOn(it, today, today) }.sortedWith(DayRules.dayOrder).map { it.title }

    private fun storedAfterLift(): List<String> {
        lift()
        return storedToday()
    }

    /** The subtasks of "Renew passport" as they are listed, those under another one with a dash. */
    private fun storedSteps(): List<String> = container.store.state.value.steps
        .filter { it.taskId == SampleData.RENEW_PASSPORT }.sortedBy { it.position }.outline()
        .map { if (it.parentId == null) it.title else "- ${it.title}" }

    /** Those of [titles] that show, from the top down. */
    private fun shownOf(titles: List<String>): List<String> =
        shown().filter { it.texts().size > 0 }.sortedBy { it.positionInRoot.y }.flatMap { it.texts() }.filter { it in titles }

    /** Where each of the many tasks in view is. */
    private fun places(): Map<String, Float> =
        shown().flatMap { node -> node.texts().filter { it.startsWith("Task ") }.map { it to node.positionInRoot.y } }.toMap()

    private fun inView(text: String): Boolean = shown().any { text in it.texts() }

    /** Puts the finger down on [title] and keeps it there until it has [picked] it up, or could have. */
    private fun hold(title: String, picked: Boolean = true) {
        val row = await(title)
        holdAt(row.boundsInRoot.center.x, row.boundsInRoot.center.y, picked)
    }

    private fun holdAt(x: Float, y: Float, picked: Boolean) {
        this.x = x
        this.y = y
        val before = picks
        downAt = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN)
        // How long a finger is held is measured in real time.
        val start = System.nanoTime()
        fun waited(millis: Long) = System.nanoTime() - start > Duration.ofMillis(millis).toNanos()
        while (picks == before && !waited(if (picked) 10_000 else 900)) {
            Thread.sleep(20)
            idle(20)
        }
        assertEquals("picked up", picked, picks > before)
    }

    /** Holds the subtask that can be edited in the sheet by its title or its circle, drags it and lets go. */
    private fun dragField(title: String, by: Float, picked: Boolean = true, circle: Boolean = false) {
        val bounds = field(title).boundsInRoot
        holdAt(bounds.left + (if (circle) -20f else 20f), bounds.center.y, picked)
        moveBy(by)
        lift()
    }

    private fun moveBy(pixels: Float) = moveTo(y + pixels)

    private fun moveTo(to: Float) {
        val from = y
        for (step in 1..8) {
            y = from + (to - from) * step / 8
            send(MotionEvent.ACTION_MOVE)
        }
    }

    private fun lift() {
        send(MotionEvent.ACTION_UP)
        settle()
    }

    private fun send(action: Int) {
        val event = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), action, x, y, 0)
        composeView.dispatchTouchEvent(event)
        event.recycle()
        idle(16)
    }

    private fun spokenActions(title: String): List<String> =
        await(title).config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    private fun speak(title: String, action: String) {
        assertTrue(await(title).config[SemanticsActions.CustomActions].single { it.label == action }.action())
        settle()
    }

    private fun click(label: String) {
        val tap = checkNotNull(await(label).config.getOrNull(SemanticsActions.OnClick)?.action) { "$label cannot be tapped" }
        assertTrue("$label did not take the tap", tap())
        settle()
    }

    /** Waits for [label] to show. A list's tasks are put in order on another thread, in real time. */
    private fun await(label: String): SemanticsNode {
        awaitUntil("$label does not show") { node(label) != null }
        return node(label)!!
    }

    private fun awaitUntil(failure: String = "it did not happen", met: () -> Boolean) {
        val giveUp = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!met()) {
            check(System.nanoTime() < giveUp) { failure }
            Thread.sleep(20)
            idle(20)
        }
    }

    private fun SemanticsNode.texts(): List<String> = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    /** What shows or is described by [label]; something that can be tapped comes first. */
    private fun node(label: String): SemanticsNode? =
        shown()
            .filter { node ->
                label in node.texts() || node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(label)
            }
            .maxByOrNull { (if (SemanticsActions.OnClick in it.config) 2 else 0) + (if (label in it.texts()) 1 else 0) }

    private fun field(title: String): SemanticsNode {
        fun find() = shown().singleOrNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text == title }
        awaitUntil("$title cannot be edited") { find() != null }
        return find()!!
    }

    private fun shown(): List<SemanticsNode> = nodes().filter { it.layoutInfo.isPlaced && !it.boundsInRoot.isEmpty }

    private fun nodes(): List<SemanticsNode> =
        (composeView as RootForTest).semanticsOwner.getAllSemanticsNodes(mergingEnabled = true)

    private fun settle() = repeat(2) { idle(500) }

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
}
