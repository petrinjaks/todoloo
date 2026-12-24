package app.todoloo.preview

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.todoloo.LocalAppContainer
import app.todoloo.domain.RepeatKind
import app.todoloo.fake.InMemoryAppContainer
import app.todoloo.fake.SampleData
import app.todoloo.ui.components.AddKey
import app.todoloo.ui.components.CheckCircle
import app.todoloo.ui.components.CheckSize
import app.todoloo.ui.components.Chip
import app.todoloo.ui.components.ChipRow
import app.todoloo.ui.components.ChipSurface
import app.todoloo.ui.components.DayKey
import app.todoloo.ui.components.DayKeyRow
import app.todoloo.ui.components.DayMark
import app.todoloo.ui.components.DialCalendar
import app.todoloo.ui.components.DialPanel
import app.todoloo.ui.components.DialPress
import app.todoloo.ui.components.DialSheet
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.DialTimePicker
import app.todoloo.ui.components.GlyphKey
import app.todoloo.ui.components.InputPill
import app.todoloo.ui.components.KeyGlyph
import app.todoloo.ui.components.SectionLabel
import app.todoloo.ui.components.SheetLabel
import app.todoloo.ui.components.SheetTitle
import app.todoloo.ui.components.StepRow
import app.todoloo.ui.components.TaskRow
import app.todoloo.ui.components.TaskRowModel
import app.todoloo.ui.components.TextKey
import app.todoloo.ui.components.UndoBar
import app.todoloo.ui.day.DayUiState
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialType
import java.time.LocalTime

private val day = SampleData.REFERENCE_DAY

@Composable
private fun Caption(text: String) {
    DialText(text, DialType.Meta, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp, start = 4.dp))
}

/** Every component and its states on one sheet, on the housing. */
@Preview(name = "Components", widthDp = 360, heightDp = 2060)
@Composable
fun ComponentsPreview() {
    CompositionLocalProvider(LocalIndication provides DialPress) {
        Column(
            Modifier
                .fillMaxSize()
                .background(DialColors.Housing)
                .padding(14.dp),
        ) {
            Caption("Task rows: open, every meta item, carried over, finishing, finished")
            DialPanel {
                TaskRow(TaskRowModel(1, "Call the supplier", listName = "Work", time = "14:00", reminderLive = true), {}, {})
                TaskRow(TaskRowModel(2, "Pick up parcel", carriedTag = "from Fri", listName = "Home", time = "09:00"), {}, {})
                TaskRow(TaskRowModel(3, "Renew passport", repeatLabel = "yearly", stepsLabel = "2 of 4", listName = "Admin"), {}, {})
                TaskRow(TaskRowModel(4, "A very long title that has to end in an ellipsis", listName = "Home"), {}, {})
                TaskRow(TaskRowModel(5, "Send the revised offer", listName = "Work"), {}, {}, finishing = true)
                TaskRow(TaskRowModel(6, "Book car service", done = true), {}, {}, showDivider = false)
            }
            SectionLabel("Section label")
            Caption("Check circles: row size, step size")
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                CheckCircle(false)
                CheckCircle(true)
                CheckCircle(false, size = CheckSize.Step)
                CheckCircle(true, size = CheckSize.Step)
            }
            Caption("Day keys: today, shown day, other; the row")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DayKey(day, isToday = true, selected = true, onClick = {})
                DayKey(day.plusDays(1), isToday = false, selected = true, onClick = {})
                DayKey(day.plusDays(2), isToday = false, selected = false, onClick = {})
            }
            Box(Modifier.padding(top = 8.dp)) {
                DayKeyRow(DayUiState.loading(day, day).dayKeys, today = day, selected = day.plusDays(2), onSelect = {}, onPickDay = {})
            }
            Caption("Keys: glyph, add, word")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphKey(KeyGlyph.Lists, "Lists", {})
                GlyphKey(KeyGlyph.Calendar, "Pick a day", {})
                GlyphKey(KeyGlyph.Previous, "Previous", {})
                GlyphKey(KeyGlyph.Next, "Next", {})
                AddKey({})
                TextKey("Pick a day", {})
            }
            Caption("Chips on the housing")
            ChipRow {
                Chip("Today", selected = true, onClick = {})
                Chip("Tomorrow", selected = false, onClick = {})
                Chip("Mon 21", selected = false, onClick = {})
                Chip("Pick a day", selected = false, onClick = {})
            }
            Caption("Input pill, empty and filled")
            InputPill("", {}, {}, "Add a task")
            Box(Modifier.padding(top = 8.dp)) { InputPill("Buy milk", {}, {}, "Add a task") }
            Caption("Undo bar")
            UndoBar("Finished: Send the revised offer", {})
            Caption("Inside a panel: chips, steps")
            DialPanel(Modifier.padding(bottom = 4.dp)) {
                Column(Modifier.padding(14.dp)) {
                    ChipRow {
                        Chip("No reminder", selected = false, onClick = {}, surface = ChipSurface.Panel)
                        Chip("07:00", selected = false, onClick = {}, surface = ChipSurface.Panel)
                        Chip("14:55", selected = true, onClick = {}, surface = ChipSurface.Panel, dot = true)
                        Chip("Pick a time", selected = false, onClick = {}, surface = ChipSurface.Panel)
                    }
                    StepRow("Get new photos", done = true, onToggle = {})
                    StepRow("Pay the fee", done = false, onToggle = {})
                }
            }
            Caption("Calendar and time picker")
            DialPanel {
                Column(Modifier.padding(14.dp)) {
                    DialCalendar(
                        today = day,
                        selected = day.plusDays(5),
                        marks = mapOf(
                            day to DayMark(listOf(0, 1, null), "open tasks in Home, Work and without a list"),
                            day.plusDays(3) to DayMark(listOf(2), "open tasks in Admin"),
                            day.plusDays(5) to DayMark(listOf(7, 6), "open tasks in Garden, Car"),
                        ),
                        onPick = {},
                        onCancel = {},
                    )
                }
            }
            Box(Modifier.height(8.dp))
            DialPanel {
                Column(Modifier.padding(14.dp)) {
                    DialTimePicker(initial = LocalTime.of(14, 55), onPick = {}, onCancel = {})
                }
            }
        }
    }
}

