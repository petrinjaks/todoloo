package app.todoloo.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import app.todoloo.domain.TodaySource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Clock
import java.time.LocalDate

/**
 * [TodaySource] for the running app. While the process is alive it listens for the
 * system's "date changed", "time set" and "time zone changed" broadcasts; MainActivity
 * also calls [refresh] every time it comes to the foreground.
 */
class SystemTodaySource(
    appContext: Context,
    private val clock: Clock,
) : TodaySource {

    private val state = MutableStateFlow(LocalDate.now(clock))
    override val today: StateFlow<LocalDate> = state.asStateFlow()

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        // Lives as long as the process, so it is never unregistered.
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun refresh() {
        state.value = LocalDate.now(clock)
    }
}
