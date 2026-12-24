package app.todoloo.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/**
 * The bottom sheet container: a panel that slides up over the screen on a dimmed
 * backdrop. Back, or a tap on the backdrop, calls [onDismiss]. Show it by composing it
 * (place it last in a full-screen Box); remove it to hide it.
 *
 * The sheet keeps the Dial shape: inset from the screen edges, 16 dp
 * top corners and 12 dp bottom corners, no shadow. Tall content scrolls inside it, by
 * [scrollState] (a preview can pass one that starts scrolled). [footer], such as the row
 * with "Done", stays under the scrolling content, so it is in view above the keyboard;
 * only when that would leave no room to type does it scroll with the content.
 */
@Composable
fun DialSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val reduce = rememberReduceMotion()
    // Slides in once, when it opens. A sheet that was already open before a rotation or a
    // process restore is simply there.
    var appeared by rememberSaveable { mutableStateOf(false) }
    val shown = remember { MutableTransitionState(reduce || appeared).apply { targetState = true } }
    SideEffect { appeared = true }

    Box(modifier.fillMaxSize()) {
        AnimatedVisibility(
            visibleState = shown,
            enter = fadeIn(dialTween<Float>(reduce)),
            exit = fadeOut(dialTween<Float>(reduce)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(DialColors.Ink.copy(alpha = BACKDROP_ALPHA))
                    .pointerInput(onDismiss) { detectTapGestures { onDismiss() } }
                    .semantics {
                        contentDescription = "Close"
                        onClick { onDismiss(); true }
                    },
            )
        }
        AnimatedVisibility(
            visibleState = shown,
            enter = slideInVertically(dialTween<IntOffset>(reduce, DialMotion.SHORT + 60)) { it },
            exit = slideOutVertically(dialTween<IntOffset>(reduce)) { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).union(WindowInsets.statusBars)),
        ) {
            val shape = RoundedCornerShape(
                topStart = DialDimens.SheetRadius,
                topEnd = DialDimens.SheetRadius,
                bottomStart = DialDimens.PanelRadius,
                bottomEnd = DialDimens.PanelRadius,
            )
            BoxWithConstraints(
                modifier = Modifier
                    .padding(DialDimens.ScreenPadding)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(DialColors.Panel, shape)
                    // Taps on the sheet itself must not reach the backdrop.
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                // The footer and one line of the content, which both grow with the text size.
                val roomForFooter = maxHeight >= 60.dp + with(LocalDensity.current) { 40.sp.toDp() }
                Column {
                    Column(
                        // Takes what the footer leaves, and no more than the content needs.
                        Modifier.weight(1f, fill = false).verticalScroll(scrollState),
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                start = 14.dp, end = 14.dp, top = 14.dp, bottom = if (footer == null) 16.dp else 0.dp,
                            ),
                            content = content,
                        )
                        if (footer != null && !roomForFooter) SheetFooter(footer)
                    }
                    if (footer != null && roomForFooter) SheetFooter(footer)
                }
            }
        }
    }
}

@Composable
private fun SheetFooter(content: @Composable () -> Unit) {
    Box(Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 16.dp)) { content() }
}

/** The title at the top of a sheet, such as the task's title. */
@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    DialText(
        text = text,
        style = DialType.Title,
        maxLines = 3,
        modifier = modifier.padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = DialDimens.Gap),
    )
}

/** A label over a group inside a sheet, such as "Day" or "Reminder". */
@Composable
fun SheetLabel(text: String, modifier: Modifier = Modifier) {
    DialText(
        text = text,
        style = DialType.Meta,
        modifier = modifier.padding(start = 2.dp, end = 2.dp, top = 10.dp, bottom = 6.dp),
    )
}

/** How dark the backdrop behind a sheet is: ink at this alpha. */
private const val BACKDROP_ALPHA = 0.28f
