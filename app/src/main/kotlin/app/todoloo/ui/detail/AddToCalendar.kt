package app.todoloo.ui.detail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.domain.CalendarEvent
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.KeyGlyph
import app.todoloo.ui.components.SheetLabel
import app.todoloo.ui.components.TextKey
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The "Day" label and, at the end of its row for a task that [hasDay], the yellow key that
 * opens the phone's calendar app with a new event for the task, to be saved there. The calendar
 * app does the saving, so this needs no permission. On a phone without a calendar app a
 * line under the row says so.
 */
@Composable
internal fun DayLabel(hasDay: Boolean, event: suspend () -> CalendarEvent?) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var noCalendar by rememberSaveable { mutableStateOf(false) }
    var opening by remember { mutableStateOf<Job?>(null) }

    fun open() {
        if (opening?.isActive == true) return
        opening = scope.launch {
            val intent = event()?.let(::newEventIntent) ?: return@launch
            noCalendar = try {
                context.startActivity(intent)
                false
            } catch (_: ActivityNotFoundException) {
                true
            }
            if (!noCalendar) delay(OPENING_MILLIS)
        }
    }

    // With very large text on a small phone the key goes on a line of its own.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        SheetLabel("Day")
        if (hasDay) {
            TextKey(
                label = "Add to calendar",
                onClick = { focusManager.clearFocus(); open() },
                modifier = Modifier.padding(bottom = DialDimens.ChipGap),
                fill = DialColors.Signal,
                glyph = KeyGlyph.Calendar,
            )
        }
    }
    if (hasDay && noCalendar) {
        DialText(
            text = "No calendar app was found on this phone.",
            style = DialType.Caption,
            maxLines = 2,
            modifier = Modifier
                .padding(start = 2.dp, end = 2.dp, bottom = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** How long further taps are ignored, so that a double tap does not open two events. */
private const val OPENING_MILLIS = 1_000L

/** Opens a calendar app's "new event" screen, filled in with [event]. */
internal fun newEventIntent(event: CalendarEvent): Intent =
    Intent(Intent.ACTION_INSERT)
        // With the type given, Android does not have to start the calendar's storage to ask for it.
        .setDataAndType(CalendarContract.Events.CONTENT_URI, EVENT_TYPE)
        .putExtra(CalendarContract.Events.TITLE, event.title)
        .putExtra(CalendarContract.Events.DESCRIPTION, event.description)
        .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, event.allDay)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin.toEpochMilli())
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end.toEpochMilli())

/** The type of [CalendarContract.Events.CONTENT_URI], which the SDK has no name for. */
private const val EVENT_TYPE = "vnd.android.cursor.dir/event"
