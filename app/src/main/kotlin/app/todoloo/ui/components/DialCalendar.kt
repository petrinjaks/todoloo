package app.todoloo.ui.components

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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.todoloo.domain.Formats
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialType
import app.todoloo.ui.theme.ListColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoField
import java.time.temporal.TemporalAdjusters

/** What a calendar day is marked with: a dot for each list that has unfinished tasks on it. */
data class DayMark(
    /** The colour numbers of the lists, at most [MAX_DOTS]; null is the dot for tasks without a list. */
    val dots: List<Int?>,
    /** What TalkBack reads after the date. */
    val spoken: String,
) {
    companion object {
        const val MAX_DOTS = 3
    }
}

/**
 * A month calendar for the inside of a [DialSheet]: the month and year with keys to move
 * a month back or forward, weekday initials starting on Monday, and one round key per
 * day. Swiping sideways changes the month too. Today is yellow, as on the day keys;
 * [selected] (when it is not today) is ink. The days in [marks] have their dots under the
 * key, on the panel, where every list colour can be told apart.
 * Tapping a day calls [onPick], and the "Cancel" chip under the grid [onCancel].
 */
@Composable
fun DialCalendar(
    today: LocalDate,
    selected: LocalDate?,
    marks: Map<LocalDate, DayMark>,
    onPick: (LocalDate) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val opensOn = pageOf(selected ?: today)
    val pager = key(opensOn) { rememberPagerState(initialPage = opensOn) { PAGE_COUNT } }
    // A rotation in the middle of a swipe brings the pager back between two months.
    LaunchedEffect(pager) {
        if (pager.currentPageOffsetFraction != 0f) pager.scrollToPage(pager.currentPage)
    }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val numbers = remember(measurer) { List(31) { measurer.measure("${it + 1}", DialType.Row) } }
    // The months on either side are laid out once the sheet has slid in: opening it takes
    // only one month, and a swipe finds the next one ready.
    var neighbours by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(OPENING_MILLIS)
        neighbours = 1
    }
    val focusStops = remember { FocusStops() }
    Column(modifier.fillMaxWidth()) {
        MonthHeader(pager, focusStops)
        Row(Modifier.fillMaxWidth()) {
            val monday = remember { LocalDate.ofEpochDay(0).with(TemporalAdjusters.nextOrSame(Formats.firstDayOfWeek)) }
            for (i in 0 until 7) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    DialText(Formats.weekdayShort(monday.plusDays(i.toLong())), DialType.DayKeyLabel)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        HorizontalPager(
            state = pager,
            // To TalkBack this is the month in view and not a row of all months, which Android 8
            // and 9 would scroll through without end after the last day. The keys change the month.
            modifier = Modifier.semantics {
                horizontalScrollAxisRange = ScrollAxisRange(value = { 0f }, maxValue = { 0f })
                collectionInfo = CollectionInfo(rowCount = WEEKS, columnCount = 7)
            },
            beyondViewportPageCount = neighbours,
            pageSpacing = 14.dp,
        ) { page ->
            MonthDays(monthOf(page), today, selected, marks, numbers, onPick, focusStops)
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.End) {
            Chip(
                "Cancel",
                selected = false,
                onClick = onCancel,
                modifier = Modifier
                    .focusRequester(focusStops.cancel)
                    .focusProperties {
                        val lastDay = focusStops.day(monthOf(pager.currentPage).with(TemporalAdjusters.lastDayOfMonth()))
                        previous = lastDay
                        up = lastDay
                    },
                surface = ChipSurface.Panel,
            )
        }
    }
}

/** The pages of the calendar are the months of the years 0 to 9999. */
private const val PAGE_COUNT = 10_000 * 12

/** Longer than the sheet takes to slide in. */
private const val OPENING_MILLIS = 300L

private fun pageOf(day: LocalDate): Int = day.getLong(ChronoField.PROLEPTIC_MONTH).toInt()

/** The first day of the month on [page]. */
private fun monthOf(page: Int): LocalDate = LocalDate.of(page / 12, page % 12 + 1, 1)

/**
 * How the Tab key and the Up and Down keys of a keyboard get into and out of the month in
 * view. Left to themselves they would go on to the days of the months beside it, instead of
 * to "Cancel" or the month keys.
 */
private class FocusStops {
    val nextMonth = FocusRequester()
    val cancel = FocusRequester()
    private val days = HashMap<LocalDate, FocusRequester>()

    /** For the first and the last [day] of a month. */
    fun day(day: LocalDate): FocusRequester = days.getOrPut(day) { FocusRequester() }
}

