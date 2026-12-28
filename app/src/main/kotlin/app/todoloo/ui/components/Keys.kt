package app.todoloo.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.todoloo.domain.Formats
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import java.time.LocalDate

/**
 * A pill-shaped day key: the short weekday over the day of the month.
 *
 * Colours: today's key is always yellow (yellow means "today", whether or not it is the
 * day being shown). Another day that is being shown is ink with panel-coloured text,
 * the same "selected" look as a chip. Every other key is panel-coloured.
 */
@Composable
fun DayKey(
    day: LocalDate,
    isToday: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fill = when {
        isToday -> DialColors.Signal
        selected -> DialColors.Ink
        else -> DialColors.Panel
    }
    val numberColor = if (!isToday && selected) DialColors.Panel else DialColors.Ink
    val labelColor = when {
        isToday -> DialColors.Ink
        selected -> DialColors.Hair
        else -> DialColors.Muted
    }
    val shape = RoundedCornerShape(DialDimens.DayKeyWidth / 2)
    val spoken = Formats.weekdayLong(day) + " " + Formats.dayMonthLong(day) + if (isToday) ", today" else ""
    Column(
        modifier = modifier
            .size(DialDimens.DayKeyWidth, DialDimens.DayKeyHeight)
            .clip(shape)
            .background(fill, shape)
            .dialClickable(role = Role.Tab, onClick = onClick)
            .semantics {
                contentDescription = spoken
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        DialText(Formats.weekdayShort(day), DialType.DayKeyLabel, color = labelColor)
        DialText(day.dayOfMonth.toString(), DialType.Row, color = numberColor)
    }
}

/**
 * Extra day keys are fitted in only while every gap stays at least this wide, so a
 * phone held upright keeps its week of seven and a landscape screen shows more.
 */
private val MIN_KEY_GAP = 16.dp

/**
 * The sideways-scrolling row of day keys, [days] in order, followed by a "Pick a day"
 * key that opens the calendar. Whole keys fill the visible width, spaced evenly
 * (seven on a phone held upright); the rest scroll in.
 */
@Composable
fun DayKeyRow(
    days: List<LocalDate>,
    today: LocalDate,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    onPickDay: () -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // A week fills a phone held upright; wider screens (landscape)
        // show as many whole keys as fit at about the same spacing.
        val visible = maxOf(7, ((maxWidth + MIN_KEY_GAP) / (DialDimens.DayKeyWidth + MIN_KEY_GAP)).toInt())
        val spacing = ((maxWidth - DialDimens.DayKeyWidth * visible) / (visible - 1)).coerceAtLeast(4.dp)
        LazyRow(
            state = state,
            horizontalArrangement = Arrangement.spacedBy(spacing),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(days, key = { it.toEpochDay() }) { day ->
                DayKey(
                    day = day,
                    isToday = day == today,
                    selected = day == selected,
                    onClick = { onSelect(day) },
                )
            }
            item(key = "pick") {
                TextKey("Pick a day", onClick = onPickDay, height = DialDimens.DayKeyHeight)
            }
        }
    }
}

/**
 * A round key that shows a small drawn glyph instead of a word. [description] is what
 * TalkBack reads. On a panel pass [fill] = housing, as chips do.
 */
@Composable
fun GlyphKey(
    glyph: KeyGlyph,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = DialColors.Panel,
    size: Dp = DialDimens.RoundKey,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(fill, CircleShape)
            .dialClickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(glyph, DialColors.Ink)
    }
}

/** The handful of glyphs the keys draw. Lines only, in the ink stroke of the check circle. */
enum class KeyGlyph { Calendar, Lists, Previous, Next, Plus, Minus, Close }

@Composable
internal fun Glyph(glyph: KeyGlyph, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(16.dp)) {
        val s = DialDimens.CheckStroke.toPx()
        val w = size.width
        val h = size.height
        val stroke = Stroke(s, cap = StrokeCap.Round)
        when (glyph) {
            KeyGlyph.Calendar -> {
                val top = h * 0.2f
                drawRoundRect(
                    color, topLeft = Offset(w * 0.1f, top), size = Size(w * 0.8f, h * 0.72f),
                    cornerRadius = CornerRadius(2.dp.toPx()), style = stroke,
                )
                drawLine(color, Offset(w * 0.1f, h * 0.42f), Offset(w * 0.9f, h * 0.42f), s)
                drawLine(color, Offset(w * 0.32f, h * 0.06f), Offset(w * 0.32f, h * 0.3f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.68f, h * 0.06f), Offset(w * 0.68f, h * 0.3f), s, StrokeCap.Round)
            }
            KeyGlyph.Lists -> {
                // Three rows, each a dot and a line.
                for (y in listOf(0.2f, 0.5f, 0.8f)) {
                    drawCircle(color, radius = s * 0.6f, center = Offset(w * 0.1f, h * y))
                    drawLine(color, Offset(w * 0.36f, h * y), Offset(w * 0.94f, h * y), s, StrokeCap.Round)
                }
            }
            KeyGlyph.Previous -> {
                drawLine(color, Offset(w * 0.62f, h * 0.2f), Offset(w * 0.36f, h * 0.5f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.36f, h * 0.5f), Offset(w * 0.62f, h * 0.8f), s, StrokeCap.Round)
            }
            KeyGlyph.Next -> {
                drawLine(color, Offset(w * 0.38f, h * 0.2f), Offset(w * 0.64f, h * 0.5f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.64f, h * 0.5f), Offset(w * 0.38f, h * 0.8f), s, StrokeCap.Round)
            }
            KeyGlyph.Plus -> {
                drawLine(color, Offset(w * 0.5f, h * 0.15f), Offset(w * 0.5f, h * 0.85f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.15f, h * 0.5f), Offset(w * 0.85f, h * 0.5f), s, StrokeCap.Round)
            }
            KeyGlyph.Minus -> {
                drawLine(color, Offset(w * 0.15f, h * 0.5f), Offset(w * 0.85f, h * 0.5f), s, StrokeCap.Round)
            }
            KeyGlyph.Close -> {
                drawLine(color, Offset(w * 0.25f, h * 0.25f), Offset(w * 0.75f, h * 0.75f), s, StrokeCap.Round)
                drawLine(color, Offset(w * 0.75f, h * 0.25f), Offset(w * 0.25f, h * 0.75f), s, StrokeCap.Round)
            }
        }
    }
}

/**
 * The round yellow add key: one of yellow's four uses. It has the same 44 dp height as
 * the input beside it.
 */
@Composable
fun AddKey(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = "Add the task",
) {
    Box(
        modifier = modifier
            .size(DialDimens.AddKey)
            .clip(CircleShape)
            .background(DialColors.Signal, CircleShape)
            .dialClickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(KeyGlyph.Plus, DialColors.Ink)
    }
}

/**
 * A pill key with a word on it, as tall as its neighbours: "Pick a day" after the day keys.
 * [glyph] is drawn before the word.
 */
@Composable
fun TextKey(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = DialColors.Panel,
    height: Dp = DialDimens.RoundKey,
    glyph: KeyGlyph? = null,
) {
    val shape = RoundedCornerShape(height / 2)
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(fill, shape)
            .dialClickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            Glyph(glyph, DialColors.Ink)
            Spacer(Modifier.width(8.dp))
        }
        DialText(label, DialType.Key)
    }
}
