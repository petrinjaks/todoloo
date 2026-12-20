package app.todoloo.fake

import app.todoloo.domain.SettingsRepository
import app.todoloo.domain.Step
import app.todoloo.domain.Task
import app.todoloo.domain.TaskList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

/** Everything the in-memory repositories hold. */
data class MemoryState(
    val lists: List<TaskList> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val steps: List<Step> = emptyList(),
    val presetTimes: List<LocalTime> = SettingsRepository.DEFAULT_PRESET_TIMES,
)

/**
 * The shared state behind the in-memory repositories. Not a database: it exists so
 * screens, previews and tests can run without one, and it forgets everything when the
 * process ends.
 */
class InMemoryStore(seed: MemoryState = MemoryState()) {

    private val _state = MutableStateFlow(seed.withInbox())
    val state: StateFlow<MemoryState> = _state.asStateFlow()

    private var lastId: Long = run {
        val s = _state.value
        maxOf(
            s.lists.maxOfOrNull { it.id } ?: 0L,
            s.tasks.maxOfOrNull { it.id } ?: 0L,
            s.steps.maxOfOrNull { it.id } ?: 0L,
            TaskList.INBOX_ID,
        )
    }

    private val lock = Any()

    /** Applies [change] atomically. [change] may call [nextId]. */
    fun <T> mutate(change: Mutation.(MemoryState) -> Pair<MemoryState, T>): T = synchronized(lock) {
        val (next, result) = Mutation().change(_state.value)
        _state.value = next
        result
    }

    inner class Mutation {
        fun nextId(): Long = ++lastId
    }

    private fun MemoryState.withInbox(): MemoryState =
        if (lists.any { it.id == TaskList.INBOX_ID }) {
            this
        } else {
            copy(lists = listOf(TaskList(TaskList.INBOX_ID, TaskList.INBOX_NAME, position = 0, isInbox = true)) + lists)
        }
}
