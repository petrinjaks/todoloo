package app.todoloo

import android.app.Application
import android.util.Log
import app.todoloo.reminders.AlarmReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TodolooApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = createAppContainer(this)
        restoreAlarms()
    }

    /**
     * Puts back every reminder alarm whenever the process starts, in the background so the
     * first frame does not wait for it. See [AlarmReminderScheduler.restoreAlarms] for why
     * this is safe next to an alarm or the boot broadcast arriving in the same process.
     */
    private fun restoreAlarms() {
        val scheduler = container.reminders as? AlarmReminderScheduler ?: return
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val count = scheduler.restoreAlarms()
                Log.i(LOG_TAG, "Alarms restored at start: $count")
            } catch (e: Exception) {
                // The next start, reboot or time change tries again.
                Log.e(LOG_TAG, "Restoring alarms at start failed", e)
            }
        }
    }

    private companion object {
        const val LOG_TAG = "Todoloo"
    }
}

/** The container of the running app, from any context (activities, receivers). */
val android.content.Context.appContainer: AppContainer
    get() = (applicationContext as TodolooApp).container