/**
 * The sheet container over Today, carrying the top of the task detail design: proof that
 * the chips, step rows and sheet can be drawn together.
 */
@Preview(name = "Sheet", widthDp = 360, heightDp = 720)
@Composable
fun SheetPreview() {
    val container = remember { InMemoryAppContainer.preview() }
    CompositionLocalProvider(LocalAppContainer provides container, LocalIndication provides DialPress) {
        Box(Modifier.fillMaxSize()) {
            TodayPreview()
            DialSheet(onDismiss = {}) {
                SheetTitle("Renew passport")
                SheetLabel("Day")
                ChipRow {
                    listOf("Today", "Tomorrow", "Mon 21", "Pick a day", "No day").forEachIndexed { i, label ->
                        Chip(label, selected = i == 0, onClick = {}, surface = ChipSurface.Panel)
                    }
                }
                SheetLabel("Reminder")
                ChipRow {
                    listOf("No reminder", "07:00", "14:55", "19:00", "Pick a time").forEachIndexed { i, label ->
                        Chip(label, selected = i == 2, onClick = {}, surface = ChipSurface.Panel, dot = i == 2)
                    }
                }
                SheetLabel("Repeats")
                ChipRow {
                    RepeatKind.entries.filter { it != RepeatKind.EVERY_N_DAYS }.forEach { kind ->
                        Chip(kind.label, selected = kind == RepeatKind.NEVER, onClick = {}, surface = ChipSurface.Panel)
                    }
                }
                SheetLabel("Steps")
                StepRow("Get new photos", done = true, onToggle = {})
                StepRow("Pay the fee", done = false, onToggle = {})
                SheetLabel("Notes")
                DialText(
                    "Old passport expires in March.",
                    DialType.Step,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DialColors.Housing, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/** Rows that must keep their title at large text: metadata gives way first. */
@Composable
private fun NarrowRows() {
    Column(Modifier.background(DialColors.Housing).padding(14.dp)) {
        DialPanel {
            TaskRow(
                TaskRowModel(1, "Renew passport", repeatLabel = "weekly", stepsLabel = "0 of 4", listName = "Admin", time = "14:55", reminderLive = true),
                {}, {},
            )
            TaskRow(TaskRowModel(2, "Pick up parcel", carriedTag = "from Fri", listName = "Home", time = "09:00"), {}, {})
            TaskRow(TaskRowModel(3, "Call the supplier", listName = "Work", time = "14:00", reminderLive = true), {}, {})
            TaskRow(
                TaskRowModel(4, "A very long title that has to end in an ellipsis somewhere", repeatLabel = "daily", listName = "Home", time = "07:00"),
                {}, {}, showDivider = false,
            )
        }
    }
}

@Preview(name = "Rows at font scale 1.0", widthDp = 360, heightDp = 220, fontScale = 1.0f)
@Composable
fun RowsFontScale10Preview() = NarrowRows()

@Preview(name = "Rows at font scale 1.3", widthDp = 360, heightDp = 220, fontScale = 1.3f)
@Composable
fun RowsFontScale13Preview() = NarrowRows()

@Preview(name = "Rows at font scale 2.0", widthDp = 360, heightDp = 260, fontScale = 2.0f)
@Composable
fun RowsFontScale20Preview() = NarrowRows()