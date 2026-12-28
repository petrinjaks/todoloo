package app.todoloo.data

import androidx.room.withTransaction
import app.todoloo.domain.CleanUp
import app.todoloo.domain.CleanUpQuestion
import app.todoloo.domain.DeleteFinishedAfter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Clock
import java.time.Instant

/**
 * [CleanUp] on the Room database. A finished task has no alarm and no notification, so the
 * scheduler has nothing to do here.
 */
class RoomCleanUp(private val db: TodolooDatabase, private val clock: Clock) : CleanUp {

    private val tasks = db.tasks()

    private suspend fun settings(): Map<String, String> = db.settings().all().associate { it.key to it.value }

    /** Epoch milliseconds, or null when nothing is ever deleted. */
    private fun cutOff(after: DeleteFinishedAfter, at: Instant): Long? =
        after.cutOff(at.atZone(clock.zone))?.toInstant()?.toEpochMilli()

    /** Off the main thread: it names every task that is due, and there can be thousands. */
    override suspend fun question(): CleanUpQuestion? = withContext(Dispatchers.Default) { question(clock.instant()) }

    private suspend fun question(at: Instant): CleanUpQuestion? {
        val settings = settings()
        if (RoomSettingsRepository.deleteFinishedAfterChosen(settings)) return null
        val after = RoomSettingsRepository.deleteFinishedAfterFrom(settings)
        val cutOff = cutOff(after, at) ?: return null
        if (tasks.countFinishedUpTo(cutOff) == 0) return null
        return CleanUpQuestion(
            after = after,
            due = DeleteFinishedAfter.entries.associateWith { choice ->
                cutOff(choice, at)?.let { tasks.finishedUpTo(it) }.orEmpty().map { it.toDomain() }.toSet()
            },
            at = at,
        )
    }

    override suspend fun answer(question: CleanUpQuestion, after: DeleteFinishedAfter): Boolean = db.withTransaction {
        if (question(question.at) != question) return@withTransaction false
        db.settings().putAll(RoomSettingsRepository.chosen(after))
        cutOff(after, question.at)?.let { tasks.deleteFinishedUpTo(it) }
        true
    }

    /** The setting is read in the transaction that deletes, so an import in between is never cleaned up by the old one. */
    override suspend fun run(): Int = db.withTransaction {
        val settings = settings()
        val cutOff = RoomSettingsRepository.deleteFinishedAfterFrom(settings)
            .takeIf { RoomSettingsRepository.deleteFinishedAfterChosen(settings) }
            ?.let { cutOff(it, clock.instant()) }
        if (cutOff == null) 0 else tasks.deleteFinishedUpTo(cutOff)
    }
}
