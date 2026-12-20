package app.todoloo.reminders

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.time.Instant

/**
 * The scheduler's own bookkeeping, kept in a private [SharedPreferences] file so it
 * survives a restart. It is not user data and is not part of the backup.
 *
 * - "Armed": the instant an alarm was set for a task's own reminder. Only a reminder that
 *   was still in the future when it was set is ever armed, so only an armed reminder may
 *   be shown late (once, after the phone was off when it came due).
 * - "Snooze": the instant a snoozed reminder shows again.
 *
 * Every task that has an alarm has at least one of the two, so the keys here are also the
 * list of alarms the app may have set.
 */
internal class ReminderStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun armedAt(taskId: Long): Instant? = read(ARMED + taskId)

    fun setArmed(taskId: Long, at: Instant) = write(ARMED + taskId, at)

    fun clearArmed(taskId: Long) = remove(ARMED + taskId)

    fun snoozeAt(taskId: Long): Instant? = read(SNOOZE + taskId)

    fun setSnooze(taskId: Long, at: Instant) = write(SNOOZE + taskId, at)

    fun clearSnooze(taskId: Long) = remove(SNOOZE + taskId)

    /** Every task id that has an armed reminder or a snooze. */
    fun knownTaskIds(): Set<Long> =
        prefs.all.keys.mapNotNull { key ->
            when {
                key.startsWith(ARMED) -> key.removePrefix(ARMED).toLongOrNull()
                key.startsWith(SNOOZE) -> key.removePrefix(SNOOZE).toLongOrNull()
                else -> null
            }
        }.toSet()

    private fun read(key: String): Instant? =
        if (prefs.contains(key)) Instant.ofEpochMilli(prefs.getLong(key, 0L)) else null

    private fun write(key: String, at: Instant) = prefs.edit { putLong(key, at.toEpochMilli()) }

    private fun remove(key: String) = prefs.edit { remove(key) }

    private companion object {
        const val FILE_NAME = "reminders"
        const val ARMED = "armed."
        const val SNOOZE = "snooze."
    }
}
