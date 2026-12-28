package app.todoloo.ui.lists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.ListSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One list as the Lists screen draws it. */
data class ListEntryUi(
    val id: Long,
    val name: String,
    /** "3": how many of its tasks are open. */
    val openCount: String,
)

/** Everything the Lists screen draws. */
data class ListsUiState(
    /** "12": how many tasks are open in all, with and without a list. */
    val allOpenCount: String,
    /** Home first, then the owner's lists in their order. */
    val rows: List<ListEntryUi>,
    /** False until the repository has answered. */
    val loaded: Boolean,
) {
    companion object {
        val Loading = ListsUiState(allOpenCount = "", emptyList(), loaded = false)

        fun build(lists: List<ListSummary>, allOpen: Int): ListsUiState = ListsUiState(
            allOpenCount = allOpen.toString(),
            rows = lists.map {
                ListEntryUi(it.list.id, it.list.name, it.openCount.toString())
            },
            loaded = true,
        )
    }
}

/** What the Lists screen can ask for. */
interface ListsActions {
    fun setNewListName(name: String)

    /** Creates a list from the typed name; false when the name is blank. */
    fun createList(): Boolean
}

/** State and actions of the Lists screen: the lists with their open counts, and "New list". */
class ListsViewModel(container: AppContainer) : ViewModel(), ListsActions {

    private val lists = container.lists

    val state: StateFlow<ListsUiState> = combine(lists.observeLists(), container.tasks.observeOpenCount(), ListsUiState::build)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ListsUiState.Loading)

    private val _newListName = MutableStateFlow("")

    /** The text in the "New list" input. */
    val newListName: StateFlow<String> = _newListName.asStateFlow()

    override fun setNewListName(name: String) {
        _newListName.value = name
    }

    override fun createList(): Boolean {
        val name = _newListName.value
        if (name.isBlank()) return false
        _newListName.value = ""
        viewModelScope.launch { lists.create(name) }
        return true
    }
}
