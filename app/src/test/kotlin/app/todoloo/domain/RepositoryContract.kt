package app.todoloo.domain

import app.todoloo.fake.RecordingReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves by hand. Its zone can change too, as the phone's can. */
class TestClock(var now: Instant, var zoneId: ZoneId = ZoneOffset.UTC) : Clock() {
    override fun getZone(): ZoneId = zoneId
    override fun withZone(zone: ZoneId): Clock = TestClock(now, zone)
    override fun instant(): Instant = now

    /** Moves to [hour]:[minute] on [day] in the clock's zone. */
    fun setLocal(day: LocalDate, hour: Int, minute: Int = 0) {
        now = day.atTime(hour, minute).atZone(zoneId).toInstant()
    }

    fun advanceSeconds(seconds: Long) {
        now = now.plusSeconds(seconds)
    }
}

/** The repositories and the clean-up under test, sharing one store, and how to let go of them. */
class Repositories(
    val tasks: TaskRepository,
    val lists: ListRepository,
    val settings: SettingsRepository,
    val cleanUp: CleanUp,
    val close: () -> Unit = {},
)

/**
 * Base of the repository contract tests. Each contract is written once, as an abstract
 * class, and run against both the in-memory fakes and the Room implementations by
 * subclasses that only say how to [open] the repositories.
 */
abstract class RepositoryContract {

    /** Saturday 19 December 2026, the sample day. */
    protected val today: LocalDate = LocalDate.of(2026, 12, 19)
    protected val clock = TestClock(today.atTime(10, 0).toInstant(ZoneOffset.UTC))
    protected val scheduler = RecordingReminderScheduler()
    protected lateinit var repos: Repositories

    protected val tasks: TaskRepository get() = repos.tasks
    protected val lists: ListRepository get() = repos.lists
    protected val settings: SettingsRepository get() = repos.settings

    protected abstract fun open(clock: Clock, scheduler: ReminderScheduler): Repositories

    @Before
    fun openRepositories() {
        repos = open(clock, scheduler)
    }

    @After
    fun closeRepositories() {
        repos.close()
    }

    /**
     * Proves [flow] is live: it first emits a value matching [before], then, after [action]
     * runs, emits one matching [after] without being collected again.
     */
    protected suspend fun <T> assertUpdates(
        flow: Flow<T>,
        before: (T) -> Boolean,
        after: (T) -> Boolean,
        action: suspend () -> Unit,
    ) = withContext(Dispatchers.Default) {
        withTimeout(10_000) {
            val emissions = Channel<T>(Channel.UNLIMITED)
            val collector = launch { flow.collect { emissions.send(it) } }
            val first = emissions.receive()
            assertTrue("unexpected first value: $first", before(first))
            action()
            while (!after(emissions.receive())) {
                // Keep reading until the change shows up; the timeout fails the test otherwise.
            }
            collector.cancel()
        }
    }

    /** Fails unless [block] throws [IllegalArgumentException]. */
    protected suspend fun assertRejected(block: suspend () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        fail("expected IllegalArgumentException")
    }

    /** The current value of [flow], waiting in real time so database threads can answer. */
    protected suspend fun <T> Flow<T>.now(): T = withContext(Dispatchers.Default) { withTimeout(10_000) { first() } }
}
