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
     * Deletes the tasks that are due, if how long to keep them was chosen. Returns how many there
     * were. The answer to a question is run [at] the time of the question: that deletes the
     * tasks it counted and none that became due while it was open.
     */
    suspend fun run(at: Instant? = null): Int
}

/** How long finished tasks would be kept now, and how many each choice would delete [at] this time. */
data class CleanUpQuestion(val after: DeleteFinishedAfter, val due: Map<DeleteFinishedAfter, Int>, val at: Instant)
