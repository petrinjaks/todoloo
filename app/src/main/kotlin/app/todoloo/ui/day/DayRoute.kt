package app.todoloo.ui.day

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.todoloo.LocalAppContainer
import java.time.LocalTime

/**
 * The day screen wired to its [DayViewModel], which is built from the container in
 * [LocalAppContainer]. MainActivity shares the same view model (see [DayViewModel.factory])
 * and hands it the days notifications ask for.
 */
@Composable
fun DayRoute(
    onOpenLists: () -> Unit,
    onOpenTask: (Long) -> Unit,
    onReminderChosen: (LocalTime) -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: DayViewModel = viewModel(factory = DayViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val quickAdd by viewModel.quickAddState.collectAsStateWithLifecycle()
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val finishing by viewModel.finishing.collectAsStateWithLifecycle()

    DayScreen(
        state = state,
        quickAdd = quickAdd,
        undo = undo,
        notice = notice,
        finishing = finishing,
        actions = viewModel,
        onOpenLists = onOpenLists,
        onOpenTask = onOpenTask,
        onReminderChosen = onReminderChosen,
    )
}
