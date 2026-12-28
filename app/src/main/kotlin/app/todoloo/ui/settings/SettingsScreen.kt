package app.todoloo.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.todoloo.LocalAppContainer
import app.todoloo.domain.BackupService
import app.todoloo.reminders.ReminderSettingsIntents
import app.todoloo.ui.cleanup.DeleteAfterSheet
import app.todoloo.ui.common.ConfirmSheet
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.Chip
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.DialPanel
import app.todoloo.ui.components.DialSheet
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.DialTimePicker
import app.todoloo.ui.components.PanelRow
import app.todoloo.ui.components.ScreenHeader
import app.todoloo.ui.components.SectionLabel
import app.todoloo.ui.components.SwitchRow
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * Settings wired to its [SettingsViewModel] and to the phone: the system file pickers for
 * the backup, the settings pages a reminder problem points to, and the app's version.
 * The reminder status is read again every time the screen is shown or resumed.
 */
@Composable
fun SettingsRoute(onBack: () -> Unit, onRemindersRestored: () -> Unit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val viewModel: SettingsViewModel = viewModel { SettingsViewModel(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val version = remember(context) { appVersion(context) }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshStatus()
        onPauseOrDispose { }
    }
    // "Backup saved" answers an action; it does not wait for the owner's next visit.
    DisposableEffect(viewModel) {
        onDispose { if (activity?.isChangingConfigurations != true) viewModel.forgetBackupNote() }
    }
    LaunchedEffect(state.askForNotifications) {
        if (state.askForNotifications) {
            onRemindersRestored()
            viewModel.notificationsAsked()
        }
    }

    // A file chosen for import is checked first, then waits here for the owner's confirmation.
    var importUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupService.MIME_TYPE)) { uri ->
        if (uri != null) viewModel.export { context.contentResolver.openOutputStream(uri, "wt") }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        importUri = uri
    }
    LaunchedEffect(importUri) {
        val uri = importUri ?: return@LaunchedEffect
        if (state.importQuestion == null) {
            viewModel.checkImport(open = { context.contentResolver.openInputStream(uri) }, onBad = { importUri = null })
        }
    }

    SettingsScreen(
        state = state,
        version = version,
        actions = viewModel,
        onBack = onBack,
        onExport = { exportLauncher.launch(viewModel.suggestedFileName()) },
        onImport = { importLauncher.launch(IMPORT_TYPES) },
        onFix = { problem -> openSettingsFor(context, problem) },
    )

    val uri = importUri
    val question = state.importQuestion
    if (uri != null && question != null) {
        ConfirmSheet(
            title = question.title,
            message = question.message,
            confirmLabel = "Replace",
            onConfirm = {
                importUri = null
                viewModel.import { context.contentResolver.openInputStream(uri) }
            },
            onDismiss = {
                importUri = null
                viewModel.cancelImport()
            },
        )
    }
}

/**
 * Settings: the three preset reminder times, the reminder status, how long finished tasks are
 * kept, the finish sound, the backup, and the version. [initialPresetPicker] lets a preview show the time picker open.
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    version: String,
    actions: SettingsActions,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onFix: (ReminderProblem) -> Unit,
    modifier: Modifier = Modifier,
    initialPresetPicker: Int? = null,
) {
    var editing by rememberSaveable { mutableStateOf(initialPresetPicker) }
    var choosingAfter by rememberSaveable { mutableStateOf(false) }

    Box(modifier.fillMaxSize().background(DialColors.Housing)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = DialDimens.ScreenPadding, end = DialDimens.ScreenPadding, top = 16.dp),
        ) {
            ScreenHeader(caption = "Lists", title = "Settings", onBack = onBack)
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                SectionLabel("Reminder times")
                DialPanel {
                    state.presets.forEachIndexed { i, preset ->
                        PanelRow(
                            title = preset.label,
                            onClick = { editing = preset.index },
                            showDivider = i < state.presets.lastIndex,
                        ) {
                            DialText("Change", DialType.Meta)
                        }
                    }
                }

                SectionLabel("Reminders")
                DialPanel {
                    if (state.problems.isEmpty()) {
                        PanelRow(state.allWellLine, showDivider = false)
                    } else {
                        state.problems.forEachIndexed { i, problem ->
                            PanelRow(
                                title = problem.line,
                                titleLines = 3,
                                showDivider = i < state.problems.lastIndex,
                            ) {
                                Chip(problem.keyLabel, selected = false, onClick = { onFix(problem) }, surface = ChipSurface.Panel)
                            }
                        }
                    }
                }

                SectionLabel("Finished tasks")
                DialPanel {
                    PanelRow("Delete finished tasks after", onClick = { choosingAfter = true }, titleLines = 2) {
                        state.deleteFinishedAfter?.let { DialText(Words.keptFor(it), DialType.Meta) }
                    }
                    SwitchRow("Finish sound", state.finishSound, actions::setFinishSound, showDivider = false)
                }

                SectionLabel("Backup")
                DialPanel {
                    PanelRow("Export backup", onClick = onExport) {
                        DialText("Save to a file", DialType.Meta)
                    }
                    PanelRow("Import backup", onClick = onImport, showDivider = false) {
                        DialText("Replaces everything", DialType.Meta)
                    }
                }
                state.backup?.let { note ->
                    DialText(
                        text = note.text,
                        style = DialType.Caption,
                        color = DialColors.Ink,
                        maxLines = 4,
                        modifier = Modifier
                            .padding(start = 4.dp, end = 4.dp, top = 8.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }

                SectionLabel("About")
                DialPanel {
                    PanelRow("Todoloo", showDivider = false) {
                        DialText("Version $version", DialType.Meta)
                    }
                }
                Spacer(Modifier.height(DialDimens.ScreenPadding))
            }
        }

        val after = state.deleteFinishedAfter
        if (choosingAfter && after != null) {
            DeleteAfterSheet(
                current = after,
                onChoose = {
                    actions.setDeleteFinishedAfter(it)
                    choosingAfter = false
                },
                onDismiss = { choosingAfter = false },
            )
        }
        editing?.let { index ->
            val preset = state.presets.getOrNull(index)
            if (preset != null) {
                DialSheet(onDismiss = { editing = null }) {
                    DialTimePicker(
                        initial = preset.time,
                        onPick = { time ->
                            actions.setPreset(index, time)
                            editing = null
                        },
                        onCancel = { editing = null },
                    )
                }
            }
        }
    }
}

/** File types offered by the import picker: a JSON file, however the file manager labels it. */
private val IMPORT_TYPES = arrayOf(BackupService.MIME_TYPE, "application/octet-stream", "text/plain")

private fun appVersion(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

private fun openSettingsFor(context: Context, problem: ReminderProblem) {
    val intent: Intent = when (problem) {
        ReminderProblem.Notifications -> ReminderSettingsIntents.notifications(context)
        ReminderProblem.ExactAlarms -> ReminderSettingsIntents.exactAlarms(context) ?: ReminderSettingsIntents.appDetails(context)
        ReminderProblem.Battery -> ReminderSettingsIntents.appDetails(context)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(ReminderSettingsIntents.appDetails(context))
    }
}
