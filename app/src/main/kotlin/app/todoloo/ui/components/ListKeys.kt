package app.todoloo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType
import app.todoloo.ui.theme.ListColors
import java.text.BreakIterator

/** One key of the list switcher: a list, or All. */
data class ListKeyModel(
    /** Null for All. */
    val listId: Long?,
    /** What the circle says: the first letter of the list's name, or "All". */
    val mark: String,
    /** The list's colour number; null for All, which is panel-coloured. */
    val colour: Int?,
    val selected: Boolean,
    /** How many unfinished tasks the list has that day, or for All how many are in no list; 0 shows nothing. */
    val count: Int,
    /** What TalkBack reads. */
    val spoken: String,
)

/** The first letter of a list's name as a capital, or its first sign when it starts with an emoji. */
fun listMark(name: String): String {
    val clean = name.trim()
    val end = BreakIterator.getCharacterInstance().apply { setText(clean) }.next()
    return if (end == BreakIterator.DONE) "" else clean.substring(0, end).uppercase()
}

/**
 * The sideways-scrolling row of list keys. The row keeps its height while [keys] is still
 * empty, so nothing below it moves when the lists arrive.
 */
@Composable
fun ListKeyRow(
    keys: List<ListKeyModel>,
    onShow: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
) {
    LazyRow(state = state, modifier = modifier.fillMaxWidth().height(DialDimens.ListKey)) {
        items(keys, key = { it.listId ?: "all" }) { key ->
            ListKey(key, onClick = { onShow(key.listId) })
        }
    }
}

/**
 * A round list key: a circle in the list's colour with its mark. The list being shown has
 * an ink ring; any other has its count, if it has one, in a small ink badge.
 */
@Composable
private fun ListKey(model: ListKeyModel, onClick: () -> Unit) {
    // The mark and the count belong to an icon of a fixed size, so they do not grow with the text size.
    val density = LocalDensity.current
    val markSize = with(density) { (if (model.colour == null) 11.dp else 14.dp).toSp() }
    val countSize = with(density) { 11.dp.toSp() }
    Box(Modifier.size(DialDimens.ListKey)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .dialClickable(role = Role.Tab, onClick = onClick)
                .semantics {
                    contentDescription = model.spoken
                    selected = model.selected
                },
            contentAlignment = Alignment.Center,
        ) {
            if (model.selected) Box(Modifier.size(DialDimens.RoundKey).border(2.dp, DialColors.Ink, CircleShape))
            Box(
                modifier = Modifier
                    .size(DialDimens.ListCircle)
                    .background(model.colour?.let(ListColors::of) ?: DialColors.Panel, CircleShape)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                DialText(
                    text = model.mark,
                    style = DialType.Key.copy(fontSize = markSize, lineHeight = markSize * 1.25f),
                    color = if (model.colour == null) DialColors.Ink else DialColors.Panel,
                )
            }
        }
        if (model.count > 0) {
            val shape = RoundedCornerShape(9.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 1.dp, end = 1.dp)
                    // A rim of the background keeps the badge apart from a dark circle.
                    .background(DialColors.Housing, shape)
                    .padding(1.5.dp)
                    .background(DialColors.Ink, shape)
                    .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                    .padding(horizontal = 4.dp)
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) {
                DialText(
                    text = if (model.count > 99) "99+" else model.count.toString(),
                    style = DialType.Key.copy(fontSize = countSize, lineHeight = countSize * 1.25f),
                    color = DialColors.Panel,
                )
            }
        }
    }
}