/** The month and year that [pager] shows, and the keys that move it by a month. */
@Composable
private fun MonthHeader(pager: PagerState, focusStops: FocusStops) {
    val scope = rememberCoroutineScope()
    val reduce = rememberReduceMotion()

    /** From the month being moved to, so that quick taps add up. */
    fun move(months: Int) {
        scope.launch {
            val page = pager.targetPage + months
            if (reduce) {
                pager.scrollToPage(page)
            } else {
                pager.animateScrollToPage(page, animationSpec = dialTween(reduce = false, DialMotion.SHORT + 60))
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)) {
        DialText(
            text = Formats.monthYear(monthOf(pager.currentPage)),
            style = DialType.Title,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        GlyphKey(KeyGlyph.Previous, "Previous month", onClick = { move(-1) }, fill = DialColors.Housing)
        Spacer(Modifier.width(8.dp))
        GlyphKey(
            KeyGlyph.Next, "Next month",
            onClick = { move(1) },
            modifier = Modifier
                .focusRequester(focusStops.nextMonth)
                .focusProperties { next = focusStops.day(monthOf(pager.currentPage)) },
            fill = DialColors.Housing,
        )
    }
}

/**
 * The days of the month starting on [first], a week to a row. Always as high as the six
 * weeks the longest months take, so the keys above stay in place from month to month.
 */
@Composable
private fun MonthDays(
    first: LocalDate,
    today: LocalDate,
    selected: LocalDate?,
    marks: Map<LocalDate, DayMark>,
    numbers: List<TextLayoutResult>,
    onPick: (LocalDate) -> Unit,
    focusStops: FocusStops,
) {
    Column(Modifier.fillMaxWidth().height(WeekHeight * WEEKS)) {
        val last = first.with(TemporalAdjusters.lastDayOfMonth())
        var weekStart = first.with(TemporalAdjusters.previousOrSame(Formats.firstDayOfWeek))
        while (!weekStart.isAfter(last)) {
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until 7) {
                    val day = weekStart.plusDays(i.toLong())
                    if (day.month == first.month) {
                        CalendarDay(
                            day = day,
                            number = numbers[day.dayOfMonth - 1],
                            isToday = day == today,
                            isSelected = day == selected,
                            mark = marks[day],
                            onClick = { onPick(day) },
                            modifier = Modifier.weight(1f),
                            keyModifier = when {
                                day == first ->
                                    Modifier.focusRequester(focusStops.day(day)).focusProperties { previous = focusStops.nextMonth }
                                day == last -> Modifier.focusRequester(focusStops.day(day)).focusProperties {
                                    next = focusStops.cancel
                                    down = focusStops.cancel
                                }
                                day.plusWeeks(1).isAfter(last) -> Modifier.focusProperties { down = focusStops.cancel }
                                day.minusWeeks(1).isBefore(first) -> Modifier.focusProperties { up = focusStops.nextMonth }
                                else -> Modifier
                            },
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            weekStart = weekStart.plusWeeks(1)
        }
    }
}

/**
 * One day: its key with [number], the day of the month, and under it the dots of [mark].
 * All of it is drawn in one go, as a month has to be ready within a frame of a swipe.
 */
@Composable
private fun CalendarDay(
    day: LocalDate,
    number: TextLayoutResult,
    isToday: Boolean,
    isSelected: Boolean,
    mark: DayMark?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    keyModifier: Modifier = Modifier,
) {
    val fill = when {
        isToday -> DialColors.Signal
        isSelected -> DialColors.Ink
        else -> null
    }
    val text = if (isSelected && !isToday) DialColors.Panel else DialColors.Ink
    Box(
        modifier = modifier.height(WeekHeight).drawBehind {
            val key = Offset(size.width / 2, KeySize.toPx() / 2)
            if (fill != null) drawCircle(fill, radius = minOf(KeySize.toPx(), size.width) / 2, center = key)
            drawText(number, text, topLeft = key - Offset(number.size.width / 2f, number.size.height / 2f))
            if (mark != null) drawDots(mark.dots, Offset(key.x, (KeySize + 2.dp + DotSize / 2).toPx()))
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            keyModifier
                .size(KeySize)
                .clip(CircleShape)
                .dialClickable(role = Role.Button, onClick = onClick)
                .semantics {
                    contentDescription = Formats.weekdayLong(day) + " " + Formats.dayMonthLong(day) +
                        (if (isToday) ", today" else "") + (if (mark != null) ", ${mark.spoken}" else "")
                    selected = isSelected
                },
        )
    }
}

/** A row of dots with its middle at [center]. */
private fun DrawScope.drawDots(colours: List<Int?>, center: Offset) {
    val step = (DotSize + DotGap).toPx()
    val first = center.x - step * (colours.size - 1) / 2
    colours.forEachIndexed { i, colour ->
        drawCircle(ListColors.of(colour), radius = DotSize.toPx() / 2, center = Offset(first + i * step, center.y))
    }
}

private val KeySize = 38.dp
private val DotSize = 5.dp
private val DotGap = 3.dp

/** How many weeks the longest months take. */
private const val WEEKS = 6

/** A day key, its dots, and the gap to the next week. */
private val WeekHeight = 48.dp
