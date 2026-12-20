package app.todoloo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.domain.Formats
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialType
import java.time.LocalTime

/**
 * A 24-hour time picker made of keys, for the inside of a [DialSheet]. No clock face:
 * the chosen time is shown large; a grid of 24 hour keys and a grid of twelve 5-minute
 * keys set it in two taps; the round minus and plus keys beside the time move it by one
 * minute, so any HH:mm can be reached. The chosen hour and minute keys are ink.
 * "Set time" calls [onPick]; "Cancel" calls [onCancel].
 */
@Composable
fun DialTimePicker(
    initial: LocalTime,
    onPick: (LocalTime) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var minuteOfDay by rememberSaveable(initial) { mutableIntStateOf(initial.hour * 60 + initial.minute) }
    val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    fun nudge(by: Int) {
        minuteOfDay = Math.floorMod(minuteOfDay + by, 24 * 60)
    }

    Column(modifier.fillMaxWidth()) {
        SheetLabel("Pick a time")
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            GlyphKey(KeyGlyph.Minus, "One minute earlier", onClick = { nudge(-1) }, fill = DialColors.Housing)
            DialText(
                text = Formats.time(time),
                style = DialTypeExtra.Readout,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
            GlyphKey(KeyGlyph.Plus, "One minute later", onClick = { nudge(1) }, fill = DialColors.Housing)
        }
        SheetLabel("Hour")
        KeyGrid(
            labels = (0 until 24).map { it.toString().padStart(2, '0') },
            columns = 6,
            selectedIndex = time.hour,
            describe = { "$it hours" },
            onPick = { minuteOfDay = it * 60 + time.minute },
        )
        SheetLabel("Minute")
        KeyGrid(
            labels = (0 until 12).map { (it * 5).toString().padStart(2, '0') },
            columns = 6,
            selectedIndex = if (time.minute % 5 == 0) time.minute / 5 else -1,
            describe = { "$it minutes" },
            onPick = { minuteOfDay = time.hour * 60 + it * 5 },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Chip("Cancel", selected = false, onClick = onCancel, surface = ChipSurface.Panel)
            Chip("Set time", selected = true, onClick = { onPick(time) }, surface = ChipSurface.Panel)
        }
    }
}

/** Equal pill keys in rows of [columns]; the key at [selectedIndex] is ink. */
@Composable
private fun KeyGrid(
    labels: List<String>,
    columns: Int,
    selectedIndex: Int,
    describe: (String) -> String,
    onPick: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.chunked(columns).forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEachIndexed { i, label ->
                    val index = rowIndex * columns + i
                    val on = index == selectedIndex
                    val shape = RoundedCornerShape(17.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(shape)
                            .background(if (on) DialColors.Ink else DialColors.Housing, shape)
                            .dialClickable(role = Role.RadioButton) { onPick(index) }
                            .semantics {
                                contentDescription = describe(label)
                                selected = on
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        DialText(label, DialType.Chip, color = if (on) DialColors.Panel else DialColors.Ink)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f).width(0.dp)) }
            }
        }
    }
}
