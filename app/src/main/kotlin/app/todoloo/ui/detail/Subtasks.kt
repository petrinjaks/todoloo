package app.todoloo.ui.detail

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.EdgeScroll
import app.todoloo.ui.components.GlyphKey
import app.todoloo.ui.components.HoldToDrag
import app.todoloo.ui.components.KeyGlyph
import app.todoloo.ui.components.StepCheck
import app.todoloo.ui.components.StepDrag
import app.todoloo.ui.components.StepHold
import app.todoloo.ui.components.StepLine
import app.todoloo.ui.components.StepUi
import app.todoloo.ui.components.beside
import app.todoloo.ui.components.detectHoldAndDrag
import app.todoloo.ui.components.draggedLine
import app.todoloo.ui.components.rememberReduceMotion
import app.todoloo.ui.components.stepIndent
import app.todoloo.ui.components.stepMoves
import app.todoloo.ui.components.stepStyle
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first

/**
 * The steps of the task, each edited in place, and among them the field for the next one,
 * "Add a subtask". The keyboard's action key goes on to the next subtask and never closes the
 * keyboard: in the field it adds what is typed, and in a step it brings the field to the line
 * after that step and the ones under it. The plus of a step brings the field under it; from
 * there the action key on an empty line leads back out. There is only ever this one field, so
 * that it keeps the keyboard as it moves.
 *
 * A step can be held and dragged to the place of another one beside it, unless it is being typed
 * in: there, holding selects text. [scroll] is what the steps are in.
 */
@Composable
internal fun Subtasks(state: TaskDetailUiState, actions: TaskDetailActions, scroll: ScrollState) {
    val typed = key(state.taskId) { rememberTextFieldState(actions.newStep) }
    LaunchedEffect(typed) {
        snapshotFlow { typed.text.toString() }.collect { actions.newStep = it }
    }
    val focus = remember { FocusRequester() }
    var onItsWay by remember { mutableStateOf(false) }

    fun add(): Boolean = actions.addStep(typed.text.toString()).also { if (it) typed.clearText() }

    /**
     * Moves the field with [move] to be typed in there. What was typed is added where it was.
     * The field has the focus from now on, so that no key is lost, but is laid out there later.
     */
    fun typeNext(move: () -> Unit) {
        if (!add()) typed.clearText()
        onItsWay = true
        move()
        focus.requestFocus()
    }

    // Null is the field. With one key for each line it moves among the steps as it is, focus included.
    val lines: List<StepUi?> = state.steps.toMutableList<StepUi?>().apply { add(state.newStepIndex, null) }
    val shownLines = lines.map { StepLine(it?.id, if (it == null) state.newStepParent else it.parentId) }
    val beside = remember(state.steps) { state.steps.beside() }
    var typingIn by remember { mutableStateOf<Long?>(null) }
    val drag = rememberSheetDrag(scroll, shownLines, typingIn, actions::reorderStep)
    Column(Modifier.fillMaxWidth().then(drag.holding)) {
        lines.forEachIndexed { line, step ->
            key(step?.id) {
                val place = Modifier.draggedLine(drag.shownIn(shownLines), line, outline = (-6).dp)
                if (step == null) {
                    NewStep(
                        field = typed,
                        nested = state.newStepParent != null,
                        line = state.newStepIndex,
                        onItsWay = { onItsWay },
                        onArrived = { onItsWay = false },
                        onNext = { if (!add()) state.newStepParent?.let(actions::typeStepAfter) },
                        onLeave = { if (typed.text.isBlank()) actions.typeStepLast() },
                        place = place,
                        modifier = Modifier.focusRequester(focus),
                    )
                } else {
                    EditableStep(
                        step = step,
                        onToggle = { actions.setStepDone(step.id, !step.done) },
                        onRename = { actions.renameStep(step.id, it) },
                        onNext = { typeNext { actions.typeStepAfter(step.id) } },
                        onAddUnder = { typeNext { actions.typeStepUnder(step.id) } },
                        onDelete = { actions.deleteStep(step.id) },
                        typing = typingIn == step.id,
                        onTyping = { typing -> if (typing) typingIn = step.id else if (typingIn == step.id) typingIn = null },
                        moves = Modifier.stepMoves(step.id, beside[step.id], actions::reorderStep),
                        modifier = place,
                    )
                }
            }
        }
    }
}

