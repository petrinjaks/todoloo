package app.todoloo.ui.cleanup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.CleanUp
import app.todoloo.domain.CleanUpQuestion
import app.todoloo.domain.DeleteFinishedAfter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs the [CleanUp] once each time the app is started, which is when this is made. Both steps
 * wait until the first screen is there: first it looks whether the owner is to be asked, before
 * anything on the screen is likely to be touched, and later it deletes what is due.
 */
class CleanUpViewModel(private val container: AppContainer) : ViewModel() {

    private val _question = MutableStateFlow<CleanUpQuestion?>(null)

    /** What to ask, until it is answered or put off until the next start. */
    val question: StateFlow<CleanUpQuestion?> = _question.asStateFlow()

    init {
        viewModelScope.launch {
            delay(ASK_AFTER_MILLIS)
            _question.value = container.cleanUp.question()
            delay(DELETE_AFTER_MILLIS)
            container.cleanUp.run()
        }
    }

    /** Nothing is deleted, and the question comes again with the next start. */
    fun notNow() {
        _question.value = null
    }

    /** Stores how long finished tasks are kept, and deletes the ones that are due by that. */
    fun choose(after: DeleteFinishedAfter) {
        _question.value = null
        viewModelScope.launch {
            container.settings.setDeleteFinishedAfter(after)
            container.cleanUp.run()
        }
    }

    private companion object {
        const val ASK_AFTER_MILLIS = 300L
        const val DELETE_AFTER_MILLIS = 1_500L
    }
}
