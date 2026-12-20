package app.todoloo.domain

import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate

/**
 * Manual backup: everything in one JSON file that the owner keeps wherever they like.
 * The file carries a schema version so later versions of the app can read older files.
 */
interface BackupService {

    /** Writes every list, task and step, plus the preset times, to [output]. Does not close it. */
    suspend fun exportTo(output: OutputStream): BackupSummary

    /**
     * Replaces everything in the app with the contents of [input], in one transaction:
     * either the whole file is applied or nothing changes. Afterwards every reminder is
     * rescheduled. Does not close [input].
     *
     * Throws [BackupException] when the file is not a Todoloo backup, is damaged, or was
     * written by a newer version of the app than this one understands.
     */
    suspend fun importFrom(input: InputStream): BackupSummary

    /**
     * Reads and fully checks [input] exactly as [importFrom] does, but changes nothing:
     * no data is written and no reminder is touched. Returns what an import of this file
     * would restore, so the owner can be asked with real numbers before anything is
     * replaced. Throws [BackupException] with the same messages as [importFrom].
     * Does not close [input].
     */
    suspend fun inspect(input: InputStream): BackupSummary

    /** "todoloo-backup-2026-12-19.json" */
    fun suggestedFileName(today: LocalDate): String = "todoloo-backup-$today.json"

    companion object {
        const val MIME_TYPE = "application/json"
    }
}

/** How much a backup held, to tell the owner what was written or restored. */
data class BackupSummary(
    val lists: Int,
    val tasks: Int,
    val steps: Int,
    /** Unfinished tasks that have both a day and a reminder time. */
    val reminders: Int = 0,
)

/** The message is plain English and can be shown to the owner as it is. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)
