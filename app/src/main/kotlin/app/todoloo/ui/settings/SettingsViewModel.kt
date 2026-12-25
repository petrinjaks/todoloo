package app.todoloo.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.BackupException
import app.todoloo.domain.BackupSummary
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.domain.Formats
import app.todoloo.domain.ReminderStatus
import app.todoloo.domain.SettingsRepository
import app.todoloo.ui.common.Words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalTime

/** A reason reminders may not fire on time, and the phone settings page that fixes it. */
enum class ReminderProblem(val line: String, val keyLabel: String) {
    Notifications("Notifications are off, so reminders cannot show.", "Turn on"),
    ExactAlarms("Exact alarms are not allowed, so reminders may come late.", "Allow"),
    Battery("The phone restricts Todoloo in the background, so reminders may not fire.", "Battery"),
}

/** One preset reminder time as Settings lists it. */
data class PresetUi(val index: Int, val time: LocalTime, val label: String)

/** What the last backup action came to, in words for the owner. */
data class BackupNote(val text: String, val busy: Boolean = false)

/** The question asked before an import, once the picked file has been checked. */
data class ImportQuestion(val title: String, val message: String)

/** Everything Settings draws. */
data class SettingsUiState(
    val presets: List<PresetUi>,
    /** Empty when reminders can fire on time. */
    val problems: List<ReminderProblem>,
    /** How long finished tasks are kept. Null until it has been read. */
    val deleteFinishedAfter: DeleteFinishedAfter?,
    /** Whether ticking off a task makes a sound. Null until it has been read. */
    val finishSound: Boolean?,
    val backup: BackupNote?,
    /** Set once a picked file has been checked and is a good backup; null otherwise. */
    val importQuestion: ImportQuestion? = null,
    /**
     * True right after a backup with reminders was restored while notifications are not
     * allowed: the screen starts the notification permission request, then reports it done.
     */
    val askForNotifications: Boolean = false,
) {
    /** The one plain line when all is well. */
    val allWellLine: String get() = "Reminders can fire on time."

    companion object {
        fun build(
            presets: List<LocalTime>,
            status: ReminderStatus,
            deleteFinishedAfter: DeleteFinishedAfter?,
            finishSound: Boolean?,
            backup: BackupNote?,
        ) = SettingsUiState(
            presets = presets.mapIndexed { i, t -> PresetUi(i, t, Formats.time(t)) },
            problems = buildList {
                if (!status.notificationsAllowed) add(ReminderProblem.Notifications)
                if (!status.exactAlarmsAllowed) add(ReminderProblem.ExactAlarms)
                if (!status.batteryUnrestricted) add(ReminderProblem.Battery)
            },
            deleteFinishedAfter = deleteFinishedAfter,
            finishSound = finishSound,
            backup = backup,
        )

        /** "2 lists, 12 tasks and 4 subtasks" */
        fun describe(summary: BackupSummary): String =
            "${Words.count(summary.lists, "list")}, ${Words.count(summary.tasks, "task")} and ${Words.count(summary.steps, "subtask")}"

        /** "Replace everything with this backup? It holds 34 tasks in 4 lists. ..." */
        fun importQuestion(summary: BackupSummary) = ImportQuestion(
            title = "Replace everything with this backup?",
            message = "It holds ${Words.count(summary.tasks, "task")} in ${Words.count(summary.lists, "list")}. " +
                "Every task, list and subtask now in the app is replaced. This cannot be undone.",
        )
    }
}

/** What Settings can ask for. */
interface SettingsActions {
    fun setPreset(index: Int, time: LocalTime)
    fun setDeleteFinishedAfter(after: DeleteFinishedAfter)
    fun setFinishSound(on: Boolean)

    /** Re-reads whether reminders can fire; called whenever the screen is shown or resumed. */
    fun refreshStatus()

    /** "todoloo-backup-2026-12-19.json" */
    fun suggestedFileName(): String

    /** Writes a backup to the stream [open] gives (the file the owner chose), then closes it. */
    fun export(open: () -> OutputStream?)

    /**
     * A file was picked for import: checks it without changing anything. A good backup
     * sets [SettingsUiState.importQuestion]; a bad one shows its message at once and
     * calls [onBad], so no question is asked.
     */
    fun checkImport(open: () -> InputStream?, onBad: () -> Unit)

    /** The owner said no to the import question. */
    fun cancelImport()

    /** Replaces everything with the backup in the stream [open] gives, then closes it. */
    fun import(open: () -> InputStream?)