/** A step that is dragged among the lines of the sheet, which are all in one column inside [scroll]. */
@Stable
private class SheetDrag(private val scroll: ScrollState, scope: CoroutineScope, density: Density) {
    val step = StepHold(scope)
    var lines: List<StepLine> = emptyList()

    /** The step that is being typed in, which cannot be held. */
    var typingIn: Long? = null
    var haptics: HapticFeedback? = null
    private val lineHeight = with(density) { DialDimens.StepRowHeight.roundToPx().toFloat() }
    private val edge = EdgeScroll(scroll, scope, density)

    /** The column with the lines. Where the finger is in it is that of the finger in the sheet and how far that is scrolled. */
    private var column: LayoutCoordinates? = null
    private var from = 0f
    private var finger = 0f

    /** Where in the column the finger was put down. */
    private var grab = 0f

    fun shownIn(lines: List<StepLine>): StepDrag? = step.drag?.takeIf { it.lines == lines }

    /** For the column. */
    val holding: Modifier = Modifier
        .onPlaced { column = it }
        .pointerInput(this) {
            detectHoldAndDrag(
                onHold = { hold(it.y) },
                onDrag = {
                    // The column moves under the finger as it scrolls.
                    finger = it.y - scroll.value
                    follow()
                    edge.start(::edgeSpeed, ::follow)
                },
                onEnd = { dropped ->
                    edge.stop()
                    step.end(dropped)
                },
            )
        }

