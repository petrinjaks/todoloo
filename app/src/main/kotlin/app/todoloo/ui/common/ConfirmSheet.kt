package app.todoloo.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.todoloo.ui.components.Chip
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.DialSheet
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.SheetTitle
import app.todoloo.ui.theme.DialType

/**
 * "Are you sure?" as a sheet: the question as its title, one plain line saying what will
 * happen, then "Cancel" and the ink [confirmLabel] chip, which does it.
 */
@Composable
fun ConfirmSheet(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialSheet(onDismiss = onDismiss) {
        ConfirmContent(title, message, confirmLabel, onConfirm, onDismiss)
    }
}

/** The inside of [ConfirmSheet], for a sheet that switches to a question in place. */
@Composable
fun ConfirmContent(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetTitle(title)
    DialText(message, DialType.Step, maxLines = 4, modifier = Modifier.padding(horizontal = 2.dp))
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        Chip("Cancel", selected = false, onClick = onDismiss, surface = ChipSurface.Panel)
        Chip(
            confirmLabel,
            selected = true,
            onClick = onConfirm,
            surface = ChipSurface.Panel,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}
