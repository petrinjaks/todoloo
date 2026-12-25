package app.todoloo.domain

import java.time.Instant

/**
 * Deletes finished tasks for good, with their steps, once they are older than
 * [SettingsRepository.observeDeleteFinishedAfter] says, counted from when they were finished.
 * Unfinished tasks and tasks without a day are never deleted.
 *
 * Nothing at all is deleted before the owner has chosen how long to keep them, in Settings or
 * as the answer to [question]. The default does not count as chosen, nor does what a backup
 * brings: after an import it has to be chosen again before anything is deleted.
 */
interface CleanUp {

    /** What to ask the owner because tasks are due but nothing was chosen; otherwise null. Changes nothing. */
    suspend fun question(): CleanUpQuestion?

    /**
     * The answer to [question]: stores [after] as the choice, and deletes the tasks that the
     * question names for it and no others. When that is no longer what the question would say,
     * because a task was changed or a backup was imported since, it changes nothing and returns
     * false, and has to be asked again.
     */
    suspend fun answer(question: CleanUpQuestion, after: DeleteFinishedAfter): Boolean

    /** Deletes the tasks that are due, if how long to keep them was chosen. Returns how many there were. */
    suspend fun run(): Int
}

/** How long finished tasks would be kept now, and the tasks that each choice would delete [at] this time. */
data class CleanUpQuestion(
    val after: DeleteFinishedAfter,
    val due: Map<DeleteFinishedAfter, Set<FinishedTask>>,
    val at: Instant,
)

/** The task [id], finished at [finished]. */
data class FinishedTask(val id: Long, val finished: Instant)