    private fun hold(y: Float): Boolean {
        // What was dropped before is not stored yet. The finger does nothing then, also no tap.
        if (step.drag != null) return true
        val id = lines.getOrNull((y / lineHeight).toInt())?.id ?: return false
        if (id == typingIn || !step.start(id, lines, lineHeight)) return false
        grab = y
        from = y - scroll.value
        finger = from
        haptics?.performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    private fun follow() {
        step.held?.dragTo(finger + scroll.value - grab)
    }

    private fun edgeSpeed(): Float {
        val drag = step.held ?: return 0f
        val column = column?.takeIf { it.isAttached } ?: return 0f
        val inView = column.boundsInWindow()
        val top = column.positionInWindow().y
        return edge.speedAt(
            from = top + from + scroll.value,
            y = top + finger + scroll.value,
            start = inView.top,
            end = inView.bottom,
            moreAbove = top + drag.top < inView.top,
            moreBelow = top + drag.bottom > inView.bottom,
        )
    }
}

@Composable
private fun rememberSheetDrag(
    scroll: ScrollState,
    lines: List<StepLine>,
    typingIn: Long?,
    onReorder: (stepId: Long, toId: Long) -> Unit,
): SheetDrag {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val reduce = rememberReduceMotion()
    val drag = remember(scroll, density) { SheetDrag(scroll, scope, density) }
    SideEffect {
        drag.lines = lines
        drag.typingIn = typingIn
        drag.haptics = haptics
        drag.step.reduce = reduce
        drag.step.onReorder = onReorder
        drag.step.shown(lines)
    }
    return drag
}

/** Where the title of a step starts when its circle is in line with the sheet's text, 2 dp in. */
private fun titleStart(nested: Boolean): Dp = stepIndent(edge = 2.dp, nested) + DialDimens.StepRowHeight

/**
 * A step: its check circle and its title, which can be edited in place. While the title is
 * being edited, which is while it is [typing], a round key deletes the step. A step directly
 * under the task has a plus, to add one under it.
 */
@Composable
private fun EditableStep(
    step: StepUi,
    onToggle: () -> Unit,
    onRename: (String) -> Unit,
    onNext: () -> Unit,
    onAddUnder: () -> Unit,
    onDelete: () -> Unit,
    typing: Boolean,
    onTyping: (Boolean) -> Unit,
    moves: Modifier,
    modifier: Modifier,
) {
    val field = rememberTextFieldState(step.title)
    SaveAsTyped(field, onRename)
    Row(
        modifier = modifier.fillMaxWidth().height(DialDimens.StepRowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The circle's target starts a little outside the sheet's text.
        Box(Modifier.width(titleStart(step.nested)).wrapContentWidth(Alignment.End, unbounded = true)) {
            StepCheck(step, onToggle)
        }
        Box(Modifier.weight(1f)) {
            HoldToDrag(typing) {
                StepField(
                    field = field,
                    style = stepStyle(step.nested).copy(
                        color = if (step.done) DialColors.Done else DialColors.Ink,
                        textDecoration = if (step.done) TextDecoration.LineThrough else null,
                    ),
                    placeholder = null,
                    description = "Subtask",
                    onNext = onNext,
                    modifier = Modifier.fillMaxWidth().onFocusChanged { onTyping(it.isFocused) }.then(moves),
                )
            }
        }
        if (typing) GlyphKey(KeyGlyph.Close, "Delete subtask", onDelete, fill = DialColors.Housing, size = 32.dp)
        if (!step.nested) GlyphKey(KeyGlyph.Plus, "Add a subtask under ${step.title}", onAddUnder, size = DialDimens.StepRowHeight)
    }
}

/**
 * The field for the next step, with its text in line with the titles of the steps beside it.
 * It is scrolled into view when it gets the focus and, while it has it, when it moves to
 * another [line]. While it is [onItsWay] it is still laid out where it comes from, which must
 * not be scrolled to; [onArrived] is called when it is at its new line.
 */
@Composable
private fun NewStep(
    field: TextFieldState,
    nested: Boolean,
    line: Int,
    onItsWay: () -> Boolean,
    onArrived: () -> Unit,
    onNext: () -> Unit,
    onLeave: () -> Unit,
    place: Modifier,
    modifier: Modifier = Modifier,
) {
    val inView = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var laidOutAt by remember { mutableIntStateOf(-1) }
    LaunchedEffect(focused, line, nested, onItsWay()) {
        if (focused) {
            snapshotFlow { laidOutAt }.first { it == line }
            onArrived()
            inView.bringIntoView()
        }
    }
    Box(
        place
            .fillMaxWidth()
            .height(DialDimens.StepRowHeight)
            .then(StayOutOfView(onItsWay))
            .bringIntoViewRequester(inView)
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) {
                    placeable.place(0, 0)
                    laidOutAt = line
                }
            }
            .padding(start = titleStart(nested)),
        contentAlignment = Alignment.CenterStart,
    ) {
        StepField(
            field = field,
            style = stepStyle(nested),
            placeholder = "Add a subtask",
            description = "Add a subtask",
            onNext = onNext,
            modifier = modifier
                .fillMaxWidth()
                .onFocusChanged {
                    if (focused && !it.isFocused) onLeave()
                    focused = it.isFocused
                },
        )
    }
}

@Composable
private fun StepField(
    field: TextFieldState,
    style: TextStyle,
    placeholder: String?,
    description: String,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        state = field,
        textStyle = style,
        cursorBrush = SolidColor(DialColors.Ink),
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        // Not calling the default action keeps the keyboard open.
        onKeyboardAction = KeyboardActionHandler { onNext() },
        // As tall as the line, so that a tap anywhere on it is a tap on the field.
        modifier = modifier.fillMaxHeight().semantics { contentDescription = description },
        decorator = TextFieldDecorator { inner ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                if (placeholder != null && field.text.isEmpty()) DialText(placeholder, style, color = DialColors.Muted)
                inner()
            }
        },
    )
}

/** While [on], nothing scrolls to what this is around, also not when it gets the focus. Read at that moment. */
private data class StayOutOfView(val on: () -> Boolean) : ModifierNodeElement<StayOutOfViewNode>() {
    override fun create() = StayOutOfViewNode(on)

    override fun update(node: StayOutOfViewNode) {
        node.on = on
    }
}

private class StayOutOfViewNode(var on: () -> Boolean) : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        if (on()) return
        bringIntoView {
            boundsProvider()?.takeIf { isAttached && childCoordinates.isAttached }
                ?.translate(requireLayoutCoordinates().localPositionOf(childCoordinates, Offset.Zero))
        }
    }
}
