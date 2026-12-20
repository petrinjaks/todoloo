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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.domain.Formats
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialType
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * A month calendar for the inside of a [DialSheet]: the month and year with keys to move
 * a month back or forward, weekday initials starting on Monday, and one round key per
 * day. Today is yellow, as on the day keys; [selected] (when it is not today) is ink.
 * Tapping a day calls [onPick]. [onCancel] adds a "Cancel" chip under the grid.
 */
@Composable
fun DialCalendar(
    today: LocalDate,
    selected: LocalDate?,
    onPick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
) {
    val start = (selected ?: today).withDayOfMonth(1)
    var monthEpoch by rememberSaveable(start) { mutableLongStateOf(start.toEpochDay()) }
    val month = LocalDate.ofEpochDay(monthEpoch)

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)) {
            DialText(
                text = Formats.monthYear(month),
                style = DialType.Title,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            GlyphKey(
                KeyGlyph.Previous, "Previous month",
                onClick = { monthEpoch = month.minusMonths(1).toEpochDay() },
                fill = DialColors.Housing,
            )
            Spacer(Modifier.width(8.dp))
            GlyphKey(
                KeyGlyph.Next, "Next month",
                onClick = { monthEpoch = month.plusMonths(1).toEpochDay() },
                fill = DialColors.Housing,
            )
        }
        Row(Modifier.fillMaxWidth()) {
            val monday = month.with(TemporalAdjusters.previousOrSame(Formats.firstDayOfWeek))
            for (i in 0 until 7) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    DialText(Formats.weekdayShort(monday.plusDays(i.toLong())), DialType.DayKeyLabel)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val first = month.with(TemporalAdjusters.previousOrSame(Formats.firstDayOfWeek))
        val last = month.with(TemporalAdjusters.lastDayOfMonth())
        var weekStart = first
        while (!weekStart.isAfter(last)) {
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    val day = weekStart.plusDays(i.toLong())
                    Box(Modifier.weight(1f).height(42.dp), contentAlignment = Alignment.Center) {
                        if (day.month == month.month) {
                            CalendarDay(day, isToday = day == today, isSelected = day == selected, onClick = { onPick(day) })
                        }
                    }
                }
            }
            weekStart = weekStart.plusWeeks(1)
        }
        if (onCancel != null) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
                Chip("Cancel", selected = false, onClick = onCancel, surface = ChipSurface.Panel)
            }
        }
    }
}

@Composable
private fun CalendarDay(day: LocalDate, isToday: Boolean, isSelected: Boolean, onClick: () -> Unit) {
    val fill = when {
        isToday -> DialColors.Signal
        isSelected -> DialColors.Ink
        else -> DialColors.Panel
    }
    val text = if (isSelected && !isToday) DialColors.Panel else DialColors.Ink
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .dialClickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = Formats.weekdayLong(day) + " " + Formats.dayMonthLong(day) +
                    if (isToday) ", today" else ""
                selected = isSelected
            },
        contentAlignment = Alignment.Center,
    ) {
        DialText(day.dayOfMonth.toString(), DialType.Row, color = text)
    }
}
