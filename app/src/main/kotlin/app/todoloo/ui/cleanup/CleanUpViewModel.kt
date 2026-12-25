package app.todoloo.ui.cleanup

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.todoloo.AppContainer
import app.todoloo.domain.CleanUp
import app.todoloo.domain.CleanUpQuestion
import app.todoloo.domain.DeleteFinishedAfter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Runs the [CleanUp] once each time the app is started, which is when this is made. Both steps
 * wait until the first screen is there: first it looks whether the owner is to be asked, before
 * anything on the screen is likely to be touched, and later it deletes what is due. After a
 * question only the answer deletes.
 */
class CleanUpViewModel(private val container: AppContainer) : ViewModel() {

    private val _question = MutableStateFlow<CleanUpQuestion?>(null)

    /** What to ask, until it is answered or put off until the next start. */
    val question: StateFlow<CleanUpQuestion?> = _question.asStateFlow()

    private val mayAsk = MutableStateFlow(false)

    init {
        launchCleanUp {
            delay(ASK_AFTER_MILLIS)
            val question = container.cleanUp.question()
            if (question == null) {
                delay(DELETE_AFTER_MILLIS)
                container.cleanUp.run()
            } else if (mayAsk.value) {
                _question.value = question
            } else {
                mayAsk.first { it }
                // Read again: tasks can have been changed until now, or the choice made in Settings.
                _question.value = container.cleanUp.question()
            }
        }
    }

    /** Whether there is room for the question on the screen. It waits until there is. */
    fun setMayAsk(mayAsk: Boolean) {
        this.mayAsk.value = mayAsk
    }

    /** A clean-up that fails, on a phone without free storage for example, must not end the app at each start. */
    private fun launchCleanUp(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("Todoloo", "Cleaning up finished tasks failed", e)
            }
        }
    }

    /** Nothing is deleted, and the question comes again with the next start. */
    fun notNow() {
        _question.value = null
    }

    /**
     * The answer to [asked], the question on the screen. A second tap before the screen changes
     * does nothing when it was put off, or replaced by a new one. When the answer no longer fits
     * what is stored, nothing happened and it is asked again with what does.
     */
    fun choose(asked: CleanUpQuestion, after: DeleteFinishedAfter) {
        if (_question.value != asked) return
        launchCleanUp {
            _question.value = if (container.cleanUp.answer(asked, after)) null else container.cleanUp.question()
        }
    }

    private companion object {
        const val ASK_AFTER_MILLIS = 300L
        const val DELETE_AFTER_MILLIS = 1_500L
    }
}