    /** The notification permission request asked for by [SettingsUiState.askForNotifications] was started. */
    fun notificationsAsked()

    /** The owner left Settings: the last backup message was an answer, and goes with them. */
    fun forgetBackupNote()
}

/**
 * State and actions of Settings: the preset reminder times, the reminder status, how long
 * finished tasks are kept, the finish sound, and export and import of the backup file. File
 * streams are opened and used on [io].
 */
class SettingsViewModel(
    private val container: AppContainer,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel(), SettingsActions {

    private val status = MutableStateFlow(container.reminderHealth.status())
    private val backupNote = MutableStateFlow<BackupNote?>(null)
    private val importQuestion = MutableStateFlow<ImportQuestion?>(null)
    private val askForNotifications = MutableStateFlow(false)

    val state: StateFlow<SettingsUiState> =
        combine(
            combine(
                container.settings.observePresetTimes(),
                status,
                container.settings.observeDeleteFinishedAfter(),
                container.settings.observeFinishSound(),
                backupNote,
                SettingsUiState::build,
            ),
            importQuestion,
            askForNotifications,
        ) { base, question, ask -> base.copy(importQuestion = question, askForNotifications = ask) }
            .stateIn(
                viewModelScope,
                SharingStarted.Eagerly,
                SettingsUiState.build(
                    SettingsRepository.DEFAULT_PRESET_TIMES, status.value, deleteFinishedAfter = null, finishSound = null, backup = null,
                ),
            )

    override fun setPreset(index: Int, time: LocalTime) {
        viewModelScope.launch { container.settings.setPresetTime(index, time) }
    }

    override fun setDeleteFinishedAfter(after: DeleteFinishedAfter) {
        viewModelScope.launch { container.settings.setDeleteFinishedAfter(after) }
    }

    override fun setFinishSound(on: Boolean) {
        viewModelScope.launch { container.settings.setFinishSound(on) }
    }

    override fun refreshStatus() {
        status.value = container.reminderHealth.status()
    }

    override fun suggestedFileName(): String = container.backup.suggestedFileName(container.today.today.value)

    override fun export(open: () -> OutputStream?) = run(
        busy = "Saving the backup…",
        failure = "The backup could not be saved to that file.",
        done = { "Backup saved: ${SettingsUiState.describe(it)}." },
    ) {
        val stream = open() ?: throw java.io.IOException("No stream")
        stream.use { container.backup.exportTo(it) }
    }

    override fun checkImport(open: () -> InputStream?, onBad: () -> Unit) {
        importQuestion.value = null
        backupNote.value = null
        viewModelScope.launch {
            val message = try {
                val summary = withContext(io) {
                    val stream = open() ?: throw java.io.IOException("No stream")
                    stream.use { container.backup.inspect(it) }
                }
                importQuestion.value = SettingsUiState.importQuestion(summary)
                return@launch
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                e.message ?: READ_FAILURE
            } catch (e: Exception) {
                READ_FAILURE
            }
            backupNote.value = BackupNote(message)
            onBad()
        }
    }

    override fun cancelImport() {
        importQuestion.value = null
    }

    override fun import(open: () -> InputStream?) {
        importQuestion.value = null
        run(
            busy = "Restoring the backup…",
            failure = READ_FAILURE,
            done = { summary ->
                // Restored reminders need notifications, which a new phone has not allowed yet.
                if (summary.reminders > 0 && !container.reminderHealth.status().notificationsAllowed) {
                    askForNotifications.value = true
                }
                "Backup restored: ${SettingsUiState.describe(summary)}."
            },
        ) {
            val stream = open() ?: throw java.io.IOException("No stream")
            stream.use { container.backup.importFrom(it) }
        }
    }

    override fun notificationsAsked() {
        askForNotifications.value = false
    }

    override fun forgetBackupNote() {
        if (backupNote.value?.busy != true) backupNote.value = null
    }

    private fun run(busy: String, failure: String, done: (BackupSummary) -> String, work: suspend () -> BackupSummary) {
        backupNote.value = BackupNote(busy, busy = true)
        viewModelScope.launch {
            backupNote.value = try {
                BackupNote(done(withContext(io) { work() }))
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                BackupNote(e.message ?: failure)
            } catch (e: Exception) {
                BackupNote(failure)
            }
        }
    }

    private companion object {
        const val READ_FAILURE = "That file could not be read."
    }
}
