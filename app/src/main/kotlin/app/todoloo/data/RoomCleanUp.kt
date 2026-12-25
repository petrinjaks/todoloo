package app.todoloo.data

import androidx.room.withTransaction
import app.todoloo.domain.CleanUp
import app.todoloo.domain.CleanUpQuestion
import app.todoloo.domain.DeleteFinishedAfter
import java.time.Clock
import java.time.ZonedDateTime

/**
 * [CleanUp] on the Room database. A finished task has no alarm and no notification, so the
 * scheduler has nothing to do here.
 */
class RoomCleanUp(private val db: TodolooDatabase, private val clock: Clock) : CleanUp {

    private val tasks = db.tasks()

    private suspend fun settings(): Map<String, String> = db.settings().all().associate { it.key to it.value }

    /** Epoch milliseconds, or null when nothing is ever deleted. */
    private fun cutOff(after: DeleteFinishedAfter): Long? =
        after.cutOff(ZonedDateTime.now(clock))?.toInstant()?.toEpochMilli()

    override suspend fun question(): CleanUpQuestion? {
        val settings = settings()
        if (RoomSettingsRepository.deleteFinishedAfterChosen(settings)) return null
        val after = RoomSettingsRepository.deleteFinishedAfterFrom(settings)
        val now = cutOff(after) ?: return null
        if (tasks.countFinishedUpTo(now) == 0) return null
        return CleanUpQuestion(
            after = after,
            due = DeleteFinishedAfter.entries.associateWith { choice -> cutOff(choice)?.let { tasks.countFinishedUpTo(it) } ?: 0 },
        )
    }

    /** The setting is read in the transaction that deletes, so an import in between is never cleaned up by the old one. */
    override suspend fun run(): Int = db.withTransaction {
        val settings = settings()
        val cutOff = RoomSettingsRepository.deleteFinishedAfterFrom(settings)
            .takeIf { RoomSettingsRepository.deleteFinishedAfterChosen(settings) }
            ?.let(::cutOff)
        if (cutOff == null) 0 else tasks.deleteFinishedUpTo(cutOff)
    }
}
