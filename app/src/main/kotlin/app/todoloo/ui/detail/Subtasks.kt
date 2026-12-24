package app.todoloo.ui.detail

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.GlyphKey
import app.todoloo.ui.components.KeyGlyph
import app.todoloo.ui.components.StepCheck
import app.todoloo.ui.components.StepUi
import app.todoloo.ui.components.stepIndent
import app.todoloo.ui.components.stepStyle
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import kotlinx.coroutines.flow.first

/**
 * The steps of the task, each edited in place, and among them the field for the next one,
 * "Add a subtask". The keyboard's action key goes on to the next subtask and never closes the
 * keyboard: in the field it adds what is typed, and in a step it brings the field to the line
 * after that step and the ones under it. The plus of a step brings the field under it; from
 * there the action key on an empty line leads back out. There is only ever this one field, so
 * that it keeps the keyboard as it moves.
 */
@Composable
internal fun Subtasks(state: TaskDetailUiState, actions: TaskDetailActions) {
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
    Column(Modifier.fillMaxWidth()) {
        lines.forEach { step ->
            key(step?.id) {
                if (step == null) {
                    NewStep(
                        field = typed,
                        nested = state.newStepParent != null,
                        line = state.newStepIndex,
                        onItsWay = { onItsWay },
                        onArrived = { onItsWay = false },
                        onNext = { if (!add()) state.newStepParent?.let(actions::typeStepAfter) },
                        onLeave = { if (typed.text.isBlank()) actions.typeStepLast() },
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
                    )
                }
            }
        }
    }
}

/** Where the title of a step starts when its circle is in line with the sheet's text, 2 dp in. */
private fun titleStart(nested: Boolean): Dp = stepIndent(edge = 2.dp, nested) + DialDimens.StepRowHeight

/**
 * A step: its check circle and its title, which can be edited in place. While the title is
 * being edited a round key deletes the step. A step directly under the task has a plus, to
 * add one under it.
 */
@Composable
private fun EditableStep(
    step: StepUi,
    onToggle: () -> Unit,
    onRename: (String) -> Unit,
    onNext: () -> Unit,
    onAddUnder: () -> Unit,
    onDelete: () -> Unit,
) {
    val field = rememberTextFieldState(step.title)
    SaveAsTyped(field, onRename)
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().height(DialDimens.StepRowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The circle's target starts a little outside the sheet's text.
        Box(Modifier.width(titleStart(step.nested)).wrapContentWidth(Alignment.End, unbounded = true)) {
            StepCheck(step, onToggle)
        }
        StepField(
            field = field,
            style = stepStyle(step.nested).copy(
                color = if (step.done) DialColors.Done else DialColors.Ink,
                textDecoration = if (step.done) TextDecoration.LineThrough else null,
            ),
            placeholder = null,
            description = "Subtask",
            onNext = onNext,
            modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
        )
        if (focused) GlyphKey(KeyGlyph.Close, "Delete subtask", onDelete, fill = DialColors.Housing, size = 32.dp)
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
        Modifier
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
