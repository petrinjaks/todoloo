package app.todoloo.ui.lists

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.todoloo.LocalAppContainer
import app.todoloo.ui.components.AddKey
import app.todoloo.ui.components.DialPanel
import app.todoloo.ui.components.DialText
import app.todoloo.ui.components.InputPill
import app.todoloo.ui.components.PanelRow
import app.todoloo.ui.components.ScreenHeader
import app.todoloo.ui.components.TextKey
import app.todoloo.ui.theme.DialColors
import app.todoloo.ui.theme.DialDimens
import app.todoloo.ui.theme.DialType

/** The Lists screen wired to its [ListsViewModel]. */
@Composable
fun ListsRoute(
    onBack: () -> Unit,
    onOpenAll: () -> Unit,
    onOpenList: (Long) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: ListsViewModel = viewModel { ListsViewModel(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val newListName by viewModel.newListName.collectAsStateWithLifecycle()
    ListsScreen(
        state = state,
        newListName = newListName,
        actions = viewModel,
        onBack = onBack,
        onOpenAll = onOpenAll,
        onOpenList = onOpenList,
        onOpenSettings = onOpenSettings,
    )
}

/**
 * The Lists screen: "All", then Home and the owner's lists in one panel, each with its
 * count of open tasks; a key to Settings in the header; and "New list" at the bottom, in the same
 * place and shape as "Add a task" on the day screen.
 */
@Composable
fun ListsScreen(
    state: ListsUiState,
    newListName: String,
    actions: ListsActions,
    onBack: () -> Unit,
    onOpenAll: () -> Unit,
    onOpenList: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var inputFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    BackHandler(enabled = inputFocused) { focusManager.clearFocus() }

    Box(modifier.fillMaxSize().background(DialColors.Housing)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = DialDimens.ScreenPadding, end = DialDimens.ScreenPadding, top = 16.dp, bottom = DialDimens.ScreenPadding),
        ) {
            ScreenHeader(caption = "Today", title = "Lists", onBack = onBack) {
                TextKey("Settings", onClick = onOpenSettings)
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                if (state.loaded) {
                    DialPanel {
                        PanelRow(title = "All", onClick = onOpenAll, showDivider = state.rows.isNotEmpty()) {
                            DialText(state.allOpenCount, DialType.Meta)
                        }
                        state.rows.forEachIndexed { i, row ->
                            PanelRow(
                                title = row.name,
                                onClick = { onOpenList(row.id) },
                                showDivider = i < state.rows.lastIndex,
                            ) {
                                DialText(row.openCount, DialType.Meta)
                            }
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = DialDimens.Gap)) {
                InputPill(
                    value = newListName,
                    onValueChange = actions::setNewListName,
                    onDone = { actions.createList() },
                    placeholder = "New list",
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { inputFocused = it.isFocused }
                        .semantics { contentDescription = "New list" },
                )
                Spacer(Modifier.width(8.dp))
                AddKey(onClick = { actions.createList() }, description = "Add the list")
            }
        }
    }
}
