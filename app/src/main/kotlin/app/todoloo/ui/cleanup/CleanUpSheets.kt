package app.todoloo.ui.cleanup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.domain.CleanUpQuestion
import app.todoloo.domain.DeleteFinishedAfter
import app.todoloo.ui.common.Words
import app.todoloo.ui.components.Chip
import app.todoloo.ui.components.ChipRow
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.DialSheet
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.SheetLabel
import app.todoloo.ui.components.SheetTitle
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import kotlinx.coroutines.delay

private const val DELETE_AFTER = "Delete finished tasks after"

/**
 * The [question] before the first clean-up: how long to keep finished tasks, and with each
 * choice how many are deleted at once. Only [onChoose] deletes; every other way out is
 * [onNotNow]. The sheet comes by itself, so for a moment it does not take taps meant for
 * what was there before. The same goes for a new [question], with other numbers.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CleanUpSheet(question: CleanUpQuestion, onChoose: (DeleteFinishedAfter) -> Unit, onNotNow: () -> Unit) {
    var after by rememberSaveable { mutableStateOf(question.after) }
    val ready by rememberReady(question)
    // What the button says. A tap on it does nothing once another choice was tapped that it does not show yet.
    val shown = after
    val due = question.due.getValue(shown).size
    val notNow = { if (ready) onNotNow() }

    DialSheet(
        onDismiss = notNow,
        footer = {
            // On two lines when large text leaves no room for both.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(DialDimens.ChipGap),
            ) {
                Chip("Not now", selected = false, onClick = notNow, surface = ChipSurface.Panel)
                Chip(
                    label = if (due == 0) "Save" else "Delete ${Words.count(due, "task")}",
                    selected = true,
                    onClick = { if (ready && after == shown) onChoose(shown) },
                    surface = ChipSurface.Panel,
                )
            }
        },
    ) {
        SheetTitle("Delete old finished tasks?")
        Explanation("Finished tasks are deleted for good some time after they were finished, when the app starts. $WITH_THEM")
        SheetLabel(DELETE_AFTER)
        AfterChips(shown, onChoose = { if (ready) after = it })
        DialText(
            text = Words.dueNow(shown, due),
            style = DialType.Caption,
            maxLines = 2,
            modifier = Modifier
                .padding(start = 2.dp, end = 2.dp, top = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/**
 * The choice in Settings, where it is [current] now. As it deletes tasks later without asking,
 * only "Save" is the choice, and not in the first moment: a double tap on the row can end on it.
 */
@Composable
fun DeleteAfterSheet(current: DeleteFinishedAfter, onChoose: (DeleteFinishedAfter) -> Unit, onDismiss: () -> Unit) {
    var after by rememberSaveable { mutableStateOf(current) }
    val ready by rememberReady(Unit)
    DialSheet(
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DialDimens.ChipGap, Alignment.End)) {
                Chip("Cancel", selected = false, onClick = onDismiss, surface = ChipSurface.Panel)
                Chip("Save", selected = true, onClick = { if (ready) onChoose(after) }, surface = ChipSurface.Panel)
            }
        },
    ) {
        SheetTitle(DELETE_AFTER)
        AfterChips(after, onChoose = { after = it })
        Explanation(
            "They are deleted for good when the app starts, counted from when they were finished. $WITH_THEM",
            Modifier.padding(top = DialDimens.Gap),
        )
    }
}

/** False for a moment after the sheet has come, and again after each new [content]. */
@Composable
private fun rememberReady(content: Any): State<Boolean> {
    val ready = remember(content) { mutableStateOf(false) }
    LaunchedEffect(content) {
        delay(READY_AFTER_MILLIS)
        ready.value = true
    }
    return ready
}

private const val WITH_THEM = "Their subtasks go with them. Tasks without a day are kept."

@Composable
private fun Explanation(text: String, modifier: Modifier = Modifier) =
    DialText(text, DialType.Step, maxLines = 8, modifier = modifier.padding(horizontal = 2.dp))

@Composable
private fun AfterChips(selected: DeleteFinishedAfter, onChoose: (DeleteFinishedAfter) -> Unit) = ChipRow {
    DeleteFinishedAfter.entries.forEach { choice ->
        Chip(Words.keptFor(choice), selected = choice == selected, onClick = { onChoose(choice) }, surface = ChipSurface.Panel)
    }
}

private const val READY_AFTER_MILLIS = 700L
