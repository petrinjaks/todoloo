package app.todoloo.ui.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A value that shows for [millis] and then goes away by itself: the undo bar's content,
 * or a quiet "Added to Sun 20". Showing a new value restarts the time.
 */
class TimedValue<T : Any>(private val scope: CoroutineScope, private val millis: Long) {
    private val _value = MutableStateFlow<T?>(null)
    val value: StateFlow<T?> = _value.asStateFlow()
    private var timer: Job? = null

    fun show(value: T) {
        _value.value = value
        timer?.cancel()
        timer = scope.launch {
            delay(millis)
            _value.value = null
        }
    }

    fun clear() {
        timer?.cancel()
        _value.value = null
    }
}

/** How long the quiet "Added to …" notice stays. */
const val NOTICE_MILLIS: Long = 3_000L
